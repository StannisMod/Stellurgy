package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static dev.stannismod.stellurgy.test.StellurgyTestConstants.HYPERSPACE_JUMP_SPEED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * <b>A jump carries what is lying on the deck, not only who is sitting on it.</b> The half of JUMP-11
 * that is not a crew member: a dropped item aboard a ship is at the destination after the jump, and
 * it is aboard the SHIP there rather than merely somewhere in the cell.
 *
 * <h2>Why this tier</h2>
 *
 * There is no client in this contract. A dropped item has no client that owns its movement, reports
 * nothing about itself, and is placed entirely by the server — so a server test IS the honest path,
 * and a client e2e would only add a boot to watch the same server state through a longer pipe.
 *
 * <h2>Why an item rather than a mob</h2>
 *
 * An item has no AI. A mob that ended up somewhere else after the jump could have walked there, and
 * separating "was not carried" from "was carried and then wandered" would need a second measurement;
 * an item that moved was moved by something. It is also the body a player is most likely to have
 * lying about — the thing he dropped while building.
 *
 * <p>Gated on the server's real VS presence (run with); skips cleanly otherwise.</p>
 */
public class VSJumpCarriesLooseBodiesTest extends AbstractSharedServerTest {

    /** How close to the ship the body must land to count as aboard it rather than merely in the cell. */
    private static final double ABOARD_RADIUS = 8.0;

    /**
     * Budgets in SERVER TICKS, none fork-scaled: 400 is the twenty seconds the old 80 x 250 ms meant
     * on an idle box, 300 the fifteen of 60 x 250 ms for the retry-based placement, 200 the ten of
     * 40 x 250 ms for a ship becoming loadable.
     */
    private static final int ARRIVAL_TICKS = 400;
    private static final int PLACEMENT_TICKS = 300;

