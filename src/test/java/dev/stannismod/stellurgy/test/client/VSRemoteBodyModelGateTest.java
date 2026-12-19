package dev.stannismod.stellurgy.test.client;


import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

/**
 * C8 CREW-C17's remote-model boundary: a body in the craft's field is drawn along the deck;
 * a world-supported body outside the field stays upright even inside the craft's raw world AABB.
 *
 * <p>The sparse-hull scenario includes both outcomes. Its per-body render windows also measure
 * the actual client's field, bounding box and world support throughout the interval. A separate
 * steep-deck case checks the real angle, so a token nonzero rotation cannot substitute for it.</p>
 *
 * <p>Mechanics only: the probe arranges the craft and bodies. This does not test the player's
 * input pipeline, local camera/aim, or ordinary field-only capture and release.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSRemoteBodyModelGateTest extends AbstractSharedVsClientTest {

    /**
     * How far the pushed rotation must reach, in degrees, to be the ship's REAL attitude rather
     * than a token tilt.
     *
     * <p>The TEST'S OWN: past ninety degrees the deck is beyond vertical, where a model drawn in
     * the world frame and one drawn in the ship's cannot be confused.</p>
     */
    private static final double REAL_ATTITUDE_DEG = 90.0;

    /**
     * The steep roll both legs need, as deck-normal Y. The TEST'S OWN arrangement fact: -0.85 is
     * about 150 degrees over.
     */
    private static final double STEEP_ROLL_UP_Y = -0.85;

    /**
     * How far the client's actual aim may sit from the commanded one, in degrees.
     *
     * <p>The TEST'S OWN: the aim is set and then read back, so this is the float round-trip of a
     * yaw through the client plus one tick of settle — not a budget for drift.</p>
     */
    private static final double AIMED_AT_THE_SUBJECT_DEG = 15.0;

    @Override
    protected String subsystem() {
        return "vs-remote-body-render";
    }

    private static final String BUILDER_POS = "builderPos";
    private static final String POS_X = "posX";
    private static final String POS_Y = "posY";
    private static final String POS_Z = "posZ";
    private static final String ENTITY_ID = "entityId";
    private static final String OBSTACLES = "shipSupportObstacles";
    private static final String Q_X = "qx";
    private static final String Q_Z = "qz";

    private static final String VARIANT = "with-pilot-deck";

    /**
     * THIS scenario's ship, by identity — captured by {@code buildShip} at the one moment its base
     * provably holds no other, and the address every later question and command uses. A radius bound
     * is a mitigation, not an identity: these scenarios roll, hover and drop the ship on purpose, and
     * a shared client always has a neighbour in candidacy.
     */
    private String scenarioShipId;
    /** The TEST-side accumulator behind every model-gate window — production keeps no counters. */
    private static final String REMOTE_MODEL_WINDOW =
            "dev.stannismod.stellurgy.test.trace.RemoteModelWindow";
    /** How long the subject may take to be DRAWN once it is on the client — the fifteen-tick reads
     *  eight times over that the poll it replaced was given. */
    private static final int FIRST_SAMPLE_BUDGET_TICKS = 120;

    /**
     * The CLIENT log sequence taken immediately BEFORE the current subject was spawned — the mark its
     * arrival on this side is read from. An instance field because the spawn and the arrival gate are
     * different methods, and the mark has to be older than the spawn to be worth anything.
     */
    private long subjectSpawnMark;

    /** How long the spawned subject is given to reach the client world. A packet, not a value. */
    private static final int SUBJECT_ARRIVAL_BUDGET_TICKS = 200;

    /** A roll steep enough that a wrongly-rotated model is unmistakable (~160 deg): at a shallow
     *  tilt the identity and the ship attitude are nearly the same rotation, so a level ship
     *  cannot falsify anything here. */
    private static final String STEEP_ROLL = "0.17365 0.0 0.0 0.98481";

    /**
     * How long the commanded ~160-degree roll is given to finish, in ticks.
     *
     * <p>The hold's slew rate is the fixture's own: it is capped at the rate this hull's actuators
     * can still stop from, so it is not a constant of the test. The slew advances per tick, so the
     * number says how far the craft turns rather than how long we are willing to wait. The reached
     * value is printed on every run, so the size can be re-argued from a measurement. Reaching the
     * attitude is not staying at it: a nudge after this window is recovered at the same finite
     * authority, which is why leg A re-reads its precondition when its window closes.</p>
     *
     * <p>Measured on the run that introduced this form, in both scenarios of the class:
     * <b>-0.9346</b> and <b>-0.9347</b> against a gate of {@code < -0.85}. Two readings agreeing to
     * three decimals are the signature of an attitude that has ARRIVED and is being held — a craft
     * still slewing would not land on the same number twice.</p>
     */
    private static final int ROLL_WINDOW_TICKS = 120;

    /**
     * The window of measured seating passes a non-converging settle may consume before the gate
     * fails. The TEST'S OWN bound, not the loop's control: the loop exits by the MEASURED seat
     * error, so the count is spent only when the settle has not converged. A teleport's settle
     * either repeats the same displacement every time, which one corrective pass cancels, or
     * discharges only on the first pass, which the next pass then finds gone -- measured 2026-12-19
     * the solo settle converges on the first pass (seat error 8.7e-7), while one census run under
     * 6-fork contention still held 1.25 after the four passes the loop once ran unconditionally,
     * which is the insufficiency this window exceeds threefold. A settle that converges at all
     * never reaches the bound; one that does not fails the gate with the error it last measured.
     */
    private static final int PEER_SEATING_PASSES = 12;

    /**
     * The settle dose each seating pass gives the teleported peer before its geometry is read, in
     * ticks. The TEST'S OWN: the peer is parked by the approach's own teleport (held there by the
     * parking handbrake, its computer alive), so what settles inside
     * this dose is the write's adoption into the physics pose (one game tick, which runs for a
     * parked craft too) and the host-held body's own position on its deck, and no record
     * announces either's end, so the dose is the window between two reads. The settle this
     * arrangement replaces spanned the observing client's whole arrival sequence, which the
     * class's other sixty-tick windows bound.
     */
    private static final int PEER_SETTLE_TICKS = 60;

    /**
     * The window the parking handbrake is asserted across, in ticks: the peer sits parked at its
     * aimed seat while its flight computer ticks beside it, and its physics clock must not move
     * by one step over the whole window. The TEST'S OWN: long enough that the computer's
     * every-tick enable — the un-park this law forbids — would have fired many times inside it,
     * short enough to ride between the seating loop and the model-field reads.
     */
    private static final int PEER_PARK_HOLD_TICKS = 40;

    /**
     * How far the body's measured seat in the peer's frame may sit from the aimed one, in blocks.
     * The TEST'S OWN: the aimed seat computes to 1.71 blocks from the nearest deck cell against
     * the field's two-block radius, so a tenth of a block consumes a third of that margin and
     * leaves the rest for the client's own read of the same field.
     */
    private static final double PEER_SEATING_TOLERANCE = 0.1;

    // ---- Leg A: the bug - a body the ship does NOT carry must not be drawn ship-aligned --------

    @Pins("CREW-C17")
    @RedWitness(member = "ShipFrameCamera#fieldHostShipId", at = "if (coverage.get()) {",
            replacedBy = "if (coverage.isPresent()) {",
            fails = "a former crew body must stop rotating with its old craft on every known-outside-field frame",
            on = "2026-12-08")
    @RedWitness(member = "ShipFrameCamera#viewShipQuat",
            at = ": VSIntegration.shipAttitudeForId(view.world, supporting, partialTicks);",
            replacedBy = ": VSIntegration.shipAttitudeForId(view.world, supporting);",
            fails = "the carried model must match the craft's displayed orientation throughout the turn",
            on = "2026-12-08")
    @RedWitness(member = "ShipFrameCamera#viewShipQuat", at = "String supporting = fieldHostShipId(view);",
            replacedBy = "String supporting = view instanceof EntityLivingBase ? dev.stannismod.stellurgy.integration.vs.DeckBoarding.standingOnShipIdFor((EntityLivingBase) view) : null;",
            fails = "the carried model must match the craft's displayed orientation throughout the turn",
            on = "2026-12-08")
    @RedWitness(member = "ShipFrameCamera#viewShipQuat",
            at = "String supporting = fieldHostShipId(view);",
            replacedBy = "String supporting = VSIntegration.shipIdsAt(view.world, view.posX, view.posY, view.posZ).stream().findFirst().orElse(null);",
            fails = "a body outside the field but inside the raw craft AABB must be drawn upright", on = "2026-12-08")
    @RedWitness(member = "ShipFrameCamera#viewShipQuat",
            at = ": VSIntegration.shipAttitudeForId(view.world, supporting, partialTicks);", replacedBy = ": null;",
            fails = "a body inside this craft's field must be drawn along its rolled deck", on = "2026-12-08")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "rollShip(240);",
            why = "the fixed command dose has before/after pose readings in the roll instrument; steepness is a premise")
    public void aBodyStandingOnTerrainBesideARolledShipIsNotDrawnShipAligned() throws Exception {
        FixtureSite plot = site();
        Events server = serverEvents();
        scenario().requireArranged("this region exercises the interim built-in radius field",
                "true".equals(Reply.of(read("stellurgytest config get shipGravityByDefault").raw()).text("value")));
        long assemblyMark = server.markInstrumented();
        ShipAssembly assembly = ShipAssembly.at(plot, c -> arrange(c).raw(), c -> act(c).raw(), server,
                VARIANT, 13, 32, "a sparse hull with a world-supported body in its empty quadrant");
        scenario().requireArranged("the named assembly must produce a craft: " + assembly, assembly.madeNoRocket());
        scenarioShipId = Reply.of(assembly.reply).text("shipId");
        disposeOfShipAtEnd(scenarioShipId);
        awaitShipUsable(server, assemblyMark, scenarioShipId);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the sparse craft's actual deck");
        int floorY = seat.seatY - 1;
        arrange("stellurgytest fill 0 " + (seat.seatX + 2) + " " + floorY + " " + (seat.seatZ + 2)
                + " " + (seat.seatX + 13) + " " + floorY + " " + (seat.seatZ + 2) + " minecraft:wool")
                .requireOk("extend the connected X arm");
        arrange("stellurgytest fill 0 " + (seat.seatX + 2) + " " + floorY + " " + (seat.seatZ + 2)
                + " " + (seat.seatX + 2) + " " + floorY + " " + (seat.seatZ + 13) + " minecraft:wool")
                .requireOk("extend the connected Z arm");
        ShipInfo beforeLift = ShipInfo.of(shipInfo());
        arrange("stellurgytest vs teleport-ship-by-id 0 " + scenarioShipId + " " + beforeLift.x + " "
                + (beforeLift.y + 20) + " " + beforeLift.z).requireOk("lift the hull clear of its old pad");
        Reply hold = arrange("stellurgytest vs force-vel-pose-by-id 0 " + scenarioShipId + " 0 0 0 1 0 0 0");
        scenario().requireArranged("keep the enlarged hull level while its positive body boards: " + hold,
                hold.bool("commanded"));
        int carried = -1, beside = -1;
        try {
            Reply deck = craftPoint(seat.seatX + 1.5, seat.seatY + 0.1, seat.seatZ - 1.5);
            ShipInfo lifted = ShipInfo.of(shipInfo());
            watchFromOutside(new double[]{deck.number("worldX"), deck.number("worldY"), deck.number("worldZ")},
                    new double[]{lifted.x, lifted.y, lifted.z});
            long capture = server.mark();
            carried = spawnSubject(deck.number("worldX"), deck.number("worldY"), deck.number("worldZ"));
            server.awaitRecordWithFields(capture, "deck_entered", "the positive body must be carried by this deck",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(carried), "ship", scenarioShipId);
            java.util.UUID craftUuid = java.util.UUID.fromString(scenarioShipId);
            long turningMark = clientEvents().mark();
            ClientWindow turning = ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithCraftField",
                    carried, (int) (craftUuid.getMostSignificantBits() >>> 32), (int) craftUuid.getMostSignificantBits(),
                    (int) (craftUuid.getLeastSignificantBits() >>> 32), (int) craftUuid.getLeastSignificantBits());
            // The enlarged hull reached 96.7 degrees during its first 120-tick command dose.
            try {
                rollShip(240);
            } finally {
                turning.close();
            }
            Reply motion = Reply.of(Events.lastRecord(clientEvents().since(turningMark, "remote_model_window")));
            System.out.println("[modelgate] displayed pose during turn " + motion);
            // ShipFrameCamera.axisAngleOf omits rotations below 1e-4 radians as identity.
            double modelIdentityCutoffRadians = 1.0E-4;
            scenario().requireArranged("the named body's render samples must include a real inter-tick turn: " + motion,
                    motion.integer("e") == carried && scenarioShipId.equals(motion.text("ship"))
                            && motion.integer("coveredPoseSamples") > 0
                            && motion.integer("coveredPoseSamples") == motion.integer("coveredFieldSamples")
                            && motion.number("maxTickPoseGapRadians") > modelIdentityCutoffRadians);
            // The current deck point, rather than a pre-turn world coordinate, locates this body.
            Reply shownDeck = craftPoint(seat.seatX + 1.5, seat.seatY, seat.seatZ - 1.5);
            ShipInfo rolled = ShipInfo.of(shipInfo());
            watchFromOutside(new double[]{shownDeck.number("worldX"), shownDeck.number("worldY"),
                    shownDeck.number("worldZ")}, new double[]{rolled.x, rolled.y, rolled.z});
            Reply positive = observeCraftModel(carried, true, false);
            System.out.println("[modelgate] field positive " + positive);
            assertTrue("a body inside this craft's field must be drawn along its rolled deck: " + positive,
                    positive.integer("rotated") > 0 && positive.number("maxDeg") > REAL_ATTITUDE_DEG);

            Reply empty = craftPoint(seat.seatX + 8.5, seat.seatY, seat.seatZ + 8.5);
            scenario().requireArranged("the empty quadrant must be inside the raw world box and outside the known field: " + empty,
                    empty.bool("aabbKnown") && empty.bool("insideRawAabb") && empty.bool("fieldKnown")
                            && !empty.bool("fieldCovered"));
            int x = (int) Math.floor(empty.number("worldX"));
            int y = (int) Math.ceil(empty.number("worldY"));
            int z = (int) Math.floor(empty.number("worldZ"));
            arrange("stellurgytest fill 0 " + x + " " + (y - 1) + " " + z + " " + x + " " + (y - 1)
                    + " " + z + " minecraft:stone").requireOk("place a world support in the empty quadrant");
            rolled = ShipInfo.of(shipInfo());
            watchFromOutside(new double[]{x + 0.5, y, z + 0.5}, new double[]{rolled.x, rolled.y, rolled.z});
            beside = spawnSubject(x + 0.5, y, z + 0.5);
            Reply negative = observeCraftModel(beside, false, true);
            System.out.println("[modelgate] field negative " + negative);
            assertTrue("a body outside the field but inside the raw craft AABB must be drawn upright: " + negative,
                    negative.integer("rotated") == 0);

            arrange("stellurgytest entity remove 0 " + beside).requireOk("clear the support for the former crew body");
            beside = -1;
            Reply source = Reply.of(read("stellurgytest entity info 0 " + carried).raw());
            rolled = ShipInfo.of(shipInfo());
            watchFromOutside(new double[]{source.number("posX"), source.number("posY"), source.number("posZ")},
                    new double[]{rolled.x, rolled.y, rolled.z});
            observeFieldExit(carried, x + 0.5, y, z + 0.5);
            assertTrue("the carried model must match the craft's displayed orientation throughout the turn: " + motion,
                    motion.integer("invalidRotationSamples") == 0
                            && motion.number("maxCoveredRotationErrorRadians") <= modelIdentityCutoffRadians);
        } finally {
            if (carried >= 0) arrange("stellurgytest entity remove 0 " + carried);
            if (beside >= 0) arrange("stellurgytest entity remove 0 " + beside);
        }
    }

    private Reply craftPoint(double subspaceX, double subspaceY, double subspaceZ) throws Exception {
        Reply reading = Reply.of(Reply.of(read("stellurgytest invoke-static "
                + "dev.stannismod.stellurgy.test.trace.CraftFieldReading serverPoint 0 " + scenarioShipId
                + " " + subspaceX + " " + subspaceY + " " + subspaceZ).raw()).text("returned"));
        scenario().requireArranged("the named craft must map this point: " + reading, reading.bool("pointMapped"));
        return reading;
    }

    /** Opens before relocation so the retained-support interval cannot disappear into a settle. */
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "every known-outside model decision across the transition must be upright; extra ticks cannot erase a bad frame")
    private void observeFieldExit(int body, double x, double y, double z) throws Exception {
        java.util.UUID id = java.util.UUID.fromString(scenarioShipId);
        int[] arguments = {body, (int) (id.getMostSignificantBits() >>> 32), (int) id.getMostSignificantBits(),
                (int) (id.getLeastSignificantBits() >>> 32), (int) id.getLeastSignificantBits()};
        long mark = clientEvents().mark();
        ClientWindow window = ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithCraftField", arguments);
        try {
            clientEvents().awaitRecordWithFields(mark, "remote_model_field_state",
                    "the same body must be visibly inside this field before leaving it",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", scenarioShipId,
                    "fieldKnown", "true", "fieldCovered", "true");
            arrange("stellurgytest entity set-pos 0 " + body + " " + x + " " + y + " " + z)
                    .requireOk("relocate the former crew body onto the measured outside-field world support");
            aimAt(x, y, z);
            clientEvents().awaitRecordWithFields(mark, "remote_model_field_state",
                    "the same body's feet must reach the outside-field world stone",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", scenarioShipId,
                    "fieldKnown", "true", "fieldCovered", "false", "insideRawAabb", "true", "onWorldStone", "true");
            advanceServerAndClient(60);
        } finally {
            window.close();
        }
        Reply summary = Reply.of(Events.lastRecord(clientEvents().since(mark, "remote_model_window")));
        System.out.println("[modelgate] former crew exit " + summary);
        scenario().requireArranged("the rendered transition must exercise the same body's prior field host: " + summary,
                summary.integer("e") == body && scenarioShipId.equals(summary.text("ship"))
                        && summary.integer("knownFieldSamples") == summary.integer("samples")
                        && summary.integer("coveredRotatedSamples") > 0 && summary.integer("outsideFieldSamples") > 0
                        && summary.integer("firstOutsideAfterCoverageGapTicks") >= 0);
        assertTrue("a former crew body must stop rotating with its old craft on every known-outside-field frame: " + summary,
                summary.integer("invalidRotationSamples") == 0 && summary.integer("outsideRotatedSamples") == 0);
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "the reading counts this body's actual model decisions and field premises throughout the interval")
    private Reply observeCraftModel(int body, boolean fieldCovered, boolean worldStone) throws Exception {
        java.util.UUID id = java.util.UUID.fromString(scenarioShipId);
        int[] arguments = {body, (int) (id.getMostSignificantBits() >>> 32), (int) id.getMostSignificantBits(),
                (int) (id.getLeastSignificantBits() >>> 32), (int) id.getLeastSignificantBits()};
        long mark = clientEvents().mark();
        ClientWindow arrival = ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithCraftField", arguments);
        try {
            clientEvents().awaitRecordWithFields(mark, "remote_model_field_state",
                    "this body's client must know its field and raw hull relation before the window",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", scenarioShipId,
                    "fieldKnown", "true", "fieldCovered", String.valueOf(fieldCovered), "insideRawAabb", "true",
                    "onWorldStone", String.valueOf(worldStone));
        } catch (AssertionError missingPremise) {
            System.out.println("[modelgate] premise observations "
                    + clientEvents().since(mark, "remote_model_field_state") + " server=" + serverEntity(body));
            ArrangementFailure.arrangementFailed("this body did not establish the client field/geometry premise: "
                    + missingPremise.getMessage());
        } finally {
            arrival.close();
        }
        mark = clientEvents().mark();
        ClientWindow window = ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithCraftField", arguments);
        try {
            advanceServerAndClient(60);
        } finally {
            window.close();
        }
        Reply summary = Reply.of(Events.lastRecord(clientEvents().since(mark, "remote_model_window")));
        int samples = summary.integer("samples");
        scenario().requireArranged("the entire model window must concern this body's known field and raw AABB: " + summary,
                summary.integer("e") == body && scenarioShipId.equals(summary.text("ship")) && samples > 0
                        && summary.integer("knownFieldSamples") == samples && summary.integer("containedSamples") == samples
                        && summary.integer("coveredFieldSamples") == (fieldCovered ? samples : 0)
                        && summary.integer("worldStoneSamples") == (worldStone ? samples : 0));
        return summary;
    }

    // ---- Leg B (control): the gate must still rotate a body the ship DOES carry ----------------

    @RedWitness(member = "ShipFrameCamera#viewShipQuat",
            at = ": VSIntegration.shipAttitudeForId(view.world, supporting, partialTicks);", replacedBy = ": null;",
            fails = "a body carried by a steeply rolled deck must still be drawn ship-aligned",
            on = "2026-12-08")
    @RedWitness(member = "ShipFrameCamera#modelRotationFor", at = "return axisAngleOf(q);",
            replacedBy = "return new double[]{1.0, 1.0, 0.0, 0.0};",
            fails = "the pushed rotation must be the ship's real attitude, not a token tilt",
            on = "2026-12-08")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "rollShip(ROLL_WINDOW_TICKS);",
            why = "the fixed command dose has before/after pose readings in the roll instrument; steepness is a premise")
    @Wait(shape = Wait.Shape.WINDOW, at = "String legWindow = watchModelGate(subject, 60);",
            why = "the result is the named body's accumulated render decisions across this entire window")
    public void aBodyCarriedByARolledDeckIsStillDrawnShipAligned() throws Exception {
        FixtureSite plot = site();
        final int bx = plot.x, by = plot.y, bz = plot.z;
        double[] ship = buildShip(plot);
        // Put the subject on the deck BEFORE the roll: it rides the deck up with the ship, which is
        // how a crew member gets to a steep deck in play. Spawning onto an already-inverted deck
        // would need a world point that is only derivable through the ship transform.
        int subject = spawnSubjectOnDeck(bx, by, bz);
        rollShip(ROLL_WINDOW_TICKS);

        DeckCapture contact = DeckCapture.byId(c -> read(c).raw(), 0, subject);
        assertTrue("the subject must be CARRIED by the ship for the control to mean anything: " + contact.raw(),
                contact.shipSupportObstacles > 0);
        // "The ship" — this one, and no other. The subject is a mob, so the probe answers on its
        // GATED branch (`canPassengerSteer:false`), where the support count is resolved by
        // containment-first-match and names nobody: `shipSupportObstacles:2` is a number about one of
        // the hulls containing the body with nothing saying which. The containment LIST is what says
        // so, and its size is the half that matters — one entry means the count above is
        // unambiguous, two mean it is a coin toss reading as a clean number either way.
        // Asserted on the ARRAY, not on a rendering of it. The expected side used to be a hand-built
        // `["<id>"]` against `Arrays.toString`, which quotes nothing — so the two sides could not
        // match for any world at all, and the leg reported a containment defect while the reply it
        // printed named exactly the one hull it wanted.
        assertArrayEquals("the hull carrying the subject must be the ship this leg rolled, and it"
                        + " must be the ONLY hull containing it — the support count beside this names"
                        + " no ship at all: " + contact.raw(),
                new String[]{scenarioShipId}, contact.containingShipIds());

        lookAt(ship[0], ship[1], ship[2]);
        Sampling s = awaitRemoteSampling(subject);
        assertTrue("the carried subject was never drawn by the client, so this control proves nothing: "
                        + s.diagnostic + " | client cows=" + safeReportCows(),
                s.drawn);
        String legWindow = watchModelGate(subject, 60);

        long samples = (long) Events.number(legWindow, "samples");
        long rotated = (long) Events.number(legWindow, "rotated");
        System.out.println("[modelgate] legB window :: " + legWindow);
        assertInstrumentFired(legWindow);
        assertTrue("a body carried by a steeply rolled deck must still be drawn ship-aligned: "
                        + rotated + "/" + samples + " decisions pushed a rotation :: " + legWindow,
                rotated == samples);
        assertTrue("the pushed rotation must be the ship's real attitude, not a token tilt :: "
                        + legWindow,
                Events.number(legWindow, "maxDeg") > REAL_ATTITUDE_DEG);
    }

    /** INV-NW-09 needs the real decoded job, receiving handler and world/channel lifecycle. */
    @Pins({"CREW-C17", "INV-NW-09"})
    @Regions(of = "INV-NW-09", value = {"current open connection", "replaced connection", "current closed connection"})
    @Test
    @RedWitness(verdict = "existing host precedes observer history", member = "ShipFrameCamera#fieldHostShipId",
            at = "String previous = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) body).stellurgy$publishedDeckHostShipId();",
            replacedBy = "String previous = null;",
            fails = "a late observer must draw the body along its existing eligible host", on = "2026-12-08")
    @RedWitness(verdict = "new tracking publishes the existing host", member = "DeckHostSync#onStartTracking",
            at = "PacketHandler.sendToPlayer(new PacketDeckHost(body, DeckFrameTick.heldShipId(body)), event.getEntityPlayer());",
            replacedBy = "", fails = "a late observer must draw the body along its existing eligible host", on = "2026-12-08")
    @RedWitness(verdict = "received host reaches the model", member = "PacketDeckHost#executeClient",
            at = "((DeckHeld) body).stellurgy$setPublishedDeckHostShipId(shipUuid == null ? null : shipUuid.toString());",
            replacedBy = "((DeckHeld) body).stellurgy$setPublishedDeckHostShipId(null);",
            fails = "a late observer must draw the body along its existing eligible host", on = "2026-12-08")
    @RedWitness(verdict = "a watching client receives the new host", member = "DeckHostSync#changed",
            at = "PacketHandler.sendToPlayersTrackingEntity(new PacketDeckHost(body, shipId), body);", replacedBy = "",
            fails = "an observing client must follow the new host when the former field returns", on = "2026-12-08")
    @RedWitness(verdict = "a replaced connection cannot publish", member = "BasePacketHandlerClient#onMessage",
            at = "if (needsPlayConnection && (", replacedBy = "if (false && (",
            fails = "a replaced play connection's queued host publication must not write to the new body", on = "2026-12-08")
    @RedWitness(verdict = "a closed current connection cannot publish", member = "BasePacketHandlerClient#onMessage",
            at = "|| !mc.getConnection().getNetworkManager().isChannelOpen()", replacedBy = "",
            fails = "a closed current play connection's queued host publication must not write", on = "2026-12-08")
    @RedWitness(verdict = "an unavailable snapshot cannot supply a rotation", member = "ShipFrameCamera#fieldHostShipId",
            at = "if (!snapshot.isPresent()) return null;",
            replacedBy = "if (!snapshot.isPresent()) return ((dev.stannismod.stellurgy.integration.vs.DeckHeld) body).stellurgy$publishedDeckHostShipId();",
            fails = "unavailable host data must preserve ownership without choosing an unverified model host", on = "2026-12-08")
    @RedWitness(verdict = "an unloaded published host cannot be replaced by its peer", member = "ShipFrameCamera#fieldHostShipId",
            at = "if (previous != null && !loaded.containsKey(previous)) return null;",
            replacedBy = "if (previous != null && !loaded.containsKey(previous)) previous = null;",
            fails = "unavailable host data must preserve ownership without choosing an unverified model host", on = "2026-12-08")
    @RedWitness(verdict = "unknown coverage is not a field exit", member = "ShipFrameCamera#fieldHostShipId",
            at = "if (!coverage.isPresent()) return null;",
            replacedBy = "if (!coverage.isPresent()) coverage = java.util.Optional.of(false);",
            fails = "unavailable host data must preserve ownership without choosing an unverified model host", on = "2026-12-08")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(120);",
            why = "a fixed dose lets the peer's real attitude controller produce a distinguishable roll; the resulting angle is a premise")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "both field windows observe the same body's actual render decisions for three seconds after its first observation")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (String outage : new String[]{",
            why = "a fixed set of three provider gaps each has its complete per-call window followed by a separate recovery window; no reading changes the loop bound")
    @Wait(shape = Wait.Shape.STIMULUS, at = "while (passesUsed < PEER_SEATING_PASSES) {",
            why = "each pass is one measured seating of the parked peer, its dose how long the write's adoption and"
                    + " the host-held body's own settle are given before the read that shapes the next; no record"
                    + " publishes either's end, so the loop's goal exit is the measured seat error, every pass that"
                    + " continues steers the next teleport by what it read, and the pass count is only the window"
                    + " bounding an error that does not converge")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(PEER_PARK_HOLD_TICKS);",
            why = "the parking handbrake's hold window: the peer sits parked at its aimed seat while its live"
                    + " flight computer ticks beside it, and the physics clock read after it must equal the one"
                    + " read before it - the window's two reads ARE the assertion, naming both ends")
    public void aLateObserverDrawsAnOverlappingBodyAlongTheHostThatAlreadyHoldsIt() throws Exception {
        Events server = serverEvents(), client = clientEvents();
        FixtureSite firstSite = site();
        // Separate the two assembly volumes, including their required empty halos.
        int assemblySeparation = FixtureSite.PAD + 2 * 2 + 1;
        FixtureSite secondSite = plot().siteAt(Plot.FIXTURE_INSET + assemblySeparation, Plot.FIXTURE_INSET);
        String first = assembleModelHost(firstSite), second = assembleModelHost(secondSite);
        // Either initial owner is legal. Choose the later-sorting host BEFORE this body exists;
        // a fresh observer's lexical guess must disagree with the body's actual earlier history.
        String host = first.compareTo(second) > 0 ? first : second;
        String peer = first.compareTo(second) > 0 ? second : first;
        PilotSeat hostSeat = PilotSeat.byId(c -> read(c).raw(), 0, host).requireFound("the original host's deck");
        PilotSeat peerSeat = PilotSeat.byId(c -> read(c).raw(), 0, peer).requireFound("the later field's deck");
        ShipInfo hostPose = ShipInfo.byId(c -> read(c).raw(), 0, host);
        arrange("stellurgytest vs teleport-ship-by-id 0 " + host + " " + hostPose.x + " "
                + (hostPose.y + 20) + " " + hostPose.z).requireOk("lift the original deck clear of the assembly pad");
        double halfRoll = Math.toRadians(30) / 2;
        scenario().requireArranged("the peer must accept a real roll command",
                arrange("stellurgytest vs force-vel-pose-by-id 0 " + peer + " 0 0 0 "
                        + Math.cos(halfRoll) + " 0 0 " + Math.sin(halfRoll)).bool("commanded"));
        advanceServerAndClient(120);
        ShipInfo peerPose = ShipInfo.byId(c -> read(c).raw(), 0, peer);
        scenario().requireArranged("the two hosts must have visibly distinct attitudes",
                2 * Math.acos(Math.min(1, Math.abs(peerPose.qw))) > Math.toRadians(10));
        // PARK THE PEER FOR ITS APPROACH — and the parking must hold WITH the computer alive. The
        // approach teleport parks a craft (physics off, parking handbrake set), and the computer's
        // unmanned tick must respect that handbrake: until ShipData.parked existed, the computer's
        // every-tick enable was unconditional ("a hull with a flight computer is a craft that
        // should obey gravity") and un-parked this peer within a tick of every approach teleport,
        // so its coasting hull was what the seating below measured instead of the approach's own
        // aim — measured sinking 0.01-0.08 blocks a tick and wobbling ±1-4 through the host's
        // field, until one correction drove the hull into the host deck and the contact solver
        // ejected the pair at 8.5 blocks a tick (solo 2026-12-19: seatError 510 after 12 passes;
        // the same seam lifted a parked deck +0.856 in the straddle family). This scenario used
        // to break the peer's computer to make the parking hold; the handbrake makes that
        // unnecessary, and the flag census after the seating loop pins the law where the
        // workaround used to patch it. The computer must be intact and named, because a peer
        // without one would make that pin vacuous.
        scenario().requireArranged("the peer's seat must name its linked flight computer: " + peerSeat,
                peerSeat.hasAfc);
        Reply landing = modelHostPoint(host, hostSeat.seatX + 1.5, hostSeat.seatY + 0.1, hostSeat.seatZ + 1.5);
        // Vanilla living-entity tracking reaches far less than these 600 blocks. The body is born
        // only after the observer has really left, so no earlier render can seed his host choice.
        long away = client.mark();
        arrange("tp @a " + (landing.number("worldX") + 600) + " " + landing.number("worldY")
                + " " + (landing.number("worldZ") + 600) + " 0 0");
        awaitClientPlacedNear(away, landing.number("worldX") + 600, landing.number("worldZ") + 600,
                "the observer must be outside tracking before the body is born");
        int body = -1;
        int bodyChunkX = ((int) Math.floor(landing.number("worldX"))) >> 4;
        int bodyChunkZ = ((int) Math.floor(landing.number("worldZ"))) >> 4;
        ClientWindow hostWindow = null, peerWindow = null;
        try {
            arrange("stellurgytest chunk forceload 0 " + bodyChunkX + " " + bodyChunkZ)
                    .requireOk("keep this body's actual world chunk ticking while its observer is away");
            long birth = server.markInstrumented();
            Reply born = arrange("stellurgytest vs drop-living 0 minecraft:armor_stand "
                    + landing.number("worldX") + " " + landing.number("worldY") + " " + landing.number("worldZ"));
            body = born.integer("entityId");
            server.awaitRecordWithFields(birth, "deck_entered", "the original deck must take this body first",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", host);
            server.awaitRecordWithFields(birth, "deck_contact", "the original deck must support the body",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body));
            Reply standing = read("stellurgytest vs player-ship-data 0 " + body + " " + host + " " + peer);
            scenario().requireArranged("the original episode must exist before the peer approaches: " + standing,
                    host.equals(standing.text("deckHeldBy")) && standing.bool("chunkForced") && standing.bool("updateAreaLoaded"));
            Reply peerEdge = modelHostPoint(peer, peerSeat.seatX - 2, peerSeat.seatY, peerSeat.seatZ + 1.5);
            peerPose = ShipInfo.byId(c -> read(c).raw(), 0, peer);
            // The seat the approach must land the body in, read before anything moves. The two
            // frames below are one snapshot of the peer's transform, and their difference is
            // exactly the rotation that carries the hull's 1.75-block approach offset into the
            // peer's frame, with no quaternion arithmetic of the test's own.
            Reply bodyFrame = read("stellurgytest vs to-ship 0 id " + peer + " " + standing.number("playerX")
                    + " " + standing.number("playerY") + " " + standing.number("playerZ"));
            Reply approachFrame = read("stellurgytest vs to-ship 0 id " + peer + " "
                    + (standing.number("playerX") + 1.75) + " " + standing.number("playerY")
                    + " " + standing.number("playerZ"));
            scenario().requireArranged("the peer must map the held body and its approach offset: "
                    + bodyFrame + " / " + approachFrame, bodyFrame.bool("ok") && approachFrame.bool("ok"));
            double seatX = peerSeat.seatX - 2 - (approachFrame.number("subX") - bodyFrame.number("subX"));
            double seatY = peerSeat.seatY - (approachFrame.number("subY") - bodyFrame.number("subY"));
            double seatZ = peerSeat.seatZ + 1.5 - (approachFrame.number("subZ") - bodyFrame.number("subZ"));
            // The original floor ends 1.5 blocks beyond these feet. Put the tilted floor's near
            // upper edge 1.75 away: a 0.25 hull gap, while the feet lie inside its two-block field.
            double aimX = peerPose.x + standing.number("playerX") + 1.75 - peerEdge.number("worldX");
            double aimY = peerPose.y + standing.number("playerY") - peerEdge.number("worldY");
            double aimZ = peerPose.z + standing.number("playerZ") - peerEdge.number("worldZ");
            long seatingMark = server.mark();
            arrange("stellurgytest vs teleport-ship-by-id 0 " + peer + " " + aimX + " " + aimY + " " + aimZ)
                    .requireOk("bring only the peer's field to the already-held body");
            System.out.println("[seating] target seat " + seatX + "," + seatY + "," + seatZ
                    + " initial aim " + aimX + "," + aimY + "," + aimZ);
            // The teleport writes its destination exactly, and the parking handbrake holds that
            // write against the peer's live computer: the game tick adopts it into the physics pose
            // whether the craft is parked or not, and nothing steps the craft again. What a
            // pass can still find off the seat is the aim's own arithmetic — the reads that
            // computed it were sampled before the write — and the host-held body's own settle
            // on its deck, neither of which any record announces. So the approach is
            // seated by measured passes: each pass runs out its dose, reads where
            // the body actually sits in the peer's frame, and when that is off the seat, re-aims
            // the teleport by the world displacement that closes the local error. That displacement
            // is the body's distance to the seat mapped through the transform as it now stands --
            // the same map whose round trip gave the seat above -- so an offset that repeats every
            // teleport cancels in one pass, and one that discharged only on the first pass is gone
            // by the next. The loop EXITS BY THAT MEASUREMENT: the pass count is only the window a
            // non-converging error may consume before the gate below fails, not the control -- a
            // fixed count that always runs is a machine-speed budget in disguise, and was measured
            // as one (solo 2026-12-19: the aim converges on the first pass at 8.7e-7; census
            // 2026-12-18: 1.25 still held after the four passes the loop once ran unconditionally
            // -- that error was the un-parked hull's wobble, which the broken computer above
            // removes, not a slow settle).
            double seatError = Double.NaN;
            int passesUsed = 0;
            while (passesUsed < PEER_SEATING_PASSES) {
                advanceServerAndClient(PEER_SETTLE_TICKS);
                Reply seated = read("stellurgytest vs player-ship-data 0 " + body + " " + peer);
                scenario().requireArranged("the approaching peer must keep resolving the held body: " + seated,
                        seated.bool("shipResolved") && host.equals(seated.text("deckHeldBy")));
                double errX = seated.number("bodyShipFrameX") - seatX;
                double errY = seated.number("bodyShipFrameY") - seatY;
                double errZ = seated.number("bodyShipFrameZ") - seatZ;
                seatError = Math.sqrt(errX * errX + errY * errY + errZ * errZ);
                passesUsed++;
                // The goal exit is taken in the BODY, so the only pass that comes round to the
                // header is one that has re-seated the peer — a steering ARRANGE whose aim the
                // read above computed. A pass that exits here sent no input, and never comes round.
                if (seatError <= PEER_SEATING_TOLERANCE) {
                    break;
                }
                Reply mappedSeat = read("stellurgytest vs to-world 0 id " + peer + " " + seatX + " "
                        + seatY + " " + seatZ);
                scenario().requireArranged("the approaching peer must map the aimed seat: " + mappedSeat,
                        mappedSeat.bool("ok"));
                System.out.println("[seating] pass " + passesUsed + " frameErr " + errX + "," + errY + "," + errZ
                        + " bodyWorld " + seated.number("playerX") + "," + seated.number("playerY")
                        + "," + seated.number("playerZ") + " seatWorld " + mappedSeat.number("worldX")
                        + "," + mappedSeat.number("worldY") + "," + mappedSeat.number("worldZ"));
                aimX += seated.number("playerX") - mappedSeat.number("worldX");
                aimY += seated.number("playerY") - mappedSeat.number("worldY");
                aimZ += seated.number("playerZ") - mappedSeat.number("worldZ");
                arrange("stellurgytest vs teleport-ship-by-id 0 " + peer + " " + aimX + " " + aimY + " " + aimZ)
                        .requireOk("re-seat the peer's settled field onto the measured body");
            }
            // THE LAW the broken-computer workaround this scenario once carried used to enforce by
            // demolition: a craft someone deliberately parked STAYS parked while its flight
            // computer ticks beside it. Two independent reads. The flag census reads the setter's
            // own transitions since the first approach teleport — for this peer the writes there
            // are the approach's parks (to:false; the loop's later re-seats write the same value
            // and record nothing), and the un-park this law forbids would appear as to:true one
            // tick after a park, which is the measured red (#1107's ejection, the straddle
            // family's +0.856 rise). The steps read then shows the same hold as a clock: the
            // controller step counter the parked craft's computer must leave standing.
            String flagCensus = server.since(seatingMark, "ship_physics_flag");
            int parkWrites = 0;
            boolean anyUnpark = false;
            for (String record : Events.recordsWhereAll(flagCensus, "vsShip", peer)) {
                if ("true".equals(Events.text(record, "to"))) {
                    anyUnpark = true;
                } else {
                    parkWrites++;
                }
            }
            scenario().requireArranged("the approach's park must be the only flag write this peer"
                    + " sees while its computer ticks (flag census: " + Events.tail(flagCensus, 5) + ")",
                    parkWrites > 0 && !anyUnpark);
            Reply stepsAtPark = read("stellurgytest vs physics-steps-by-id 0 " + peer);
            advanceServerAndClient(PEER_PARK_HOLD_TICKS);
            Reply stepsStill = read("stellurgytest vs physics-steps-by-id 0 " + peer);
            scenario().requireArranged("the parked peer's physics clock must stand still through"
                    + " the hold window (" + stepsAtPark + " then " + stepsStill + ")",
                    stepsAtPark.bool("afcResolved") && stepsStill.bool("afcResolved")
                            && stepsStill.number("tick") == stepsAtPark.number("tick"));
            // The settle diagnosis, printed in the passing path the way the lift log prints its own:
            // the physics thread's adoption of each written pose (carrying the two centres that
            // adoption sat between), every centre re-anchor the solver then performed, and the
            // solver's own pose at the first steps after each adoption — the arithmetic that says
            // whether a settle off the written pose is the centre re-parameterisation (a pos-only
            // shift) or a real pose change.
            System.out.println("[seating] adoptions: " + server.since(seatingMark, "physics_teleport_adopted"));
            System.out.println("[seating] reanchors: " + server.since(seatingMark, "physics_com_reanchored"));
            System.out.println("[seating] step poses: " + server.since(seatingMark, "physics_step_pose"));
            ShipInfo settledPeer = ShipInfo.byId(c -> read(c).raw(), 0, peer);
            System.out.println("[seating] settled peer " + settledPeer.x + "," + settledPeer.y + ","
                    + settledPeer.z + " against final aim " + aimX + "," + aimY + "," + aimZ
                    + ", seatError " + seatError + " after " + passesUsed + " passes");
            Reply settledField = Reply.of(Reply.of(read("stellurgytest invoke-static "
                    + "dev.stannismod.stellurgy.test.trace.CraftFieldReading serverPoint 0 " + peer
                    + " " + seatX + " " + seatY + " " + seatZ).raw()).text("returned"));
            scenario().requireArranged("the peer's settled field must hold the held body at its aimed seat: "
                    + settledField + " (seat error " + seatError + " after " + passesUsed + " measured passes)",
                    seatError <= PEER_SEATING_TOLERANCE && settledField.bool("pointMapped")
                            && settledField.bool("fieldKnown") && settledField.bool("fieldCovered"));
            hostWindow = openModelField(body, host);
            peerWindow = openModelField(body, peer);
            int cameraX = (int) Math.floor(standing.number("playerX"));
            int cameraY = (int) Math.floor(standing.number("playerY")) + 3;
            int cameraZ = (int) Math.floor(standing.number("playerZ")) + 10;
            arrange("stellurgytest place 0 " + cameraX + " " + (cameraY - 1) + " " + cameraZ + " minecraft:stone")
                    .requireOk("support the camera beyond both hulls");
            long arrivals = client.mark();
            arrange("tp @a " + (cameraX + 0.5) + " " + cameraY + " " + (cameraZ + 0.5) + " 0 0");
            awaitClientPlacedNear(arrivals, cameraX + 0.5, cameraZ + 0.5,
                    "the observer must arrive looking away from the body");
            client.awaitRecordWithFields(arrivals, "entity_joined_world", "the original body must enter this client's world",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body));
            // A position packet can arrive before the support chunk: re-seat only after the client
            // actually has the floor, and remove the arriving observer's horizontal momentum too.
            client.awaitRecordWithFields(arrivals, "chunk_data_applied", "the observer's support chunk must really reach the client",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "cx", String.valueOf(cameraX >> 4), "cz", String.valueOf(cameraZ >> 4));
            Reply cameraFloor = Reply.of(bot().blockState(cameraX, cameraY - 1, cameraZ).toString());
            scenario().requireArranged("the client must actually hold the observer's stone support: " + cameraFloor,
                    "minecraft:stone".equals(cameraFloor.text("block")) && !cameraFloor.bool("chunkEmpty"));
            int observer = read("stellurgytest vs player-ship-data").integer("entityId");
            long stopped = client.mark();
            arrange("stellurgytest entity set-motion 0 " + observer + " 0 0 0").requireOk("stop this observer through the ordinary velocity packet");
            client.awaitRecordWithFields(stopped, "client_entity_velocity_applied", "the observer must receive the actual zero-velocity packet",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(observer),
                    "velocityX8000ths", "0", "velocityY8000ths", "0", "velocityZ8000ths", "0");
            long reseated = client.mark();
            arrange("tp @a " + (cameraX + 0.5) + " " + cameraY + " " + (cameraZ + 0.5) + " 0 0");
            awaitClientPlacedNear(reseated, cameraX + 0.5, cameraZ + 0.5, "re-seat the observer on its now-known support");
            double[] cameraStart = clientPos();
            scenario().requireArranged("the observer must start on the addressed support, not below its floor",
                    cameraStart[0] == cameraX + 0.5 && cameraStart[1] == cameraY && cameraStart[2] == cameraZ + 0.5);
            Reply knownHost = inspectModelField(hostWindow), knownPeer = inspectModelField(peerWindow);
            scenario().requireArranged("both fields must be known before this client's FIRST model decision: "
                            + knownHost + " / " + knownPeer,
                    knownHost.bool("fieldKnown") && knownHost.bool("fieldCovered")
                            && knownPeer.bool("fieldKnown") && knownPeer.bool("fieldCovered")
                            && knownHost.integer("renderSamplesSoFar") == 0 && knownPeer.integer("renderSamplesSoFar") == 0);
            long observed = server.markInstrumented(), models = client.mark();
            aimAt(standing.number("playerX"), standing.number("playerY"), standing.number("playerZ"));
            client.awaitRecordWithFields(models, "remote_model_first_sample", "the late observer must actually draw the body",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body));
            advanceServerAndClient(60);
            double[] cameraEnd = clientPos();
            for (int axis = 0; axis < 3; axis++) {
                scenario().requireArranged("the observer must remain on its support throughout the model window: "
                                + java.util.Arrays.toString(cameraStart) + " -> " + java.util.Arrays.toString(cameraEnd),
                        Math.abs(cameraEnd[axis] - cameraStart[axis]) <= Math.ulp(Math.max(Math.abs(cameraEnd[axis]), Math.abs(cameraStart[axis]))));
            }
            hostWindow.close();
            peerWindow.close();
            String summaries = client.since(models, "remote_model_window");
            java.util.List<String> hostRecords = Events.recordsWhere(summaries, "ship", host);
            java.util.List<String> peerRecords = Events.recordsWhere(summaries, "ship", peer);
            scenario().requireArranged("both addressed windows must produce their own summary: " + summaries,
                    hostRecords.size() == 1 && peerRecords.size() == 1);
            Reply hostModel = Reply.of(hostRecords.get(0)), peerModel = Reply.of(peerRecords.get(0));
            System.out.println("[modelgate] late observer host=" + hostModel + " peer=" + peerModel);
            int samples = hostModel.integer("samples");
            // Both windows had zero samples before the look. The peer closes second, so its
            // complete coverage contains the host window; separate RPCs need not end on one frame.
            scenario().requireArranged("every observed frame must have both actual fields and poses: " + summaries,
                    samples > 0 && peerModel.integer("samples") >= samples
                            && hostModel.integer("coveredPoseSamples") == samples
                            && peerModel.integer("coveredPoseSamples") == peerModel.integer("samples"));
            java.util.List<String> updates = Events.recordsWhere(server.since(observed, "deck_carry"), "e", String.valueOf(body));
            scenario().requireArranged("the server must keep resolving this body's existing episode", !updates.isEmpty());
            for (String update : updates) {
                scenario().requireArranged("the model comparison requires the same original server host at every update: " + update,
                        host.equals(Events.text(update, "ship")));
            }
            // The model gate omits rotations below 1e-4 radians as identity; a different tilted
            // host exceeds that same boundary by design rather than by an empirical tolerance.
            assertTrue("a late observer must draw the body along its existing eligible host: " + hostModel,
                    hostModel.integer("invalidRotationSamples") == 0
                            && hostModel.number("maxCoveredRotationErrorRadians") <= 1.0E-4);

            ShipInfo formerPose = ShipInfo.byId(c -> read(c).raw(), 0, host);
            System.out.println("[modelgate] before host withdrawal observer=" + bot().reportState()
                    + " body=" + read("stellurgytest vs player-ship-data 0 " + body + " " + host));
            arrange("stellurgytest vs teleport-ship-by-id 0 " + host + " " + (formerPose.x - assemblySeparation)
                    + " " + formerPose.y + " " + formerPose.z).requireOk("withdraw the former host's field");
            Reply nextDeck = modelHostPoint(peer, peerSeat.seatX - 1.5, peerSeat.seatY + 0.1, peerSeat.seatZ + 1.5);
            long changed = server.markInstrumented();
            arrange("stellurgytest entity set-pos 0 " + body + " " + nextDeck.number("worldX")
                    + " " + nextDeck.number("worldY") + " " + nextDeck.number("worldZ"))
                    .requireOk("put the same body over the peer's support while the former field is absent");
            server.awaitRecordWithFields(changed, "deck_entered", "the peer must become this body's actual new host",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", peer);
            server.awaitRecordWithFields(changed, "deck_contact", "the new deck must actually support the body",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body));
            Reply nextState = read("stellurgytest vs player-ship-data 0 " + body + " " + peer);
            scenario().requireArranged("the new host must be an actual server episode: " + nextState,
                    peer.equals(nextState.text("deckHeldBy")));
            System.out.println("[modelgate] new host arrangement observer=" + bot().reportState() + " body=" + nextState);
            aimAt(nextState.number("playerX"), nextState.number("playerY"), nextState.number("playerZ"));
            awaitModelFields(body, peer, host, false);
            arrange("stellurgytest vs teleport-ship-by-id 0 " + host + " " + formerPose.x + " "
                    + formerPose.y + " " + formerPose.z).requireOk("return the former field after the new episode exists");
            Reply changedModel = observeOverlappingModel(body, peer, host);
            System.out.println("[modelgate] observed host change " + changedModel);
            Reply retained = read("stellurgytest vs player-ship-data 0 " + body + " " + peer);
            scenario().requireArranged("the returning field must leave the actual new episode intact: " + retained,
                    peer.equals(retained.text("deckHeldBy")));
            assertTrue("an observing client must follow the new host when the former field returns: " + changedModel,
                    changedModel.integer("invalidRotationSamples") == 0
                            && changedModel.number("maxCoveredRotationErrorRadians") <= 1.0E-4);

            for (String outage : new String[]{"hideCandidateSnapshot", "hideHostPhysics", "hideHostChunks"}) {
                observeMissingHostData(body, peer, host, outage);
                Reply recovered = observeOverlappingModel(body, peer, host);
                System.out.println("[modelgate] recovered after " + outage + " " + recovered);
                assertTrue("returning data must restore the same eligible host after " + outage + ": " + recovered,
                        recovered.integer("invalidRotationSamples") == 0
                                && recovered.number("maxCoveredRotationErrorRadians") <= 1.0E-4);
            }

            ClientWindow oldConnection = retainHostPublication(body, cameraX + 0.5, cameraY, cameraZ + 0.5);
            try {
                long rejoined = client.mark();
                bot().reconnect();
                bot().waitForWorld();
                client.awaitRecordWithFields(rejoined, "play_host_packet_applied", "the new connection must really publish this body's current host",
                        SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", peer,
                        "sameConnection", "false", "sameWorld", "false", "releasing", "false");
                long release = client.mark();
                oldConnection.call("release");
                Reply retiredJob = Reply.of(Events.lastRecord(client.since(release, "play_host_task_completed")));
                System.out.println("[modelgate] replaced connection " + retiredJob);
                scenario().requireArranged("the actual old job must finish after real connection and world replacement: " + retiredJob,
                        retiredJob.integer("e") == body && retiredJob.integer("jobs") == 1
                                && !retiredJob.bool("sameConnection") && !retiredJob.bool("sameWorld")
                                && !retiredJob.bool("connectionOpen") && retiredJob.bool("worldPresent")
                                && retiredJob.integer("freshWrites") > 0);
                assertTrue("a replaced play connection's queued host publication must not write to the new body: " + retiredJob,
                        retiredJob.integer("writes") == 0 && retiredJob.integer("errors") == 0);
            } finally {
                oldConnection.close();
            }

            ClientWindow closingConnection = retainHostPublication(body, cameraX + 0.5, cameraY, cameraZ + 0.5);
            boolean leftConnection = false;
            try {
                // This link deliberately crosses the main menu; the client's menu clock must run.
                Events menuClient = ClientEvents.of(bot(), GameTicks.serverAndClient(serverClient(),
                        GameTicks.server(), bot()::waitTicks), new EvictionReports());
                long closed = menuClient.mark();
                closingConnection.call("releaseOnDisconnect");
                bot().disconnect();
                leftConnection = true;
                Reply closedJob = Reply.of(menuClient.awaitRecordWithFields(closed, "play_host_task_completed",
                        "the real disconnect must release its queued job before removing the old world",
                        SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body)));
                System.out.println("[modelgate] closed current connection " + closedJob);
                scenario().requireArranged("the closed channel must still be the current handler with its original world present: " + closedJob,
                        closedJob.integer("jobs") == 1 && closedJob.bool("sameConnection") && closedJob.bool("sameWorld")
                                && closedJob.bool("worldPresent") && !closedJob.bool("connectionOpen"));
                assertTrue("a closed current play connection's queued host publication must not write: " + closedJob,
                        closedJob.integer("writes") == 0 && closedJob.integer("errors") == 0);
            } finally {
                if (leftConnection) {
                    bot().connect();
                    bot().waitForWorld();
                }
                closingConnection.close();
            }
        } finally {
            if (hostWindow != null) hostWindow.close();
            if (peerWindow != null) peerWindow.close();
            if (body >= 0) arrange("stellurgytest entity remove 0 " + body);
            arrange("stellurgytest chunk release 0 " + bodyChunkX + " " + bodyChunkZ);
        }
    }

    private String assembleModelHost(FixtureSite site) throws Exception {
        Events server = serverEvents();
        long mark = server.markInstrumented();
        ShipAssembly assembly = ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), server,
                VARIANT, 2, 12, "one independently assembled field host");
        String ship = ShipIdentity.nameFromAssembly(assembly.reply);
        disposeOfShipAtEnd(ship);
        scenario().requireArranged("the field host must be a craft: " + assembly, assembly.madeNoRocket());
        ShipBirth.ofPress(server, mark, 0, assembly.builderPos, assembly.reply, SUBJECT_ARRIVAL_BUDGET_TICKS,
                "the independently assembled host").awaitUsable(c -> read(c).raw(), server, SUBJECT_ARRIVAL_BUDGET_TICKS);
        return ship;
    }

    private Reply modelHostPoint(String ship, double x, double y, double z) throws Exception {
        return read("stellurgytest vs to-world 0 id " + ship + " " + x + " " + y + " " + z)
                .requireOk("map the named host's actual deck point");
    }

    private ClientWindow openOverlappingModel(int body, String host, String peer) throws Exception {
        java.util.UUID h = java.util.UUID.fromString(host), p = java.util.UUID.fromString(peer);
        return ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithTwoCraftFields", body,
                (int) (h.getMostSignificantBits() >>> 32), (int) h.getMostSignificantBits(),
                (int) (h.getLeastSignificantBits() >>> 32), (int) h.getLeastSignificantBits(),
                (int) (p.getMostSignificantBits() >>> 32), (int) p.getMostSignificantBits(),
                (int) (p.getLeastSignificantBits() >>> 32), (int) p.getLeastSignificantBits());
    }

    private ClientWindow retainHostPublication(int body, double cameraX, double cameraY, double cameraZ) throws Exception {
        Events client = clientEvents();
        ClientWindow window = ClientWindow.openWithFactory(bot(),
                "dev.stannismod.stellurgy.test.trace.PlayConnectionPacketWindow", "openForBody", body);
        try {
            long left = client.mark();
            arrange("tp @a " + (cameraX + 600) + " " + cameraY + " " + (cameraZ + 600) + " 0 0");
            awaitClientPlacedNear(left, cameraX + 600, cameraZ + 600, "leave tracking to request a new ordinary observation");
            long returned = client.mark();
            arrange("tp @a " + cameraX + " " + cameraY + " " + cameraZ + " 0 0");
            awaitClientPlacedNear(returned, cameraX, cameraZ, "return on the same play connection");
            client.awaitRecordWithFields(returned, "play_host_task_held", "the actual new tracking publication must be retained",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body));
            return window;
        } catch (Exception | AssertionError failure) {
            window.close();
            throw failure;
        }
    }

    private void awaitModelFields(int body, String host, String peer, boolean peerCovered) throws Exception {
        Events client = clientEvents();
        long mark = client.mark();
        ClientWindow arrival = openOverlappingModel(body, host, peer);
        try {
            client.awaitRecordWithFields(mark, "remote_model_field_state", "the body's current host field must reach the client",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", host, "fieldKnown", "true", "fieldCovered", "true");
            client.awaitRecordWithFields(mark, "remote_model_peer_field_state", "the peer field's actual spatial state must reach the client",
                    SUBJECT_ARRIVAL_BUDGET_TICKS, "e", String.valueOf(body), "ship", peer,
                    "fieldKnown", "true", "fieldCovered", String.valueOf(peerCovered));
        } finally {
            arrival.close();
            System.out.println("[modelgate] field arrival " + Events.lastRecord(client.since(mark, "remote_model_window")));
        }
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "the new model host is compared with its actual displayed orientation on every frame across three world seconds")
    private Reply observeOverlappingModel(int body, String host, String peer) throws Exception {
        awaitModelFields(body, host, peer, true);
        long mark = clientEvents().mark();
        ClientWindow window = openOverlappingModel(body, host, peer);
        try {
            advanceServerAndClient(60);
        } finally {
            window.close();
        }
        Reply reading = Reply.of(Events.lastRecord(clientEvents().since(mark, "remote_model_window")));
        int samples = reading.integer("samples");
        scenario().requireArranged("the same frames must have both known covering fields and the new host's pose: " + reading,
                reading.integer("e") == body && host.equals(reading.text("ship")) && peer.equals(reading.text("peerShip"))
                        && samples > 0 && reading.integer("coveredPoseSamples") == samples
                        && reading.integer("peerKnownFieldSamples") == samples && reading.integer("peerCoveredFieldSamples") == samples);
        return reading;
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "each actual model call is judged while its host data is withheld for three seconds; an endpoint cannot expose a temporary peer selection")
    private void observeMissingHostData(int body, String host, String peer, String outage) throws Exception {
        awaitModelFields(body, host, peer, true);
        java.util.UUID id = java.util.UUID.fromString(peer);
        long mark = clientEvents().mark();
        ClientWindow window = ClientWindow.openWithFactory(bot(),
                "dev.stannismod.stellurgy.test.trace.FieldHostDataWindow", "openForBodyWithPeer", body,
                (int) (id.getMostSignificantBits() >>> 32), (int) id.getMostSignificantBits(),
                (int) (id.getLeastSignificantBits() >>> 32), (int) id.getLeastSignificantBits());
        try {
            window.call(outage);
            advanceServerAndClient(60);
        } finally {
            window.close();
        }
        Reply reading = Reply.of(Events.lastRecord(clientEvents().since(mark, "field_host_data_window")));
        System.out.println("[modelgate] data gap " + outage + " " + reading);
        int samples = reading.integer("samples");
        scenario().requireArranged("every data-gap model decision must encounter the outage and two real underlying fields: " + reading,
                reading.integer("e") == body && host.equals(reading.text("ship")) && peer.equals(reading.text("peerShip"))
                        && samples > 0 && reading.integer("injectedSamples") == samples
                        && reading.integer("underlyingOverlapSamples") == samples && !reading.bool("unfinished"));
        assertTrue("unavailable host data must preserve ownership without choosing an unverified model host: " + outage + " " + reading,
                reading.integer("publishedHostSamples") == samples
                        && reading.integer("selectedSamples") == 0 && reading.integer("rotatedSamples") == 0);
    }

    private ClientWindow openModelField(int body, String ship) throws Exception {
        java.util.UUID id = java.util.UUID.fromString(ship);
        return ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithCraftField", body,
                (int) (id.getMostSignificantBits() >>> 32), (int) id.getMostSignificantBits(),
                (int) (id.getLeastSignificantBits() >>> 32), (int) id.getLeastSignificantBits());
    }

    private Reply inspectModelField(ClientWindow window) throws Exception {
        long mark = clientEvents().mark();
        window.call("inspectField");
        return Reply.of(Events.lastRecord(clientEvents().since(mark, "remote_model_field_inspection")));
    }

    // ---- helpers ---------------------------------------------------------------------------

    /** The outcome of {@link #awaitRemoteSampling}: whether the client actually DREW the staged subject
     *  (the model-rotation hook sampled a remote body), and — when it did not — a self-classifying
     *  diagnostic naming which render stage was dead so a caller need not hypothesise. */
    private static final class Sampling {
        final boolean drawn;
        final String diagnostic;

        Sampling(boolean drawn, String diagnostic) {
            this.drawn = drawn;
            this.diagnostic = diagnostic;
        }
    }

    /** PRECONDITION gate: wait until the model-rotation hook is actually SAMPLING the staged remote
     *  body, so the measurement window that follows opens on a subject the client is already drawing.
     *  Under shared-harness load the subject's first rendered frame can lag the look, and a window
     *  opened before that reads zero samples on a client that draws models perfectly well.
     *
     *  <p>Returns {@link Sampling#drawn}=false rather than asserting, so the caller can RE-STAGE at a
     *  fresh spot (a world body inside a ship box is intermittently not drawn under load).
     *  When it returns false the diagnostic classifies the miss over the awaited window from the two
     *  render-stage controls — {@code cameraHookCalls} (frames) and the window's own {@code calls}
     *  (every living model, player included) — so a red run names its own failure stage:
     *  frames==0 → the draw stage is dead; frames&gt;0,models==0 → frames ran but no living model was
     *  drawn (applyRotations unreached); frames&gt;0,models&gt;0 → models ARE drawn but this subject is
     *  not (culled / absent from the render list).
     *
     *  <p>Only the precondition is awaited — the measurement window the caller opens afterwards stays
     *  a FIXED wait, deliberately. What is awaited here (the window's first remote sample) is NOT what
     *  either leg asserts on: its {@code rotated} is, read from that later window. Ending it
     *  early on a samples predicate would move what the assertion sees — leg A's {@code rotated == 0}
     *  gets easier the fewer samples it saw, and leg B's {@code rotated > 0} can exit before the first
     *  ROTATED frame lands. That is exactly the case in which the fixed wait must stay.</p> */
    private Sampling awaitRemoteSampling(int subjectId) throws Exception {
        // First THIS subject must have ARRIVED on this side. Both legs spawn it and only then move
        // the camera, and a teleport re-streams chunks AND entities - so the body reaches the client
        // after a race a fixed wait wins only sometimes.
        //
        // The gate asks for the SUBJECT BY ID. It used to ask whether the client's total loaded-entity
        // count was > 1, and in a shared client that predicate cannot fail: measured, the count sat at
        // 94-98 while the client held no cow at all, so the gate passed every time and the miss was
        // then re-diagnosed downstream as a render cull. Entity ids are assigned server-side and
        // repeated verbatim in the spawn packet, so the id is one address on both sides.
        //
        // It now waits for the ARRIVAL ITSELF - the client's own record of the body joining its world,
        // since a mark taken before the spawn - rather than sampling a list of what the client is
        // currently holding. The difference is the one this class paid a month for: a snapshot poll
        // cannot tell "it never arrived" from "it arrived and was gone again before I looked", and
        // those are different bugs. The record survives the removal; the snapshot did not.
        String arrivals;
        try {
            arrivals = clientEvents().awaitMatching(subjectSpawnMark, "entity_joined_world",
                    seen -> Events.countRecords(seen, "e", String.valueOf(subjectId)) > 0,
                    "naming the subject " + subjectId,
                    "the staged subject must reach the CLIENT world before its drawing is watched",
                    SUBJECT_ARRIVAL_BUDGET_TICKS);
        } catch (AssertionError neverArrived) {
            // Not a failure of the scenario: the caller re-stages at a fresh spot. So the expiry is
            // turned into the returned diagnostic, and the log read once for it.
            arrivals = clientEvents().since(subjectSpawnMark, "entity_joined_world");
            // An empty log is an answer only once somebody was listening. This is an ASSERTION and
            // not part of the returned diagnostic on purpose: a recorder that never ran is a harness
            // fault, and re-staging at a fresh spot would not fix it.
            Events.assertInstrumentRan(arrivals, "client_entity_join_events",
                    "subject " + subjectId + " never reached the client world");
            return new Sampling(false, "[subject " + subjectId + " never reached the CLIENT world:"
                    + " nothing joined it under that id within " + SUBJECT_ARRIVAL_BUDGET_TICKS
                    + " ticks. joins=" + arrivals + " server=" + serverEntity(subjectId)
                    + " " + clientSighting(subjectId) + "]");
        }

        // Its OWN window, so the predicate is "a remote body was drawn SINCE THIS WAIT BEGAN" — a
        // zero-based count rather than a difference against a per-JVM total another scenario had
        // already advanced. The live field is the only one read while a window is open; everything
        // the failure branch needs comes off the closing record.
        final long windowMark = clientEvents().mark();
        final long framesBefore = (long) deckCamera("cameraHookCalls");
        ClientWindow arrivalWindow = ClientWindow.open(bot(), REMOTE_MODEL_WINDOW, subjectId);
        // A LINK: the window records its first decision about each remote body, by id, so "THIS
        // subject was drawn since this wait began" is a record — not a count peeked until it rose,
        // which any neighbour's body could raise while the subject itself was culled.
        String firstDrawn;
        try {
            clientEvents().awaitField(windowMark, "remote_model_first_sample", "e", subjectId,
                    "the staged subject must be drawn through the model gate once it is on the"
                            + " client", FIRST_SAMPLE_BUDGET_TICKS);
            arrivalWindow.close();
            return new Sampling(true, "");
        } catch (AssertionError neverDrawn) {
            // The caller re-stages on a miss, so the expiry becomes the diagnostic below.
            firstDrawn = neverDrawn.getMessage();
        }
        long frames = (long) deckCamera("cameraHookCalls") - framesBefore;
        arrivalWindow.close();
        String window = Events.lastRecord(clientEvents().since(windowMark, "remote_model_window"));
        long models = window == null ? -1L : (long) Events.number(window, "calls");
        long loaded = (long) deckCamera("loadedEntities");
        // The subject may have LEFT between the arrival gate and here, and "it is gone" and "it is
        // drawn wrong" are different bugs with the same zero. Read BOTH sides at the end of the
        // window so the verdict below is a claim about rendering only when the body is still there
        // to render: the server says whether the entity is alive and where, the client says whether
        // it holds it at all.
        String subject = "server=" + serverEntity(subjectId) + " " + clientSighting(subjectId)
                + " " + cameraBlocks() + " gateCalls="
                + (window == null ? "?" : Events.text(window, "calls"))
                // The arrival record, kept alongside: a body that JOINED this client and is no
                // longer in the sighting has been removed, and that is a different bug from a body
                // the renderer declined to draw. The snapshot alone could not say which.
                + " joined=" + arrivals;
        String verdict = frames == 0 ? "draw-stage-dead(no frames)"
                : models == 0 ? "no-living-model-drawn(applyRotations unreached)"
                : "subject-culled(models drawn, subject absent from render list)";
        return new Sampling(false, String.format(java.util.Locale.ROOT,
                "[%s frames+=%d models+=%d loaded=%d %s | the wait: %s]",
                verdict, frames, models, loaded, subject, firstDrawn));
    }

    /** The subject as the SERVER holds it right now — alive, dead, or gone from the world entirely.
     *  This is the link the render diagnostic cannot supply and cannot do without: every "the client
     *  did not draw it" reading is vacuous if there was nothing left to draw. */
    private String serverEntity(int subjectId) {
        try {
            return read("stellurgytest entity info 0 " + subjectId).raw().replace('\n', ' ');
        } catch (Exception e) {
            return "entity-info-failed: " + e;
        }
    }

    /** What the camera is standing IN. Vanilla draws an entity only when its chunk SECTION reached
     *  {@code RenderGlobal.renderInfos}, and that set is grown from the section the camera occupies
     *  through the occlusion graph — so a camera buried in terrain can render hundreds of frames and
     *  reach no living model at all, which is indistinguishable from a cull unless somebody asks. */
    private String cameraBlocks() {
        try {
            double[] me = clientPos();
            int cx = (int) Math.floor(me[0]), cy = (int) Math.floor(me[1]), cz = (int) Math.floor(me[2]);
            return String.format(java.util.Locale.ROOT, "camera@[%d,%d,%d] feet=%s eye=%s",
                    cx, cy, cz, blockAt(cx, cy, cz), blockAt(cx, cy + 1, cz));
        } catch (Exception e) {
            return "camera-blocks-failed: " + e;
        }
    }

    private String blockAt(int x, int y, int z) throws Exception {
        return Reply.of("stellurgytest block at",
                read("stellurgytest block at 0 " + x + " " + y + " " + z).raw()).text("block");
    }

    /** Whether the CLIENT world holds THIS subject, and where it puts it. Best effort: a probe
     *  failure must not mask the assertion it is annotating. */
    private String clientSighting(int subjectId) {
        try {
            com.google.gson.JsonArray seen =
                    bot().reportEntities("Cow", 96.0).getAsJsonArray("entities");
            for (int i = 0; i < seen.size(); i++) {
                com.google.gson.JsonObject e = seen.get(i).getAsJsonObject();
                if (e.get("id").getAsInt() == subjectId) {
                    return String.format(java.util.Locale.ROOT, "client-has-subject@[%.1f,%.1f,%.1f]",
                            e.get("x").getAsDouble(), e.get("y").getAsDouble(),
                            e.get("z").getAsDouble());
                }
            }
            return "client-LACKS-subject(cows within 96=" + seen + ")";
        } catch (Exception e) {
            return "client-sighting-failed: " + e;
        }
    }

    /** Client-side positions of every cow the client currently sees, for a red-run diagnostic. Best
     *  effort: a probe failure must not mask the assertion it is annotating. */
    private String safeReportCows() {
        try {
            return bot().reportEntities("Cow", 80.0).toString();
        } catch (Exception e) {
            return "reportEntities(Cow) failed: " + e;
        }
    }

    /**
     * Watch the model gate for {@code ticks} and return the window's summary record.
     *
     * <p>A WINDOW, opened and closed, where this used to be two reads of cumulative statics with a
     * subtraction between them. The three counts, the maximum angle and the trace all come off one
     * record, so they describe one stretch of one run — where the statics were per-JVM totals that a
     * shared client had already been advancing before this scenario began, and a forgotten
     * subtraction read as a rich sample.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(ticks);",
            why = "its one record is the whole reading.")
    private String watchModelGate(int subjectId, int ticks) throws Exception {
        double[] cameraBefore = clientPos();
        long mark = clientEvents().mark();
        ClientWindow window = ClientWindow.open(bot(), REMOTE_MODEL_WINDOW, subjectId);
        advanceServerAndClient(ticks);
        window.close();
        double[] cameraAfter = clientPos();
        System.out.println("[modelgate] camera over model window " + java.util.Arrays.toString(cameraBefore)
                + " -> " + java.util.Arrays.toString(cameraAfter));
        scenario().requireArranged("the observer must stay on its world support during the model window",
                Math.abs(cameraAfter[1] - cameraBefore[1])
                        <= Math.ulp(Math.max(Math.abs(cameraBefore[1]), Math.abs(cameraAfter[1]))));
        String summary = Events.lastRecord(clientEvents().since(mark, "remote_model_window"));
        assertTrue("the model-gate window recorded nothing at all, so the harness — not the gate — "
                + "is what this leg would be measuring", summary != null);
        scenario().requireArranged("the model-gate reading must name this scenario's body: " + summary,
                Reply.of(summary).integer("e") == subjectId);
        return summary;
    }

    /** Fail with the RIGHT diagnosis when nothing was sampled: a silent {@code require = 0} mixin
     *  miss and "the body was never rendered" both present as zero remote samples, and they are
     *  different bugs. */
    private void assertInstrumentFired(String window) {
        long calls = (long) Events.number(window, "calls");
        long samples = (long) Events.number(window, "samples");
        assertTrue("the applyRotations hook never ran in this window (calls=0) - the model gate is "
                        + "not installed at all (require = 0 mixin miss), so nothing here can be "
                        + "concluded about the gate's DECISION: " + window,
                calls > 0);
        assertTrue("the hook ran (" + calls + " calls) but decided about no instance of this body - the "
                        + "subject was never drawn, so this leg proves nothing: " + window,
                samples > 0);
    }

    /** Hold the ship at a steep roll and wait for the attitude to actually CONVERGE - the stimulus
     *  depends on the fixture's dynamic state, so it gates on the measured attitude, never on a
     *  tick count (under suite load the slew takes longer than any fixed wait). */
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(commandTicks);",
            why = "not a poll — and the comment above was right that a tick count cannot be the GATE, which is a"
                    + " different claim from \"so it must re-read until it likes the answer\". An attitude"
                    + " converging under a hold is a physical value nobody publishes, and the hold never"
                    + " decides it has arrived, so there is no link to await; but a loop whose exit is the"
                    + " assertion three lines below it can be timed out and never disproved. Give the slew its"
                    + " ticks, then read: the hold applies torque toward its target every tick and HOLDS the"
                    + " attitude once it is there, so a window longer than the slew reads the same state. Equal"
                    + " ends mean the command was ignored; different-but-short means the window was.")
    private void rollShip(int commandTicks) throws Exception {
        String infoBefore = shipInfo();
        double qxBefore = readDouble(infoBefore, Q_X), qzBefore = readDouble(infoBefore, Q_Z);
        double upBefore = 1.0 - 2.0 * (qxBefore * qxBefore + qzBefore * qzBefore);
        scenario().requireArranged("attitude hold must accept the steep roll",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " " + STEEP_ROLL).raw()
                        ).bool("commanded"));
        advanceServerAndClient(commandTicks);
        // The ship's own up, world-frame, from the attitude quaternion the probe reports.
        String info = shipInfo();
        double qx = readDouble(info, Q_X), qz = readDouble(info, Q_Z);
        double upY = 1.0 - 2.0 * (qx * qx + qz * qz);
        System.out.println("[modelgate] upY " + upBefore + " -> " + upY + " over " + commandTicks
                + " ticks (the gate is < -0.85)");
        scenario().requireArranged("the ship must reach the steep roll for either leg to mean anything (upY "
                + upBefore + " -> " + upY + " over " + commandTicks + " ticks)",
                upY < STEEP_ROLL_UP_Y);
    }

    /** How far past the subject the camera stands, away from the hull, in blocks. The TEST'S OWN:
     *  close enough that a cow fills a useful part of the frame, far enough that the one block the
     *  camera stands on is outside any box that reached the subject's spot from the other side. */
    private static final double CAMERA_STANDOFF = 8.0;

    /** Stand the camera on the far side of {@code spot} from the ship and aim it at the spot.
     *
     *  <p>A camera buried in terrain draws no living model at all — vanilla grows
     *  {@code RenderGlobal.renderInfos} out of the chunk section the camera occupies — so the camera
     *  gets air to stand in and one block to stand on. That block is the only thing this leg builds,
     *  and it is put on the side AWAY from the hull because a world block near a hull is a collision
     *  VS resolves by pushing the hull. The air fill starts at the subject's feet, so the ground it
     *  stands on is untouched.</p> */
    private void watchFromOutside(double[] spot, double[] ship) throws Exception {
        double ox = spot[0] - ship[0], oz = spot[2] - ship[2];
        double len = Math.sqrt(ox * ox + oz * oz);
        if (len < 1.0e-6) {
            ox = 1.0; oz = 0.0; len = 1.0;
        }
        double camX = spot[0] + ox / len * CAMERA_STANDOFF, camZ = spot[2] + oz / len * CAMERA_STANDOFF;
        int feet = (int) Math.floor(spot[1]);
        int x0 = (int) Math.floor(Math.min(spot[0], camX)) - 1, x1 = (int) Math.floor(Math.max(spot[0], camX)) + 1;
        int z0 = (int) Math.floor(Math.min(spot[2], camZ)) - 1, z1 = (int) Math.floor(Math.max(spot[2], camZ)) + 1;
        String box = arrange("stellurgytest fill 0 " + x0 + " " + feet + " " + z0 + " " + x1 + " " + (feet + 6)
                + " " + z1 + " minecraft:air").raw();
        assertTrue("the camera-to-subject volume must clear: " + box, Reply.of(box).ok());
        int px = (int) Math.floor(camX), pz = (int) Math.floor(camZ);
        String pad = arrange("stellurgytest fill 0 " + px + " " + (feet + 2) + " " + pz + " " + px + " "
                + (feet + 2) + " " + pz + " minecraft:stone").raw();
        assertTrue("the camera needs a floor to stand on: " + pad, Reply.of(pad).ok());

        long moveMark = clientEvents().mark();
        arrange("tp @a " + (px + 0.5) + " " + (feet + 3) + " " + (pz + 0.5) + " 0 0");
        awaitClientPlacedNear(moveMark, px + 0.5, pz + 0.5,
                "the camera is moved before it is aimed, and both are the client's");
        aimAt(spot[0], spot[1], spot[2]);
    }

    /** Spawn the subject mob ON the fixture's iron deck (built at {@code rocketY+3 = baseY+4}, walkable
     *  top at {@code baseY+5}, centred on {@code baseX+3 / baseZ+3}) and return its entity id.
     *
     *  <p>The deck's WORLD position is derived from the base, not from the ship-info reference point
     *  ({@code ship[1]} is the physics object's origin, not the deck floor — a {@code +2} offset off it
     *  floated the subject 3 blocks under the deck and read zero support). VS assembles the ship in
     *  place, so the deck blocks stay at their world coordinates until the roll. The derived height is
     *  then VERIFIED by the support probe (a small sweep tolerates a one-block VS settle), never
     *  assumed — a subject the ship does not actually carry would make this control leg vacuous.</p> */
    private int spawnSubjectOnDeck(int bx, int by, int bz) throws Exception {
        double cx = bx + 3 + 0.5, cz = bz + 3 + 0.5;
        // Heights over the BUILD SITE, the first being the deck's own surface. The deck stands at
        // by+4: the assembler places the craft where it was built. Until 2026-10-06 it lifted every
        // craft a block off its pad and these read by+5 …; left there, the first of them hung the
        // subject a block over the deck, the support probe (which reaches that far) accepted it,
        // and the client drew it unrotated (measured: rotated 0/90, then 89/89 with this list).
        int chosen = -1;
        StringBuilder tried = new StringBuilder();
        for (double y : new double[]{by + 4, by + 4.2, by + 5, by + 3.5, by + 6}) {
            arrange("kill @e[type=cow]");
            int candidate = spawnSubject(cx, y, cz);
            DeckCapture probe = DeckCapture.byId(c -> read(c).raw(), 0, candidate);
            int obst = probe.shipSupportObstacles;
            tried.append(String.format(java.util.Locale.ROOT, "[y=%.1f obst=%d]", y, obst));
            if (obst > 0) {
                chosen = candidate;
                break;
            }
        }
        assertTrue("no height over the deck put the subject ON it (ship carries it, >=1 support "
                        + "obstacle); tried " + tried, chosen >= 0);
        return chosen;
    }

    private int spawnSubject(double x, double y, double z) throws Exception {
        // A COW is the subject, and the choice is load-bearing. The gate hooks
        // RenderLivingBase.applyRotations; RenderArmorStand OVERRIDES that method and never calls
        // super, so a stand is drawn without the hook ever running - a first draft used one and
        // measured a flat zero on a client that was rendering perfectly well. RenderCow inherits
        // the method (as does RenderPlayer on its normal branch), so a cow exercises the same code
        // path a remote crew member does.
        //
        // The client mark goes BEFORE the spawn, so the body's arrival on this side cannot fall
        // between two reads - see the arrival gate for why that matters here in particular.
        subjectSpawnMark = clientMark();
        String spawned = arrange("stellurgytest vs drop-living 0 minecraft:cow " + x + " " + y + " " + z).raw();
        System.out.println("[modelgate] spawn raw: " + spawned.replace('\n', ' '));
        assertTrue("the subject mob must spawn: " + spawned, Reply.of(spawned).ok());
        // No settle: its arrival on the client is awaited as the client's own join record, from
        // subjectSpawnMark, by whoever next needs it there.
        return Reply.of("stellurgytest entity spawn", spawned).integer(ENTITY_ID);
    }

    /** Teleport beside a world position and aim at it. Used by the ship legs, where the camera has
     *  to be moved to the fixture first. */
    private void lookAt(double x, double y, double z) throws Exception {
        int feetY = (int) Math.floor(y + 3);
        int floorX = (int) Math.floor(x + 8), floorZ = (int) Math.floor(z + 8);
        arrange("stellurgytest place 0 " + floorX + " " + (feetY - 1) + " " + floorZ + " minecraft:stone")
                .requireOk("support the observer outside the hull in the open-air plot");
        long moveMark = clientEvents().mark();
        arrange("tp @a " + (x + 8) + " " + feetY + " " + (z + 8) + " 0 0");
        // `aimAt` computes the look FROM the client's own position and then verifies it, so the move
        // has to have reached the client first: aiming from where it used to be produces a valid
        // aim at the wrong thing.
        awaitClientPlacedNear(moveMark, x + 8, z + 8,
                "the camera is moved to the fixture before it is aimed at it, and both are the"
                        + " client's");
        aimAt(x, y, z);
    }

    /** Aim the client at a world position WITHOUT moving it, and verify the aim took. */
    private void aimAt(double x, double y, double z) throws Exception {
        double[] me = clientPos();
        double dx = x - me[0], dy = y - me[1], dz = z - me[2];
        float yaw = (float) (Math.toDegrees(Math.atan2(-dx, dz)));
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        // No advance: setLook writes the rotation on the client thread before it answers, and
        // everything read below is the client's.
        bot().setLook(yaw, pitch);

        // Read the look BACK. Setting it is not the same as it taking effect, and an unverified
        // aim is one more way for a draw-stage zero to mean nothing: a subject behind the camera
        // is culled and never drawn, which looks identical to "models are not drawn at all".
        com.google.gson.JsonObject st = bot().reportState();
        double gotYaw = st.get("playerYaw").getAsDouble(), gotPitch = st.get("playerPitch").getAsDouble();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        System.out.println(String.format(java.util.Locale.ROOT,
                "[modelgate] look: want=(%.1f,%.1f) got=(%.1f,%.1f) dist=%.1f", yaw, pitch, gotYaw, gotPitch, dist));
        assertTrue(String.format(java.util.Locale.ROOT,
                        "the client must actually be aimed at the subject: wanted yaw %.1f, got %.1f",
                        yaw, gotYaw),
                Math.abs(wrap180(gotYaw - yaw)) < AIMED_AT_THE_SUBJECT_DEG);
    }

    private static double wrap180(double deg) {
        double d = deg % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    private double[] clientPos() throws Exception {
        com.google.gson.JsonObject st = bot().reportState();
        return new double[]{st.get("playerX").getAsDouble(), st.get("playerY").getAsDouble(),
                st.get("playerZ").getAsDouble()};
    }

    /** Build a ship at this base and wait for it to load with the client present; returns its world pos. */
    private double[] buildShip(FixtureSite plot) throws Exception {
        int bx = plot.x, by = plot.y, bz = plot.z;
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (bx + 600) + " 120 " + (bz + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, bx + 600, bz + 600,
                "the assembly below must run with no observer near it, and the observer is a client");

        // The registry's own record of the ship being ADDED, since a mark taken before the assembly
        // was queued. Two things a count could not do: it is THIS scenario's ship by construction —
        // where an incremented count on a shared world is answered by every neighbour that ever
        // assembled one — and it NAMES the ship, so the identity comes out of the record instead of a
        // nearest-ship lookup inside a radius bound. Both legs then roll that ship past vertical, so
        // an identity is the only address that keeps working.
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly built = assembleFixture(plot);
        assertTrue("a " + VARIANT + " build must route to a ship, making no rocket: " + built,
                built.madeNoRocket());
        scenarioShipId = awaitShipSpawned(events, spawnMark, "assembly must create a VS ship in the"
                + " physics registry (the spawn is queued, so this is a deadline for a discrete event"
                + " and not a guess at how long a value takes to settle)");

        long approachMark = clientEvents().mark();
        arrange("tp @a " + (bx + 0.5) + " " + (by + 6) + " " + (bz + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, bx + 0.5, bz + 0.5,
                "the client's ARRIVAL is what pulls the ship's chunks, so what is asked of the"
                        + " ship below is only answerable because a client got here");

        // The LOAD is a record: `ship_usable`, later than every unload of THIS ship, from the
        // pre-assembly mark. Then ONE read of where it stands, asked BY IDENTITY.
        awaitShipUsable(events, spawnMark, scenarioShipId);
        String info = shipInfo();
        scenario().requireArranged("the ship this scenario assembled (" + scenarioShipId + ") must"
                + " LOAD with the client present; the reply was: " + info, ShipInfo.isLoaded(info));
        ShipInfo pose = ShipInfo.of(info);
        double[] where = new double[]{pose.x, pose.y, pose.z};
        System.out.println("[modelgate] ship at (" + bx + "," + by + "," + bz + ") -> "
                + java.util.Arrays.toString(where));
        return where;
    }

    /** The 12-block envelope includes the hull and the standing body's headroom. */
    private ShipAssembly assembleFixture(FixtureSite plot) throws Exception {
        return ShipAssembly.at(plot, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(), VARIANT, 2, 12,
                "the hull and the body on its deck in the allocated open-air plot");
    }

    /** This scenario's ship, asked by identity — no distance term to be wrong about. */
    private String shipInfo() throws Exception {
        assertTrue("shipInfo() before buildShip() captured an identity", scenarioShipId != null);
        return shipInfoById(scenarioShipId);
    }

    /**
     * The CLIENT event log's sequence, taken BEFORE the stimulus — and refused unless a recorder is
     * actually subscribed, because an empty log afterwards would otherwise read as "it never
     * happened" when the truth is "nobody was listening". The shared base wraps the SERVER probe's
     * log ({@code serverEvents()}); this class's arrival link is a client one, so it is read here.
     */
    private long clientMark() throws Exception {
        // The adapter's own mark, which makes exactly this check — a private copy of it here was a
        // second place for the assertion's wording to drift from the shared one.
        return clientEvents().mark();
    }

    private double readDouble(String json, String field) {
        double value = Reply.of(json).number(field);
        return value;
    }

    private int readInt(String json, String field) {
        return Reply.of(json).integer(field);
    }

}
