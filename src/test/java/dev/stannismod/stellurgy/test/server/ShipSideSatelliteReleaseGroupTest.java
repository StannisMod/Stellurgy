package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.OwnShip;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.TransitSetup;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Mechanics: the ship-side satellite release (C34-7..C34-9) — through WHERE the acting craft
 * stands, at WHICH inclination, and what a refused press leaves behind.
 *
 * <p>NEW-GROUP: no existing group holds this cluster. The satellite group ({@code
 * SatelliteOnItsOrbitGroupTest}) is the ROCKET path — a typed altitude on a guidance computer,
 * deployed by the rocket's own orbit reach; this group's subjects are the ACTING CRAFT's pose
 * against its body's address, the inclination rules of the release tab and the bay's own button,
 * and refuse-and-stay on the surfaces a player actually presses. The orbit's own arithmetic —
 * radius from a position, the inclinations a latitude admits, the epoch — is the fast tier's
 * ({@code SatelliteLawsTest}); what only a booted server can show is that the release reads a
 * live craft's pose, a live universe's address, and a live hatch's contents.</p>
 *
 * <p><b>Why every geometry assertion carries a DERIVED budget, not a constant.</b> The release's
 * input is the craft's POSE against the body's ADDRESS, and the address moves with the universe
 * clock while the pose stands still — the teleported craft is parked, its transform frozen. Every
 * scenario therefore brackets its own window with two {@code space launch-cell} reads and derives
 * its budgets from the MEASURED drift: the radius bracket from the drift's worst axis, the
 * inclination tolerance from the drift against the horizontal leg, the standing-point budget from
 * the drift per axis. A constant here would be an assertion about the speed of the server; the
 * measured drift is an assertion about the code.</p>
 *
 * <p><b>How the press is driven.</b> Through the production packets, as the player's GUI sends
 * them: {@code client machine} carries the flight computer's own NET ids — the typed inclination,
 * then the confirm naming the hatch by its subspace address — and the bay's own button is the
 * hatch's single NET id with no payload. The headless player stands at the machine's subspace
 * address — within plain vanilla reach of the tile, one of the two distances VS's ship-aware
 * distance rule accepts — with a recording connection, so what production TELLS him is captured:
 * the chat component as the wire carries it, translation key and arguments verbatim.</p>
 *
 * <p>What each scenario leaves: the craft it built is disposed of by its durable name, every
 * satellite it released is marked dead, the chunks it force-loaded are let go, and the recording
 * connection is taken away — each in its {@code finally} or the class's {@code After}.</p>
 */
public class ShipSideSatelliteReleaseGroupTest extends AbstractSharedServerTest {

    /** The home body: the body whose cell every scenario's jump aims at, and whose world holds what it releases. */
    private static final int HOME_DIM = 0;

    /** {@code itemSatellitePrimaryFunction} metadata 4: an ore-mapping survey — POWER only, a type that states no orbital want. */
    private static final int ORE_MAPPING = 4;

    /** {@code itemSatellitePrimaryFunction} metadata 7: a dosimeter — COVERAGE, the type that prefers 51.6°. */
    private static final int DOSIMETER = 7;

    /** The dosimeter's preferred inclination, radians, as its want states it. */
    private static final double DOSIMETER_PREFERRED_RAD = Math.toRadians(51.6d);

    /**
     * A jump speed that makes ANY distance one tick of flight, so the route is the direct crossing
     * whatever the distance from the fixture's origin to the body aimed at. A constant: a final
     * {@code long} computed from literals.
     */
    private static final long ONE_TICK_JUMP_SPEED = 1L << 40;

    /** Server ticks for the crossing to complete, and for the arrived craft to become usable where it landed. */
    private static final int ARRIVAL_TICKS = 200;