    /**
     * Pins JUMP-11 (every body aboard is carried by its ship-relative point).
     *
     * <p>A jump is two crossings. A body re-established at the wrong offset on the first one lands
     * outside the ship's stay region in hyperspace, so the second one does not stow it and nothing is
     * put down at the destination: the placement wait below is where a wrong offset fails, before the
     * census is reached (measured 2026-10-26 with the release offset moved 12 blocks up).</p>
     */
    @Pins("JUMP-11")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "AboardBodies#release",
            at = "ShipRelativePoint.subspacePointOf(afcPos, body.dx, body.dy, body.dz);",
            replacedBy = "ShipRelativePoint.subspacePointOf(afcPos, body.dx, body.dy + 12.0D, body.dz);",
            fails = "the carry never put its cargo down in the arrival dimension", on = "2026-10-26")
    @Test
    public void aJumpCarriesTheBodiesLyingOnItsDeck() throws Exception {


        buildMark = events.mark();
        TransitSetup setup = TransitSetup.piloted(c -> arrange(c).raw());
        builtDurable = setup.requireDurableId();
        carry(setup);
    }

    /**
     * Pins C8 CREW-C17 at the placed hold: a jump puts its cargo down and declares the deck's hold on it
     * ({@code DeckFrameTick.holdAt}), and that declaration is refused where the craft's field does not reach.
     * With no built-in ship gravity and no gravity device on the craft, the body the jump carried is put down
     * on the arrived craft and NO deck takes it — no {@code deck_entered} on that craft after the release,
     * read from the transit's mark with the deck's admission instrument asserted to have run.
     *
     * <p>Does not see where the unheld body goes afterwards (the physics substrate's), nor the placed hold
     * accepted under a device — a body lying in a device's field is also taken by the per-tick admission, so
     * that half cannot tell the declaration from the admission.</p>
     */
    @RedWitness(member = "DeckFrameTick#holdAt",
            at = "|| !DeckBoarding.craftFieldReaches(entity, shipId, new double[]{subX, subY, subZ})) {\n"
                    + "            return false;\n        }\n        forgetPath(entity);",
            replacedBy = ") {\n            return false;\n        }\n        forgetPath(entity);",
            fails = "with no ship gravity, a jump must put its cargo down on a craft with no gravity device unheld",
            on = "2026-10-21")
    @Pins("CREW-C17")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(client(), targetDim, UNHELD_WINDOW_TICKS);",
            why = "no deck taking the put-down body is a state over a stretch; a capture would publish deck_entered")
    public void aJumpPutsItsCargoDownUnheldOnACraftWithNoGravityDevice() throws Exception {
        buildMark = events.mark();
        TransitSetup setup = TransitSetup.piloted(c -> arrange(c).raw());
        builtDurable = setup.requireDurableId();
        int originDim = setup.originDim;
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(),
                events, originDim, builtDurable, USABLE_TICKS));
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), originDim, shipId)
                .requireFound("the seat locates the craft the cargo is put on");
        Reply dropped = arrange("stellurgytest space loose-body " + originDim + " " + seat.shipWorldX + " "
                + seat.shipWorldY + " " + seat.shipWorldZ + " " + shipId);
        requireArranged("the cargo must be aboard by the definition the crossing carries by: " + dropped,
                dropped.ok() && dropped.bool("aboard"));

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            long transitMark = events.markInstrumented();
            requireArranged("the jump must begin", act("stellurgytest space transit-begin " + originDim + " 1 64 1 "
                    + HYPERSPACE_JUMP_SPEED).bool("began"));
            String arrived = events.awaitRecordWithFields(transitMark, "ship_transit_ended",
                    "the jump must arrive", ARRIVAL_TICKS, "ship", builtDurable, "route", "HYPERSPACE");
            int targetDim = Reply.of(arrived).integer("dim");
            events.awaitMatching(transitMark, "aboard_bodies_released",
                    reply -> Events.recordsWhere(reply, "dim", String.valueOf(targetDim)).stream()
                            .anyMatch(record -> Events.number(record, "placed") >= 1),
                    "placing at least one body in dim " + targetDim,
                    "the jump must put its cargo down in the arrival dimension", PLACEMENT_TICKS);
            String arrivedId = ShipIdentity.physicsIdOf(c -> read(c).raw(), targetDim, builtDurable);
            GameTicks.advanceWorld(client(), targetDim, UNHELD_WINDOW_TICKS);
            String window = events.since(transitMark);
            Events.assertInstrumentRan(window, "deck_capture_events",
                    "that no deck took the cargo is read from the log the deck's admission writes to");
            java.util.List<String> taken = Events.recordsWhereAll(window, "type", "deck_entered", "ship", arrivedId);
            assertTrue("with no ship gravity, a jump must put its cargo down on a craft with no gravity device"
                    + " unheld: " + taken, taken.isEmpty());
        }
    }

    /** The stretch the put-down cargo is watched after its release: the deck is asked about it every tick. */
    private static final int UNHELD_WINDOW_TICKS = 40;

    /** The mark taken before this scenario's setup, and the durable name of the craft it built. */
    private long buildMark;
    private String builtDurable;

    /** Server ticks for the setup's craft to become usable in its cell: one or two ticks away. */
    private static final int USABLE_TICKS = 200;

    private void carry(TransitSetup setup) throws Exception {
        int originDim = setup.originDim;
        // The ship the setup just assembled, by the name the setup reports, linked on its own
        // announcement that it is usable in the origin cell.
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(),
                events, originDim, setup.requireDurableId(), USABLE_TICKS));

        // Where the ship actually is in its cell — the deck the body is dropped onto.
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), originDim, shipId)
                .requireFound("the ship must resolve a world position for the body to be dropped at");
        double shipX = seat.shipWorldX;
        double shipY = seat.shipWorldY;
        double shipZ = seat.shipWorldZ;

        // Dropped AT the hull, not above it. A body spawned over a deck is a body falling, and this
        // fixture sits in a void cell: by the time the cut runs it can be well past the ship, which
        // makes "it was not carried" indistinguishable from "it was not there". The ship's own
        // identity is handed in so the probe can answer production's question rather than a proxy.
        String dropped = arrange("stellurgytest space loose-body " + originDim + " " + shipX + " " + shipY + " "
                + shipZ + " " + shipId).raw();
        requireArranged("the body must be dropped: " + dropped, Reply.of(dropped).ok());

        // CONTROL, and it is production's OWN aboard test rather than a proximity proxy: the body has
        // to be inside the ship's stay region — the same volume the crossing enumerates by, and the
        // same one the hyperspace void judges a crew member by. A green here means a later red is
        // about the carry.
        requireArranged("the dropped body must be ABOARD by the definition the crossing uses,"
                + " not merely near the ship: " + dropped, Reply.of(dropped).bool("aboard"));

        // Marked BEFORE the command whose effect is awaited.
        long transitMark = events.mark();
        String begin = act("stellurgytest space transit-begin " + originDim + " 1 64 1 " + HYPERSPACE_JUMP_SPEED).raw();
        assertTrue("the transit must begin: " + begin, Reply.of(begin).bool("began"));

        // No pump: the server advances the jump. Waited for as the arrival production announces.
        String arrivedRecord = events.awaitRecordWithFields(transitMark, "ship_transit_ended",
                "the jump never completed; the transit now reads "
                        + arrange("stellurgytest space transit-status").raw(),
                ARRIVAL_TICKS, "ship", setup.requireDurableId(), "route", "HYPERSPACE");
        int targetDim = extractInt(arrivedRecord, "dim");
        assertTrue("the arrival was announced but names no dimension: " + arrivedRecord,
                targetDim >= 0);

        // Deliberately NOT pre-loading the arrival's chunks. A jump arrives where nobody is standing -
        // that is the ordinary case, not an edge one - and placing the bodies there is the arrival's
        // own job. Warming them from the test would hide exactly the defect this test exists to catch:
        // vanilla refuses an entity whose chunk is not loaded, silently, and the carry used to count
        // that refusal as a success and drop the body for good.
        //
        // NOT a converging state after all, and the comment that stood here said it was. The
        // placement IS announced: `AboardBodies.release` is the one place a stowed body re-enters a
        // world, and `aboard_bodies_released` is written at its return — on every attempt, so the
        // retries it makes while the arriving hull is still being rebuilt are visible too. The wait
        // ends on an attempt that actually PLACED something in this dimension.
        //
        // The poll it replaces read four things per step — a count, a name, a pose and a body census
        // around that pose — and any of them being momentarily unready simply meant "not yet", so a
        // carry that placed its cargo and a carry that never did produced the same expiry.
        events.awaitMatching(transitMark, "aboard_bodies_released",
                reply -> Events.recordsWhere(reply, "dim", String.valueOf(targetDim)).stream()
                        .anyMatch(record -> Events.number(record, "placed") >= 1),
                "placing at least one body in dim " + targetDim,
                "the carry never put its cargo down in the arrival dimension", PLACEMENT_TICKS);

        // The identity and the pose are READ once, after production has said the bodies are down —
        // the arrived hull by the durable name the jump carried.
        String arrivedId = ShipIdentity.physicsIdOf(c -> read(c).raw(), targetDim, setup.requireDurableId());
        String arrivedInfo = read("stellurgytest vs ship-info " + targetDim + " id " + arrivedId).raw();
        assertTrue("the substrate announced the cargo down, so the hull it was placed on must be"
                + " resolvable here: " + arrivedInfo, ShipInfo.isLoaded(arrivedInfo));
        ShipInfo ship = ShipInfo.of(arrivedInfo);
        String census = read("stellurgytest space loose-body-count " + targetDim + " " + ship.x + " "
                + ship.y + " " + ship.z + " " + ABOARD_RADIUS).raw();

        // The count alone answers zero for three different failures — never carried, carried and
        // drifted off, and carried onto a ship that is not where this measurement is taken from — so
        // the nearest body's own position and distance are carried into the message. A red that says
        // "the nearest one is 137 blocks below" is a different bug report from one that says there is
        // no body in this world at all, and the two used to be the same sentence.
        assertTrue("a body lying on the deck must arrive WITH the ship — the crew is not the only "
                + "thing aboard a jump. Ship report at the destination: " + arrivedInfo
                + " body census: " + census, extractInt(census, "count") >= 1);

        // ...and it is not still lying in the cell it left, which is the failure this replaces: a body
        // left behind is also "somewhere", and only asking both ends tells the two apart.
        int leftBehind = extractInt(read("stellurgytest space loose-body-count " + originDim + " " + shipX
                + " " + shipY + " " + shipZ + " " + ABOARD_RADIUS).raw(), "count");
        assertEquals("nothing may be left standing in the origin cell where the ship used to be",
                0, leftBehind);
    }

    /** The craft goes wherever its latest naming put it — the origin cell, or the far side of the jump. */
    @org.junit.After
    public void disposeOfTheCraft() throws Exception {
        if (builtDurable != null) {
            OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), events, buildMark, builtDurable);
            builtDurable = null;
        }
    }

    /** This tier's reader of the server's ordered event log. */
    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());

    private static int extractInt(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).integerOr(key, -1);
    }

    private static String extractString(String json, String key) {
        assertTrue("expected string \"" + key + "\" in: " + json, Reply.of(json).has(key));
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).textOr(key, null);
    }

    private static double extractDouble(String json, String key) {
        assertTrue("expected number \"" + key + "\" in: " + json, Reply.of(json).has(key));
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).numberOr(key, Double.NaN);
    }
}
