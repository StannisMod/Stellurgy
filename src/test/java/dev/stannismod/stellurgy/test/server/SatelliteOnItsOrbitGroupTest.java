package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A satellite on its orbit, as the server holds it: the orbit a release puts it on, its presence where its
 * cell is live, its destruction, and the dose its body's field gives its parts (`satellite` MECH-SAT-16,
 * -17, -21, -22, -25, -26; INV-SAT-16, -18, -19, -32, -33).
 *
 * <p>NEW-GROUP: the satellite as an object on its orbit. The other satellite classes hold the builder, the
 * terminal and a satellite's tick — none of them releases a satellite onto an orbit or stands one in a cell.</p>
 *
 * <p>Every satellite here is released by the production per-hatch deploy a rocket's orbit reach runs
 * ({@code satellite deploy}), from a rocket whose guidance computer and hatch a probe arranged. What it does
 * NOT see: the rocket's flight to orbit (the deploy is called where the orbit reach would call it), the
 * client — the panel, the render and the attitude a client receives are the client group's — and the laws
 * of the dose, which are the fast tier's ({@code SatelliteLawsTest}, {@code SatelliteJointsTest}).</p>
 *
 * <p>What each scenario leaves: the rocket it arranged is removed by its id, a satellite that survives is
 * marked dead, a cell it held live is released and a chunk it forced is let go — each in its
 * {@code finally}.</p>
 */
public class SatelliteOnItsOrbitGroupTest extends AbstractSharedServerTest {

    /** The overworld: the body the arranged rockets stand on and release about. */
    private static final int HOME_DIM = 0;
    /** {@code itemSatellitePrimaryFunction} metadata 1: a composition survey — any type is placed the same way. */
    private static final int COMPOSITION = 1;
    /** {@code itemSatellitePowerSource} metadata 0: the small panel; its generation is what a repair swaps. */
    private static final int SMALL_PANEL = 0;
    /**
     * Ticks between a chunk's forced load and its satellite standing up: the materializer acts inside the
     * load itself, so the budget is only the server's catch-up. A deadline, not a verdict: expiry says the
     * entity never stood up.
     */
    private static final int STAND_UP_TICKS = 100;
    /**
     * Ticks between the two sky reads that bracket a satellite's attitude reading: two of the sky feed's
     * and the attitude's 20-tick cadences, so each side's age is covered on either side of the reading.
     */
    private static final int STAR_MOTION_TICKS = 40;
    /** Ticks a primed TNT burns before it detonates (vanilla's fuse, 80) plus the server's catch-up. */
    private static final int FUSE_TICKS = 200;

    private final Events events = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    /** A satellite this scenario released, and the rocket that carried it. */
    private static final class Released {
        final int rocketId;
        final long satId;

        Released(int rocketId, long satId) {
            this.rocketId = rocketId;
            this.satId = satId;
        }
    }

    /**
     * Arrange a rocket at {@code site} whose guidance computer is set to {@code altitude} ({@code line} for
     * none) and {@code inclinationDeg}, holding one composition satellite with a small panel; then release it
     * through the production deploy. Answers the rocket and the satellite it held.
     */
    private Released release(FixtureSite site, String altitude, double inclinationDeg) throws Exception {
        Reply rocket = arrange("stellurgytest satellite rocket-with " + site.dim + " " + site.x + " " + site.y + " "
                + site.z + " " + altitude + " " + inclinationDeg + " " + COMPOSITION + " " + SMALL_PANEL)
                .requireOk("arranging a rocket holding one satellite");
        Released released = new Released(rocket.integer("rocketId"), rocket.longInteger("satId"));
        act("stellurgytest satellite deploy " + released.rocketId).requireOk("deploying the rocket's hatch");
        return released;
    }

    /** Give back what {@link #release} made: the rocket by its id, and the satellite if it is still recorded. */
    private void dispose(Released released) throws Exception {
        Disposal.rocket(c -> arrange(c).raw(), released.rocketId);
        Reply place = read("stellurgytest satellite place " + released.satId);
        if (place.bool("present")) {
            arrange("stellurgytest satellite set-dead " + place.integer("dim") + " " + released.satId)
                    .requireOk("marking the satellite dead");
        }
    }

    /**
     * INV-SAT-19: a release goes to the altitude and inclination its guidance computer sets; with no altitude
     * set, to the body's orbit line; and where the body admits no orbit at the altitude set, the satellite
     * stays in the hatch and nothing is released.
     *
     * <p>Expected radii are the body's radius plus the altitude asked for: the radius and the orbit line are
     * parameters of the decision, read from production ({@code planet orbit-line}); the altitudes and the
     * inclination are this experiment's inputs. One kilometre is below every body's descent shell (100 km on
     * an Earth-sized body), so no orbit exists there.</p>
     */
    @Pins("INV-SAT-19")
    @RedWitness(verdict = "altitude", member = "TileGuidanceComputer#statedReleaseAltitudeM",
            at = "releaseAltitudeStated ? OptionalDouble.of(releaseAltitudeM) : OptionalDouble.empty()",
            replacedBy = "OptionalDouble.empty()", fails = "INV-SAT-19: the 500 km release", on = "2026-10-21")
    @RedWitness(verdict = "stays aboard", member = "EntityRocket#deploySatelliteFromHatch",
            at = "satellite.setOrbit(orbit.get());", replacedBy = "", fails = "INV-SAT-19: the line release",
            on = "2026-10-21")
    @Test
    public void aSatelliteGoesToTheOrbitItsGuidanceComputerSets() throws Exception {
        Reply line = read("stellurgytest planet orbit-line " + HOME_DIM);
        ArrangementFailure.requireArranged("the home body must state its radius and orbit line: " + line,
                line.has("radius") && line.has("line"));
        double bodyRadiusM = line.number("radius") * AstronomicalBodyHelper.EARTH_RADIUS_METRES;
        double lineAltitudeM = line.number("line");

        FixtureSite site = clearedSite(1, 3, "a rocket holding a guidance computer and one satellite hatch");
        Released atLine = release(site, "line", 0d);
        Released inclined = release(site, "500", 30d);
        Released tooLow = release(site, "1", 0d);
        try {
            Reply lineSat = read("stellurgytest satellite place " + atLine.satId);
            assertTrue("INV-SAT-19: the line release — the satellite with no altitude set was not put on an orbit: "
                    + lineSat, lineSat.bool("present") && lineSat.bool("hasOrbit"));
            assertEquals("INV-SAT-19: the line release — not at the body's orbit line: " + lineSat,
                    bodyRadiusM + lineAltitudeM, lineSat.number("radiusM"), 1d);
            assertEquals("INV-SAT-19: the line release — not equatorial: " + lineSat,
                    0d, lineSat.number("inclinationRad"), 1e-12d);

            Reply inclinedSat = read("stellurgytest satellite place " + inclined.satId);
            assertTrue("INV-SAT-19: the 500 km release — no orbit: " + inclinedSat,
                    inclinedSat.bool("present") && inclinedSat.bool("hasOrbit"));
            assertEquals("INV-SAT-19: the 500 km release — not at 500 km: " + inclinedSat,
                    bodyRadiusM + 500_000d, inclinedSat.number("radiusM"), 1d);
            assertEquals("INV-SAT-19: the 500 km release — not at 30°: " + inclinedSat,
                    Math.toRadians(30d), inclinedSat.number("inclinationRad"), 1e-12d);

            Reply hatches = read("stellurgytest satellite rocket-hatches " + tooLow.rocketId);
            Reply[] held = hatches.elements("hatches");
            assertTrue("INV-SAT-19: below the descent shell the satellite left the hatch: " + hatches,
                    held.length == 1 && held[0].bool("occupied") && held[0].longInteger("satId") == tooLow.satId);
            assertFalse("INV-SAT-19: below the descent shell a satellite was released anyway",
                    read("stellurgytest satellite place " + tooLow.satId).bool("present"));
        } finally {
            dispose(atLine);
            dispose(inclined);
            dispose(tooLow);
        }
    }