    private final Events events = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advanceWorld(client(), HOME_DIM, ticks), evictionReports());

    /** The mark taken before this scenario's setup, and the durable name of the craft it built. */
    private long buildMark;
    private String builtDurable;

    @After
    public void disposeOfTheCraft() throws Exception {
        if (builtDurable != null) {
            OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), events, buildMark, builtDurable);
            builtDurable = null;
        }
    }

    /** One scenario's arrived craft: the dimension it stands in, its physics key there, and the hatch it carries. */
    private static final class Arrived {
        final int slotDim;
        final String physicsId;
        final long hatchSatId;
        /** The hatch's subspace address — the computer's plus the offset the setup reported, which no relocation moves. */
        final long hatchX;
        final long hatchY;
        final long hatchZ;

        Arrived(int slotDim, String physicsId, long hatchSatId, long hatchX, long hatchY, long hatchZ) {
            this.slotDim = slotDim;
            this.physicsId = physicsId;
            this.hatchSatId = hatchSatId;
            this.hatchX = hatchX;
            this.hatchY = hatchY;
            this.hatchZ = hatchZ;
        }
    }

    /**
     * Build a craft holding one hatch of {@code primaryMeta}, jump it to the home body's cell, and
     * answer what stands there: the slot dimension, the craft's physics key in it, and the hatch's
     * subspace address — the computer's address plus the offset the setup reported, the invariant
     * no relocation moves. The jump is one tick of flight at the home body, so the route is the
     * direct crossing, and the arrival is awaited on the craft's own announcement.
     */
    private Arrived arriveWithHatch(int primaryMeta) throws Exception {
        buildMark = events.mark();
        TransitSetup setup = TransitSetup.pilotedWithHatch(c -> arrange(c).raw(), primaryMeta);
        builtDurable = setup.requireDurableId();
        // ONE SHIP, ONE IDENTITY: this scenario crosses the craft by its durable name, so a setup
        // that minted two names for one craft cannot be crossed by the one it jumps.
        assertEquals("the fixture's two ids must be ONE value — a craft assembled off its own flight"
                + " computer is named by it, and two ids here mean the assembly found no computer and"
                + " took a substrate-minted name instead: " + setup.raw(),
                setup.durableId, setup.shipId);
        long jumpMark = events.mark();
        String begin = act("stellurgytest space transit-begin " + setup.originDim + " " + setup.anchorX
                + " " + setup.anchorY + " " + setup.anchorZ + " " + ONE_TICK_JUMP_SPEED + " body 0").raw();
        assertTrue("the jump to the home body must begin: " + begin, Reply.of(begin).bool("began"));
        String arrived = events.awaitRecordWithFields(jumpMark, "ship_transit_ended",
                "the jump to the home body never ended for " + builtDurable + "; it began as " + begin,
                ARRIVAL_TICKS, "ship", builtDurable, "route", "DIRECT");
        int slotDim = Reply.of(arrived).integer("dim");
        String physicsId = ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events, slotDim,
                builtDurable.trim(), ARRIVAL_TICKS);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), slotDim, physicsId)
                .requireFound("the arrived craft's seat");
        ArrangementFailure.requireArranged("the arrived craft's seat must resolve its flight computer,"
                + " or the release tab cannot be driven: " + seat.raw(), seat.hasAfc);
        return new Arrived(slotDim, physicsId, setup.hatchSatId,
                seat.afcX + setup.hatchDX, seat.afcY + setup.hatchDY, seat.afcZ + setup.hatchDZ);
    }

    /**
     * The home body's address in {@code dim}'s frame, in chart blocks, at the moment of the read —
     * the quantity a release subtracts a pose from. Refuses when the dim's launch chain answers no
     * address: a scenario about a body's cell cannot proceed without the body.
     */
    private double[] addressIn(int dim) throws Exception {
        Reply cell = read("stellurgytest space launch-cell " + dim);
        ArrangementFailure.requireArranged("dimension " + dim + " must resolve a launch body with an"
                + " address, or nothing here stands anywhere: " + cell.raw(), cell.has("lx"));
        return new double[]{cell.longInteger("lx"), cell.longInteger("ly"), cell.longInteger("lz")};
    }

    /** The home body's radius in metres, and its world's orbit line in metres, as production states them. */
    private double[] bodyRadiusAndLine() throws Exception {
        Reply line = read("stellurgytest planet orbit-line " + HOME_DIM);
        ArrangementFailure.requireArranged("the home body must state its radius and orbit line: " + line.raw(),
                line.has("radius") && line.has("line"));
        return new double[]{line.number("radius") * AstronomicalBodyHelper.EARTH_RADIUS_METRES,
                line.number("line")};
    }

    /**
     * Teleport the arrived craft so it stands at latitude {@code latitudeRad} over the home body,
     * 500 km above its orbit line — clear of the line, so nothing triggers a descent, and well
     * inside the band of altitudes the body admits. The azimuth is fixed at zero; the latitude is
     * the only degree of freedom these scenarios vary. The teleport is production's own
     * rider-carrying one, and it parks the craft: the pose it leaves is frozen, which is the
     * release's natural subject.
     */
    private void teleportToLatitude(Arrived craft, double[] address, double bodyRadiusM, double lineM,
                                    double latitudeRad) throws Exception {
        double distBlocks = (bodyRadiusM + lineM + 500_000d) / AstronomicalBodyHelper.METRES_PER_CHART_BLOCK;
        arrange("stellurgytest vs teleport-ship-by-id " + craft.slotDim + " " + craft.physicsId
                + " " + (address[0] + distBlocks * Math.cos(latitudeRad))
                + " " + (address[1] + distBlocks * Math.sin(latitudeRad))
                + " " + address[2]).requireOk("teleporting the craft to latitude "
                + Math.toDegrees(latitudeRad) + "° over the home body");
    }

    /**
     * The craft's pose in its slot dimension, read after whatever moved it — the crossing solver
     * re-anchors a craft onto its own centre of mass, so the pose is never the coordinate a
     * teleport was given, and the release reads the pose, not the coordinate.
     */
    private double[] poseOf(Arrived craft) throws Exception {
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), craft.slotDim, craft.physicsId)
                .requireFound("the moved craft's seat");
        ArrangementFailure.requireArranged("the moved craft must report a pose, or the release has no"
                + " place to go through: " + seat.raw(), !Double.isNaN(seat.poseX));
        return new double[]{seat.poseX, seat.poseY, seat.poseZ};
    }

    /**
     * Drive the release tab's own chain as the player: state the inclination when one is given,
     * then confirm the hatch. The packets are the production ones the GUI sends — the computer's
     * NET ids, the inclination as the textbox posts it, the confirm naming the hatch by its
     * subspace address — and the headless player stands at the computer's subspace address with a
     * recording connection, which is what makes what he is told observable. Answers the {@code
     * player sent} reply: what production told him over the press.
     */
    private Reply releaseThroughTheComputer(Arrived craft, Double inclinationDeg) throws Exception {
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), craft.slotDim, craft.physicsId)
                .requireFound("the craft's seat at its computer");
        ArrangementFailure.requireArranged("the craft's seat must resolve its flight computer, or the"
                + " release tab cannot be driven: " + seat.raw(), seat.hasAfc);
        Reply linked = act("stellurgytest player ensure-fake " + craft.slotDim + " " + seat.afcX + " " + seat.afcY
                + " " + seat.afcZ + " connected");
        assertTrue("the recording connection must attach at the computer: " + linked.raw(),
                linked.bool("ok") && linked.bool("connected"));
        try {
            if (inclinationDeg != null) {
                act("stellurgytest client machine " + craft.slotDim + " " + seat.afcX + " " + seat.afcY
                        + " " + seat.afcZ + " 1 bool:true double:" + inclinationDeg)
                        .requireOk("typing the inclination into the release tab");
            }
            act("stellurgytest client machine " + craft.slotDim + " " + seat.afcX + " " + seat.afcY
                    + " " + seat.afcZ + " 2 int:" + craft.hatchX + " int:" + craft.hatchY
                    + " int:" + craft.hatchZ).requireOk("confirming the hatch's release");
            return read("stellurgytest player sent");
        } finally {
            act("stellurgytest player ensure-fake " + craft.slotDim + " " + seat.afcX + " " + seat.afcY
                    + " " + seat.afcZ).requireOk("taking the recording connection away");
        }
    }

    /**
     * Press the satellite bay's own release button as the player standing at the hatch — the
     * hatch's single NET id, no payload, the press the button really is — and answer what
     * production told him: the recording connection's {@code player sent} reply.
     */
    private Reply pressTheBaysOwnButton(int dim, long x, long y, long z) throws Exception {
        Reply linked = act("stellurgytest player ensure-fake " + dim + " " + x + " " + y + " " + z + " connected");
        assertTrue("the recording connection must attach at the hatch: " + linked.raw(),
                linked.bool("ok") && linked.bool("connected"));
        try {
            act("stellurgytest packet machine " + dim + " " + x + " " + y + " " + z + " 0")
                    .requireOk("pressing the bay's own release button");
            return read("stellurgytest player sent");
        } finally {
            act("stellurgytest player ensure-fake " + dim + " " + x + " " + y + " " + z)
                    .requireOk("taking the recording connection away");
        }
    }

    /**
     * What the last chat line production told the player, as text: the translation's {@code with}
     * arguments (a server resolves no mod translations, so a refusal's REASON rides them), or the
     * component's plain text when there are none. The recorder answers the component as the wire
     * carries it — its JSON, where an apostrophe stays escaped — so the arguments are decoded here:
     * what the player is TOLD is the decoded text, not the wire's escaping.
     */
    private static String toldText(Reply told) {
        String wire = told.has("lastChat") ? told.text("lastChat") : null;
        if (wire == null || wire.isEmpty()) {
            return "";
        }
        com.google.gson.JsonObject line = new com.google.gson.JsonParser().parse(wire).getAsJsonObject();
        if (line.has("with")) {
            StringBuilder b = new StringBuilder();
            for (com.google.gson.JsonElement arg : line.getAsJsonArray("with")) {
                if (b.length() > 0) {
                    b.append(' ');
                }
                b.append(arg.isJsonPrimitive() ? arg.getAsString() : arg.toString());
            }
            return b.toString();
        }
        return line.has("text") ? line.get("text").getAsString() : "";
    }

    /**
     * What a release through {@code pose} leaves on the record: an orbit at the pose's own radius,
     * at the inclination expected of it, standing at the pose's own point — each within a budget
     * DERIVED from the address drift measured across the window (the two {@code launch-cell} reads
     * that bracket the release). {@code expectedInclinationRad} is the scenario's own quantity —
     * the flattest plane's angle for a defaulted release, the typed or preferred value for a
     * stated one — with {@code inclinationTolerance} derived the same way when it is a latitude.
     */
    private void assertReleasedThrough(String what, long satId, double[] pose, double[] addressBefore,
                                        double[] addressAfter, double expectedInclinationRad,
                                        double inclinationTolerance) throws Exception {
        Reply place = read("stellurgytest satellite place " + satId);
        assertTrue(what + " — the satellite never got an orbit: " + place.raw(),
                place.bool("present") && place.bool("hasOrbit"));
        double drift = driftBlocks(addressBefore, addressAfter);
        double dx = pose[0] - addressBefore[0];
        double dy = pose[1] - addressBefore[1];
        double dz = pose[2] - addressBefore[2];
        double radiusM = Math.sqrt(dx * dx + dy * dy + dz * dz) * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK;
        // The address at the release sat within the measured drift of the read before it, on every
        // axis, so the radius it produced sits within the drift's worst axis scaled to metres.
        assertTrue(what + " — released at radius " + Math.round(place.number("radiusM")) + " m where the"
                        + " pose stands at " + Math.round(radiusM) + " m: " + place.raw(),
                Math.abs(place.number("radiusM") - radiusM)
                        <= drift * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK + 1d);
        assertEquals(what + " — released at the wrong inclination: " + place.raw(),
                expectedInclinationRad, place.number("inclinationRad"), inclinationTolerance);
        assertTrue(what + " — the released satellite has no standing point: " + place.raw(),
                place.has("point"));
        Reply point = Reply.of(place.object("point"));
        // The standing point is the address at the read plus the pose's displacement at the release,
        // each axis rounded to whole blocks — so per axis it may differ from the pose by the drift
        // and the rounding, and by nothing else.
        assertTrue(what + " — stands at (" + point.integer("x") + "," + point.integer("y") + ","
                        + point.integer("z") + ") where the pose is (" + pose[0] + "," + pose[1] + ","
                        + pose[2] + "): " + place.raw(),
                Math.abs(point.integer("x") - pose[0]) <= drift + 1d
                        && Math.abs(point.integer("y") - pose[1]) <= drift + 1d
                        && Math.abs(point.integer("z") - pose[2]) <= drift + 1d);
    }

    /** The hatch the release acted on no longer holds what it held — the release TOOK it. */
    private void assertTheHatchLetGo(Arrived craft, String what) throws Exception {
        Reply holds = read("stellurgytest satellite hatch-holds " + craft.slotDim + " " + craft.hatchX
                + " " + craft.hatchY + " " + craft.hatchZ);
        assertFalse(what + " — the hatch still holds what the release should have taken: " + holds.raw(),
                holds.bool("occupied"));
    }

    /** Mark a satellite this scenario released dead, if it stands recorded. */
    private void markReleasedDead(long satId) throws Exception {
        Reply place = read("stellurgytest satellite place " + satId);
        if (place.bool("present")) {
            arrange("stellurgytest satellite set-dead " + place.integer("dim") + " " + satId)
                    .requireOk("marking the released satellite dead");
        }
    }

    /**
     * The most the home body's address moved along any axis between two reads that bracket a
     * release — the measured half of every budget this class derives. The ephemeris is smooth and
     * the window is one scenario's own commands, so the address at the release sat between the two
     * reads on every axis; the drift is therefore an upper bound on how far either read is from
     * the address the release actually subtracted.
     */
    private static long driftBlocks(double[] before, double[] after) {
        long drift = 0L;
        for (int i = 0; i < 3; i++) {
            drift = Math.max(drift, Math.round(Math.abs(after[i] - before[i])));
        }
        return drift;
    }

    /**
     * The latitude of {@code pose} over the body whose address was {@code address}, radians — the
     * angle the flattest plane through the point is inclined by. World Y is the spin axis and
     * north is the frame's −z, which is why the sine is negated: this is the production frame's
     * latitude, read from the same displacement the release resolves.
     */
    private static double latitudeOf(double[] pose, double[] address) {
        double dy = pose[1] - address[1];
        double r = leg(pose, address);
        return Math.asin(Math.max(-1d, Math.min(1d, -dy / r)));
    }

    /**
     * The tolerance a flattest-plane inclination carries against a pose read beside a drifted
     * address: the address's Y may move the full drift, its horizontal leg may move the drift on
     * each axis, and the latitude is the ratio — so the angle moves by the drift over the
     * horizontal leg plus the drift's share of the radius.
     */
    private static double latitudeTolerance(double[] pose, double[] address, long drift) {
        double dy = pose[1] - address[1];
        double horiz = Math.sqrt(Math.pow(pose[0] - address[0], 2d) + Math.pow(pose[2] - address[2], 2d));
        double r = leg(pose, address);
        ArrangementFailure.requireArranged("the pose must stand off the body's axis for a latitude to"
                + " mean anything: horizontal leg " + Math.round(horiz) + " blocks", horiz > drift + 1d);
        return drift / horiz + Math.sqrt(3d) * drift / r + 1e-9d;
    }

    private static double leg(double[] pose, double[] address) {
        return Math.sqrt(Math.pow(pose[0] - address[0], 2d) + Math.pow(pose[1] - address[1], 2d)
                + Math.pow(pose[2] - address[2], 2d));
    }

    /**
     * C34-7, aboard a craft and off the equator: a hatch's satellite released through the flight
     * computer goes onto the orbit through the CRAFT's pose — not the hatch's subspace address,
     * not the equator's plane. The craft stands at 60° over the home body, 500 km above its orbit
     * line; the tab is left blank; the hatch holds an ore-mapping chassis, a type that states no
     * orbital want, so the release defaults to the flattest plane through the pose — the plane
     * inclined by the pose's own latitude.
     */
    @Pins("C34-7")
    @Regions(of = "C34-7", value = {"aboard a craft", "off the equator"})
    @RedWitness(verdict = "released where the craft stands", member = "SatelliteRelease#siteOf",
            at = "double wx = craftPose != null ? craftPose[0] : acting.getPos().getX();",
            replacedBy = "double wx = acting.getPos().getX();",
            fails = "C34-7: the release went through the tile's shipyard address, not the craft's pose",
            on = "2026-12-21")
    @Test
    public void aSatelliteReleasedWhereTheShipStandsAtItsLatitude() throws Exception {
        Arrived craft = arriveWithHatch(ORE_MAPPING);
        double[] radiusAndLine = bodyRadiusAndLine();
        try {
            double[] addressBefore = addressIn(craft.slotDim);
            teleportToLatitude(craft, addressBefore, radiusAndLine[0], radiusAndLine[1],
                    Math.toRadians(60d));
            double[] pose = poseOf(craft);
            releaseThroughTheComputer(craft, null);
            double[] addressAfter = addressIn(craft.slotDim);
            assertReleasedThrough("C34-7: the release through the craft's pose", craft.hatchSatId, pose,
                    addressBefore, addressAfter, Math.abs(latitudeOf(pose, addressBefore)),
                    latitudeTolerance(pose, addressBefore, driftBlocks(addressBefore, addressAfter)));
            assertTheHatchLetGo(craft, "C34-7: the release through the craft's pose");
        } finally {
            markReleasedDead(craft.hatchSatId);
        }
    }

    /**
     * C34-7, loose tile: a hatch riding NO craft releases through its own position — the bay's own
     * button, the surface that needs no flight computer. The hatch stands in the arrived cell's
     * world, beside the craft's pose but clear of its yard, holding an ore-mapping chassis; the
     * press puts the satellite on the orbit through the HATCH's blocks, at the flattest plane the
     * hatch's own latitude admits.
     */
    @Pins("C34-7")
    @Regions(of = "C34-7", value = {"loose tile"})
    @RedWitness(verdict = "through where the hatch is", member = "SatelliteRelease#siteOf",
            at = "double wx = craftPose != null ? craftPose[0] : acting.getPos().getX();",
            replacedBy = "double wx = craftPose != null ? craftPose[0] : 0;",
            fails = "C34-7: the loose hatch released through somewhere other than where it stands",
            on = "2026-12-21")
    @Test
    public void aSatelliteReleasedThroughALooseHatchStandsWhereTheHatchIs() throws Exception {
        Arrived craft = arriveWithHatch(ORE_MAPPING);
        long looseSatId = -1L;
        try {
            double[] pose = poseOf(craft);
            // Beside the craft's pose, twelve blocks off — outside the three-block hull the yard
            // transforms there, so no ship manages the block and the hatch is genuinely loose.
            long hx = Math.round(pose[0]) + 12;
            long hy = Math.round(pose[1]);
            long hz = Math.round(pose[2]) + 12;
            Reply placed = arrange("stellurgytest satellite hatch-at " + craft.slotDim + " " + hx + " "
                    + hy + " " + hz + " " + ORE_MAPPING).requireOk("placing the loose hatch");
            looseSatId = placed.longInteger("satId");
            arrange("stellurgytest chunk forceload " + craft.slotDim + " " + (hx >> 4) + " " + (hz >> 4))
                    .requireOk("holding the loose hatch's chunk live");
            try {
                double[] addressBefore = addressIn(craft.slotDim);
                pressTheBaysOwnButton(craft.slotDim, hx, hy, hz);
                double[] addressAfter = addressIn(craft.slotDim);
                double[] hatchPoint = {hx, hy, hz};
                assertReleasedThrough("C34-7: the loose hatch's release", looseSatId, hatchPoint,
                        addressBefore, addressAfter, Math.abs(latitudeOf(hatchPoint, addressBefore)),
                        latitudeTolerance(hatchPoint, addressBefore, driftBlocks(addressBefore, addressAfter)));
                Reply holds = read("stellurgytest satellite hatch-holds " + craft.slotDim + " " + hx
                        + " " + hy + " " + hz);
                assertFalse("C34-7: the loose hatch still holds what its button released: " + holds.raw(),
                        holds.bool("occupied"));
            } finally {
                arrange("stellurgytest chunk release " + craft.slotDim + " " + (hx >> 4) + " " + (hz >> 4));
            }
        } finally {
            markReleasedDead(looseSatId);
        }
    }

    /**
     * C34-8, typed inside and typed inadmissible: the inclination the release tab states is the
     * one the release goes at, and one the place cannot hold is REFUSED with the admissible range
     * in the reason — the player's own number is never clamped. The craft stands at 30° over the
     * home body: 60° typed there is admissible, [30°, 150°], and is honoured exactly; 10° typed
     * there is below the range, and the press refuses, the hatch keeping what it was reloaded
     * with.
     */
    @Pins({"C34-8", "C34-9"})
    @Regions(of = "C34-8", value = {"typed inside", "typed inadmissible"})
    @Regions(of = "C34-9", value = {"inadmissible inclination"})
    @RedWitness(verdict = "the typed inclination is honoured", member = "TileAdvancedFlightComputer#confirmRelease",
            at = "SatelliteRelease.releaseAt(this, (TileSatelliteHatch) tile, statedInclination())",
            replacedBy = "SatelliteRelease.releaseAt(this, (TileSatelliteHatch) tile, OptionalDouble.empty())",
            fails = "C34-8: the typed inclination was not honoured", on = "2026-12-21")
    @Test
    public void aStatedInclinationIsHonouredAndAnInadmissibleOneRefuses() throws Exception {
        Arrived craft = arriveWithHatch(ORE_MAPPING);
        double[] radiusAndLine = bodyRadiusAndLine();
        try {
            double[] addressBefore = addressIn(craft.slotDim);
            teleportToLatitude(craft, addressBefore, radiusAndLine[0], radiusAndLine[1],
                    Math.toRadians(30d));
            double[] pose = poseOf(craft);
            // 60° typed at latitude 30° — inside [30°, 150°] — is honoured exactly, passed through
            // unclamped, and the release takes the hatch's contents.
            releaseThroughTheComputer(craft, 60d);
            double[] addressAfter = addressIn(craft.slotDim);
            assertReleasedThrough("C34-8: the typed-inside release", craft.hatchSatId, pose,
                    addressBefore, addressAfter, Math.toRadians(60d), 1e-9d);
            assertTheHatchLetGo(craft, "C34-8: the typed-inside release");
            markReleasedDead(craft.hatchSatId);
            // 10° typed at the same latitude is below what the latitude admits. The press refuses,
            // the hatch keeps the chassis it was reloaded with, and the reason names the range.
            arrange("stellurgytest satellite hatch-load " + craft.slotDim + " " + craft.hatchX + " "
                    + craft.hatchY + " " + craft.hatchZ + " " + ORE_MAPPING)
                    .requireOk("reloading the hatch for the refused press");
            long reloadedId = read("stellurgytest satellite hatch-holds " + craft.slotDim + " "
                    + craft.hatchX + " " + craft.hatchY + " " + craft.hatchZ).longInteger("satId");
            Reply told = releaseThroughTheComputer(craft, 10d);
            long lowDeg = Math.round(Math.toDegrees(Math.abs(latitudeOf(pose, addressBefore))));
            assertTrue("C34-8: an inadmissible inclination was not refused with the admissible range in"
                    + " the reason: " + told.raw(),
                    toldText(told).contains("the inclination must be between " + lowDeg
                    + "° and " + (180L - lowDeg) + "°"));
            Reply stillHolds = read("stellurgytest satellite hatch-holds " + craft.slotDim + " "
                    + craft.hatchX + " " + craft.hatchY + " " + craft.hatchZ);
            assertTrue("C34-8: the refused press did not leave the hatch holding what it was reloaded"
                    + " with: " + stillHolds.raw(),
                    stillHolds.bool("occupied") && stillHolds.longInteger("satId") == reloadedId);
            assertFalse("C34-8: a satellite was registered by a refused press",
                    read("stellurgytest satellite place " + reloadedId).bool("present"));
        } finally {
            markReleasedDead(craft.hatchSatId);
        }
    }

    /**
     * C34-8, blank default and preferred unavailable: a blank inclination box releases at the
     * purpose's default — the type's preferred inclination when the place admits it, the flattest
     * plane when it does not. The dosimeter prefers 51.6°: released from the equator the place
     * admits it, and the orbit is exactly that; released from latitude 60° the place admits
     * nothing below 60°, and the release goes at the flattest plane instead — the mismatch shown,
     * never clamped, never a refusal.
     */
    @Pins("C34-8")
    @Regions(of = "C34-8", value = {"blank default", "preferred unavailable"})
    @RedWitness(verdict = "the flattest plane where the preferred is unavailable",
            member = "SatelliteRelease#inclinationFor",
            at = "if (preferred.getAsDouble() >= admissibleRad[0] && preferred.getAsDouble() <= admissibleRad[1]) {\n"
                    + "                return preferred.getAsDouble();\n"
                    + "            }",
            replacedBy = "if (Boolean.TRUE) {\n"
                    + "                return preferred.getAsDouble();\n"
                    + "            }",
            fails = "C34-8: an unavailable preferred inclination must fall to the flattest plane, not refuse",
            on = "2026-12-21")
    @Test
    public void aBlankBoxReleasesAtThePurposesDefault() throws Exception {
        Arrived craft = arriveWithHatch(DOSIMETER);
        double[] radiusAndLine = bodyRadiusAndLine();
        long reloadedId = -1L;
        try {
            // From the equator the dosimeter's 51.6° is admissible — released at exactly that.
            double[] addressBefore = addressIn(craft.slotDim);
            teleportToLatitude(craft, addressBefore, radiusAndLine[0], radiusAndLine[1], 0d);
            double[] pose = poseOf(craft);
            releaseThroughTheComputer(craft, null);
            double[] addressAfter = addressIn(craft.slotDim);
            assertReleasedThrough("C34-8: the equatorial default", craft.hatchSatId, pose, addressBefore,
                    addressAfter, DOSIMETER_PREFERRED_RAD, 1e-9d);
            assertTheHatchLetGo(craft, "C34-8: the equatorial default");
            markReleasedDead(craft.hatchSatId);
            // From latitude 60° the same preferred inclination is below the admissible range, so the
            // release goes at the flattest plane through the pose — the pose's own latitude — and
            // still releases: the mismatch is a shown preference, not a refusal.
            double[] addressAgain = addressIn(craft.slotDim);
            teleportToLatitude(craft, addressAgain, radiusAndLine[0], radiusAndLine[1],
                    Math.toRadians(60d));
            arrange("stellurgytest satellite hatch-load " + craft.slotDim + " " + craft.hatchX + " "
                    + craft.hatchY + " " + craft.hatchZ + " " + DOSIMETER)
                    .requireOk("reloading the hatch with a second dosimeter");
            reloadedId = read("stellurgytest satellite hatch-holds " + craft.slotDim + " " + craft.hatchX
                    + " " + craft.hatchY + " " + craft.hatchZ).longInteger("satId");
            double[] poseAgain = poseOf(craft);
            double[] addressBefore2 = addressIn(craft.slotDim);
            releaseThroughTheComputer(craft, null);
            double[] addressAfter2 = addressIn(craft.slotDim);
            assertReleasedThrough("C34-8: the default where the preferred is unavailable", reloadedId,
                    poseAgain, addressBefore2, addressAfter2,
                    Math.abs(latitudeOf(poseAgain, addressBefore2)),
                    latitudeTolerance(poseAgain, addressBefore2, driftBlocks(addressBefore2, addressAfter2)));
            assertTheHatchLetGo(craft, "C34-8: the default where the preferred is unavailable");
        } finally {
            markReleasedDead(craft.hatchSatId);
            markReleasedDead(reloadedId);
        }
    }

    /**
     * C34-9: a refused press leaves the hatch holding exactly what it held, and the presser is
     * told the reason. Two refusals, each through the bay's own button — the surface that needs no
     * flight computer: a hatch in hyperspace, a world no body's cell is bound to, refuses with
     * THAT reason; and a hatch in the overworld holding a chassis whose type no longer resolves
     * refuses with THAT reason — the type is checked before the place is asked, which is what
     * makes the overworld, itself no body's cell, able to show the order at all: a place-first
     * order would answer a different reason and this leg would fail.
     */
    @Pins({"C34-9", "C34-7"})
    @Regions(of = "C34-9", value = {"unresolvable type"})
    @Regions(of = "C34-7", value = {"no cell"})
    @RedWitness(verdict = "keeps what it holds", member = "SatelliteRelease#releaseAt",
            at = "if (!site.isPresent()) {\n"
                    + "            return SatellitePlacement.Answer.refused(site.refusal());\n"
                    + "        }",
            replacedBy = "if (!site.isPresent()) {\n"
                    + "            hatch.setInventorySlotContents(0, ItemStack.EMPTY);\n"
                    + "            return SatellitePlacement.Answer.refused(site.refusal());\n"
                    + "        }",
            fails = "C34-9: a refused press must leave the hatch holding", on = "2026-12-21")
    @RedWitness(verdict = "the actor is told the reason", member = "TileSatelliteHatch#useNetworkData",
            at = "player.sendMessage(new TextComponentTranslation(\"msg.satelliteHatch.releaseRefused\",\n"
                    + "                    outcome.refusal()));",
            replacedBy = "",
            fails = "C34-9: a refused press told the actor nothing", on = "2026-12-21")
    @Test
    public void aRefusedReleaseLeavesTheHatchHolding() throws Exception {
        // Leg 1: a hatch in hyperspace — a world no body's cell is bound to. The empty transit
        // setup registers the stack and its hyperspace; no craft is built for this scenario.
        TransitSetup.empty(c -> arrange(c).raw());
        Reply status = arrange("stellurgytest space transit-status");
        ArrangementFailure.requireArranged("the transit stack must name its hyperspace dimension: "
                + status.raw(), status.has("hyperDim"));
        int hyperDim = status.integer("hyperDim");
        long hx = 8L;
        long hy = 64L;
        long hz = 8L;
        arrange("stellurgytest satellite hatch-at " + hyperDim + " " + hx + " " + hy + " " + hz + " "
                + ORE_MAPPING).requireOk("placing the hyperspace hatch");
        arrange("stellurgytest chunk forceload " + hyperDim + " " + (hx >> 4) + " " + (hz >> 4))
                .requireOk("holding the hyperspace hatch's chunk live");
        try {
            Reply placed = read("stellurgytest satellite hatch-holds " + hyperDim + " " + hx + " " + hy
                    + " " + hz);
            assertTrue("the hyperspace hatch must hold the chassis it was placed with: " + placed.raw(),
                    placed.bool("occupied"));
            long noCellSatId = placed.longInteger("satId");
            Reply told = pressTheBaysOwnButton(hyperDim, hx, hy, hz);
            assertTrue("C34-9: a hatch in no body's cell was not refused with that reason: "
                    + told.raw(), toldText(told).contains("no body's cell"));
            Reply holds = read("stellurgytest satellite hatch-holds " + hyperDim + " " + hx + " " + hy
                    + " " + hz);
            assertTrue("C34-9: the refused press did not leave the hatch holding what it held: "
                    + holds.raw(), holds.bool("occupied") && holds.longInteger("satId") == noCellSatId);
        } finally {
            arrange("stellurgytest chunk release " + hyperDim + " " + (hx >> 4) + " " + (hz >> 4));
        }

        // Leg 2: a hatch in the overworld holding a chassis no type resolves.
        FixtureSite site = clearedSite(1, 3, "a satellite hatch holding a chassis no type resolves");
        arrange("stellurgytest satellite hatch-at " + site.dim + " " + site.x + " " + site.y + " "
                + site.z + " unresolved").requireOk("placing the hatch with the unresolvable chassis");
        Reply toldType = pressTheBaysOwnButton(site.dim, site.x, site.y, site.z);
        assertTrue("C34-9: a hatch holding an unresolvable chassis was not told so: " + toldType.raw(),
                toldText(toldType).contains("type no longer resolves"));
        Reply holdsType = read("stellurgytest satellite hatch-holds " + site.dim + " " + site.x + " "
                + site.y + " " + site.z);
        assertTrue("C34-9: the refused press did not leave the unresolvable chassis in the hatch: "
                + holdsType.raw(), holdsType.bool("occupied"));
    }

    /**
     * C34-9, empty hatch: pressing the bay's own button on a hatch that holds nothing refuses with
     * THAT reason — a press that silently did nothing is a press nobody can trust. The hatch
     * stands in the overworld at a cleared site, empty from the moment it was placed.
     */
    @Pins("C34-9")
    @Regions(of = "C34-9", value = {"empty hatch"})
    @RedWitness(verdict = "with that reason", member = "SatelliteRelease#releaseAt",
            at = "return SatellitePlacement.Answer.refused(\"the hatch holds no satellite to release\");",
            replacedBy = "return SatellitePlacement.Answer.of(\"released nothing\");",
            fails = "C34-9: an empty hatch's press did not refuse with that reason", on = "2026-12-21")
    @Test
    public void aHatchHoldingNothingRefusesWithThatReason() throws Exception {
        FixtureSite site = clearedSite(1, 3, "an empty satellite hatch");
        arrange("stellurgytest satellite hatch-at " + site.dim + " " + site.x + " " + site.y + " "
                + site.z + " empty").requireOk("placing the empty hatch");
        Reply told = pressTheBaysOwnButton(site.dim, site.x, site.y, site.z);
        assertTrue("C34-9: an empty hatch's press was not refused with the reason: " + told.raw(),
                toldText(told).contains("the hatch holds no satellite to release"));
        Reply holds = read("stellurgytest satellite hatch-holds " + site.dim + " " + site.x + " "
                + site.y + " " + site.z);
        assertFalse("C34-9: an empty hatch came to hold something: " + holds.raw(), holds.bool("occupied"));
    }
}
