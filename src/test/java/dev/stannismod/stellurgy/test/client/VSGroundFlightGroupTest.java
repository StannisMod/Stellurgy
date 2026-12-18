package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Ground-assembled tier-2 ships, flown: four scenarios that used to be four classes and four client
 * boots, now one boot.
 *
 * <p>Each scenario keeps the base coordinates its own green runs were taken on — 2200, 2400, 2600,
 * 2800 along the x==z diagonal, 200 blocks apart — because a migrating test that changes its ground
 * has changed its subject. The fifth scenario is not a migration: it is the control that proves the
 * ship oracle this class relies on can tell two ships apart.</p>
 *
 * <h2>Why every ship question here is keyed on an ID</h2>
 *
 * <p>{@code vs ship-info <dim> <x> <y> <z>} answers about the loaded ship NEAREST the point. On the
 * one-boot-per-test world these scenarios came from there was only ever one ship, so the position
 * was an identity by accident. Here there are four, and neither available bound works: unbounded,
 * the reply describes whichever neighbour happens to be closest; bounded by
 * {@link #SHIP_QUERY_RADIUS}, it describes nothing at all as soon as a scenario flies its ship
 * further than that — and {@link #seatedPilotFliesShipTravelsWithItAndCameraLocksToNose} holds the
 * lift key for sixty uninterrupted ticks on purpose.</p>
 *
 * <p>So no scenario here derives an identity from a position at all. A scenario that assembles its
 * own fixture was already TOLD which ship that is: the assembly writes a {@code ship_spawned} record
 * and {@link #awaitShipSpawned} reads the id straight off it, from a mark taken before the assembly
 * was queued. What remains to wait for is a different fact — the physics object being LOADED, which
 * the registry record does not prove — and that wait is not a positional question either
 * ({@link #awaitShipUsable}, on production's own {@code ship_usable} event since that same
 * pre-assembly mark), so it can neither lose a ship that climbed nor find a neighbour's that drifted
 * in.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSGroundFlightGroupTest extends AbstractSharedVsClientTest {

    /**
     * How far a quaternion dot product must fall below 1 for the hull to have MOVED at all.
     *
     * <p>The TEST'S OWN: 1.0 is "unmoved", and the dot falls off as the cosine of half the angle,
     * so 0.98 is about sixteen degrees — far above float noise and far below the commanded turn.
     * The same number is the convergence bar read the other way, and both cite this constant so the
     * pair cannot drift apart.</p>
     */
    private static final double ATTITUDE_MOVED_DOT = 0.98;

    /**
     * How far the CLIENT may move a seated rider (or his seat) away from where it put him relative
     * to the ship it shows, over a climb, in blocks — the largest change in that offset, read tick
     * by tick off one record ({@link SeatCarry#riderDrift}).
     *
     * <p>The TEST'S OWN: a rider glued to his ship holds the offset exactly, so the honest number is
     * zero. Three blocks is under a craft's own height, so a rider left behind still fails. It used
     * to bound the CLIENT rider's climb against the SERVER ship's, read six client ticks apart —
     * the same number, kept, for a quantity that no longer depends on when it was read.</p>
     */
    private static final double RIDER_TRACKS_SHIP_BLOCKS = 3.0;

    /**
     * How long the client is given to SHOW a climb the server has already performed, in ticks — a
     * deadline on pose replication of a move that happened, never a settle.
     */
    private static final int SHOWN_CLIMB_LINK_BUDGET_TICKS = 200;

    /**
     * How far the camera yaw may move under a hard sideways mouse look, in degrees.
     *
     * <p>The TEST'S OWN: the view is LOCKED while piloting, so the honest statement is that it does
     * not move. Fifteen degrees is frame settle; a free-look would swing through ninety.</p>
     */
    private static final double VIEW_STAYS_LOCKED_DEG = 15.0;

    /**
     * How far the camera yaw may sit from the ship's own nose, in degrees.
     *
     * <p>The TEST'S OWN, and tighter than {@link #VIEW_STAYS_LOCKED_DEG} because it compares the
     * camera against the thing it is locked TO rather than against its own previous value.</p>
     */
    private static final double CAMERA_ON_THE_NOSE_DEG = 12.0;

    @Override
    protected String subsystem() {
        return "vs-ground-flight";
    }

    /**
     * Where this class's two-ship scenario stands its pair, as offsets into its own plot.
     *
     * <p><b>The 100 on each axis is the number that survived the migration</b> — 141 blocks along
     * the diagonal, this tier's own fixture spacing, which the nearest-form leg depends on: ship B
     * has to start far enough from A's base that the positional lookup is not merely confused by
     * construction, and is then parked CLOSER to it so the lookup answers with the wrong one. The
     * addresses (5400/5400 and 5500/5500) were hand-picked and are gone; the distance between them
     * was the content and it is kept exactly.</p>
     */
    private static final int SHIP_A_INSET = 20;
    /** @see #SHIP_A_INSET */
    private static final int SHIP_B_INSET = 120;

    /**
     * Wide enough to hold both ships of the two-ship scenario, with room for each one's working
     * volume. Every other scenario in this class stands one fixture and uses only {@link #site()},
     * which insets it the same 20 blocks whatever the plot's edge is.
     */
    @Override
    protected Plot.Lane lane() {
        return new Plot.Lane(SHIP_LANE.originX, SHIP_LANE.originZ, 192, 192);
    }

    /**
     * The travel along {@code axis} since {@code before}, or {@code null} when the ship is no longer
     * reporting a position at all.
     *
     * <h2>Why every driving window needs this, measured the hard way</h2>
     *
     * <p>These legs used to poll until the claim held and then stop. Replacing that with a WINDOW
     * equal to the poll's ceiling was argued as safe on the ground that any run the poll would have
     * passed had at most that long — which is true of the ASSERTION and false of the STIMULUS. The
     * poll released the key the moment the ship had risen; a full window keeps commanding it, and a
     * ship under a held throttle for 200 ticks flies out of the loaded region. It then answers
     * {@code {"managed":false,"id":…}} with no position in it, and the read fails as "expected a
     * number" — which is a true statement about the reply and tells the reader nothing.</p>
     *
     * <p>So a driving window stops on OBSERVABILITY, never on the claim: when the subject leaves,
     * there is nothing left to measure and what was measured stands. That is a different condition
     * from the one the assertion makes, which is the whole point — the maximum over the samples
     * taken is still falsifiable by a ship that never moved.</p>
     */
    private static Double travelOrNull(String shipInfo, Axis axis, double before) {
        if (!ShipInfo.isLoaded(shipInfo)) {
            return null;
        }
        return axis.of(ShipInfo.of(shipInfo)) - before;
    }

    /**
     * How long a commanded flight is DRIVEN before it is measured, in server ticks.
     *
     * <p>Was the ceiling of a bounded loop whose exit condition was the assertion that followed it —
     * "keep commanding until it has climbed 1.5, then assert it climbed 1.0". Nothing in that shape
     * can fail except the ceiling, and the failure text then blames the force controller for a
     * timeout. The loops now drive the whole window and the assertions measure its EXTREMUM, so the
     * claim is falsifiable and a quantity that comes back (a ship that rises and settles, a hull
     * that turns full circle) is not read as one that never moved.</p>
     *
     * <p>The number is the old ceiling unchanged: every run those loops used to pass had at most
     * this long, so nothing that passed before is given less now.</p>
     */
    private static final int FLIGHT_WINDOW_TICKS = 80;

    /** How long the CLIENT is given to PERFORM a seating the server has already done, in ticks —
     *  a ceiling on one round trip, not a guess at how long sitting down takes. */
    private static final int SEAT_LINK_BUDGET_TICKS = 200;

    /** The same, for the attitude-hold convergence leg — its loop's own ceiling was 120. */
    private static final int ATTITUDE_WINDOW_TICKS = 120;

    /**
     * Hold {@code key} for a travel window and return {@code {maxDriven, otherAtThatInstant}} — the
     * sample with the largest travel along {@code driven}, and the travel along {@code other} read
     * off THE SAME reply.
     *
     * <p>The pair is taken from ONE {@code ship-info} reply, because a dominance claim ("the nose
     * axis beats the lateral one") built from two reads a moment apart attributes one instant's
     * travel to another's — which is what the form this replaces did.</p>
     *
     * <p><b>A dose, not a drive until the threshold.</b> The key's arrival at the flight computer is
     * a record and is awaited; then the key is held for {@link #TRAVEL_DOSE_TICKS} while the window
     * samples, and let go. It used to be held until the travel passed 2 blocks, up to 120 ticks — and
     * a craft flown for that full ceiling leaves the loaded region and stops reporting a position at
     * all (measured — see {@link #travelOrNull}), which is why the dose is a quarter of it. The
     * DOMINANCE assertion still reads a fact the travel bar does not settle: "it moved 2 blocks along
     * Z" says nothing about whether X moved more.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int spent = 0; spent < TRAVEL_DOSE_TICKS; spent += 2) {",
            why = "the MAXIMUM driven travel and the other axis off the same reply are the measurement; the ship"
                    + " publishes no per-tick pose. What it cannot see: an excursion inside one 2-tick sample.")
    private double[] travelWindow(String shipId, int key, Axis driven, Axis other,
                                  double drivenBefore, double otherBefore) throws Exception {
        double best = 0.0;
        double otherThere = 0.0;
        String endedBy = "window";
        Events log = serverEvents();
        long pressMark = log.markInstrumented();
        bot().holdKey(key);
        try {
            log.awaitMatching(pressMark, "pilot_input_set",
                    seen -> Events.anyRecordHasAll(seen, "input", "set", "dim", "0"),
                    "with input = set in dim 0",
                    "the seated pilot's held key must reach the ship's flight computer", 200);
            for (int spent = 0; spent < TRAVEL_DOSE_TICKS; spent += 2) {
                advanceServerAndClient(2);
                String info = shipInfoById(shipId);
                Double d = travelOrNull(info, driven, drivenBefore);
                if (d == null) {
                    endedBy = "ship stopped reporting a position at " + spent + " ticks";
                    continue;
                }
                if (Math.abs(d) > Math.abs(best)) {
                    best = d;
                    // The other axis off THE SAME reply, so the dominance claim is about one instant.
                    Double o = travelOrNull(info, other, otherBefore);
                    otherThere = o == null ? otherThere : o;
                }
            }
        } finally {
            bot().releaseKey(key);
        }
        scenario().record("travelWindow_" + key, "maxDriven=" + best + " otherThere=" + otherThere
                + " endedBy=" + endedBy);
        return new double[] {best, otherThere};
    }

    /**
     * Ticks a held travel key is given from its arrival at the flight computer. Derived, not
     * measured: the setpoint ramps from rest to {@code SHIP_MAX_SPEED} (2 blocks a tick) over 60
     * ticks, so the 2-block bar is passed near tick 11 and thirty ticks carry the craft ~15 blocks —
     * well past the bar and a quarter of the 120 that was measured to fly it out of the loaded region.
     */
    private static final int TRAVEL_DOSE_TICKS = 30;

    private static final String DUMMY_ID = "dummyId";

    private static final String SEAT_VARIANT = "with-pilot-seat";
    private static final String AFC_VARIANT = "with-advanced-flight-computer";

    // ── the ship oracle's own control ────────────────────────────────────────

    /**
     * The instrument this whole class rests on, exercised against the situation it exists for: TWO
     * loaded ships, and a question that must name one of them.
     *
     * <p>A detector nobody has watched fire manufactures confidence, so this asserts BOTH legs. The
     * id-keyed lookup must answer about the ship it names and about no other — including when that
     * ship is nowhere near where it was built. And the unbounded positional lookup, asked at the
     * FIRST ship's base after the second one has been parked closer to it, must be shown answering
     * with the WRONG ship: without that leg "the id form was right" would be indistinguishable from
     * "any form would have been right here".</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "VSBridge#teleportShip",
            at = "ship.setPrevTickShipTransform(moved); ship.setShipTransform(moved);", replacedBy = "",
            fails = "…and it must report where A IS now, not where it was built", on = "2026-10-18")
    @Test
    public void aShipQuestionKeyedOnIdNamesItsOwnShipAndTheNearestFormDoesNot() throws Exception {

        // TWO STRUCTURES, ONE SCENARIO — so the plot supplies the ground and this scenario supplies
        // only the SEPARATION, which is the thing it actually means. The pair used to be two
        // hand-picked bases 141 blocks apart; the offsets below keep exactly that distance, the
        // allocator decides where the pair lives, and `requireClear` refuses either fixture reaching
        // into the other. This class declares a wider lane in lane() to hold both.
        final FixtureSite siteA = plot().siteAt(SHIP_A_INSET, SHIP_A_INSET);
        final FixtureSite siteB = plot().siteAt(SHIP_B_INSET, SHIP_B_INSET);
        final int ax = siteA.x, ay = siteA.y, az = siteA.z;
        final int bx = siteB.x, by = siteB.y, bz = siteB.z;

        long awayMark = clientEvents().mark();
        arrange("tp @a " + (ax + 600) + " 120 " + (az + 600) + " 0 0");
        // The observer has to be away ON THE CLIENT, which is the side that pulls chunks in; the
        // server moving him is a different fact and the one the ten ticks were standing in for.
        awaitClientPlacedNear(awayMark, ax + 600, az + 600,
                "the observer must be far from both build sites before either is assembled");

        // Each ship's identity comes from ITS OWN creation record. Two ships in one scenario is
        // exactly the case a single mark could not tell apart — `ship_spawned` since one mark would
        // carry both records — so each assembly gets its own mark taken immediately before it, and
        // the id read after it is that assembly's ship by construction. This is also the leg the
        // control needs most: if the two ids came from a positional lookup, "the two fixtures are two
        // different ships" would be a claim made by the very instrument under test.
        Events events = serverEvents();
        long spawnMarkA = events.markInstrumented();
        ShipAssembly assembleABuilt = assembleFixture(siteA, AFC_VARIANT);
        String assembleA = assembleABuilt.reply;
        scenario().requireArranged("ship A must assemble: " + assembleABuilt,
                assembleABuilt.madeNoRocket());
        String idA = awaitShipSpawned(events, spawnMarkA,
                "ship A's assembly must create a VS ship in the queryable registry (async spawn)");

        long spawnMarkB = events.markInstrumented();
        ShipAssembly assembleBBuilt = assembleFixture(siteB, AFC_VARIANT);
        String assembleB = assembleBBuilt.reply;
        scenario().requireArranged("ship B must assemble: " + assembleBBuilt,
                assembleBBuilt.madeNoRocket());
        String idB = awaitShipSpawned(events, spawnMarkB,
                "ship B's assembly must create a VS ship in the queryable registry (async spawn)");

        // BOTH stay loaded with one client that cannot stand in two places — the test server holds
        // them, and this leg asks which ship a lookup names, never whether a ship stays loaded.
        long approachMark = clientEvents().mark();
        arrange("tp @a " + (ax + 0.5) + " " + (ay + 6) + " " + (az + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, ax + 0.5, az + 0.5,
                "the client must be standing over ship A before anything is asked about it — a"
                        + " client that has not arrived pulls no chunks and loads no ship");

        // Readiness, awaited twice — both ships must be USABLE before either leg below means
        // anything: LEG 2 needs B loaded for the nearest form to be able to answer with it, and
        // LEG 3's managed:false is only evidence about the RADIUS if A is loaded somewhere else.
        // Each wait carries that ship's OWN pre-assembly mark, the one its `awaitShipSpawned` above
        // was given: `ship_usable` fires ONCE per load and is not a state to poll, so a mark taken
        // here — after the approach that loaded both — would wait for an edge already gone by.
        awaitShipUsable(events, spawnMarkA, idA);
        awaitShipUsable(events, spawnMarkB, idB);

        scenario().record("idA", idA).record("idB", idB);
        scenario().requireArranged("the two fixtures must be two DIFFERENT ships, or this control has "
                + "nothing to discriminate (idA=" + idA + " idB=" + idB + ")", !idA.equals(idB));

        // Move A far from its build site — the situation a bounded query cannot survive and an
        // unbounded one answers wrongly. It is put NEXT TO B so "nearest to A's base" is B.
        // Both calls address A BY NAME. The positional forms were the very defect this scenario
        // exists to expose, used to arrange it: the move resolved "nearest to A's base" and the
        // unpark "nearest to A's new pose" — which is 8 blocks from B, so the unpark had two
        // candidates and no way to say which it took.
        String moved = arrange("stellurgytest vs teleport-ship-by-id 0 " + idA
                + " " + (bx + 8) + " " + (by + 40) + " " + (bz + 8)).raw();
        scenario().record("teleportA", moved);
        arrange("stellurgytest vs unpark-by-id 0 " + idA);
        // No advance before the reads: both verbs run on the server thread before they answer, so
        // the id-keyed report below reads the teleport's own write.

        // LEG 1 — the id still names A, and the position it reports is A's NEW one.
        String byIdA = shipInfoById(idA);
        scenario().record("byIdA", byIdA);
        assertTrue("an id-keyed lookup must still answer about the ship it names after that ship "
                + "has moved: " + byIdA, ShipInfo.isLoaded(byIdA));
        ShipInfo shipA = ShipInfo.of(byIdA);
        assertTrue("…and the id in the reply must be the one asked for: " + byIdA,
                idA.equals(shipA.id));
        double aY = shipA.y;
        assertTrue("…and it must report where A IS now, not where it was built (posY=" + aY + ")",
                aY > ay + 20);

        // LEG 2 — the positional form is GONE, and that is now the contract.
        //
        // Two legs stood here until 2026-09-14 and they were controls: asked at A's own base with A
        // flown away, the unbounded nearest lookup answered with B (the wrong ship the id form
        // exists to prevent), and the bounded form answered about nothing at all — correct about the
        // neighbour, useless about A, which is why a radius was a mitigation and never an identity.
        // Both demonstrated a form that no longer exists: a ship's blocks live in its subspace, so
        // in the world it has a pose and no extent for a distance to be measured to, and the whole
        // family was removed. A control for a form nobody can call is not a control.
        //
        // What survives is the half that is still checkable and is the reason the removal happened:
        // the probe must REFUSE the positional spelling rather than quietly answering about
        // somebody's craft.
        String positional = read("stellurgytest vs ship-info 0 " + ax + " " + ay + " " + az).raw();
        scenario().record("positionalRefused", positional);
        // Asked as a FIELD and not as a substring: what makes a reply a ship report is that it
        // carries `managed` at all, so the absence of that field is the claim — and this must not go
        // through `ShipInfo`, whose job is to REFUSE a reply that is not this verb's, which is
        // exactly the reply this leg is asserting it got.
        assertTrue("asking for a ship BY POSITION must be refused, not answered: the reply must not "
                + "look like a ship report. reply=" + positional,
                !Reply.of("stellurgytest vs ship-info", positional).has("managed"));
    }

    // ── migrated: VSShipClientLoadE2ETest ────────────────────────────────────

    /**
     * Migrated verbatim from {@code VSShipClientLoadE2ETest}. Every {@code ship-info} in the body
     * was a positional nearest query about a ship this scenario had just built; each is now keyed on
     * the id this scenario's own assembly recorded. Nothing else changed.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "lift", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "force.set(command.force()).mul(k);", replacedBy = "force.set(command.force()).mul(k * 0.0);",
            fails = "commanded +Y velocity (via force) must lift the loaded ship", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "yaw", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "angAccel = new double[]{(wCmd[0] - w.x) / dt, (wCmd[1] - w.y) / dt, (wCmd[2] - w.z) / dt};",
            replacedBy = "", fails = "commanded yaw (via torque) must rotate the loaded ship", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "attitude hold", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "angAccel = FreeFlightPhysics.attitudeHoldAngAccel(aa.x, aa.y, aa.z, angle,",
            replacedBy = "angAccel = FreeFlightPhysics.attitudeHoldAngAccel(aa.x, aa.y, aa.z, 0.0,",
            fails = "attitude-hold must converge the ship to the commanded orientation", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "free flight", member = "TileAdvancedFlightComputer#setPilotInput",
            at = "this.pilotInput = input;", replacedBy = "this.pilotInput = FreeFlightInput.zero();",
            fails = "a full-up Free Flight throttle must RAISE the ship", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int liftTick = 0; liftTick < FLIGHT_WINDOW_TICKS; liftTick++) {",
            why = "the MAXIMUM climb over the window is the measurement, not the last sample — a quantity read at"
                    + " one instant can have come back, and the window's extremum cannot. The link would be a"
                    + " record of the hull's pose passing yBefore + 1, and none exists: VS integrates the"
                    + " motion on its physics tick and publishes no per-tick pose. What it cannot see: a climb"
                    + " that peaked and fell back between two 1-tick samples (it reads low, the strict"
                    + " direction).")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int turnTick = 0; turnTick < FLIGHT_WINDOW_TICKS; turnTick++) {",
            why = "the MINIMUM |dot| over the window is the measurement, and here that is not a refinement — it is"
                    + " the only correct reading. A ship under a held 1 rad/s yaw command passes through every"
                    + " attitude, so |dot| FALLS and then RISES back toward 1.0 as it comes round; a"
                    + " last-sample read of a full turn says \"unmoved\", and no record carries the hull's"
                    + " attitude per physics tick. What it cannot see: an attitude passed through between two"
                    + " 1-tick samples.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int throttleTick = 0; throttleTick < FLIGHT_WINDOW_TICKS; throttleTick++) {",
            why = "the MAXIMUM CLIMB over the window is the measurement — a ship that rises and settles back reads"
                    + " zero at the end. No record carries the hull's pose per physics tick. What it cannot"
                    + " see: a peak between two 1-tick samples (it reads low, the strict way). CLIMB, not"
                    + " displacement, and this is the verdict's whole content. It used to accept any"
                    + " displacement over a block, and with the flight computer ignoring pilot input entirely"
                    + " it stayed GREEN: released from the probe command, the hull simply FELL, and a fall is a"
                    + " displacement. Every rotation above is about world Y (the yaw command and the hold's 90°"
                    + " turn), so the hull's up is still world up and a full-up throttle must raise it.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(ATTITUDE_WINDOW_TICKS);",
            why = "the FINAL value is the measurement: the claim is that the controller CONVERGES and HOLDS, so a"
                    + " maximum along the way would pass on a ship that swung through the target and carried"
                    + " on. The hold never decides it has arrived, so there is no record to link on.")
    public void assembledShipLoadsWithClientPresentAndFliesAndRotatesUnderForce() throws Exception {

        final FixtureSite site = site();
        final int BX = site.x, BY = site.y, BZ = site.z;

        // Keep the client FAR AWAY during assembly + spawn. VS crashed with
        // "Tried loading a ShipData that was already loaded?" if a player was near the
        // ship as it spawned (spawn-load and proximity-load collided in one server tick).
        // Assemble with no observer, THEN approach. Nothing needs to settle in between: the
        // spawn registers the ship (`ship_spawned`) and constructs its physics object in the
        // same pass of the ship manager's tick, so once that record is in, there is no spawn
        // left in flight for the approach to collide with.
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (BX + 600) + " 120 " + (BZ + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, BX + 600, BZ + 600,
                "the whole point of this leg is that NO observer is near the build during the"
                        + " spawn, and the observer being away is a fact about the client");

        // The registry's own record of the ship being added, since a mark taken before the assembly
        // was queued: THIS scenario's ship by construction — where a count incremented on a shared
        // world is answered by every neighbour that ever assembled one — and it names the ship.
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site, AFC_VARIANT);
        String assemble = assembleBuilt.reply;
        assertTrue("with VS, the AFC build must route to a ship (no rocket): " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        final String shipId = awaitShipSpawned(events, spawnMark,
                "assembly must create a VS ship in the queryable registry (async spawn)");

        // Now walk the client ONTO the ship's projected location. A real client near the
        // ship pulls its chunks in and VS loads it — the thing testServer never does.
        long approachMark = clientEvents().mark();
        arrange("tp @a " + (BX + 0.5) + " " + (BY + 6) + " " + (BZ + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, BX + 0.5, BZ + 0.5,
                "the client's ARRIVAL is what pulls the ship's chunks, so the readiness link below"
                        + " is waiting on something only a client that got here can cause");

        // Wait for the ship to become USABLE (the state testServer could never reach). The identity
        // is already held from the spawn record above, so this waits for the one fact that record
        // does not carry, and every question below is about THIS ship. The mark is that same
        // pre-assembly one: `ship_usable` fires once per load and cannot be polled for afterwards.
        awaitShipUsable(events, spawnMark, shipId);
        // The event record names the ship and its dimension but carries NO position, so the
        // baseline coordinate still comes from an id-keyed ship-info.
        double zBefore = ShipInfo.of(shipInfoById(shipId)).z;
        assertTrue("a VS ship must LOAD with a client present", !Double.isNaN(zBefore));

        // Now that it is loaded + physics-enabled, command a straight-UP velocity realized
        // as FORCE (the working path — a raw setpoint does nothing). Up isolates the result
        // from ground friction: the only thing to overcome is gravity, and the controller's
        // deadbeat force (F = mass·accel, clamped to thrust authority) exceeds it. ONE command: a
        // probe command stands on the computer until `force-clear` (it is a field the controller
        // reads every tick), so re-sending it each tick added nothing but traffic.
        double yBefore = ShipInfo.of(shipInfoById(shipId)).y;
        double yAfter = yBefore;
        double maxClimb = 0.0;
        double velY = 0.0;
        String upCmd = arrange("stellurgytest vs force-vel-by-id 0 " + shipId + " 0 8 0").raw();
        assertTrue("force-vel must reach THIS ship's own flight computer: " + upCmd,
                Reply.of(upCmd).bool("commanded"));
        for (int liftTick = 0; liftTick < FLIGHT_WINDOW_TICKS; liftTick++) {
            advanceServerAndClient(1);
            ShipInfo info = ShipInfo.of(shipInfoById(shipId));
            yAfter = info.y;
            velY = info.velY;
            maxClimb = Math.max(maxClimb, yAfter - yBefore);
        }

        // Force actually integrates into motion: the ship must climb. (Model A's setLinearVelocity
        // left this flat with velY≈1.8; a force controller lifts it.)
        assertTrue("commanded +Y velocity (via force) must lift the loaded ship "
                        + "(yBefore=" + yBefore + " yAfter=" + yAfter + " maxClimb=" + maxClimb
                        + " velY=" + velY + ")",
                maxClimb > 1.0);

        // The same controller must also ROTATE the ship: command a yaw angular velocity,
        // realized as TORQUE (linear zeroed -> the ship hovers while it turns). The ship's
        // body->world attitude quaternion must move meaningfully off where it started. One command,
        // for the reason given at the climb above: it stands until cleared.
        double[] qBefore = readQuat(shipInfoById(shipId));
        double dot = 1.0;
        double minDot = 1.0;
        String turnCmd = arrange("stellurgytest vs force-rot-by-id 0 " + shipId + " 0 1.0 0").raw();
        assertTrue("force-rot must reach THIS ship's own flight computer: " + turnCmd,
                Reply.of(turnCmd).bool("commanded"));
        for (int turnTick = 0; turnTick < FLIGHT_WINDOW_TICKS; turnTick++) {
            advanceServerAndClient(1);
            double[] qNow = readQuat(shipInfoById(shipId));
            // |dot| of two unit quaternions is cos(halfAngle); < 0.98 => rotated by more than ~23°.
            dot = Math.abs(qBefore[0] * qNow[0] + qBefore[1] * qNow[1]
                    + qBefore[2] * qNow[2] + qBefore[3] * qNow[3]);
            minDot = Math.min(minDot, dot);
        }
        assertTrue("commanded yaw (via torque) must rotate the loaded ship "
                        + "(min |quat dot| over the window=" + minDot + ", last=" + dot
                        + ", 1.0 = unmoved)",
                minDot < ATTITUDE_MOVED_DOT);

        // ATTITUDE HOLD: command an absolute target orientation (90° yaw about world Y) and the
        // controller must drive the ship's attitude TO it and converge — the interface Free
        // Flight feeds (its per-tick target quaternion). Poll for convergence (bounded).
        // The target is the hull's CURRENT attitude turned 90° about world Y (the world-frame turn
        // applied on the left), so it always starts 90° away — |dot| = cos 45° = 0.707 — whatever
        // the yaw leg above left behind. A fixed target let a hull that happened to stop near it pass
        // with the hold doing nothing.
        final double[] turn = {0.70710678, 0.0, 0.70710678, 0.0}; // {w,x,y,z}: 90° about +Y
        double[] qHoldFrom = readQuat(shipInfoById(shipId));
        final double[] target = {
                turn[0] * qHoldFrom[0] - turn[1] * qHoldFrom[1] - turn[2] * qHoldFrom[2] - turn[3] * qHoldFrom[3],
                turn[0] * qHoldFrom[1] + turn[1] * qHoldFrom[0] + turn[2] * qHoldFrom[3] - turn[3] * qHoldFrom[2],
                turn[0] * qHoldFrom[2] - turn[1] * qHoldFrom[3] + turn[2] * qHoldFrom[0] + turn[3] * qHoldFrom[1],
                turn[0] * qHoldFrom[3] + turn[1] * qHoldFrom[2] - turn[2] * qHoldFrom[1] + turn[3] * qHoldFrom[0]};
        double startDot = Math.abs(qHoldFrom[0] * target[0] + qHoldFrom[1] * target[1]
                + qHoldFrom[2] * target[2] + qHoldFrom[3] * target[3]);
        // ONE command: `point-by-id` engages an attitude HOLD that stands until `force-clear` — the
        // re-send each tick was measured unnecessary on 2026-09-23.
        String pointCmd = arrange("stellurgytest vs point-by-id 0 " + shipId
                + " " + target[0] + " " + target[1] + " " + target[2] + " " + target[3]).raw();
        assertTrue("point must reach THIS ship's own flight computer: " + pointCmd,
                Reply.of(pointCmd).bool("commanded"));
        advanceServerAndClient(ATTITUDE_WINDOW_TICKS);
        double[] q = readQuat(shipInfoById(shipId));
        double convDot = Math.abs(q[0] * target[0] + q[1] * target[1] + q[2] * target[2] + q[3] * target[3]);
        assertTrue("attitude-hold must converge the ship to the commanded orientation and still be"
                        + " there at the end of the window (|dot to target| before=" + startDot
                        + " after " + ATTITUDE_WINDOW_TICKS + " ticks=" + convDot + ", 1.0 = exact)",
                convDot > ATTITUDE_MOVED_DOT);

        // FULL FREE FLIGHT PATH: hand the flight computer a held pilot input. Its server tick
        // reads the ship's attitude, runs FreeFlightPhysics, and publishes to the controller —
        // no probe touches the ship command directly here. A throttle input must MOVE the ship
        // through that path (throttle -> body axis -> world velocity -> controller force). We assert
        // total displacement (not just altitude): the ship is left tilted by the earlier rotate
        // and attitude phases, so "body up" is not world up — moving at all is the contract here.
        // Hand the ship back to its own flight computer first. The three rungs above drove this
        // computer's PROBE channel, which deliberately outranks the pilot channel — so leaving it in
        // force would make the FF rung measure the attitude hold that is still commanded, not the
        // throttle. Asserted: a release nobody checks is indistinguishable from no release.
        String released = arrange("stellurgytest vs force-clear-by-id 0 " + shipId).raw();
        scenario().requireArranged("the probe command must be released before the FF path is measured: "
                + released, Reply.of(released).bool("cleared"));

        double[] pBefore = readVec(shipInfoById(shipId));
        double ffClimb = 0.0;
        double maxFfClimb = 0.0;
        // Addressed by SHIP (the input used to go to a server-wide static, which no pilot has), and
        // sent ONCE: the computer keeps a pilot input until it is handed another, so the per-tick
        // re-send added only traffic.
        String ffCmd = arrange("stellurgytest vs ff-input-by-id 0 " + shipId
                + " 0 1 0 0 0 0").raw(); // throttleVertical = full up
        // `afcResolved` is missing only from the "world not loaded" reply, and
        // absence is the answer: no computer took the throttle, failed below with that reply.
        if (!Reply.of(ffCmd).boolOr("afcResolved", false)) {
            // Read only on this branch: what the ship record says at the moment the computer could
            // not be found, which separates "never found" from "it left".
            fail("the throttle must reach this ship's own flight computer: " + ffCmd
                    + " | ship now: " + shipInfoById(shipId));
        }
        for (int throttleTick = 0; throttleTick < FLIGHT_WINDOW_TICKS; throttleTick++) {
            advanceServerAndClient(1);
            ffClimb = readVec(shipInfoById(shipId))[1] - pBefore[1];
            maxFfClimb = Math.max(maxFfClimb, ffClimb);
        }
        assertTrue("a full-up Free Flight throttle must RAISE the ship through the AFC's FF path"
                        + " (max climb over the window=" + maxFfClimb + ", last=" + ffClimb
                        + "; a negative last is a hull falling with no throttle applied; " + ffCmd
                        + ")",
                maxFfClimb > 1.0);
    }

    // ── migrated: VSShipNearbyObserverNoCrashE2ETest ─────────────────────────

    /**
     * Migrated from {@code VSShipNearbyObserverNoCrashE2ETest}. Its two gates were whole-dimension
     * counts, which on a shared world are answered by a neighbour's ship before this scenario builds
     * anything: "appeared in the registry" is now this scenario's own {@code ship_spawned} record,
     * and "loaded" is the id that record named resolving to a managed ship.
     */
    @Test
    public void assemblingWithAnObserverAtThePadDoesNotCrashVs() throws Exception {

        final FixtureSite site = site();
        final int BX = site.x, BY = site.y, BZ = site.z;

        // Put the observer AT the build site and keep it there through assembly + spawn — the
        // double-load window the sister test avoids. If the guard is absent, VS faults here.
        long standMark = clientEvents().mark();
        arrange("tp @a " + (BX + 0.5) + " " + (BY + 6) + " " + (BZ + 0.5) + " 0 0");
        awaitClientPlacedNear(standMark, BX + 0.5, BZ + 0.5,
                "this leg's whole subject is an observer PRESENT through the spawn, so his being"
                        + " here is the arrangement rather than something to allow time for");

        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site, AFC_VARIANT);
        String assemble = assembleBuilt.reply;
        assertTrue("with VS, the AFC build must route to a ship (no rocket): " + assembleBuilt,
                assembleBuilt.madeNoRocket());

        // The ship must appear in the queryable registry (async spawn did not fault) — its own
        // record, which also NAMES it: the identity every question below is keyed on.
        String shipId = awaitShipSpawned(events, spawnMark, "assembly with an observer present must"
                + " still create a VS ship — a fault in the double-load window would prevent it");

        // ... and it must LOAD (the observer never left, so the proximity load runs in the same
        // window as the spawn load). Reaching LOADED with the observer present through spawn is
        // the no-crash contract: the guard turned the illegal double-load into a no-op. Awaited from
        // THIS scenario's own pre-assembly mark — a load that happened before this assembly cannot
        // answer it. The budget stays this site's own, longer than the tier's default, unchanged by
        // this move: the old parameter was 60 five-tick polls, which is 300 ticks in the units the
        // event wait takes.
        awaitShipUsable(events, spawnMark, shipId, 300);
        assertTrue("a VS ship assembled under a nearby observer must load without VS faulting "
                        + "(id=" + shipId + ", registry: " + events.since(spawnMark, "ship_spawned") + ")",
                ShipInfo.isLoaded(shipInfoById(shipId)));
    }

    // ── migrated: VSShipSeatDriveE2ETest ─────────────────────────────────────

    /**
     * Migrated from {@code VSShipSeatDriveE2ETest}: the server-side bisection of the seat &rarr; AFC
     * &rarr; force path. Body unchanged apart from the ship oracle.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileAdvancedFlightComputer#setPilotInput",
            at = "this.pilotInput = input;", replacedBy = "this.pilotInput = FreeFlightInput.zero();",
            fails = "a throttle driven through the pilot seat -> AFC -> force path must lift the ship", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int i = 0; i < FLIGHT_WINDOW_TICKS; i++) {",
            why = "the MAXIMUM climb over the window is the measurement, so a ship that rises and settles back is"
                    + " not read as one that never rose. No record carries the hull's pose per physics tick."
                    + " What it cannot see: a peak between two 1-tick samples (reads low).")
    public void seatPathResolvesAfcAndFliesTheShip() throws Exception {

        final FixtureSite site = site();
        final int BX = site.x, BY = site.y, BZ = site.z;

        // Assemble far from any observer (double-load window), then approach to load.
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (BX + 600) + " 120 " + (BZ + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, BX + 600, BZ + 600,
                "the assembly below must happen with no observer near it, and the observer is a"
                        + " client");

        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site, SEAT_VARIANT);
        String assemble = assembleBuilt.reply;
        assertTrue("a with-pilot-seat build must route to a ship (no rocket): " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        // The identity, off this scenario's own creation record — not re-derived from the base below.
        final String shipId = awaitShipSpawned(events, spawnMark, "assembly must create a VS ship");

        long approachMark = clientEvents().mark();
        arrange("tp @a " + (BX + 0.5) + " " + (BY + 6) + " " + (BZ + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, BX + 0.5, BZ + 0.5,
                "the client's arrival is what loads the ship here, so the readiness link below is"
                        + " waiting on something only an arrived client can cause");

        // Readiness only: the approach above must have got the physics object loaded. Awaited on
        // production's own event, from the pre-assembly mark — it fires once per load, so a later
        // mark would wait for an edge that has already gone by.
        awaitShipUsable(events, spawnMark, shipId);
        // The event record carries no position; the baseline comes from an id-keyed ship-info.
        double yBefore = ShipInfo.of(shipInfoById(shipId)).y;

        // Server-side seat drive: the seat must resolve its AFC, and a full-up throttle through
        // the seat->AFC per-tile path must lift the ship (isolates ground friction: up only).
        double yAfter = yBefore;
        double maxSeatClimb = 0.0;
        // BY ID: this world is shared with every other scenario in the class, and the unaddressed
        // `seat-input` takes whichever pilot seat it lists first — a command that answers
        // afcResolved:true from somebody else's ship while this one sits still. Sent ONCE: the seat
        // hands the computer an input the computer keeps until it is handed another.
        String lastSeat = arrange("stellurgytest vs seat-input-by-id 0 " + shipId + " 0 1 0 0 0 0").raw(); // full up
        assertTrue("seat-input must find THIS ship's pilot seat: " + lastSeat,
                Reply.of(lastSeat).bool("seatFound"));
        assertTrue("the pilot seat must resolve its linked flight computer (offset intact "
                        + "after VS relocation): " + lastSeat,
                Reply.of(lastSeat).bool("afcResolved"));
        for (int i = 0; i < FLIGHT_WINDOW_TICKS; i++) {
            advanceServerAndClient(1);
            yAfter = ShipInfo.of(shipInfoById(shipId)).y;
            maxSeatClimb = Math.max(maxSeatClimb, yAfter - yBefore);
        }
        assertTrue("a throttle driven through the pilot seat -> AFC -> force path must lift the ship "
                        + "(yBefore=" + yBefore + " yAfter=" + yAfter + " maxClimb=" + maxSeatClimb
                        + ", lastSeat=" + lastSeat + ")",
                maxSeatClimb > 1.0);
    }

    /**
     * What the craft is commanded to fly at while its pilot speaks, in the physics engine's blocks per
     * wall second, along world +X.
     *
     * <p>The TEST'S OWN, chosen to put the craft past {@link #OVERRUN_BLOCKS_PER_TICK} at a tick of
     * 20 tps (12 blocks a tick) while staying a fraction of a second's flight under the seat craft's
     * surge authority — 6.29 MN on 176 250 kg, about 116 of these units per second, so the command
     * converges inside {@link #SURGE_DOSE_TICKS}.</p>
     */
    private static final double SURGE_COMMAND = 240.0;

    /** How long the surge command is applied before the pilot speaks, in ticks: about twice the
     *  time the seat craft's authority needs to reach {@link #SURGE_COMMAND} at 20 tps. */
    private static final int SURGE_DOSE_TICKS = 60;

    /**
     * The least travel per world tick the craft must show over the window in which its pilot speaks,
     * in blocks.
     *
     * <p>The TEST'S OWN, and the one number this scenario rests on: the server takes a machine packet
     * from a sender within eight blocks of the block, and a seated pilot sits within a block or two of
     * his seat. Ten blocks a tick is travel no tolerance of that size absorbs, so a check that measured
     * a pilot placed by one pose against his seat at the next would refuse him.</p>
     */
    private static final double OVERRUN_BLOCKS_PER_TICK = 10.0;

    /** How many ticks the pilot speaks for, one change of his controls each — one packet each. */
    private static final int SPEAKING_TICKS = 10;

    /**
     * The server's verdict on a machine packet's sender, one record per packet judged: the gate
     * every client press passes before a byte of its payload reaches the machine. The fields read
     * here are {@code player}, {@code pos} and {@code usable}.
     */
    private static final String PACKET_JUDGED = "machine_packet_judged";

    /**
     * The observation point that writes {@link #PACKET_JUDGED} records, as the reply's
     * {@code instruments} array names it — which is not the record type.
     */
    private static final String PACKET_JUDGED_INSTRUMENT = "machine_packet_events";

    /**
     * A seated pilot is heard by his seat however fast his ship flies (libvulpes INV-LVP-36).
     *
     * <p>The pilot is the real client, his controls are real key changes, and each change is a packet
     * his client puts on the wire at once; the verdict is the server's own — the machine packet
     * gate's answer on whether the seated sender may use his seat, taken where that gate returns
     * it. The craft's speed is the ARRANGEMENT and is measured, not assumed: its travel per world
     * tick over the very window in which he speaks.</p>
     */
    @RedWitness(member = "DeckFollowsItsShip#afterTheShipsHaveMoved",
            at = "dev.stannismod.stellurgy.entity.EntityDummy.followBoundSeats(event.world);",
            replacedBy = "",
            fails = "a seated pilot must be heard by his seat however fast his ship flies",
            on = "2026-12-18")
    @Pins("INV-LVP-36")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "liftClearOfThePad(shipId, PAD_CLEARANCE_BLOCKS);",
            why = "the lift's stretches are its own and claimed where it is declared; it requires the arrival and"
                    + " the upright attitude itself before returning, so nothing here is read off a settle.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(SURGE_DOSE_TICKS);",
            why = "how long the surge command is applied before the window opens; the window itself measures"
                    + " what it reached.")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<ShipInfo> speaking = Window.over(",
            why = "the craft's travel per world tick IS the arrangement, read as the change of its position"
                    + " between two reads over the ticks that passed. Inside it, the iterations are the"
                    + " input: one change of the pilot's controls a tick, so one packet a tick.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < ticks; i++) {",
            why = "the iterations ARE the input — the cut key pressed or released once a tick, each a change his"
                    + " client sends at once. Delete the loop and the pilot says nothing.")
    public void aSeatedPilotIsHeardAtAnySpeedOfHisShip() throws Exception {

        final FixtureSite site = site();
        final int BX = site.x, BY = site.y, BZ = site.z;

        long awayMark = clientEvents().mark();
        arrange("tp @a " + (BX + 600) + " 120 " + (BZ + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, BX + 600, BZ + 600,
                "the craft is assembled with no observer near it, and the observer is a client");

        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly built = assembleFixture(site, SEAT_VARIANT);
        scenario().requireArranged("a with-pilot-seat build must route to a ship, making no rocket: " + built,
                built.madeNoRocket());
        final String shipId = awaitShipSpawned(events, spawnMark, "assembly must create a VS ship");

        long approachMark = clientEvents().mark();
        arrange("tp @a " + (BX + 0.5) + " " + (BY + 6) + " " + (BZ + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, BX + 0.5, BZ + 0.5,
                "the seat reaches this client only because it is standing here");
        awaitShipUsable(events, spawnMark, shipId);

        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("the seat of THIS ship must be found, by the ship's identity");
        String mounted = arrange("stellurgytest vs seat-mount-at 0 " + seat.seatX + " " + seat.seatY + " "
                + seat.seatZ).raw();
        int dummyId = Reply.of("stellurgytest vs seat-mount-at", mounted).integer(DUMMY_ID);
        long seatMark = clientEvents().mark();
        Reply rides = arrange("stellurgytest player mount-entity " + dummyId);
        scenario().requireArranged("the bot must be seated on the pilot seat: " + rides, rides.bool("mounted"));
        awaitClientMount(seatMark, "the client must be seated before its controls are his seat's",
                SEAT_LINK_BUDGET_TICKS, "");

        liftClearOfThePad(shipId, PAD_CLEARANCE_BLOCKS);

        Reply surge = arrange("stellurgytest vs force-vel-by-id 0 " + shipId + " " + SURGE_COMMAND + " 0 0");
        scenario().requireArranged("the surge must land on THIS ship's flight computer: " + surge,
                surge.bool("shipFound") && surge.bool("afcResolved"));
        advanceServerAndClient(SURGE_DOSE_TICKS);

        final Events.Step oneTickOfWorldAndClient = worldAndClient(0);
        long speakMark = events.markInstrumented();
        Window<ShipInfo> speaking = Window.over(() -> ShipInfo.of(shipInfoById(shipId)), serverClient(),
                GameTicks.world(0), ticks -> {
                    for (int i = 0; i < ticks; i++) {
                        if (i % 2 == 0) {
                            bot().holdKey(Keyboard.KEY_X);
                        } else {
                            bot().releaseKey(Keyboard.KEY_X);
                        }
                        oneTickOfWorldAndClient.ticks(1);
                    }
                }, SPEAKING_TICKS);
        bot().releaseKey(Keyboard.KEY_X);
        String judged = events.since(speakMark, PACKET_JUDGED);

        scenario().requireArranged("the craft must travel more than " + OVERRUN_BLOCKS_PER_TICK
                        + " blocks a world tick while its pilot speaks, or a tick of its travel fits inside the"
                        + " reach a sender is allowed: " + speaking,
                speaking.rate(ship -> ship.x) > OVERRUN_BLOCKS_PER_TICK);
        Events.assertInstrumentRan(judged, PACKET_JUDGED_INSTRUMENT, "the pilot's packets were judged and none refused");
        scenario().requireArranged("the judgement log must have kept every record of the window, or a"
                        + " refusal could have been evicted: " + judged,
                Events.droppedOf(judged, PACKET_JUDGED) == 0L);
        String seatPos = seat.seatX + "," + seat.seatY + "," + seat.seatZ;
        java.util.List<String> ofHisSeat = Events.recordsWhereAll(judged, "player", botName(), "pos", seatPos);
        scenario().requireArranged("the pilot's control changes must reach the server as packets to his"
                + " seat " + seatPos + ", or there is no verdict to read: " + judged, !ofHisSeat.isEmpty());
        java.util.List<String> refused = Events.recordsWhereAll(judged, "player", botName(), "pos", seatPos,
                "usable", "false");
        assertTrue("a seated pilot must be heard by his seat however fast his ship flies: " + refused.size()
                + " of " + ofHisSeat.size() + " packets to seat " + seatPos + " were refused by the server's"
                + " gate while the craft flew " + speaking + " — " + refused, refused.isEmpty());
    }

    // ── migrated: VSShipPilotKeysE2ETest ─────────────────────────────────────

    /**
     * Migrated from {@code VSShipPilotKeysE2ETest} — the full-path pilot e2e. This is the scenario
     * that makes the id keying compulsory rather than tidy: it holds the lift key for sixty
     * uninterrupted ticks to climb clear of the terrain, which puts the ship far outside any bound
     * a nearest-lookup could carry.
     *
     * <p>Its seat lookup is NARROWER, not scoped. {@code vs seat-mount} takes the FIRST pilot seat in
     * the world's loaded-tile list with no position filter, so on a shared world it mounts whichever
     * ship happens to be listed first; the anchored {@code vs find-seat} resolves through
     * {@code VSBridge.shipyardBoundsAt}, which answers for the ship NEAREST the anchor — unbounded,
     * over the registry. This paragraph claimed it "resolves the seat inside the ship at a given
     * world anchor", which is the guarantee the first {@code @Test} of this very class exists to
     * disprove. The identity-keyed form is {@code find-seat <dim> id <shipUuid>}.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the rider climbs", member = "EntityDummy#followSeat",
            at = "if (worldSeat != null) {", replacedBy = "if (worldSeat != null && !world.isRemote) {",
            fails = "the client must keep the seat and its pilot where the ship it shows carries them", on = "2026-12-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the camera stays locked", member = "KeyBindings#handleShipPilotInput",
            at = "player.rotationYaw = euler[0]; player.prevRotationYaw = prevEuler[0];"
                    + " player.rotationPitch = euler[1]; player.prevRotationPitch = prevEuler[1];",
            replacedBy = "", fails = "a hard sideways mouse look must NOT free-look the camera", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(60);",
            why = "vertical thrust — the climb clear of the terrain, then cut.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 6; i++) {",
            why = "the iterations ARE the input — six hard sideways looks, one a tick, each measured from where"
                    + " the last one left the view. Delete the loop and nothing is steered at all.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "climbOnPilotKey(0, PILOT_THRUST_DOSE_TICKS,",
            why = PilotThrust.THRUST_DOSE_CLAIM)
    public void seatedPilotFliesShipTravelsWithItAndCameraLocksToNose() throws Exception {

        final FixtureSite site = site();
        final int BX = site.x, BY = site.y, BZ = site.z;

        long awayMark = clientEvents().mark();
        arrange("tp @a " + (BX + 600) + " 120 " + (BZ + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, BX + 600, BZ + 600,
                "the assembly below must happen with no observer near it, and the observer is a"
                        + " client");

        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site, SEAT_VARIANT);
        String assemble = assembleBuilt.reply;
        assertTrue("a with-pilot-seat build must route to a ship: " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        // The identity, off this scenario's own creation record. It is fixed HERE, before the ship has
        // moved a block, and it stays valid through the sixty-tick climb below — the flight that no
        // positional bound survives.
        final String shipId = awaitShipSpawned(events, spawnMark, "assembly must create a VS ship");

        // Approach so the client loads the ship (and its seat/AFC tiles).
        long approachMark = clientEvents().mark();
        arrange("tp @a " + (BX + 0.5) + " " + (BY + 6) + " " + (BZ + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, BX + 0.5, BZ + 0.5,
                "the seat and flight computer reach this client only because it is standing here");

        // Readiness only: the approach must have got the physics object loaded. Awaited on
        // production's own event, from the pre-assembly mark — it fires once per load, so a later
        // mark would wait for an edge that has already gone by.
        awaitShipUsable(events, spawnMark, shipId);
        // The event record carries no position, so the at-rest pose — the climb's baseline, and what
        // gets recorded for the report — still comes from an id-keyed ship-info.
        String atRest = shipInfoById(shipId);
        double yBefore = ShipInfo.of(atRest).y;
        scenario().record("shipAtRest", atRest);

        // Sit the bot on THIS ship's pilot seat: resolve the seat inside the ship this scenario
        // NAMES — the anchored form resolved the yard nearest a point, which is a different ship
        // whenever a neighbour's is nearer — then mount that subspace block.
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("find-seat must resolve THIS ship's subspace seat");
        String mountInfo = arrange("stellurgytest vs seat-mount-at 0 " + seat.seatX + " "
                + seat.seatY + " " + seat.seatZ).raw();
        int dummyId = Reply.of("stellurgytest vs seat-mount-at", mountInfo).integer(DUMMY_ID);
        long seatMark = clientEvents().mark();
        String mount = arrange("stellurgytest player mount-entity " + dummyId).raw();
        assertTrue("bot must mount the seat dummy: " + mount,
                Reply.of(mount).bool("mounted"));
        // "Let the mount replicate" is the right sentence and ten ticks were the wrong way to say
        // it: replication is a record on the client's own log, and the baseline read below is of the
        // mount the client is rendering.
        awaitClientMount(seatMark, "the client must be riding the seat dummy before its position is"
                + " baselined — that reading IS the rider's", SEAT_LINK_BUDGET_TICKS, "");

        // Mark the CLIENT's log BEFORE the climb: every tick from here on, the client records where it
        // put the seat dummy and the pilot and where it showed the ship, in one call. A pilot glued
        // to the ship rises with it; a detached one stays where these first records have him.
        long carryMark = clientEvents().mark();

        // Drive REAL keys: hold vertical-up. The client samples it, sends it to the seat, and the
        // AFC lifts the ship. Up isolates from ground friction.
        // THE CLIMB IS THIS LEG'S ARRANGEMENT. Its own name says what it pins — the pilot TRAVELS
        // with the ship and the camera LOCKS to the nose — and both of those need a ship that is
        // still there to be read, so the key is held for a short DOSE and then RELEASED: flying on is
        // not part of the claim. Measured: a ship under a held throttle for 200 ticks leaves the
        // loaded region and reads back `{"managed":false,…}`, which is why the dose is the shared
        // twenty ticks and never the old poll's ceiling.
        //
        // The contract assertions below read something the drive did not establish — the rider's
        // climb tracking the ship's, the camera's, and the nose lock. A climb that never happens
        // fails as an arrangement, which is what it would be.
        climbOnPilotKey(0, PILOT_THRUST_DOSE_TICKS, "the seated pilot's held vertical key must reach"
                + " his flight computer through the FULL client path (key -> packet -> seat -> AFC)");
        Double climbed = travelOrNull(shipInfoById(shipId), Y, yBefore);
        scenario().record("lift", climbed);

        scenario().requireArranged("holding the vertical-up key while seated must get the ship "
                        + "airborne through the FULL client path (key -> packet -> seat -> AFC -> "
                        + "force) before the pilot can be asked to travel with it: yBefore="
                        + yBefore + " climbed=" + climbed + " after " + PILOT_THRUST_DOSE_TICKS
                        + " ticks of thrust (null: no longer reporting a position)",
                climbed != null && climbed > 1.0);

        // --- The seated pilot must TRAVEL with the ship (client-observed). Before the fix that glues
        // the seat dummy to the moving ship, the dummy stays at spawn while the ship departs, so the
        // client would show the ship climbing and the rider not. Both halves of that come from the
        // client's own per-tick record, read up to the record in which the client has SHOWN the ship
        // climbing more than a block — a link, so nothing below depends on how long after the cut
        // it is read.
        SeatCarry carry = SeatCarry.awaitShownClimb(clientEvents(), carryMark, shipId, 1.0,
                "the client must show the climb the server performed, carrying its seated pilot",
                SHOWN_CLIMB_LINK_BUDGET_TICKS);
        scenario().record("seatCarry", carry.toString());
        assertTrue("the CLIENT-rendered rider must climb with the ship (it stayed behind): " + carry
                + " | " + carry.raw, carry.seatClimb > 1.0);
        assertTrue("the pilot's CLIENT camera must climb with the ship: " + carry + " | " + carry.raw,
                carry.riderClimb > 1.0);
        assertTrue("the client must keep the seat and its pilot where the ship it shows carries them,"
                + " at every tick of the climb: " + carry + " | " + carry.raw,
                carry.seatDrift < RIDER_TRACKS_SHIP_BLOCKS && carry.riderDrift < RIDER_TRACKS_SHIP_BLOCKS);

        // --- The OTHER TWO translation axes, in world coordinates. The vertical key above proves
        // exactly ONE channel of the pilot path; nose and lateral are separate fields of the same
        // packet and separate components of the body-frame setpoint, so a channel that never leaves
        // the client — a binding whose conflict context is off, a field dropped on the wire — is
        // invisible to a vertical-only test. Q/E in particular share their default keys with vanilla
        // drop/inventory and reach the craft only because the pilot-seat conflict context suppresses
        // the vanilla action, a gate the always-active W/S do not carry.
        //
        // A freshly assembled VS ship carries the IDENTITY attitude and nothing above has commanded a
        // rotation, so its nose is world +Z and its right is world +X: which axis a key drives can be
        // read straight off the world position, without asking the ship where it is pointing. It is
        // checked PER AXIS on purpose — "the ship moved" would go green on a key that drove the wrong
        // axis entirely. (This runs BEFORE the mouse leg below, which commands roll and would take
        // body-right off world +X.)
        //
        // Climb clear of the terrain first and then CUT: Flight Assist is a cruise control, so
        // releasing the vertical key leaves the ship climbing, and a horizontal leg flown at pad
        // height could be stopped by a hillside rather than by the ship's own controls.
        bot().holdKey(Keyboard.KEY_R);
        advanceServerAndClient(60);
        bot().releaseKey(Keyboard.KEY_R);
        cutAndSettle();

        final double xBeforeNose = ShipInfo.of(shipInfoById(shipId)).x;
        final double zBeforeNose = ShipInfo.of(shipInfoById(shipId)).z;
        // A WINDOW, and the axis pair is taken from ONE reply per sample. Two changes, both about
        // what the old form could not say: the poll exited on `dz > 2.0` while the first assertion
        // claimed `dz > 1.0`, so that half could not fail; and the dominance check compared a dz
        // from the poll's exit against a dx read afterwards, attributing one moment's travel to
        // another's. The sample kept is the one with the largest |dz|, and its dx comes off the same
        // ship-info as its dz.
        double[] nose = travelWindow(shipId, Keyboard.KEY_W, Z, X, zBeforeNose, xBeforeNose);
        cutAndSettle();
        assertTrue("holding the FORWARD key while seated must drive the ship along its NOSE — world "
                        + "+Z on an identity-attitude ship — through the full client path. "
                        + "zBefore=" + zBeforeNose + " maxDz=" + nose[0] + " dxThere=" + nose[1],
                nose[0] > 1.0);
        assertTrue("…and it must be the NOSE axis it drives, not merely some motion: the world-Z "
                        + "travel must dominate the world-X travel AT THE SAME INSTANT. dz="
                        + nose[0] + " dx=" + nose[1],
                Math.abs(nose[0]) > Math.abs(nose[1]));

        final double xBeforeStrafe = ShipInfo.of(shipInfoById(shipId)).x;
        final double zBeforeStrafe = ShipInfo.of(shipInfoById(shipId)).z;
        // The same window, with the axes the other way round.
        double[] strafe = travelWindow(shipId, Keyboard.KEY_Q, X, Z,
                xBeforeStrafe, zBeforeStrafe);
        cutAndSettle();
        assertTrue("holding the STRAFE key while seated must drive the ship along its LATERAL axis — "
                        + "world +X on an identity-attitude ship. That key is Q, which vanilla binds "
                        + "to drop and which reaches the craft only because the pilot-seat conflict "
                        + "context suppresses the vanilla action; a red here is that suppression, the "
                        + "strafe field on the wire, or the axis it lands on. xBefore=" + xBeforeStrafe
                        + " maxDx=" + strafe[0] + " dzThere=" + strafe[1],
                strafe[0] > 1.0);
        assertTrue("…and it must be the LATERAL axis it drives: the world-X travel must dominate "
                        + "the world-Z travel AT THE SAME INSTANT. dx=" + strafe[0]
                        + " dz=" + strafe[1],
                Math.abs(strafe[0]) > Math.abs(strafe[1]));

        // --- The mouse must STEER the ship, never free-look the camera (the FF cockpit contract).
        // The ship is now hovering roughly upright. Inject a hard SIDEWAYS mouse look each tick
        // (horizontal mouse -> roll cursor; pure roll leaves the nose direction fixed). A camera that
        // free-looks would accumulate tens of degrees off; a nose-locked one is re-pinned to the
        // (unmoved) ship nose every client tick. Read BOTH the client camera and the server ship
        // attitude, converting the latter to a heading with the SAME quat->Euler the lock uses.
        double camYawBefore = bot().reportState().get("playerYaw").getAsDouble();
        for (int i = 0; i < 6; i++) {
            JsonObject st = bot().reportState();
            bot().setLook(st.get("playerYaw").getAsFloat() + 30f, st.get("playerPitch").getAsFloat());
            bot().waitWorldTicks(1);
        }
        // No settle before the read: the cockpit pin ASSIGNS the ship's nose to the player's yaw on
        // every client tick (no easing), and the loop's own one-tick advance already ran one after
        // the last look.
        double camYawAfter = bot().reportState().get("playerYaw").getAsDouble();
        float shipNoseYaw = shipNoseYaw(shipInfoById(shipId));
        assertTrue("a hard sideways mouse look must NOT free-look the camera — the view stays locked "
                        + "(camYawBefore=" + camYawBefore + " camYawAfter=" + camYawAfter + ")",
                angDiff(camYawAfter, camYawBefore) < VIEW_STAYS_LOCKED_DEG);
        assertTrue("the CLIENT camera yaw must be LOCKED to the ship nose, not where the mouse pointed "
                        + "(camYawAfter=" + camYawAfter + " shipNose=" + shipNoseYaw + ")",
                angDiff(camYawAfter, shipNoseYaw) < CAMERA_ON_THE_NOSE_DEG);

        arrange("stellurgytest player dismount");
    }

    // ── shared helpers ───────────────────────────────────────────────────────

    /**
     * Zero the cruise setpoint and let the ship come to rest. Flight Assist RETAINS a released
     * throttle, so without this each leg would measure the one before it still coasting.
     *
     * <p>One held span and no wait after the release: with Flight Assist on, the cut zeroes the
     * setpoint and the assist then holds that zero whether the key is down or not, so ticks after
     * the release were more of the same brake. They are folded into the hold (40 + 10), which keeps
     * the brake the ship is given unchanged.</p>
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(50);",
            why = "how long the brake-to-hover is applied before the next leg's baseline is read.")
    private void cutAndSettle() throws Exception {
        bot().holdKey(Keyboard.KEY_X);          // throttle cut
        advanceServerAndClient(50);
        bot().releaseKey(Keyboard.KEY_X);
    }

    /** One world axis of a ship's pose, named by what it IS rather than by the producer's field
     *  spelling — so a window can be told which axis it drives without re-quoting the reply. */
    private interface Axis {
        double of(ShipInfo ship);
    }

    /** A constant: a non-capturing lambda, which holds no state at all. */
    private static final Axis X = ship -> ship.x;
    /** A constant: a non-capturing lambda, which holds no state at all. */
    private static final Axis Y = ship -> ship.y;
    /** A constant: a non-capturing lambda, which holds no state at all. */
    private static final Axis Z = ship -> ship.z;

    /** The ship nose heading (MC yaw, degrees) from the attitude quaternion in {@code vs ship-info},
     *  using the SAME quat&rarr;Euler conversion the production camera lock uses (no convention drift). */
    private float shipNoseYaw(String shipInfoJson) {
        ShipInfo ship = ShipInfo.of(shipInfoJson);
        return FreeFlightPhysics.eulerFromQuat(
                new FreeFlightPhysics.Quat(ship.qw, ship.qx, ship.qy, ship.qz))[0];
    }

    /** Wrapped angular distance on the circle, degrees in [0, 180]. */
    private static double angDiff(double a, double b) {
        return Math.abs(((a - b + 540) % 360) - 180);
    }

    private double[] readVec(String shipInfoJson) {
        ShipInfo ship = ShipInfo.of(shipInfoJson);
        return new double[]{ship.x, ship.y, ship.z};
    }

    private double[] readQuat(String shipInfoJson) {
        ShipInfo ship = ShipInfo.of(shipInfoJson);
        return new double[]{ship.qw, ship.qx, ship.qy, ship.qz};
    }

    private double readDouble(String json, String field) {
        double value = Reply.of(json).number(field);
        return value;
    }

    private ShipAssembly assembleFixture(FixtureSite site, String variant) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int baseX = site.x, baseY = site.y, baseZ = site.z;
        // FIRST link: the volume is EMPTY, measured by the air fill's own `placed` — the number the
        // pre-clear it replaces was throwing away. Open air, so this ASSERTS rather than digs, and
        // the scenarios below fly, rotate and ride the craft out of this volume.
        return ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(), variant, 2, 16,
                "the hull, and the first blocks of the lane it flies and rotates through");
    }
}