    /** Where a released satellite stands, as production keeps it: the reply of {@code satellite place}. */
    private Reply placeOf(long satId) throws Exception {
        return read("stellurgytest satellite place " + satId);
    }

    /**
     * Make the cell holding {@code point} live and force the chunk the point is in. Answers the slot world.
     * The cell must be a galactic one: the probe that holds a cell live names it by its sector triple.
     */
    private int makeLive(Reply point) throws Exception {
        String cell = point.text("cell");
        ArrangementFailure.requireArranged("the satellite's cell must be a galactic cell to be held live by its"
                + " sectors: " + cell, cell.indexOf('.') < 0);
        Reply occupied = arrange("stellurgytest space occupy " + point.longInteger("sx") + " "
                + point.longInteger("sy") + " " + point.longInteger("sz")).requireOk("holding the cell live");
        int slotDim = occupied.integer("slotDim");
        arrange("stellurgytest chunk forceload " + slotDim + " " + (point.integer("x") >> 4) + " "
                + (point.integer("z") >> 4)).requireOk("forcing the chunk the satellite stands in");
        return slotDim;
    }

    /** Let go of what {@link #makeLive} held. */
    private void letGo(Reply point, int slotDim) throws Exception {
        arrange("stellurgytest chunk release " + slotDim + " " + (point.integer("x") >> 4) + " "
                + (point.integer("z") >> 4));
        arrange("stellurgytest space release " + point.longInteger("sx") + " " + point.longInteger("sy") + " "
                + point.longInteger("sz"));
    }

    /** Whether {@code record} stands at {@code point}'s place. */
    private static boolean standsAt(String record, Reply point) {
        return Events.number(record, "x") == point.integer("x") && Events.number(record, "y") == point.integer("y")
                && Events.number(record, "z") == point.integer("z");
    }

