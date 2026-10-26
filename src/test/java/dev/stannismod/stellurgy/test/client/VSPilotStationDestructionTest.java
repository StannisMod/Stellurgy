package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import static org.junit.Assert.assertTrue;

/**
 * Destroying a piloted ship's control station RELEASES the ship instead of latching it. Two
 * destruction targets, each its own contract:
 *
 * <ul>
 *   <li><b>The occupied pilot seat</b>: the rider is dismounted, the seat's mount dummy is
 *       removed, and the flight computer drops the pilot's last input AND his cruise setpoint —
 *       the ship reverts to an unmanned station-hold. Without that, the computer executes the last
 *       command every tick and (with Flight Assist ramping the cruise) the ship becomes an
 *       uncontrollable runaway accelerating away with nobody at the controls.</li>
 *   <li><b>The linked flight computer</b>: the pilot is dismounted, told the computer is gone
 *       (action bar), the dummy removed — and the dead computer's command channels die with it, so
 *       nothing keeps thrusting a brainless ship.</li>
 * </ul>
 *
 * <p>Full honest path: a real client pilot (real held key → packet → seat → computer → force)
 * flies the ship; the break is a server-side block removal exactly like a mined block (the same
 * {@code breakBlock} path); the RELEASE itself is read as the chain production commits inside
 * {@code breakBlock} — the computer being told, the rider being thrown off, the pilot being told —
 * and its consequences are read from the CLIENT (riding state, entity presence) with the server
 * ship position as the motion oracle.</p>
 *
 * <p><b>Why the release is a chain and not a wait.</b> A destroyed station produces three things
 * that a poll cannot separate: a computer that was never told (the seat resolved no computer), one
 * that was told and ignored it, and one that was told and whose substrate coasted. Only the first
 * is a seat bug, and only the chain can say which happened — where the altitude window that follows
 * reports one number for all three.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSPilotStationDestructionTest extends AbstractSharedVsClientTest {

    /**
     * How far the hull may move after its seat is destroyed, in blocks.
     *
     * <p>The TEST'S OWN: the contract is that it HOLDS, so the honest statement is zero and two
     * blocks is the sag of a hold correcting itself. A ship still flying the dead pilot's last
     * command climbs many.</p>
     */
    private static final double HELD_AFTER_DESTRUCTION_BLOCKS = 2.0;

    /**
     * How far the seated bot must have flown the ship before its station may be destroyed.
     *
     * <p>The TEST'S OWN sensitivity bar: without it the leg would pass on a ship nobody was
     * flying, which is the only state in which "it stopped" proves nothing.</p>
     */
    private static final double WAS_FLYING_BLOCKS = 2.0;

    @Override
    protected String subsystem() {
        return "vs-pilot-station";
    }

    private static final String POS_Y = "posY";
    private static final String DUMMY_ID = "dummyId";

    private static final String VARIANT = "with-pilot-seat";

    /** How long one link of the destruction may take. A deadline for discrete events, not a guess
     *  at how long a value settles: the whole release happens inside one {@code breakBlock} call. */
    private static final int RELEASE_BUDGET_TICKS = 200;

    // `KEY_AFC_DESTROYED` lived here. Nothing asks for the destruction NOTICE any more: what it
    // announces is the dismount, the dead thrust and the removed dummy, and those are asserted off
    // the game rather than off a sentence.

    @dev.stannismod.stellurgy.test.contract.Pins({"SHIPCTL-10", "SHIPCTL-14"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the release chain",
            member = "BlockPilotSeat#breakBlock", at = "afc.onControlStationLost();", replacedBy = "",
            fails = "destroying the OCCUPIED pilot seat must tell the linked", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "holds",
            member = "TileAdvancedFlightComputer#onControlStationLost", at = "pilotInput = null;", replacedBy = "",
            fails = "after the seat is destroyed the ship must HOLD", on = "2026-10-26")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(40);",
            why = "the window opens forty ticks after the destruction — the brake's share of the experiment; a"
                    + " hold slower than that reads as motion, loudly, never as a pass.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "the 3-second stability window described above.")
    public void breakingTheOccupiedSeatDismountsThePilotAndHoldsTheShip() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;
        FlyingShip ship = assembleLoadAndFly(site);

        // Break the seat WHILE the climb key is still held — the exact latch scenario: the client
        // can no longer send a release (the seat tile is gone), so only the destruction handler
        // stands between the ship and flying the last command forever.
        Events events = serverEvents();
        long breakMark = events.markInstrumented();
        long breakClientMark = clientEvents().mark();
        String broke = arrange("stellurgytest fill 0 " + ship.seatX + " " + ship.seatY + " " + ship.seatZ
                + " " + ship.seatX + " " + ship.seatY + " " + ship.seatZ + " minecraft:air").raw();
        assertTrue("breaking the seat block failed: " + broke, Reply.of(broke).ok());
        try {
            // The release, as the three links breakBlock commits in ITS OWN source order: it
            // resolves the seat's linked computer and tells it the station is gone (which drops the
            // pilot's live input and zeroes the cruise setpoint), throws the rider off, and kills
            // the mount he was sitting on. A red here names which of the three did not happen —
            // where the altitude window below reports one number whether the computer was never
            // told, was told and ignored it, or was told and the substrate coasted.
            events.assertChain(breakMark, "destroying the OCCUPIED pilot seat must tell the linked"
                            + " flight computer its control station is gone, throw the rider off,"
                            + " and remove the mount he was on", RELEASE_BUDGET_TICKS,
                    "control_station_lost", "dismount", "entity_removed");
            assertRemovedThisScenariosDummy(events, breakMark, ship.dummyId, "server");

            // The rider must be DISMOUNTED as the CLIENT performs it — his own
            // `dismountRidingEntity`, off the mark taken before the break. The server dismount is
            // already on the chain above, so an expiry here is a replication statement and not an
            // open question about whether the seat released him.
            JsonObject riding = awaitClientDismount(breakClientMark,
                    "destroying the OCCUPIED pilot seat must dismount the rider on his own client",
                    RELEASE_BUDGET_TICKS);
            assertTrue("...and he must still be off the seat when it is read: " + riding,
                    !isRiding(riding));

            // The ship must revert to an unmanned HOLD — not keep flying the latched climb, and
            // not keep cruising a retained setpoint (destruction zeroes it). This IS a measurement:
            // an altitude staying put over a window is a physical value, not a link, and the link
            // that has to precede it is already asserted above. Let the brake settle, then require
            // the altitude to be stable over a 3-second window — with the key STILL physically
            // held, so a surviving latch would be climbing at cruise speed here.
            advanceServerAndClient(40);
            double y1 = shipY(ship.id);
            advanceServerAndClient(60);
            double y2 = shipY(ship.id);
            assertTrue("after the seat is destroyed the ship must HOLD, never fly the dead pilot's "
                            + "last command (y1=" + y1 + " y2=" + y2 + ")",
                    Math.abs(y2 - y1) < HELD_AFTER_DESTRUCTION_BLOCKS);
        } finally {
            bot().releaseKey(Keyboard.KEY_R);
        }

        // ...and the CLIENT must lose it too, off its own world's removal — the replication half.
        awaitDummyRemovedOnClient(breakClientMark, ship.dummyId);
    }

    /**
     * Destroying the flight computer throws its pilot out, removes his mount, and leaves a ship that
     * never climbs on the dead computer's last command.
     */
    @LegacyWitness(prose = "(kept as prose: a double defence, two members broken in one run) the never-thrusts"
            + " verdict. The line the wait rewrite touched is the break"
            + " probe's own reply, an arrangement check typed as an assertion; the contract after it needs"
            + " BOTH of production's two defences broken"
            + " — VS's {@code MixinChunk#post_removeTileEntity} at {@code physo.onRemoveTileEntity(pos)} no"
            + " longer dropping the removed tile from the ship's controller set, AND"
            + " {@code TileAdvancedFlightComputer#invalidate} at {@code flightCommand = null} no longer clearing the"
            + " command — and then fails with \"y1=174.19 y2=252.81\". Either one broken alone stays"
            + " green, each defence sufficing on its own — 2026-09-28 (witnessed on the three-field form,"
            + " {@code commandedVelocity = null}; the fragment renamed 2026-10-08 when the command became one"
            + " object, the same line of {@code invalidate}, not re-run).")
    @dev.stannismod.stellurgy.test.contract.Pins("SHIPCTL-14")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(80);",
            why = "a climb that continues is a value, not an event; no record answers.")
    public void breakingTheLinkedComputerDismountsThePilotAndNeverThrusts() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;
        FlyingShip ship = assembleLoadAndFly(site);
        // No settle after the release: breaking the computer ends every channel into it whether
        // or not the release has reached it, and the climb it could have carried is what the
        // window below watches for.
        bot().releaseKey(Keyboard.KEY_R);

        Events events = serverEvents();
        long breakMark = events.markInstrumented();
        long breakClientMark = clientEvents().mark();
        String broke = arrange("stellurgytest fill 0 " + ship.afcX + " " + ship.afcY + " " + ship.afcZ
                + " " + ship.afcX + " " + ship.afcY + " " + ship.afcZ + " minecraft:air").raw();
        assertTrue("breaking the flight computer block failed: " + broke,
                Reply.of(broke).ok());

        // What the computer's breakBlock commits per seated rider, in its own source order: it
        // throws him off, then kills the mount he was on. A `status_message_sent` link stood ahead
        // of both, and a chat check for the rendered word "destroyed" after them; both were about
        // the NOTICE, and both are gone.
        //
        // This was ONE link for a while, because with the message struck out only the dismount was
        // recorded — nothing published an entity's REMOVAL, so the pair had no second half. The
        // removal is now an event of its own and the order is assertable again.
        events.assertChain(breakMark, "destroying the linked flight computer must throw its pilot"
                        + " out of the seat and then remove the mount he was on",
                RELEASE_BUDGET_TICKS, "dismount", "entity_removed");
        assertRemovedThisScenariosDummy(events, breakMark, ship.dummyId, "server");

        // The pilot is dismounted as the CLIENT performs it (the server dismount is the link above).
        JsonObject riding = awaitClientDismount(breakClientMark,
                "destroying the linked flight computer must dismount the pilot on his own client",
                RELEASE_BUDGET_TICKS);
        assertTrue("...and he must still be off the seat when it is read: " + riding,
                !isRiding(riding));

        // A brainless ship must never keep thrusting upward: the dead computer's channels die
        // with the tile. (It is free to FALL — only continued powered climb is the defect.)
        double y1 = shipY(ship.id);
        advanceServerAndClient(80);
        double y2 = shipY(ship.id);
        assertTrue("a ship whose flight computer was destroyed must not keep climbing under the "
                        + "dead computer's last command (y1=" + y1 + " y2=" + y2 + ")",
                y2 <= y1 + 2.0);

        awaitDummyRemovedOnClient(breakClientMark, ship.dummyId);
    }

    // ---- Shared arrangement --------------------------------------------------------------------

    private static final class FlyingShip {
        /**
         * The ship's IDENTITY, taken from the assembly's own {@code ship_spawned} record — this
         * scenario BUILT this ship, so it was told which one it is and never re-derives that from a
         * position. Every altitude read afterwards is keyed on it: the scenario's whole point is a
         * ship that CLIMBS, and a bounded nearest-ship query about the base it left answers
         * {@code managed:false} the moment the climb clears the bound, while an unbounded one
         * answers about a neighbour's craft.
         */
        String id;
        int seatX, seatY, seatZ;
        int afcX, afcY, afcZ;
        /**
         * The mount dummy this scenario seated the bot on, by entity id — the SUBJECT of every
         * removal assertion below. Entity ids are the server's and are replicated, so the same
         * number names the client's copy, which is what lets one identity be asked of both logs.
         */
        int dummyId;
    }

    /**
     * Assemble the with-pilot-seat ship at the base, load it with the client nearby, resolve the
     * seat's and computer's SUBSPACE blocks (stationary — resolved before the climb), seat the bot
     * (probe mount — the harness cannot right-click a subspace block), and fly it up a couple of
     * blocks on a REAL held key. Returns with the climb key still held.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS,",
            why = PilotThrust.THRUST_DOSE_CLAIM)
    private FlyingShip assembleLoadAndFly(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int bx = site.x, by = site.y, bz = site.z;
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (bx + 600) + " 120 " + (bz + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, bx + 600, bz + 600,
                "the assembly below must run with no observer near it, and the observer is a client");

        // The registry's own record of the ship being added, since a mark taken before the assembly
        // was queued: THIS scenario's ship by construction, where the count it replaces is
        // incremented by every neighbour that ever assembled one on this shared world.
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site);
        String assemble = assembleBuilt.reply;
        assertTrue("a with-pilot-seat build must route to a ship: " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        FlyingShip ship = new FlyingShip();
        ship.id = awaitShipSpawned(events, spawnMark,
                "assembly must create a VS ship in the queryable registry (async spawn)");

        long approachMark = clientEvents().mark();
        arrange("tp @a " + (bx + 0.5) + " " + (by + 6) + " " + (bz + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, bx + 0.5, bz + 0.5,
                "the client's ARRIVAL is what loads the ship, so the readiness link below is"
                        + " waiting on something only an arrived client can cause");
        // Identity is already settled above, off the record of THIS scenario's own assembly. What
        // still has to be waited for is a different fact the registry record does not prove: the
        // physics object being USABLE — production's own load event, the conjunction the physics
        // loop selects by, rather than a probe reading that answered a literal true. Keyed BY ID, so
        // it can neither drift onto a neighbour's craft nor lose sight of this one — and it fails as
        // an arrangement problem, which a fixture that never became a drivable ship is. The mark is
        // the pre-assembly one taken above: the event fires ONCE per load, so a later mark misses it.
        awaitShipUsable(events, spawnMark, ship.id);
        double y0 = shipY(ship.id);

        // Resolve the seat + computer SUBSPACE blocks now, while the ship still sits at its build
        // site (subspace addresses are stationary; the ship's world pose is about to change).
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, ship.id)
                .requireFound("find-seat must resolve the ship's subspace seat");
        ship.seatX = seat.seatX;
        ship.seatY = seat.seatY;
        ship.seatZ = seat.seatZ;
        assertTrue("find-seat must resolve the seat's linked computer: " + seat.raw(), seat.hasAfc);
        ship.afcX = seat.afcX;
        ship.afcY = seat.afcY;
        ship.afcZ = seat.afcZ;

        // Seat the bot and fly up on the REAL key path until the climb is unambiguous. The seat is
        // addressed by the subspace block find-seat just resolved FOR THIS SHIP: `vs seat-mount`
        // takes the first pilot seat in the world with no position filter, which mounts a
        // neighbour's ship once several scenarios share a world.
        String mountInfo = arrange("stellurgytest vs seat-mount-at 0 " + ship.seatX + " " + ship.seatY
                + " " + ship.seatZ).raw();
        ship.dummyId = Reply.of("stellurgytest vs seat-mount-at", mountInfo).integer(DUMMY_ID);
        long seatMark = clientEvents().mark();
        String mount = arrange("stellurgytest player mount-entity " + ship.dummyId).raw();
        assertTrue("bot must mount the seat dummy: " + mount, Reply.of(mount).bool("mounted"));
        // The lift below is commanded by a real key held on a client that must already be riding;
        // ten ticks were a bet on that, and this whole class is about what happens to a pilot.
        awaitClientMount(seatMark, "the client must be riding the seat before its pilot flies it",
                RELEASE_BUDGET_TICKS, " | server said: " + mount);

        // A dose of thrust from the key's arrival at the computer, and one reading. NOTE: this leg
        // returns with KEY_R still HELD — the caller destroys the station under a pilot who is still
        // climbing, and releases it itself.
        holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS, "the seated bot's held vertical key must reach"
                + " his flight computer before its station can be destroyed under him");
        double yAfter = shipY(ship.id);
        scenario().requireArranged("the seated bot must be flying the ship before its station can be "
                        + "destroyed (y0=" + y0 + " yAfter=" + yAfter + ")",
                yAfter - y0 > WAS_FLYING_BLOCKS);
        return ship;
    }

    // ---- Observation helpers -------------------------------------------------------------------

    // `awaitRiding(samples, want)` lived here: a bounded poll of `reportRidingEntity`, justified in
    // its own javadoc by "a CLIENT-rendered dismount has no record of its own — the position writers
    // are server-side". That was WRONG about this tree. `MixinEntityPositionWriters` is in the
    // common mixin list, so it applies on both sides, and the client's own `dismountRidingEntity` —
    // which vanilla calls from `handleSetPassengers` when the server drops a passenger — records
    // `dismount` in the CLIENT log. The base's `awaitClientDismount` waits for that record.

    /**
     * The removal on the chain above was THIS scenario's mount, by entity id.
     *
     * <p><b>Why this stands beside {@code assertChain} rather than inside it.</b> A chain assertion
     * matches on the record TYPE, and on a world several scenarios share, any entity leaving any
     * loaded chunk produces an {@code entity_removed} — so the ORDER claim ("a removal came after
     * the dismount") is satisfiable by a neighbour's mob despawning. The chain buys the order; this
     * buys the subject, and neither buys the other. The two together are what the old bounded "how
     * many dummies are within 64 blocks" read could not say at all: it saw a count at one instant
     * and could not tell a removal that happened from one that happened and was undone.</p>
     *
     * @param log which log is being read, for the failure message — a mark belongs to ONE of them
     */
    private static void assertRemovedThisScenariosDummy(Events events, long mark, int dummyId,
                                                        String log) throws Exception {
        String removals = events.since(mark, "entity_removed");
        // Printed on a GREEN run, not only inside the failure: this record and its reader are both
        // new, and a defect in the READER cannot be found in a channel that opens only when the
        // SUBJECT breaks. It is also what tells the next reader what normal looks like here.
        // The DROP COUNT is printed with it, and that is not decoration: this type's ring turned
        // over 2605 times per leg on the run that introduced it, with every assertion passing. A
        // reader who only ever sees the records cannot tell a quiet log from a truncated one.
        System.out.println("[vs-pilot-station] " + log + " removals for e=" + dummyId + ": "
                + Events.records(removals)
                + " (evicted: " + Events.droppedOf(removals, "entity_removed") + ")");
        // The composition of what fills that ring was measured once, with
        // `fieldLines(since(0, "entity_removed"), "cls")` here, when the ring held 256 per type —
        // the numbers below are that measurement and are left as taken: 255 of 256 records were
        // `EntityFallingBlock` (every scenario bulk-fills its build site and the sand dies on
        // landing), which is why that class is now skipped by the recorder. What remains is passive
        // mobs leaving loaded chunks — 67 evictions across both legs of this class, against a
        // window of a few ticks between each mark and its read. The measurement is not left in: it
        // prints 256 lines, and the eviction count above is what a reader needs.
        assertTrue("the mount dummy this scenario seated the bot on (e=" + dummyId + ") must be the"
                        + " entity that was REMOVED on the " + log + " — a removal of something"
                        + " else satisfies the chain's type and says nothing about this seat: "
                        + removals,
                Events.countRecords(removals, "e", String.valueOf(dummyId)) > 0);
    }

    /**
     * The CLIENT's own world lost the dummy — the replication half, and an unmissable one.
     *
     * <p>The client removes it a tick or so after the server does (the destroy-entity packet marks
     * it dead; {@code WorldClient.tickEntities} then sweeps it), so this is a wait rather than a
     * read. It replaces {@code reportEntities("EntityDummy", 64)} at the end of each leg: a count of
     * what is nearby NOW is a sample, it is answered by any dummy in range including a neighbour's,
     * and its zero is equally produced by a client that never had the entity at all.</p>
     */
    private void awaitDummyRemovedOnClient(long clientMark, int dummyId) throws Exception {
        String seen = clientEvents().awaitField(clientMark, "entity_removed","e", dummyId,
                "the destroyed station's mount dummy (e=" + dummyId + ") must be removed from the"
                        + " CLIENT's world too — the server's removal is on the chain above, so an"
                        + " expiry here is a replication statement and not an open question about"
                        + " whether the seat let go of him", RELEASE_BUDGET_TICKS);
        System.out.println("[vs-pilot-station] client removal for e=" + dummyId + ": "
                + Events.records(seen)
                + " (evicted: " + Events.droppedOf(seen, "entity_removed") + ")");
    }

    private static boolean isRiding(JsonObject riding) {
        return riding != null && riding.has("riding") && riding.get("riding").getAsBoolean();
    }

    /**
     * This ship's altitude, asked BY IDENTITY — the only form that survives what this class does.
     *
     * <p>Every reading here is taken of a ship that is CLIMBING, and it is read against the base it
     * launched from: a bounded nearest-ship query at that base answers {@code managed:false} as soon
     * as the climb clears the bound, and an unbounded one answers about whichever neighbour's craft
     * is now closest. Both are altitudes, neither is this ship's, and both look exactly like a real
     * reply — which on a shared world is the whole hazard.</p>
     */
    private double shipY(String shipId) throws Exception {
        return readDouble(shipInfoById(shipId), POS_Y);
    }

    private double readDouble(String json, String field) {
        double value = Reply.of(json).number(field);
        return value;
    }

    private ShipAssembly assembleFixture(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int baseX = site.x, baseY = site.y, baseZ = site.z;
        // FIRST link: the volume the craft is built in and FLOWN out of is EMPTY, measured by the
        // air fill's own `placed`. Open air, so this ASSERTS rather than digs — a craft climbing on
        // a held key out of a ten-block pit meets its rim, and the red then accuses the destruction
        // handler this class exists to test.
        return ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(), VARIANT, 2, 16,
                "the hull, and the first blocks of the lane it climbs before the seat is broken");
    }
}