    /**
     * INV-SAT-16: a released satellite is present nowhere while its cell is not live — and the moment the
     * chunk of its live cell that holds its point loads, it stands up there, at exactly that point.
     *
     * <p>The negative half is asserted on the same instrument as the positive: every satellite entity that
     * joined any world since the release is counted, and the only one is the one that joined after the chunk
     * loaded. The point is production's ({@code SatellitePlacement#standingPoint}, read through
     * {@code satellite place}); its law is the fast tier's (INV-SAT-11..13), this pins that the entity is put
     * where that law says.</p>
     */
    @Pins("INV-SAT-16")
    @RedWitness(verdict = "stands up", member = "SatelliteMaterializer#onChunkLoad",
            at = "standUp(world, satellite, pos);", replacedBy = "", fails = "the satellite never stood up",
            on = "2026-10-21")
    @RedWitness(verdict = "at its point", member = "SatelliteMaterializer#standUp",
            at = "new EntitySatellite(world, satellite.getId(), pos[0], pos[1], pos[2])",
            replacedBy = "new EntitySatellite(world, satellite.getId(), pos[0] + 1, pos[1], pos[2])",
            fails = "INV-SAT-16: it stood up somewhere other than its point", on = "2026-10-21")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), STAND_UP_TICKS)",
            why = "the window in which nothing may join: its length is the dose of the negative half, and the"
                    + " positive half below is linked on the join record itself")
    @Test
    public void aSatelliteStandsAtItsPointOnlyWhereItsCellIsLive() throws Exception {
        FixtureSite site = clearedSite(1, 3, "a rocket holding a guidance computer and one satellite hatch");
        long sinceRelease = events.mark();
        Released released = release(site, "line", 51.6d);
        Reply placed = placeOf(released.satId);
        ArrangementFailure.requireArranged("the released satellite must have a point to stand at: " + placed,
                placed.bool("present") && placed.has("point"));
        Reply point = Reply.of(placed.object("point"));
        ArrangementFailure.requireArranged("its cell must not be live yet: " + placed, !placed.has("slotDim"));
        GameTicks.advance(client(), GameTicks.server(), STAND_UP_TICKS);

        long sinceLive = events.mark();
        int slotDim = makeLive(point);
        try {
            String joined = events.awaitRecordWithFields(sinceLive, "entity_joined_world",
                    "the satellite never stood up in its live cell", STAND_UP_TICKS,
                    "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
            assertTrue("INV-SAT-16: it stood up somewhere other than its point " + point + ": " + joined,
                    standsAt(joined, point));

            List<String> satellites = Events.recordsWhere(events.since(sinceRelease, "entity_joined_world"),
                    "cls", "EntitySatellite");
            assertEquals("INV-SAT-16: a satellite stood up while its cell was not live: " + satellites,
                    1, satellites.size());
        } finally {
            letGo(point, slotDim);
            dispose(released);
        }
    }

    /** The unit vector toward the star of {@code slotDim}'s sky and its distance, as the sky feed sends them. */
    private double[] skyStar(int slotDim) throws Exception {
        Reply sky = read("stellurgytest space bodies");
        for (Reply cell : sky.elements("feed")) {
            if (cell.integer("slotDim") != slotDim) {
                continue;
            }
            for (Reply body : cell.elements("bodies")) {
                if (body.integer("kind") == dev.stannismod.stellurgy.universe.SystemBodyKind.STAR.ordinal()) {
                    return new double[]{body.arrayNumber("dir", 0), body.arrayNumber("dir", 1),
                            body.arrayNumber("dir", 2), body.number("distance")};
                }
            }
        }
        throw new ArrangementFailure("the sky of slot " + slotDim + " draws no star: " + sky);
    }

    private static double angle(double[] a, double[] b) {
        double la = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        double lb = Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]);
        double cos = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (la * lb);
        return Math.acos(Math.max(-1d, Math.min(1d, cos)));
    }

    /**
     * INV-SAT-20: the star a standing satellite's panels face is the star its cell's sky draws — the
     * satellite's attitude and the sky feed name one direction.
     *
     * <p>A joint: the entity's synced attitude against the sky feed's star vector, two productions read
     * separately. They may differ by two things only, both measured here: the sky is drawn from the cell's
     * observer and the satellite stands away from it (the angle that offset subtends at the star's
     * distance), and either side may be up to its 20-tick cadence old (the angle the star moves on the feed
     * between two reads that bracket the satellite's reading).</p>
     */
    @Pins("INV-SAT-20")
    @RedWitness(member = "EntitySatellite#onUpdate",
            at = "dataManager.set(TO_STAR, rotations(attitude.get().toStar()));",
            replacedBy = "dataManager.set(TO_STAR, rotations(attitude.get().toBody()));",
            fails = "INV-SAT-20", on = "2026-10-21")
    @Test
    public void theStarASatelliteFacesIsTheStarItsSkyDraws() throws Exception {
        FixtureSite site = clearedSite(1, 3, "a rocket holding a guidance computer and one satellite hatch");
        Released released = release(site, "line", 51.6d);
        Standing standing = null;
        try {
            standing = standingSatellite(released);
            ArrangementFailure.requireArranged("the sky must be seen from its cell's centre, where no ship stands: "
                    + standing.point, !read("stellurgytest space bodies").holdsElement("ships", "cell",
                    standing.point.text("cell")));
            double[] before = skyStar(standing.slotDim);
            advanceAcrossBothCadences();
            Reply placed = placeOf(released.satId);
            ArrangementFailure.requireArranged("the satellite must carry an attitude: " + placed,
                    placed.integer("entities") == 1);
            double[] faces = {placed.arrayNumber("toStar", 0), placed.arrayNumber("toStar", 1),
                    placed.arrayNumber("toStar", 2)};
            advanceAcrossBothCadences();
            double[] after = skyStar(standing.slotDim);

            Reply p = standing.point;
            double offset = Math.sqrt((double) p.integer("x") * p.integer("x")
                    + (double) p.integer("y") * p.integer("y") + (double) p.integer("z") * p.integer("z"));
            // The synced vector is three floats: well under a microradian.
            double allowed = angle(before, after) + Math.asin(Math.min(1d, offset / before[3])) + 1e-6d;
            double off = Math.max(angle(faces, before), angle(faces, after));
            assertTrue("INV-SAT-20: the panels face " + Math.toDegrees(off) + "° off the sky's star, beyond the "
                    + Math.toDegrees(allowed) + "° the cadence and the observer's offset allow", off <= allowed);
        } finally {
            if (standing != null) {
                letGo(standing.point, standing.slotDim);
            }
            dispose(released);
        }
    }

    /** Advance two of the sky feed's and the attitude's 20-tick cadences, so each side is recomputed inside it. */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), STAR_MOTION_TICKS);",
            why = "the star moves on the feed; feed reads either side of the satellite's reading, each this far"
                    + " apart, measure how far it moves across both sides' cadence — the bound the comparison is"
                    + " allowed. No record names a recomputation of either")
    private void advanceAcrossBothCadences() throws Exception {
        GameTicks.advance(client(), GameTicks.server(), STAR_MOTION_TICKS);
    }

    /** A released satellite standing in its live cell: its entity, the slot world, and its point. */
    private static final class Standing {
        final int entityId;
        final int slotDim;
        final Reply point;

        Standing(int entityId, int slotDim, Reply point) {
            this.entityId = entityId;
            this.slotDim = slotDim;
            this.point = point;
        }

        String at() {
            return slotDim + " " + point.integer("x") + " " + point.integer("y") + " " + point.integer("z");
        }
    }

    /** Make a released satellite's point live and wait for it to stand up — where every destruction starts. */
    private Standing standingSatellite(Released released) throws Exception {
        Reply point = Reply.of(placeOf(released.satId).object("point"));
        long sinceLive = events.mark();
        int slotDim = makeLive(point);
        String joined = events.awaitRecordWithFields(sinceLive, "entity_joined_world",
                "the satellite must stand up before it can be destroyed", STAND_UP_TICKS,
                "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
        return new Standing((int) Events.number(joined, "e"), slotDim, point);
    }

    /** Whether {@code record} is an explosion at the satellite's own place: centred on it, half a block up. */
    private static boolean explodedAt(String record, Standing standing) {
        return Events.number(record, "x") == standing.point.integer("x")
                && Events.number(record, "y") == standing.point.integer("y") + 0.5d
                && Events.number(record, "z") == standing.point.integer("z");
    }

    /**
     * INV-SAT-18: one blow from a player leaves a satellite standing; two in a row destroy it; so does an
     * explosion. Destroyed, it leaves nothing: its record is gone, no satellite stands at its point, and
     * nothing lies there — only its own explosion is seen.
     *
     * <p>The blows are a player's attack packets, handed to the server's own handler; both of the pair land in
     * one call, so they are one tick apart at most whatever the box's speed. The explosion is vanilla TNT's.</p>
     */
    @Pins("INV-SAT-18")
    @RedWitness(verdict = "two blows", member = "EntitySatellite#attackEntityFrom",
            at = "lastBlowTick >= 0L && now - lastBlowTick <= SECOND_BLOW_WINDOW_TICKS", replacedBy = "false",
            fails = "the satellite's own explosion after two blows", on = "2026-10-21")
    @RedWitness(verdict = "one blow", member = "EntitySatellite#attackEntityFrom",
            at = "lastBlowTick >= 0L && now - lastBlowTick <= SECOND_BLOW_WINDOW_TICKS", replacedBy = "true",
            fails = "INV-SAT-18: one blow destroyed it", on = "2026-10-21")
    @RedWitness(verdict = "leaves nothing", member = "EntitySatellite#destroy",
            at = "props.removeSatellite(sat.getId());", replacedBy = "",
            fails = "INV-SAT-18: two blows left its record", on = "2026-10-21")
    @Test
    public void aSatelliteDestroyedLeavesNothing() throws Exception {
        FixtureSite site = clearedSite(1, 3, "a rocket holding a guidance computer and one satellite hatch");
        Released struck = release(site, "line", 51.6d);
        Released bombed = release(site, "500", 51.6d);
        Standing standing = null;
        Standing target = null;
        try {
            standing = standingSatellite(struck);
            // A TRIGGER only for the dimension change it fires; the player is arrangement here.
            act("stellurgytest player ensure-fake " + standing.slotDim + " " + (standing.point.integer("x") + 2)
                    + " " + standing.point.integer("y") + " " + standing.point.integer("z"))
                    .requireOk("standing the test player beside the satellite");

            act("stellurgytest satellite blow " + standing.entityId + " 1").requireOk("one blow");
            Reply afterOne = placeOf(struck.satId);
            assertTrue("INV-SAT-18: one blow destroyed it: " + afterOne,
                    afterOne.bool("present") && afterOne.integer("entities") == 1);

            long sinceBlows = events.mark();
            act("stellurgytest satellite blow " + standing.entityId + " 2").requireOk("two blows");
            final Standing struckAt = standing;
            events.awaitMatching(sinceBlows, "explosion_detonated",
                    reply -> Events.records(reply).stream().anyMatch(r -> explodedAt(r, struckAt)),
                    "at the satellite's own place", "the satellite's own explosion after two blows", STAND_UP_TICKS);
            Reply afterTwo = placeOf(struck.satId);
            assertFalse("INV-SAT-18: two blows left its record: " + afterTwo, afterTwo.bool("present"));
            assertNothingIsLeft(standing);

            target = standingSatellite(bombed);
            long sinceFuse = events.mark();
            arrange("stellurgytest satellite prime-tnt " + target.at()).requireOk("priming TNT at the satellite");
            final Standing bombedAt = target;
            events.awaitMatching(sinceFuse, "explosion_detonated",
                    reply -> Events.records(reply).stream().anyMatch(r -> explodedAt(r, bombedAt)),
                    "at the satellite's own place", "the satellite's own explosion after the TNT's", FUSE_TICKS);
            Reply afterTnt = placeOf(bombed.satId);
            assertFalse("INV-SAT-18: the explosion left its record: " + afterTnt, afterTnt.bool("present"));
            assertNothingIsLeft(target);
        } finally {
            if (standing != null) {
                letGo(standing.point, standing.slotDim);
            }
            if (target != null) {
                letGo(target.point, target.slotDim);
            }
            dispose(struck);
            dispose(bombed);
        }
    }

    /** Nothing stands or lies where a destroyed satellite stood: no satellite entity, no loose item. */
    private void assertNothingIsLeft(Standing standing) throws Exception {
        Reply left = read("stellurgytest satellite leftovers " + standing.at());
        assertEquals("INV-SAT-18: a satellite still stands where it was destroyed: " + left, 0, left.integer("satellites"));
        assertEquals("INV-SAT-18: something lies where it was destroyed: " + left, 0, left.integer("items"));
    }

    // ---- the dose on its parts: INV-SAT-32, -33 -----------------------------------------------------------

    /** {@code itemSatellitePrimaryFunction} metadata 5: a biome changer — a type the server ticks, so its life is taken as the server ticks. */
    private static final int BIOME_CHANGER = 5;
    /** {@code itemSatellitePrimaryFunction} metadata 3: a microwave transmitter — another type, for the refused renewal. */
    private static final int MICROWAVE = 3;
    /** {@code itemSatellitePowerSource} metadata 1: the large panel. */
    private static final int LARGE_PANEL = 1;
    /**
     * Altitude of the release, km: 3000 km above an Earth-sized body is inside the inner belt all the way
     * round (MECH-ENV-03's profile peaks at L = 1.5), so every segment of the orbit takes a dose.
     */
    private static final String INSIDE_THE_BELT_KM = "3000";
    /**
     * Server ticks a scenario lets pass: a 3000 km orbit's period is about 2 500 ticks, so a segment (a 64th)
     * is about 39, and 200 ticks take five of them. The experiment's dose, derived from the orbit.
     */
    private static final int TICKS_OF_ORBIT = 200;
    /** Server ticks the wear-off half of INV-SAT-32 lets pass: five more segments, derived as above. */
    private static final int TICKS_WITH_THE_WEAR_OFF = 200;
    /**
     * The wear scale that kills electronics within one segment there: about 2 Gy a day at 3000 km, a
     * segment is a 600th of a day, so ×1e5 gives some 300 Gy a segment against a 50 Gy budget.
     */
    private static final String KILLING_SCALE = "100000";

    /** Release a ticked satellite — a biome changer with a large panel — at {@link #INSIDE_THE_BELT_KM}, equatorial. */
    private Released releaseTickedInsideTheBelt(FixtureSite site) throws Exception {
        Reply rocket = arrange("stellurgytest satellite rocket-with " + site.dim + " " + site.x + " " + site.y + " "
                + site.z + " " + INSIDE_THE_BELT_KM + " 0 " + BIOME_CHANGER + " " + LARGE_PANEL)
                .requireOk("arranging a rocket holding one biome changer");
        Released released = new Released(rocket.integer("rocketId"), rocket.longInteger("satId"));
        act("stellurgytest satellite deploy " + released.rocketId).requireOk("deploying the rocket's hatch");
        ArrangementFailure.requireArranged("the biome changer must be on its orbit",
                read("stellurgytest satellite place " + released.satId).bool("hasOrbit"));
        return released;
    }

    private Reply lifeOf(long satId) throws Exception {
        return read("stellurgytest satellite life " + satId).requireOk("reading the satellite's life");
    }

    /** The part in chassis slot {@code slot} of a {@code satellite life} reply. */
    private static Reply partIn(Reply life, int slot) {
        for (Reply part : life.elements("parts")) {
            if (part.integer("slot") == slot) {
                return part;
            }
        }
        throw new AssertionError("no part in slot " + slot + ": " + life);
    }

    /** Set a configuration value for one scenario; answers what it was, to put back. */
    private String setConfig(String key, String value) throws Exception {
        String was = read("stellurgytest config get " + key).requireOk("reading " + key).text("value");
        arrange("stellurgytest config set " + key + " " + value).requireOk("setting " + key);
        return was;
    }

    /**
     * INV-SAT-32: a biome changer is released into the inner belt and the server ticks for five of its
     * orbit's segments; its large panel then carries, on the chassis item the record holds, the dose the
     * environment the game derives for the home body gives along that orbit over exactly the segments its
     * life has taken ({@code satellite env-dose}, production's {@code PlanetEnvironment#accruedDose}) — the
     * two meet on one grid, so to the rounding of a sum. With the wear switched off, five more segments
     * pass and the panel's dose does not move.
     *
     * <p>What this does NOT see: whether the environment was derived from the right body's inputs — both
     * sides read the one environment the game derived; the field's own laws are `environment`'s.</p>
     */
    @Pins("INV-SAT-32")
    @RedWitness(verdict = "handoff", member = "SatelliteLife#bringUpTo", at = "if (doseOf(stack) != part.doseGy) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "INV-SAT-32: the panel's dose is not the field's", on = "2026-12-17")
    @RedWitness(verdict = "switched off", member = "SatelliteLife#rules",
            at = "return new SatelliteAccrual.Rules(config.satelliteRadiationWear, config.satelliteRadiationWearScale);",
            replacedBy = "return new SatelliteAccrual.Rules(true, config.satelliteRadiationWearScale);",
            fails = "INV-SAT-32: with the wear off", on = "2026-10-21")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), TICKS_OF_ORBIT);",
            why = "the ticks are the dose: the verdict is about what five segments of orbit gave the panel, and no"
                    + " record says how much dose a span holds — the field's own integral over the same segments does")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), TICKS_WITH_THE_WEAR_OFF);",
            why = "the ticks are the dose: the verdict is that five more segments with the wear off gave the panel"
                    + " nothing; the segments taken are read and required, so the span is not assumed")
    @Test
    public void onItsOrbitItsPartsTakeItsBodysField() throws Exception {
        String wear = setConfig("satelliteRadiationWear", "true");
        String scale = setConfig("satelliteRadiationWearScale", "1");
        FixtureSite site = clearedSite(1, 3, "a rocket holding a guidance computer and one satellite hatch");
        Released released = releaseTickedInsideTheBelt(site);
        try {
            GameTicks.advanceObserved(client(), GameTicks.server(), TICKS_OF_ORBIT);
            Reply life = lifeOf(released.satId);
            long segments = life.longInteger("segments");
            ArrangementFailure.requireArranged("the server's ticks took three segments or more: " + life, segments >= 3L);
            double panel = partIn(life, 1).number("dose");
            Reply field = read("stellurgytest satellite env-dose " + released.satId + " "
                    + segments * life.longInteger("segmentTicks")).requireOk("reading the field's dose");
            ArrangementFailure.requireArranged("the home body has a field and its belt gave a dose: " + field,
                    field.bool("environment") && field.number("dose") > 0d);
            assertEquals("INV-SAT-32: the panel's dose is not the field's (" + life + ")", field.number("dose"), panel,
                    field.number("dose") * 1e-9d);

            arrange("stellurgytest config set satelliteRadiationWear false").requireOk("switching the wear off");
            GameTicks.advanceObserved(client(), GameTicks.server(), TICKS_WITH_THE_WEAR_OFF);
            Reply later = lifeOf(released.satId);
            ArrangementFailure.requireArranged("more segments were taken with the wear off: " + later,
                    later.longInteger("segments") >= segments + 3L);
            assertEquals("INV-SAT-32: with the wear off the panel took dose (" + later + ")", panel,
                    partIn(later, 1).number("dose"), 0d);
        } finally {
            arrange("stellurgytest config set satelliteRadiationWear " + wear).requireOk("putting the wear back");
            arrange("stellurgytest config set satelliteRadiationWearScale " + scale).requireOk("putting the scale back");
            dispose(released);
        }
    }

    /**
     * INV-SAT-33: with the wear scaled so its electronics die within a segment, a biome changer released into
     * the inner belt is dead once the server has ticked — that is the arrangement; the verdicts are that it
     * is still recorded on its orbit with the stop journalled at slot 0, that its panel refuses a primary
     * function of another type, and that once its own type's is put in, at the physical rate again, it works.
     *
     * <p>The renewal goes through the panel's inventory on the server (`satellite repair`), not through a
     * window click: the click path to that inventory is INV-SAT-17's, held by the client group.</p>
     */
    @Pins({"INV-SAT-33", "INV-SAT-47"})
    @RedWitness(verdict = "failure mass", member = "SatelliteLife#bringUpTo",
            at = "SatelliteAssembly.assembledPropertiesOf(inv, satellite.getProperties().getSatelliteType(), chassis)",
            replacedBy = "SatelliteAssembly.propertiesOf(inv, satellite.getProperties().getSatelliteType())",
            fails = "hardware mass: failed parts retain chassis and primary mass", on = "2026-11-04")
    @RedWitness(verdict = "repair mass", member = "OrbitalPartsInventory#store",
            at = "SatelliteAssembly.assembledPropertiesOf(parts, satellite.getProperties().getSatelliteType(), chassis)",
            replacedBy = "SatelliteAssembly.propertiesOf(parts, satellite.getProperties().getSatelliteType())",
            fails = "hardware mass: orbital replacement uses the complete assembly", on = "2026-11-04")
    @RedWitness(verdict = "stays", member = "SatelliteLife#bringUpTo", at = "if (partStopped) {",
            replacedBy = "if (partStopped) { satellite.setDead();",
            fails = "INV-SAT-33: the dead satellite left its orbit", on = "2026-10-21")
    @RedWitness(verdict = "refused", member = "OrbitalPartsInventory#sameTypePrimary",
            at = "&& part.getSatelliteType().equals(satellite.getProperties().getSatelliteType());", replacedBy = ";",
            fails = "INV-SAT-33: a primary function of another type was taken", on = "2026-10-21")
    @RedWitness(verdict = "renewed", member = "OrbitalPartsInventory#setInventorySlotContents",
            at = "if (index == PRIMARY_SLOT && server && !stack.isEmpty() && !sameTypePrimary(stack)) {",
            replacedBy = "if (index == PRIMARY_SLOT && server && !stack.isEmpty()) {",
            fails = "INV-SAT-33: the renewed satellite does not work", on = "2026-10-21")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), TICKS_OF_ORBIT);",
            why = "the ticks are the dose that kills the primary function; that it did is read back and required as"
                    + " the arrangement, so a span that gave too little reads as an arrangement failure, not a verdict")
    @Test
    public void aDeadSatelliteStaysOnItsOrbitAndARenewedPartRevivesIt() throws Exception {
        String wear = setConfig("satelliteRadiationWear", "true");
        String scale = setConfig("satelliteRadiationWearScale", KILLING_SCALE);
        FixtureSite site = clearedSite(1, 3, "a rocket holding a guidance computer and one satellite hatch");
        Released released = releaseTickedInsideTheBelt(site);
        try {
            GameTicks.advanceObserved(client(), GameTicks.server(), TICKS_OF_ORBIT);
            // Whether it is still there is asked first: a satellite that left its orbit has no life to read,
            // and the arrangement below could not tell that from a dose that did not stop it.
            Reply place = read("stellurgytest satellite place " + released.satId);
            assertTrue("INV-SAT-33: the dead satellite left its orbit: " + place, place.bool("present") && place.bool("hasOrbit"));
            Reply dead = lifeOf(released.satId);
            ArrangementFailure.requireArranged("the dose stopped the primary function: " + dead,
                    dead.bool("present") && !dead.bool("functioning"));
            int stops = 0;
            for (Reply entry : dead.elements("journal")) {
                if ("PART_FAILED".equals(entry.text("kind"))) {
                    stops++;
                    assertEquals("INV-SAT-33: the stop is journalled at the wrong slot: " + entry, 0, entry.integer("slot"));
                }
            }
            assertTrue("INV-SAT-33: the stop is not journalled: " + dead, stops > 0);
            double hardwareMass = dead.number("chassisMassKg");
            for (Reply part : dead.elements("parts")) hardwareMass += part.number("massKg");
            assertEquals("hardware mass: failed parts retain chassis and primary mass", hardwareMass,
                    dead.number("weight"), Math.ulp((float) hardwareMass));

            arrange("stellurgytest config set satelliteRadiationWearScale 1").requireOk("the physical rate again");
            Reply other = act("stellurgytest satellite repair " + released.satId + " 0 primary:" + MICROWAVE)
                    .requireOk("offering a primary function of another type");
            assertEquals("INV-SAT-33: a primary function of another type was taken: " + other, BIOME_CHANGER,
                    other.integer("meta"));
            act("stellurgytest satellite repair " + released.satId + " 0 empty").requireOk("taking the dead part out");
            act("stellurgytest satellite repair " + released.satId + " 0 primary:" + BIOME_CHANGER)
                    .requireOk("putting a new one in");
            Reply renewed = lifeOf(released.satId);
            assertTrue("INV-SAT-33: the renewed satellite does not work: " + renewed, renewed.bool("functioning"));
            assertEquals("hardware mass: orbital replacement uses the complete assembly", hardwareMass,
                    renewed.number("weight"), Math.ulp((float) hardwareMass));
        } finally {
            arrange("stellurgytest config set satelliteRadiationWear " + wear).requireOk("putting the wear back");
            arrange("stellurgytest config set satelliteRadiationWearScale " + scale).requireOk("putting the scale back");
            dispose(released);
        }
    }


    /**
     * MECH-SAT-35: on a real orbit with differential base range held far below the body residual and per-module
     * range set wide, a dosimeter satellite with zero RANGE modules overrange-trips and holds overrange-only
     * entries, while an otherwise identical satellite carrying one RANGE module computes a range limit above
     * the residual, records non-overrange differential entries and stays untripped; both advance segments and
     * keep functioning with wear off. Initial module seating in the chassis is fixture arrangement; the act is
     * production segment accrual over advanced space clock on ticking server passes.
     *
     * <p>What this does not see: physical slot-click servicing of the latch (client servicing test) and
     * terminal row transport and display (joint and client tests).</p>
     */
    @Pins("MECH-SAT-35")
    @RedWitness(member = "SatelliteLife#bringUpTo",
                note = "In SatelliteLife.bringUpTo, pass 0.0d instead of rangeModules as the first argument of ComparatorModel.rangeLimitS2 so installed RANGE modules do not widen the limit.",
                fails = "range modules widen orbit differential range limit",
                on = "2026-12-25")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), windowTicksA);",
            why = "server ticks let standing EntitySatellite entities run bringUpToNow after the space clock is advanced by eight segments; the segments and differential counts are read after the window, not assumed")
    @Test
    public void installedRangeModulesRaiseTheOrbitDifferentialRangeLimit() throws Exception {
        String failsRange = "range modules widen orbit differential range limit";
        Released relA = null;
        Released relB = null;
        Reply pointA = null;
        Reply pointB = null;
        int slotDimA = -1;
        int slotDimB = -1;
        boolean liveA = false;
        boolean liveB = false;
        try {
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e-30");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "1.0e6");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");

            FixtureSite site = clearedSite(12, 4, "two rocket-with fixtures for orbit range limit comparison");
            Reply rocketAReply = arrange("stellurgytest satellite rocket-with " + site.dim + " " + site.x + " "
                    + site.y + " " + site.z + " 10000 51.6 7 1 battery")
                    .requireOk("arranging rocket A with dosimeter, large panel and battery");
            relA = new Released(rocketAReply.integer("rocketId"), rocketAReply.longInteger("satId"));
            act("stellurgytest satellite deploy " + relA.rocketId).requireOk("deploying satellite A");

            int bx = site.x + 4;
            int bz = site.z + 4;
            Reply rocketBReply = arrange("stellurgytest satellite rocket-with " + site.dim + " " + bx + " "
                    + site.y + " " + bz + " 10000 51.6 7 1 range battery")
                    .requireOk("arranging rocket B with dosimeter, large panel, range module and battery");
            relB = new Released(rocketBReply.integer("rocketId"), rocketBReply.longInteger("satId"));
            act("stellurgytest satellite deploy " + relB.rocketId).requireOk("deploying satellite B");

            Reply placeA = read("stellurgytest satellite place " + relA.satId);
            Reply placeB = read("stellurgytest satellite place " + relB.satId);
            ArrangementFailure.requireArranged("both satellites must be released on orbits with points: "
                    + placeA + " / " + placeB, placeA.bool("present") && placeA.bool("hasOrbit")
                    && placeB.bool("present") && placeB.bool("hasOrbit")
                    && !"null".equals(placeA.object("point")) && !"null".equals(placeB.object("point")));
            pointA = Reply.of(placeA.object("point"));
            pointB = Reply.of(placeB.object("point"));
            slotDimA = makeLive(pointA);
            liveA = true;
            slotDimB = makeLive(pointB);
            liveB = true;

            Reply chargeA = arrange("stellurgytest satellite force-charge " + placeA.integer("dim")
                    + " " + relA.satId + " 10000").requireOk("charging satellite A battery");
            Reply chargeB = arrange("stellurgytest satellite force-charge " + placeB.integer("dim")
                    + " " + relB.satId + " 10000").requireOk("charging satellite B battery");
            Reply life0A = lifeOf(relA.satId);
            Reply life0B = lifeOf(relB.satId);
            long stepA = life0A.longInteger("segmentTicks");
            long stepB = life0B.longInteger("segmentTicks");
            ArrangementFailure.requireArranged("segment ticks must be positive and equal on same orbit and charged"
                    + " batteries must cover segment draw plus upkeep", stepA > 0L && stepA == stepB
                    && chargeA.longInteger("stored") >= 2L * stepA
                    && chargeB.longInteger("stored") >= 2L * stepB);

            long seg0A = life0A.longInteger("segments");
            long seg0B = life0B.longInteger("segments");
            long clock0 = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clock0 + 8L * stepA))
                    .requireOk("advancing space clock by eight segment lengths");
            int windowTicksA = 160;
            GameTicks.advanceObserved(client(), GameTicks.server(), windowTicksA);

            Reply lifeA = lifeOf(relA.satId);
            Reply lifeB = lifeOf(relB.satId);
            assertTrue(failsRange, lifeA.longInteger("segments") - seg0A >= 8L);
            assertTrue(failsRange, lifeB.longInteger("segments") - seg0B >= 8L);
            assertTrue(failsRange, lifeA.bool("functioning") && lifeB.bool("functioning"));
            assertTrue(failsRange, lifeA.bool("differentialTripped"));
            assertTrue(failsRange, lifeA.longInteger("differentialOverrange") >= 1L);
            assertFalse(failsRange, lifeB.bool("differentialTripped"));
            assertEquals(failsRange, 0L, lifeB.longInteger("differentialOverrange"));
            assertTrue(failsRange, lifeB.longInteger("differentialRecorded") > 0L);
        } finally {
            restoreW3Config();
            if (liveA) {
                letGo(pointA, slotDimA);
            }
            if (liveB) {
                letGo(pointB, slotDimB);
            }
            if (relA != null) {
                dispose(relA);
            }
            if (relB != null) {
                dispose(relB);
            }
        }
    }

    /**
     * MECH-SAT-35: once overrange latches the differential stream, further orbit segments advance and dose
     * readings and part health continue while differential entries stop growing, identically whether
     * satelliteRadiationWear is false or true (with wear scale held at 0 so the enabled wear branch runs with
     * zero dose damage and the primary never stops from fixture wear). Each phase latches in window 1 and then
     * measures window 2 where differentialRecorded must stay frozen while segments advance by four or more.
     *
     * <p>What this does not see: range-module widening itself (Method 9a and pure latch law) and protective
     * latch clearing by servicing (client servicing test).</p>
     */
    @Pins("MECH-SAT-35")
    @RedWitness(member = "SatelliteAccrual#advance",
                note = "In SatelliteAccrual.advance, bypass !state.differential.tripped() with (Boolean.TRUE) so latched differential streams keep recording across wear modes.",
                fails = "overrange latch stops differential only across wear modes",
                on = "2026-12-25")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), win1OffTicks);",
            why = "server ticks let standing satellite entities catch up the advanced space clock to latch in window one; mid counts are read after the window")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), win2OffTicks);",
            why = "server ticks run post-latch segments in wear-off phase; segment and differential deltas are asserted from two reads around this window")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), win1OnTicks);",
            why = "server ticks let standing satellite entities catch up the advanced space clock to latch in wear-on phase window one")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), win2OnTicks);",
            why = "server ticks run post-latch segments in wear-on phase; segment and differential deltas are asserted from two reads around this window")
    @Test
    public void overrangeLatchStopsOnlyDifferentialEvenWithWearDisabled() throws Exception {
        String failsWear = "overrange latch stops differential only across wear modes";
        try {
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e-30");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");

            {
                setTrackedConfig("satelliteRadiationWear", "false");
                Released relOff = null;
                Reply pointOff = null;
                int slotDimOff = -1;
                boolean liveOff = false;
                try {
                    FixtureSite siteOff = clearedSite(6, 4, "wear-off dosimeter rocket fixture");
                    Reply rocketOff = arrange("stellurgytest satellite rocket-with " + siteOff.dim + " "
                            + siteOff.x + " " + siteOff.y + " " + siteOff.z + " 10000 51.6 7 1 battery")
                            .requireOk("arranging wear-off dosimeter rocket");
                    relOff = new Released(rocketOff.integer("rocketId"), rocketOff.longInteger("satId"));
                    act("stellurgytest satellite deploy " + relOff.rocketId).requireOk("deploying wear-off satellite");
                    Reply placeOff = read("stellurgytest satellite place " + relOff.satId);
                    ArrangementFailure.requireArranged("wear-off satellite must be on orbit with a point",
                            placeOff.bool("present") && placeOff.bool("hasOrbit")
                                    && !"null".equals(placeOff.object("point")));
                    pointOff = Reply.of(placeOff.object("point"));
                    slotDimOff = makeLive(pointOff);
                    liveOff = true;
                    Reply chargeOff = arrange("stellurgytest satellite force-charge " + placeOff.integer("dim")
                            + " " + relOff.satId + " 10000").requireOk("charging wear-off battery");
                    long stepOff = lifeOf(relOff.satId).longInteger("segmentTicks");
                    ArrangementFailure.requireArranged("wear-off segment length positive and battery charged",
                            stepOff > 0L && chargeOff.longInteger("stored") >= 2L * stepOff);

                    long clockW1Off = read("stellurgytest space clock").longInteger("spaceClock");
                    arrange("stellurgytest space set-clock " + (clockW1Off + 4L * stepOff))
                            .requireOk("advancing space clock by four segments in wear-off window one");
                    int win1OffTicks = 80;
                    GameTicks.advanceObserved(client(), GameTicks.server(), win1OffTicks);
                    Reply lifeMidOff = lifeOf(relOff.satId);

                    long clockW2Off = read("stellurgytest space clock").longInteger("spaceClock");
                    arrange("stellurgytest space set-clock " + (clockW2Off + 4L * stepOff))
                            .requireOk("advancing space clock by four segments in wear-off window two");
                    int win2OffTicks = 80;
                    GameTicks.advanceObserved(client(), GameTicks.server(), win2OffTicks);
                    Reply lifeEndOff = lifeOf(relOff.satId);

                    assertTrue(failsWear, lifeMidOff.bool("differentialTripped"));
                    assertTrue(failsWear, lifeMidOff.bool("functioning") && lifeEndOff.bool("functioning"));
                    assertTrue(failsWear, lifeEndOff.longInteger("segments")
                            - lifeMidOff.longInteger("segments") >= 4L);
                    assertEquals(failsWear, lifeMidOff.longInteger("differentialRecorded"),
                            lifeEndOff.longInteger("differentialRecorded"));
                    assertTrue(failsWear, lifeEndOff.bool("differentialTripped"));
                } finally {
                    if (liveOff) {
                        letGo(pointOff, slotDimOff);
                    }
                    if (relOff != null) {
                        dispose(relOff);
                    }
                }
            }

            {
                setTrackedConfig("satelliteRadiationWear", "true");
                Released relOn = null;
                Reply pointOn = null;
                int slotDimOn = -1;
                boolean liveOn = false;
                try {
                    FixtureSite siteOn = clearedSite(6, 4, "wear-on dosimeter rocket fixture");
                    Reply rocketOn = arrange("stellurgytest satellite rocket-with " + siteOn.dim + " "
                            + siteOn.x + " " + siteOn.y + " " + siteOn.z + " 10000 51.6 7 1 battery")
                            .requireOk("arranging wear-on dosimeter rocket");
                    relOn = new Released(rocketOn.integer("rocketId"), rocketOn.longInteger("satId"));
                    act("stellurgytest satellite deploy " + relOn.rocketId).requireOk("deploying wear-on satellite");
                    Reply placeOn = read("stellurgytest satellite place " + relOn.satId);
                    ArrangementFailure.requireArranged("wear-on satellite must be on orbit with a point",
                            placeOn.bool("present") && placeOn.bool("hasOrbit")
                                    && !"null".equals(placeOn.object("point")));
                    pointOn = Reply.of(placeOn.object("point"));
                    slotDimOn = makeLive(pointOn);
                    liveOn = true;
                    Reply chargeOn = arrange("stellurgytest satellite force-charge " + placeOn.integer("dim")
                            + " " + relOn.satId + " 10000").requireOk("charging wear-on battery");
                    long stepOn = lifeOf(relOn.satId).longInteger("segmentTicks");
                    ArrangementFailure.requireArranged("wear-on segment length positive and battery charged",
                            stepOn > 0L && chargeOn.longInteger("stored") >= 2L * stepOn);

                    long clockW1On = read("stellurgytest space clock").longInteger("spaceClock");
                    arrange("stellurgytest space set-clock " + (clockW1On + 4L * stepOn))
                            .requireOk("advancing space clock by four segments in wear-on window one");
                    int win1OnTicks = 80;
                    GameTicks.advanceObserved(client(), GameTicks.server(), win1OnTicks);
                    Reply lifeMidOn = lifeOf(relOn.satId);

                    long clockW2On = read("stellurgytest space clock").longInteger("spaceClock");
                    arrange("stellurgytest space set-clock " + (clockW2On + 4L * stepOn))
                            .requireOk("advancing space clock by four segments in wear-on window two");
                    int win2OnTicks = 80;
                    GameTicks.advanceObserved(client(), GameTicks.server(), win2OnTicks);
                    Reply lifeEndOn = lifeOf(relOn.satId);

                    assertTrue(failsWear, lifeMidOn.bool("differentialTripped"));
                    assertTrue(failsWear, lifeMidOn.bool("functioning") && lifeEndOn.bool("functioning"));
                    assertTrue(failsWear, lifeEndOn.longInteger("segments")
                            - lifeMidOn.longInteger("segments") >= 4L);
                    assertEquals(failsWear, lifeMidOn.longInteger("differentialRecorded"),
                            lifeEndOn.longInteger("differentialRecorded"));
                    assertTrue(failsWear, lifeEndOn.bool("differentialTripped"));
                } finally {
                    if (liveOn) {
                        letGo(pointOn, slotDimOn);
                    }
                    if (relOn != null) {
                        dispose(relOn);
                    }
                }
            }
        } finally {
            restoreW3Config();
        }
    }

    private final java.util.Map<String, String> w3SavedConfig = new java.util.HashMap<>();

    private void setTrackedConfig(String key, String value) throws Exception {
        if (!w3SavedConfig.containsKey(key)) {
            w3SavedConfig.put(key, read("stellurgytest config get " + key).requireOk("reading " + key).text("value"));
        }
        arrange("stellurgytest config set " + key + " " + value).requireOk("setting " + key);
    }

    private void restoreW3Config() {
        String[] keys = {"satelliteDifferentialBaseRangeS2", "satelliteDifferentialRangePerModuleS2",
                "satelliteRadiationWear", "satelliteRadiationWearScale",
                "satelliteRescueRadiusBlocks", "satelliteRescueHoldSeconds"};
        for (String key : keys) {
            String prev = w3SavedConfig.get(key);
            if (prev != null) {
                try {
                    arrange("stellurgytest config set " + key + " " + prev);
                } catch (Exception ignored) {
                }
            }
        }
        w3SavedConfig.clear();
    }

    @org.junit.After
    public void restoreW3ConfigAfter() {
        restoreW3Config();
    }
}
