package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.ServerOnly;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Both answers the space-entry crossing can give a pilot who flies his ship through the atmosphere
 * ceiling under his own power — GRANTED and REFUSED — on one client.
 *
 * <ul>
 *   <li><b>Granted.</b> He arrives in the cell still seated, not falling, still in control, and
 *       carrying the durable aboard record a logout in space is restored from. A play-tested failure
 *       of this seam reported exactly the inverse: the pilot off his ship, falling, in a black
 *       cell.</li>
 *   <li><b>Refused.</b> A refusal costs him nothing: the gate decides {@code REFUSED_POOL_FULL} and
 *       he stays in his seat, in the launch world. The historical defect was an order-of-operations one — the
 *       crew was captured (dismounted, mounts retired) BEFORE the pool was asked, so a refusal left
 *       the pilot standing beside a ship that never went anywhere.</li>
 * </ul>
 *
 * <p>Both fly the real on-ramp: a real client on the pilot seat holds the real vertical-up key and
 * the flight computer's own tick notices the ship above the dimension's orbit line. Every earlier
 * entry test started the crossing artificially, so nothing verified the seam a player actually flies
 * through. Each leg opens with an in-run CONTROL leg — plain flight far below the line — so a red
 * indicts the crossing rather than the cockpit.</p>
 *
 * <h2>What made these one class</h2>
 *
 * <p>They were two, each paying its own server + client boot because each wrote its own
 * {@code stellurgy.cfg}. The settings never disagreed: both want the same
 * {@code orbitHeight=255}, and only one cares about the pool size. What they really contend for is
 * the POOL ITSELF, in opposite directions — one needs room in it, the other needs none — and that is
 * a shared-world problem with three shared-world answers, none of which is "put the world back":</p>
 *
 * <ol>
 *   <li>the pool is SIZED for what the family does — one slot for the ship that settles, one for the
 *       cells the refusing scenario fills and hands back ({@link #seedGameDirectory});</li>
 *   <li>{@link #resetFamilyStateBeforeTeleport} releases the PROBE-held cells and nothing else: a
 *       settled craft leaves a cell by descending, and evicting one would make every later assertion
 *       about a subsystem no player can reach;</li>
 *   <li>each scenario MEASURES the state its premise names instead of assuming it — the refusing one
 *       occupies until the pool says exhausted, and claims only that its own craft is not in the
 *       ledger (asked by its durable id), never that space is globally empty.</li>
 * </ol>
 *
 * <p>So neither scenario depends on which of them ran first.</p>
 *
 * <p>Setup shortcuts, named: the bot boards via the {@code vs seat-mount} probe + mount-entity (the
 * harness cannot right-click a post-assembly ship-subspace block); pool pressure comes from a
 * probe-held cell occupant, not ten real ships. Neither changes the path under test — the flight
 * computer's own tick fires the entry against the production subsystem.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSShipEntryClientGroupTest extends AbstractSharedVsClientTest {

    @Override
    protected String subsystem() {
        return "vs-ship-entry";
    }

    private static final String DUMMY_ID = "dummyId";
    private static final String LEDGER = "ledger";

    /**
     * The five links a GRANTED entry is, in the order production commits them: the hull is cut into
     * the cell, THEN the gate records its decision (STARTED is decided by the cut having succeeded, so
     * it comes second — measured, the first draft of this constant had them the other way round and
     * the chain said so on its first run), the pose is written on the arrived hull, the crew is put
     * back on it, and the ledger is told where the ship now is. Each is a test-only mixin at the seam
     * where production performs it ({@code MixinShipCrossingServiceEvents},
     * {@code MixinShipEntryControllerEvents}, {@code MixinVSShipCrossingOpsEvents}, {@code MixinShipLedgerEvents}).
     */
    private static String[] entryChain() {
        return dev.stannismod.stellurgy.test.Chains.grantedEntry();
    }

    private static final String SLOT_DIMS = "slotDims";
    private static final String SLOT_DIM = "slotDim";
    private static final String AFC_X = "afcX";
    private static final String AFC_Y = "afcY";
    private static final String AFC_Z = "afcZ";

    /** The account every client harness launches under; the server keys his player data by it. */
    private static final String BOT = "ForgeTestClient";

    private static final String VARIANT = "with-pilot-seat";
    // THE HEIGHT AND THE GROUND BOTH COME FROM THE ALLOCATED SITE NOW, and the reason this class is
    // worth a note is what the old spelling cost. Its Y was a hard-coded 64 until 2026-09-14, and
    // this is the class the pinned-seed survey had already convicted: the refused leg's base at
    // 3000/3000 is FOREST CANOPY on ground at y=71..79, so a fixture at 64 stood seven to fifteen
    // blocks inside the landscape while its pre-clear dug a shaft through it. Neither leg wants
    // ground — one craft climbs through the orbit line and the other is refused at it. The site
    // counter could not see any of it, because the constant was spelled `BY` and none of its four
    // patterns match that; the class was found by measurement instead. Asking for a site is what
    // makes a spelling irrelevant.

    /**
     * The atmosphere ceiling this family STATES for the overworld, as a planet file's
     * {@code <orbitHeight>} would: the lowest line production accepts (the top of the block band), so a
     * powered climb is seconds rather than the minutes Earth's own 100 000-block line costs. The trigger
     * predicate is the same whatever the number.
     */
    private static final int ORBIT_LINE = dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y;

    /** Control leg: the ship must demonstrably fly at all before either entry leg means anything. */
    private static final double MIN_CONTROL_CLIMB = 1.0;

    /** Arrival free-fall discriminator: two seconds of genuine free fall drop ~20 blocks; a parked
     *  ship's settle jitter is well under this. */
    private static final double MAX_ARRIVAL_SINK = 5.0;

    /**
     * Ticks the arrived hull is given to brake out its cruise once the cruise is zeroed, before the
     * pilot's key is asked to lift it.
     *
     * <p>Measured 2026-09-28 in {@code VSShipUnmannedCruiseTest}: a hull braking from full cruise
     * read +10.9, +0.7, 0, 0 blocks over four ten-tick slices — stopped inside 20 ticks. Twice that.</p>
     */
    private static final int CRUISE_BRAKE_TICKS = 40;

    /** The ship's durable NAME, from the assembler that minted it: unlike its physics id, it
     *  survives the crossing, so it is how the arrived craft is found in its cell. */
    private String durableShipName;

    /**
     * Ticks between two reads of the arrival's own records — the step {@link Events}'s waits
     * advance by, so a budget expressed in ITERATIONS (as the loops here were) converts by
     * multiplying. Named because the conversion is otherwise a bare {@code * 5} whose meaning has to
     * be re-derived at every site.
     */
    private static final int ARRIVAL_STEP_TICKS = 5;

    /**
     * The cells this family's PROBE occupants are parked on — a fixed, family-owned list, so the
     * reset can hand them back without having to discover what the previous scenario did.
     */
    private final int[] pressureCells = {90, 91, 92, 93};

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        // TWO slots, and the number is derived rather than chosen. One is the smallest pool a
        // refusal can be provoked in, and it is what each of these scenarios used alone — but a ship
        // that SETTLES holds its slot for the rest of the class and nothing may take it back: a
        // settled craft leaves a cell by descending, so a reset that unbound it would be fault
        // injection dressed as housekeeping. So the pool carries one slot for the scenario that can
        // settle a ship, plus one the refusing scenario can fill and hand back. A third scenario that
        // settles would need a third slot.
        seed.config("performance", "I:spaceCellPoolSize", 2, getClass());
    }

    /**
     * Hand back the cells this family's PROBE occupants hold — and nothing else.
     *
     * <p>The pool is the one thing these two scenarios pull in opposite directions: the refusing one
     * fills it, the granted one needs room in it. What this does NOT do is evict a ship that has
     * SETTLED — a settled craft leaves a cell by descending, so unbinding one here would be fault
     * injection dressed as housekeeping, and every later assertion would then be about a subsystem no
     * player can reach. The pool is sized for that instead; see {@link #seedGameDirectory}.</p>
     *
     * <p>Asserted like every other channel on this base: a scenario that started with the pool still
     * full would report the SYMPTOM — an entry refused, or granted, for a reason that is not its
     * own.</p>
     */
    @Override
    protected void resetFamilyStateBeforeTeleport() throws Exception {
        super.resetFamilyStateBeforeTeleport();

        // The low line every scenario here climbs through, stated before each one and read back: a
        // scenario that ran against Earth's own line would sit out its climb budget below it.
        OrbitLine stated = OrbitLine.state(c -> arrange(c).raw(), 0, ORBIT_LINE);
        assertEquals("the overworld's orbit line must be the one this family states: " + stated,
                ORBIT_LINE, stated.line());

        SubsystemStatus status = SubsystemStatus.read(c -> read(c).raw());
        if (!status.registered) {
            // Nothing to hand back — the subsystem is not up, and the scenario's own arrangement says
            // so far more usefully than a reset would.
            return;
        }
        for (int cell : pressureCells) {
            String released = arrange("stellurgytest space release " + cell + " 0 0").raw();
            assertTrue("a probe-held cell must be handed back between scenarios, or the next"
                    + " scenario's pool is full for a reason that has nothing to do with its own"
                    + " premise. cell=" + cell + " reply=" + released,
                    Reply.of(released).ok());
        }
        scenario().record("spaceAtStart", read("stellurgytest space subsystem-status").raw().replace('\n', ' '));
    }

    // ── granted: he flies up, and arrives seated and in control ─────────────────────────────────

    /**
     * A pilot who flies his own ship through the orbit line arrives in its cell still seated, not
     * falling, in control of it, and carrying the aboard record.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the entry", member = "ShipEntryController#requestEntry",
            at = "if (shipId == null) {", replacedBy = "if (Boolean.TRUE) return decided(Decision.COOLDOWN, shipId, now); if (shipId == null) {",
            fails = "a ship climbing under its own power past the orbit line", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the key reaches the computer", member = "CrewTransfer#boundDummyForMount",
            at = "dummy.setSeatPos(seatPos);", replacedBy = "dummy.setSeatPos(seatPos.up(3));",
            fails = "with input = set in dim 3", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the key lifts the ship", member = "TileAdvancedFlightComputer#setPilotInput",
            at = "this.pilotInput = input;",
            replacedBy = "this.pilotInput = world != null && world.provider.getDimension() != 0 && input != null"
                    + " ? FreeFlightInput.zero() : input;",
            fails = "the pilot must still CONTROL his ship after the crossing", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(40);",
            why = "a fall is a value, not an event; no record answers.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CRUISE_BRAKE_TICKS);",
            why = "CRUISE_BRAKE_TICKS for the hull to brake out the zeroed cruise (see the constant for the"
                    + " measurement).")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "climbOnPilotKey(clientDim, PILOT_THRUST_DOSE_TICKS, \"the pilot must still CONTROL his\"",
            why = "a dose of thrust on the ARRIVED ship's own world clock, from the key's arrival at its computer"
                    + " — that arrival is the first half of the contract and a link, so a seat binding that"
                    + " does not carry his input fails naming it rather than as a ship that would not climb —"
                    + " and one reading of his rendered altitude once the release has arrived.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS,",
            why = PilotThrust.THRUST_DOSE_CLAIM)
    public void aPilotWhoClimbsThroughTheCeilingArrivesSeatedAndInControl() throws Exception {

        SubsystemStatus status = SubsystemStatus.read(c -> read(c).raw());
        scenario().requireArranged("the production space subsystem must be REGISTERED - the seeded "
                + "config opts it in: " + status.raw(), status.registered);

        int budget = 40;
        // Allocated, not chosen: the granted leg's ground is this scenario's own plot.
        final FixtureSite site = site();
        String shipUuid = boardAssembledCraftAt(site, budget);
        double yRest = shipY(shipUuid);
        scenario().requireArranged("the ship must report an altitude before it is flown: "
                + shipInfoById(shipUuid), !Double.isNaN(yRest));

        // ---- CONTROL LEG: plain flight works far below the line, or the entry leg is void. ----
        //
        // A dose of thrust from the key's arrival, and one reading: the key's ARRIVAL at the computer
        // is the link, and the altitude it bought is read while the key is still down, because the
        // entry leg below goes on climbing on the same held key.
        // BOTH MARKS GO BEFORE THE KEY, because the key is the climb: it is held from the control leg
        // straight through the entry, and nothing but the craft's own authority decides how soon it
        // reaches the line. Measured 2026-09-30: a hull with actuators tracks the cruise ramp
        // (40/60 blocks per second per tick) and was already cut into its cell when marks taken after
        // the control reading were placed — `ledger_settled` was the fifth record of the window and
        // `cell_crossing_begun` preceded it. The control leg itself writes none of the chain's links.
        Events events = serverEvents();
        long entryMark = events.markInstrumented();
        long clientMark = clientEvents().mark();
        try {
            holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS, "control leg: the pilot's held vertical key"
                    + " must reach his flight computer before any climb can be asked of it");
            double yControl = shipY(shipUuid);
            scenario().requireArranged("control leg: the pilot must be able to fly AT ALL before the "
                            + "entry leg can indict the crossing. yRest=" + yRest + " -> " + yControl
                            + " after " + PILOT_THRUST_DOSE_TICKS + " ticks of held thrust",
                    !Double.isNaN(yControl) && yControl - yRest >= MIN_CONTROL_CLIMB);
            System.out.println("[GATE-STATS after control leg] " + clientGateStats());

            // ---- ENTRY LEG: keep climbing until the entry is COMMITTED, as the server's own chain
            // of events: the gate decided, the hull was cut into the cell, its pose was written, the
            // crew was put back on it, and the ledger was told. The old form polled the ledger's SIZE
            // and reported "ledger=0" for a refusal, a failed cut, a stalled re-seat and a slow climb
            // alike; a red here now names the first link that did not happen and prints the ones
            // that did. Both marks are taken before the climb can reach the line.
            // THE MULTIPLIER STAYS: a held key is sampled and re-sent per CLIENT TICK (on change,
            // plus a re-assert every PilotInputCadence.REPEAT_TICKS), so a loaded box stretches the
            // climb through the client's TICK rate. NOT per rendered frame — that reading was
            // refuted 2026-08-21. 4 000 ticks is the old 800 polls of 5.
            int climbBudget = 4000;
            events.assertChain(entryMark, "a ship climbing under its own power past the orbit line ("
                    + ORBIT_LINE + ") must be taken by the entry crossing and SETTLE in a cell - the"
                    + " whole on-ramp a real player flies", climbBudget, entryChain());
            String decisions = events.since(entryMark, "entry_decided");
            System.out.println("[GATE-STATS after entry leg] " + clientGateStats());
            assertTrue("the entry gate must have GRANTED this entry (STARTED), whatever else it decided"
                    + " along the way: " + decisions, Events.anyRecordHas(decisions, "decision", "STARTED"));
        } finally {
            bot().releaseKey(Keyboard.KEY_R);
        }

        // ---- ARRIVAL: the three play-reported symptoms, measured from the client. -------------
        SubsystemStatus statusAfter = SubsystemStatus.read(c -> read(c).raw());
        int[] pooledDims = statusAfter.slotDims();
        scenario().requireArranged("subsystem-status must list slot dims: " + statusAfter.raw(),
                pooledDims.length > 0);
        StringBuilder joinedDims = new StringBuilder();
        for (int dim : pooledDims) {
            joinedDims.append(joinedDims.length() == 0 ? "" : ",").append(dim);
        }
        String slotDims = "," + joinedDims + ",";

        // (1) The client's OWN world is a slot dim (the client followed the crossing) — read off the
        // client's own record of its dimension changes since the mark, not sampled: a world rebuilt
        // twice between two samples shows one change or none, and the records show both, in order.
        // THE MULTIPLIER STAYS. This waits for state the SERVER restores on login to arrive at the
        // client and be applied - a round trip whose latency is the machine's, not the game's.
        int arrivalBudget = 40;
        String dimChanges;
        try {
            dimChanges = clientEvents().awaitMatching(clientMark, "client_dimension_changed",
                    seen -> slotDims.contains("," + lastDimOf(seen) + ","),
                    "ending in one of the subsystem's slot dims [" + joinedDims + "]",
                    "after a granted entry the CLIENT itself must be in a space-cell dimension -"
                            + " the pilot follows his ship through the seam",
                    arrivalBudget * ARRIVAL_STEP_TICKS);
        } catch (AssertionError never) {
            throw new AssertionError(never.getMessage() + " | subsystem status: " + statusAfter.raw());
        }
        int clientDim = lastDimOf(dimChanges);

        // (2) Still seated. A LINK, not a pair of samples: the crossing re-assembles the ship, the
        // server tells his client who is riding what, and his client PERFORMS that mount — so the
        // seat coming back is a record, and with the mark taken before the climb it cannot be missed.
        // The form this replaces read `riding` twice with a wait between, reasoning that a lost seat
        // reads true for a packet-lag moment but never twice; that is guessing at an EDGE from two
        // samples of a level, and it says nothing about when, or how often, the seat changed hands
        // in between.
        //
        // Matched on the mount having SUCCEEDED rather than on who performed it: this log is one
        // client's, the recorder writes only for players, and the harness runs a single bot on it. A
        // scenario with a second player on the same client would have to name him (`who`).
        try {
            clientEvents().awaitMatching(clientMark, "mount",
                    seen -> Events.countRecords(seen, "ok", "true") > 0,
                    "seating him (ok:true)",
                    "the pilot who FLEW his ship into space must still be in his seat on arrival -"
                            + " a crossing must never stand him up",
                    arrivalBudget * ARRIVAL_STEP_TICKS);
        } catch (AssertionError never) {
            // Which silence: a crossing that never re-seated him and a recorder that never wove are
            // the same empty window, and they ask for opposite investigations.
            Events.assertInstrumentRan(clientEvents().since(clientMark, "mount"),
                    "entity_mount_writes", "the client's own mounts must be observed at all before an"
                            + " absent one can be read as a pilot the crossing stood up");
            throw new AssertionError(never.getMessage() + " | seat delivery: "
                    + seatDelivery());
        }
        // Position-writer timeline for the arrival, printed win-or-lose: the harness deletes its
        // child workdirs on close, so the only way to read the writers post-run is through the
        // test's own stdout. Both halves come from their side's event log, which test-only mixins
        // feed — the client half used to be a static-field read of a ring that production carried.
        System.out.println("[ARRIVAL-TRACE server] " + read("stellurgytest vs arrival-trace").raw());
        for (String writer : new String[]{"pos_jump", "vel_jump", "mount", "dismount"}) {
            System.out.println("[ARRIVAL-TRACE server " + writer + "] " + serverEvents().since(0, writer));
        }
        System.out.println("[ARRIVAL-TRACE client] " + clientEvents().since(0));
        // ...and the end state, read ONCE now that the link has established it happened.
        JsonObject riding = bot().reportRidingEntity();
        assertTrue("the pilot must still be ON the seat his client was given, and not have been"
                        + " taken off it again: " + riding
                        + " delivery=" + seatDelivery(),
                isRiding(riding));

        // (3) Not falling: over a two-second window the client-rendered altitude must not sink
        // like a body in free fall.
        double y0 = clientPlayerY();
        advanceServerAndClient(40);
        double y1 = clientPlayerY();
        assertTrue("the arrived pilot must NOT be in free fall (clientY " + y0 + " -> " + y1
                        + " over 40 ticks; free fall sinks ~20). riding=" + bot().reportRidingEntity(),
                (y0 - y1) < MAX_ARRIVAL_SINK);

        // (4) Still in control: the key lifts the ARRIVED ship - measured from the rider's own
        // client-rendered altitude (the pilot rides what the key moves).
        //
        // From REST, and that is an arrangement this verdict cannot do without: he flew through the
        // ceiling on a held key, which ramped the Flight-Assist cruise up, and the cruise crosses
        // with the craft. With the arrived computer IGNORING his input the ship still climbed ~52
        // blocks over this dose on that cruise alone and the verdict passed (measured 2026-09-28).
        // So the cruise is zeroed by probe — not by his keys, which are what is under test — and the
        // hull is given time to brake before the key is asked anything.
        String arrivedShipId = dev.stannismod.stellurgy.test.ShipIdentity.awaitPhysicsIdOf(
                c -> read(c).raw(), serverEvents(), clientDim, durableShipName, arrivalBudget * 5);
        String zeroed = arrange("stellurgytest vs ff-cruise-by-id " + clientDim + " " + arrivedShipId
                + " 0 0 0").raw();
        scenario().requireArranged("the arrived ship's cruise must be zeroed before his key is"
                + " judged, or its own climb answers the question: " + zeroed,
                Reply.of(zeroed).bool("afcResolved"));
        advanceServerAndClient(CRUISE_BRAKE_TICKS);
        final double before = clientPlayerY();
        try {
            climbOnPilotKey(clientDim, PILOT_THRUST_DOSE_TICKS, "the pilot must still CONTROL his"
                    + " ship after the crossing - the fresh seat binding on the re-assembled ship must"
                    + " carry his held key to its flight computer");
        } catch (AssertionError keyNeverArrived) {
            throw new AssertionError(keyNeverArrived.getMessage() + " | delivery=" + seatDelivery(),
                    keyNeverArrived);
        }
        double after = clientPlayerY();
        assertTrue("the pilot must still CONTROL his ship after the crossing - the fresh seat "
                        + "binding on the re-assembled ship must carry his input. clientY " + before
                        + " -> " + after + " after " + PILOT_THRUST_DOSE_TICKS + " ticks of thrust"
                        + " (need +" + MIN_CONTROL_CLIMB + ") delivery=" + seatDelivery(),
                !Double.isNaN(after) && after - before >= MIN_CONTROL_CLIMB);

        // (5) He carries the durable aboard record. That record - not his dimension id, which is a
        // per-boot slot number - is what a logout in space is restored from; without it the login
        // lands him at his overworld spawn with no message while his ship stays in orbit. The pilot
        // who boarded on the PLANET and flew up is precisely the route that never produced one while
        // the record was written only by the mount transition. It is maintained from state on the
        // server tick, so it lands some ticks after the arrival — awaited as the record's own WRITE
        // (`aboard_record_stamped`), which a poll of the tag could only see once it persisted.
        serverEvents().await(entryMark, "aboard_record_stamped", "a pilot who flew his own ship into a cell"
                + " must be STAMPED with a durable aboard record - it is the only evidence the login"
                + " restore has that he was ever aboard", arrivalBudget * 5);
        String tag = read("stellurgytest space aboard-tag " + BOT).raw();
        assertTrue("...and the record must READ as aboard once stamped: tag=" + tag + " riding="
                        + bot().reportRidingEntity() + " status=" + read("stellurgytest space subsystem-status").raw(),
                Reply.of(tag).bool("tagged"));
    }

    // ── refused: the gate says REFUSED_POOL_FULL, and he stays in his seat in the launch world ───
    //
    // The name lost "…WithAMessage" when the chat assertion went: what this leg pins is the gate's
    // own decision and the pilot keeping his seat, and a name promising a message the body no longer
    // checks is a name that lies to whoever reads the gate's output. The sort key is unchanged —
    // `aFullPool…` still orders before `aPilot…` under NAME_ASCENDING, which the paragraph below
    // depends on.
    //
    // IT RUNS FIRST, and that is not a style choice. A refusal needs a pool that cannot be MADE room
    // in, and the manager frees a slot by evicting the least-recently-visited bound cell with no
    // occupants. A craft that settled in an earlier scenario leaves exactly such a cell — bound, and
    // idle the moment its crew is gone — and the test cannot hold it, because evicting a settled
    // craft's cell by hand is fault injection dressed as housekeeping. So this scenario has to be the
    // one that holds EVERY slot, which means running before anything settles: the method name sorts
    // it there under NAME_ASCENDING. The premise is verified anyway, so a future reorder fails
    // loudly naming the slot it could not hold rather than silently measuring a granted entry.
    //
    // Measured 2026-08-23, which is how this is known rather than assumed: with the granted leg
    // first, `pool=[3, 4] heldByThisScenario=[4]` and a further occupy answering `exhausted:true` —
    // true at that instant, and forty ticks into the climb the entry evicted slot 3 and was granted.

    /**
     * A ship that climbs through the orbit line while every slot is held is refused, and its pilot
     * keeps his seat.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ShipEntryController#requestEntry",
            at = "return decided(Decision.REFUSED_POOL_FULL, shipId, now);",
            replacedBy = "return decided(Decision.NO_SHIP_POSITION, shipId, now);",
            fails = "with the pool held full, the entry gate must REFUSE for a full pool", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS,",
            why = PilotThrust.THRUST_DOSE_CLAIM)
    public void aFullPoolRefusesTheEntryAndLeavesThePilotSeated() throws Exception {

        SubsystemStatus status = SubsystemStatus.read(c -> read(c).raw());
        scenario().requireArranged("the production space subsystem must be REGISTERED - the seeded "
                + "config opts it in: " + status.raw(), status.registered);

        // Fill the pool with foreign cells and PROVE it is full: a further occupy must come back
        // exhausted, or a later "refused" observation is unattributable.
        //
        // Filled by MEASUREMENT rather than by counting on a pool of one. The seed does ask for one
        // slot, but a scenario whose whole premise is "the pool is full" must not take the pool's
        // SIZE on trust from a config file it does not read — and on a shared client it must not
        // assume the previous scenario left it empty either.

        // Every slot must end up held by a cell of THIS scenario's own, and the reason is the
        // difference between a pool that is full and a pool that can be MADE room in. The manager
        // frees a slot by evicting the least-recently-visited bound cell with NO occupants, and only
        // refuses when every bound cell still has one. A craft that settled in an earlier scenario
        // leaves exactly such a cell: bound, and idle the moment its crew is gone. So "a further
        // occupy comes back exhausted" is true at the instant it is asked and says nothing about the
        // minutes that follow — measured 2026-08-23, the pool answered exhausted before the climb and
        // the entry was granted forty ticks later, evicting that idle cell to make room.
        //
        // The premise this scenario needs is therefore not "the pool says it is full" but "no slot
        // can be freed", and the only way to hold that is to be the occupant of every slot.
        MaterializedCell occupy = null;
        java.util.Set<Integer> pool = slotDimsOfPool();
        scenario().requireArranged("the pool must report its slots before they can be held: " + pool,
                !pool.isEmpty());
        for (int cell : pressureCells) {
            if (slotsHeldByPressureCells().containsAll(pool)) {
                break;
            }
            // The reader refuses the reply that says NEITHER — an unregistered subsystem, which is
            // what the two-substring arrangement check was standing in for.
            occupy = MaterializedCell.at(c -> arrange(c).raw(), cell + " 0 0");
        }
        java.util.Set<Integer> held = slotsHeldByPressureCells();
        scenario().requireArranged("EVERY slot must be held by one of this scenario's own cells, or"
                + " the pool can still free one by evicting an idle neighbour and the entry below is"
                + " granted for a reason that has nothing to do with the refusal path. pool=" + pool
                + " heldByThisScenario=" + held
                + " lastOccupy=" + (occupy == null ? "none" : occupy.raw()), held.containsAll(pool));
        MaterializedCell further = MaterializedCell.at(c -> arrange(c).raw(),
                pressureCells[pressureCells.length - 1] + " 0 0");
        scenario().requireArranged("instrument control: with every slot held by an OCCUPIED cell, a"
                + " further occupy must be REFUSED - else the pool is not actually exhausted and the"
                + " entry would be granted: " + further.raw(), further.exhausted);

        int budget = 40;
        // Allocated, not chosen. The refused leg used to stand a hundred blocks from the granted
        // one by hand; the allocator's stride is what keeps them apart now, and it is checked.
        final FixtureSite site = site();
        String shipUuid = boardAssembledCraftAt(site, budget);
        double yRest = shipY(shipUuid);
        scenario().requireArranged("the ship must report an altitude before it is flown: "
                + shipInfoById(shipUuid), !Double.isNaN(yRest));

        // ---- CONTROL LEG: plain flight works far below the line, or the refusal leg is void. ----
        // The gate's own verdict, awaited as an EVENT: `entry_decided` names which of its eight
        // decisions the entry reached. The chat line is what the PLAYER reads and is still asserted,
        // but it is the second link — a refusal that was decided and never said is a different defect
        // from one that was never decided, and the old form (poll the chat, then guess from the
        // altitude) could not tell them apart.
        Events events = serverEvents();
        long refusalMark = events.markInstrumented();
        // The CLIENT's own mark beside it, and taken here for the same reason: the message he reads
        // and the seat he keeps are both facts of HIS log, and the two logs number independently —
        // asking the client's log about a server sequence compiles, runs, and answers about the
        // wrong numbering.
        long refusalChatMark = clientEvents().mark();
        String decided = null;
        String noDecision = null;
        try {
            // Same shape as the granted leg's control: a dose of thrust from the key's arrival, read
            // BY IDENTITY while the key is still down — this leg's whole subject is a ship LEAVING
            // the base, so the base is the one point it is guaranteed not to be at by the end.
            holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS, "control leg: the pilot's held vertical key"
                    + " must reach his flight computer before any climb can be asked of it");
            double yControl = shipY(shipUuid);
            scenario().requireArranged("control leg: the pilot must be able to fly AT ALL before the "
                            + "refusal leg can indict the entry. yRest=" + yRest + " -> " + yControl
                            + " after " + PILOT_THRUST_DOSE_TICKS + " ticks of held thrust",
                    !Double.isNaN(yControl) && yControl - yRest >= MIN_CONTROL_CLIMB);

            // ---- REFUSAL LEG: keep climbing, on the same held key, until the gate DECIDES.
            // A LINK on the gate's own record, through the shared verb. The FIRST decision, not the
            // last: a refusal arms a cooldown, and the gate then answers COOLDOWN on every later
            // tick the craft is still above the line. The budget is the 800 five-tick reads the
            // hand-rolled loop this replaced was given.
            //
            // That loop also sampled the climb as it went — altitude, velocity, attitude and the
            // pool — for an intermittent red it was built to diagnose. It was a trace riding on a
            // wait, and it is gone with the loop; the failing branch below still reads each of those
            // once, at the moment a missing decision is being reported.
            try {
                String decisions = events.awaitMatching(refusalMark, "entry_decided",
                        seen -> Events.firstField(seen, "decision") != null,
                        "carrying any decision",
                        "a craft climbing under its pilot's key must present itself to the entry"
                                + " gate at the orbit line (" + ORBIT_LINE + ")",
                        800 * 5);
                decided = Events.firstField(decisions, "decision");
            } catch (AssertionError never) {
                noDecision = never.getMessage();
            }
        } finally {
            bot().releaseKey(Keyboard.KEY_R);
        }
        System.out.println("[entryrefused] decided=" + decided + " yRest=" + yRest);
        // The gate is read HERE, after the climb and not during it: it resolves the ship through its
        // subspace yard, which force-loads chunks, and a load source inside the climb it describes
        // would change what it reports. A missing refusal has four explanations - the ship never
        // reached the line, the trigger declined, the entry declined, or nobody was there to tell -
        // and this reading with the craft's altitude separates them. `lastDecision` NEVER-ASKED with
        // the craft under the ceiling is the first of them, and it exonerates the entry path.
        String gate = read("stellurgytest space entry-gate 0 " + shipUuid).raw();

        // THE PRECONDITION, before the verdict: a refusal can only be missing if a refusal was ever
        // ASKED FOR. The gate's own record says whether it was: no `entry_decided` since the mark means
        // the craft never presented itself to the gate at all — it never crossed the line, or the
        // trigger declined — and that says nothing whatever about the refusal path. Declared here
        // rather than folded into the message below, because the two need opposite responses.
        if (decided == null) {
            scenario().step(Scenario.Phase.PRECONDITION,
                    "measure how high the craft actually got before judging the refusal");
            requireUprightForAnAltitudeClaim(shipInfoById(shipUuid),
                    "a climb past the orbit line, which is what makes a refusal possible");
            // "It stopped being reported" has four causes and they need opposite answers: the craft
            // was TAKEN by the crossing (its own ledger entry, and the pilot is in a cell), it was
            // UNLOADED or is GONE (its own lifecycle records say which), or it simply stopped
            // climbing. One reading each, by this craft's ids, and only on the way to a failure.
            SubsystemStatus spaceNow = SubsystemStatus.read(c -> read(c).raw());
            String ledgered = read("stellurgytest space ledger-get " + durableShipName).raw();
            String lives = Events.recordsWhere(events.since(refusalMark, "ship_lifecycle"), "ship", shipUuid)
                    .toString();
            JsonObject where = bot().reportWeather();
            int clientDim = where != null && where.has("dim") ? where.get("dim").getAsInt() : -9999;
            scenario().arrangementFailed("the entry gate recorded NO decision for this climb (the craft"
                    + " is now at " + shipY(shipUuid) + " against an orbit line of " + ORBIT_LINE + "),"
                    + " so no refusal was ever asked for and the absence of a message means nothing."
                    + " The hull is level, so the tilt this class usually dies of is NOT the reason."
                    + " The wait: " + noDecision
                    + " WHICH of the four it is:"
                    + " subsystem=" + spaceNow.raw() + " thisCraftLedgered=" + ledgered
                    + " thisCraftLifecycle=" + lives + " clientDim=" + clientDim
                    + " byId=" + shipInfoById(shipUuid)
                    + " delivery=" + seatDeliveryServer() + " gate=" + gate);
        }

        // THE VERDICT, the gate's own: with every slot held by an occupied cell the only decision a
        // craft above the line can be given is the refusal. Anything else here names a defect in the
        // gate or in the arrangement's hold on the pool, by name.
        String decisions = events.since(refusalMark, "entry_decided");
        assertTrue("with the pool held full, the entry gate must REFUSE for a full pool - its first"
                        + " decision was " + decided + " instead. Every decision since the climb: "
                        + decisions + " gate=" + gate,
                "REFUSED_POOL_FULL".equals(decided));

        // A chat assertion stood here — the pilot's own chat scraped for "space is saturated". It is
        // gone, and not replaced: a chat line is a RENDERING of a game event, and the game event is
        // the verdict asserted immediately above (`entry_decided` = REFUSED_POOL_FULL). Asserting
        // the sentence put the language file, the depth of the client's ring and the harness's own
        // command echoes between this test and its subject, and it said nothing the gate's own
        // decision does not say first.

        // Still seated — and this is an ABSENCE claim, which is the honest shape for it: the crossing
        // may unseat NOBODY until it is granted, so what must be true is that production never took
        // him off his seat, not that two samples happened to catch him on it. An absence needs three
        // things and here they are: the recorder proving it was listening, a positive fact on the
        // SAME side (his client mounted him when he boarded, in this same log), and a window that
        // covers the whole climb — `refusalMark` was taken before it.
        String dismounts = clientEvents().since(refusalChatMark, "dismount");
        Events.assertInstrumentRan(dismounts, "entity_mount_writes",
                "the client's own dismounts must be observed at all before their absence can be read"
                        + " as a pilot who kept his seat");
        assertTrue("the pilot must have been seated on this client at all before 'he was never"
                        + " unseated' says anything: no successful mount was ever recorded here",
                Events.countRecords(clientEvents().since(0, "mount"), "ok", "true") > 0);
        assertTrue("a REFUSED entry must leave the pilot IN HIS SEAT - the crossing may unseat"
                        + " nobody until it is granted, and his client was told to take him off it: "
                        + dismounts + " delivery=" + seatDelivery(),
                Events.countRecordsWithField(dismounts, "who") == 0);
        // ...and he is still on it now, read ONCE.
        JsonObject riding = bot().reportRidingEntity();
        assertTrue("a REFUSED entry must leave the pilot IN HIS SEAT. riding=" + riding
                        + " delivery=" + seatDelivery(), isRiding(riding));

        // Still in the launch world: the ship never crossed, and neither did the pilot.
        JsonObject weather = bot().reportWeather();
        int clientDim = weather.has("dim") ? weather.get("dim").getAsInt() : Integer.MIN_VALUE;
        assertTrue("after a refusal the pilot's client must still be in the LAUNCH dimension "
                + "(0), not a space cell. clientDim=" + clientDim, clientDim == 0);

        // And this craft did not enter space: the refusal was a refusal, not a half-crossing. Asked
        // of the ledger BY THIS CRAFT'S durable id — a craft another scenario settled is none of
        // this one's business, and a count of the ledger cannot tell the two apart.
        String ledgered = read("stellurgytest space ledger-get " + durableShipName).raw();
        Reply ledgerEntry = Reply.of("stellurgytest space ledger-get", ledgered);
        scenario().requireArranged("the ledger must be live to answer whether this craft entered"
                + " space: " + ledgered, ledgerEntry.has("found"));
        assertTrue("a refused entry must ledger NOTHING into space, and the ledger holds this craft ("
                + durableShipName + "): " + ledgered, !ledgerEntry.bool("found"));
    }

    // ── granted, with the arrival's seat refused a mount: he is seated once the world takes one ──

    /**
     * Mount spawns the arrival world is made to refuse. Two, not one: a re-seat that came back for
     * him exactly once by accident would pass one; two make the crossing come back after a refusal it
     * has already come back from.
     */
    private static final int ARMED_MOUNT_REFUSALS = 2;

    /**
     * {@link #boardAssembledCraftAt}'s budget, in the 5-tick polls that helper counts. A DEADLINE on
     * the physics mod building the ship off the game thread, not a measurement: its only effect is how
     * long a ship that never becomes usable takes to fail.
     */
    private static final int SHIP_BUILD_POLLS = 40;

    /**
     * How long the climb from the pad through {@link #ORBIT_LINE} and the crossing's settle may take,
     * in ticks. A DEADLINE for a chain of records, not a measurement: the verdict is the chain, and
     * this bounds only how long a crossing that never completes takes to fail.
     */
    private static final int ENTRY_CHAIN_BUDGET_TICKS = 4000;

    /**
     * This test fails if {@code CrewTransfer#reseat} stops deciding that a pilot whose arriving seat
     * the world refused a mount is NOT seated yet — so that the crossing comes back for him and seats
     * him once the world takes the mount, rather than completing with him standing.
     *
     * <p>The refusal is ARMED ({@link dev.stannismod.stellurgy.test.trace.MountRefusalArming}, fault
     * injection at the world's own answer inside the arrival spawn): a world refusing a fresh seat
     * dummy is real and cannot be provoked on demand. The flight itself is the player's — his own key
     * through the orbit line.</p>
     *
     * <p>SILENT about: a refusal that never lifts. With the fix the crossing then retries until its
     * budget and abandons, and that branch is not exercised here.</p>
     */
    @RedWitness(member = "CrewTransfer#reseat",
            at = "allSeated = false; riderBlocks.add(\"mountRefused: the world refused the mount for seat \"",
            replacedBy = "if (Boolean.FALSE) riderBlocks.add(\"mountRefused: the world refused the mount for seat \"",
            fails = "a pilot whose arriving seat was refused a mount must be seated once the world takes one",
            on = "2026-10-07")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS,",
            why = "the dose of held climb key that lifts the ship from the pad: its ticks are the input; whether"
                    + " the climb then crosses the orbit line and settles is read after it as a chain of records")
    @Pins("SHIPCTL-17")
    @Test
    public void aPilotWhoseArrivalSeatIsRefusedAMountIsSeatedOnceTheWorldTakesOne() throws Exception {
        SubsystemStatus status = SubsystemStatus.read(c -> read(c).raw());
        scenario().requireArranged("the production space subsystem must be REGISTERED - the seeded "
                + "config opts it in: " + status.raw(), status.registered);

        boardAssembledCraftAt(site(), SHIP_BUILD_POLLS);

        String armed = read("stellurgytest invoke-static "
                + dev.stannismod.stellurgy.test.trace.MountRefusalArming.class.getName() + " open "
                + ARMED_MOUNT_REFUSALS).raw();
        scenario().requireArranged("the mount refusals must be armed on the server: " + armed,
                Reply.of(armed).ok());
        int armingHandle = Integer.parseInt(Reply.of(armed).text("returned"));

        Events events = serverEvents();
        long entryMark = events.markInstrumented();
        long clientMark = clientEvents().mark();
        try {
            try {
                holdClimbKeyFor(0, PILOT_THRUST_DOSE_TICKS, "the pilot's held vertical key must reach"
                        + " his flight computer before the climb through the orbit line can be asked");
                events.assertChain(entryMark, "a ship climbing under its own power past the orbit line"
                        + " (" + ORBIT_LINE + ") must be taken by the entry crossing and SETTLE in a"
                        + " cell", ENTRY_CHAIN_BUDGET_TICKS, entryChain());
            } finally {
                bot().releaseKey(Keyboard.KEY_R);
            }

            String refused = events.since(entryMark, "seat_mount_refused");
            Events.assertInstrumentRan(refused, "arrival_mount_refusal",
                    "the arrival world refused the pilot's seat a mount");
            scenario().requireArranged("the arrival world must actually have refused the pilot's seat"
                            + " a mount, or this scenario is the ordinary granted entry: " + refused,
                    !Events.records(refused).isEmpty());

            try {
                clientEvents().awaitMatching(clientMark, "mount",
                        seen -> ClientEvents.endsMounted(clientEvents(), clientMark),
                        "a chain that ENDS in a mount (a mount exists, after every dismount)",
                        "a pilot whose arriving seat was refused a mount must be seated once the world"
                                + " takes one - the crossing may not complete with him standing",
                        CLIENT_REMOUNT_BUDGET_TICKS);
            } catch (AssertionError never) {
                Events.assertInstrumentRan(clientEvents().since(clientMark, "mount"),
                        "entity_mount_writes", "the client's own mounts must be observed at all before"
                                + " an absent one can be read as a pilot the crossing stood up");
                throw new AssertionError(never.getMessage() + " | refusals: " + refused
                        + " | server re-seat: " + events.since(entryMark, "crossing_crew_reseated")
                        + " | blocked: " + events.since(entryMark, "crossing_reseat_blocked"));
            }
            JsonObject riding = bot().reportRidingEntity();
            assertTrue("and he must still be ON that seat: " + riding + " refusals: " + refused,
                    isRiding(riding));
        } finally {
            read("stellurgytest invoke-static "
                    + dev.stannismod.stellurgy.test.trace.MountRefusalArming.class.getName() + " close "
                    + armingHandle);
        }
    }

    // ── arrangement, shared by both scenarios ────────────────────────────────────────────────────

    /**
     * Build a with-pilot-seat craft at the caller's allocated {@code site}, wait for the physics mod
     * to own it, seat the bot on it, and return the ship's IDENTITY.
     *
     * <p>The identity comes from the CREATION, not from a position: the event mark is taken before the
     * assembly is queued, so the {@code ship_spawned} record it is read off is THIS scenario's own ship
     * and can be nobody else's. Both scenarios then fly that ship away from its base — one clean
     * through the atmosphere ceiling — after which a nearest-ship query at the base answers about a
     * neighbour, or about nothing, in exactly the shape of a correct reply.</p>
     */
    private String boardAssembledCraftAt(FixtureSite site, int budget) throws Exception {
        final int bx = site.x, bz = site.z;
        // Stand the client well clear while the fixture is built, then beside it so it stays loaded.
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (bx + 600) + " 120 " + (bz + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, bx + 600, bz + 600,
                "the assembly below must run with no observer near it, and the observer is a client");
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        String assemble = assembleFixture(site, VARIANT);
        scenario().requireArranged("a with-pilot-seat build must route to a ship: " + assemble,
                Reply.of(assemble).ok());
        durableShipName = dev.stannismod.stellurgy.test.ShipIdentity.nameFromAssembly(assemble);
        String shipUuid = awaitShipSpawned(events, spawnMark, "a with-pilot-seat assembly must create"
                + " a VS ship in the physics registry — its record is where this scenario's ship"
                + " identity comes from, and every later question about the craft is keyed on it");
        long approachMark = clientEvents().mark();
        arrange("tp @a " + (bx + 0.5) + " " + (site.y + 6) + " " + (bz + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, bx + 0.5, bz + 0.5,
                "the client's ARRIVAL is what pulls the ship's chunks, so what is asked of the"
                        + " ship below is only answerable because a client got here");

        // The spawn record above is the registry's account of an ADD; it does not say the physics
        // object is LOADED, and an unloaded ship is not ticked and cannot be flown. So the load is
        // still waited for — on production's own ship_usable event, which has no distance term to be
        // wrong about. The mark is spawnMark, taken BEFORE the assembly: the event fires once per
        // load and is not a state to poll, so a mark taken here would wait for something already past.
        // THE MULTIPLIER IS IN THE BUDGET the caller passed. What it waits on is VS building the ship
        // on its OWN thread, off the game loop: that work finishes in wall-clock time, so a busy box
        // genuinely needs more game ticks to elapse before it is done. The caller's budget counts
        // 5-tick polls, so it is multiplied by 5 to keep the same wall-clock in Events.await's ticks.
        awaitShipUsable(events, spawnMark, shipUuid, budget * 5);

        // The craft's attitude BEFORE anyone boards it. The pilot's throttle is a BODY-frame command
        // (FreeFlightPhysics.shipVelocityCommand maps it through the attitude), so a hull that is not
        // upright turns "climb" into a diagonal - and the attitude controller pins its reference to
        // wherever the ship IS whenever the pilot commands no rotation, so a tilt acquired once is
        // held. This read separates "assembly left it crooked" from "flying tilted it", which the
        // climb trace alone cannot.
        String atRest = shipInfoById(shipUuid);
        double restUpY = ShipInfo.upYOrNaN(atRest);
        System.out.println("[vs-entry] attitude AT REST, pre-boarding: upY="
                + (Double.isNaN(restUpY) ? "?" : String.valueOf(restUpY))
                + " :: " + atRest.replace('\n', ' '));

        // OFF THE PAD before anyone flies. Both legs of this class are about altitude — one climbs
        // through the ceiling, the other has to reach it for a refusal to be asked for — and a craft
        // launched from a pad is tipped by the substrate's collision response and then holds the
        // tilt. The lift is asserted, including that the craft came up level.
        liftClearOfThePad(shipUuid, PAD_CLEARANCE_BLOCKS);

        // The lift's own cruise hold can be disarmed on the first unparked physics step after teleport:
        // rigid teleport parks the ship before physics adopts the written pose, and the collider's
        // accumulated support from the pad is read by the controller before post-collision applies the
        // teleport and clears velocity, so the touchdown rule fires once in open air and clears
        // stationKeeping. Those stale contacts and the adoption have both run during the lift's own
        // unparked ticks; re-arming the zero cruise now arms a hover that nothing stale can disarm, and
        // a short window brakes the fall already picked up before anyone measures a resting altitude.
        String hoverArmed = arrange("stellurgytest vs ff-cruise-by-id 0 " + shipUuid + " 0 0 0").raw();
        scenario().requireArranged("re-arming hover after lift clearance must resolve the flight"
                + " computer: " + hoverArmed, Reply.of(hoverArmed).boolOr("afcResolved", false));
        settleHoverWindow();

        // Board post-assembly (the proven path - boarding variants have their own test).
        SeatMount mountInfo = SeatMount.onShip(c -> arrange(c).raw(), 0, shipUuid);
        long seatMark = clientEvents().mark();
        String mount = arrange("stellurgytest player mount-entity " + mountInfo.requireDummyId()).raw();
        scenario().requireArranged("bot must mount the seat dummy: " + mount,
                Reply.of(mount).bool("mounted"));
        awaitClientMount(seatMark, "the pilot's client must perform the seating before he flies",
                SEAT_LINK_BUDGET_TICKS, " | server said: " + mount);

        return shipUuid;
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, 30);",
            why = "a hover braking the residual fall velocity left by lift clearance settles over physics"
                    + " steps and publishes no completion record; thirty server ticks are 1.5 seconds of"
                    + " game time, and more ticks only add held hover ticks")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, 30);",
            why = "the hover is integrated on the server's ship world; the resting altitude read afterwards"
                    + " is the server's own ship report")
    private void settleHoverWindow() throws Exception {
        GameTicks.advanceWorld(serverClient(), 0, 30);
    }

    private String assembleFixture(FixtureSite site, String variant) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int baseX = site.x, baseY = site.y, baseZ = site.z;
        // FIRST link: the volume is EMPTY, measured by the air fill's own `placed`. Open air, so
        // this ASSERTS rather than digs — and for this class the pre-clear it replaces was cutting
        // a shaft through a forest canopy, since the refused leg's plot is wooded ground at
        // y=71..79 on the pinned seed.
        return RocketFixture.assembleBuilt(site, c -> act(c).raw(), RocketFixture.placeAt(site, c -> arrange(c).raw(), variant, 2, 16,
                "the craft that climbs to the orbit line, and the first blocks of that climb"));
    }

    // ── observation helpers ─────────────────────────────────────────────────────────────────────

    /** The pool's own slot dimension ids, from the subsystem's report. */
    private java.util.Set<Integer> slotDimsOfPool() throws Exception {
        SubsystemStatus status = SubsystemStatus.read(c -> read(c).raw());
        java.util.Set<Integer> dims = new java.util.LinkedHashSet<Integer>();
        for (int dim : status.slotDims()) {
            dims.add(dim);
        }
        return dims;
    }

    /**
     * Which slots this scenario's OWN pressure cells are bound to right now.
     *
     * <p>Asked per cell rather than inferred from the occupy replies: a cell can be evicted out from
     * under its occupant record between one probe call and the next, and the whole point of this
     * reading is to catch exactly that.</p>
     */
    private java.util.Set<Integer> slotsHeldByPressureCells() throws Exception {
        java.util.Set<Integer> held = new java.util.LinkedHashSet<Integer>();
        for (int cell : pressureCells) {
            String reply = read("stellurgytest space cell-slot " + cell + " 0 0").raw();
            // absence is the answer: this is the wait, and "the flag is not there yet" is
            // the state it exists to sit through.
            if (!Reply.of(reply).boolOr("managerLoaded", false)) {
                continue;
            }
            Reply slot = Reply.of("stellurgytest space slot-status", reply);
            if (slot.has(SLOT_DIM)) {
                held.add(slot.integer(SLOT_DIM));
            }
        }
        return held;
    }

    /** The NAMED ship's altitude, or {@code NaN} while it is reporting none (the cut, for instance). */
    private double shipY(String shipUuid) throws Exception {
        String reply = shipInfoById(shipUuid);
        return ShipInfo.isLoaded(reply) ? ShipInfo.of(reply).y : Double.NaN;
    }

    private double clientPlayerY() throws Exception {
        JsonObject state = bot().reportState();
        return state.has("playerY") ? state.get("playerY").getAsDouble() : Double.NaN;
    }

    // `chatLineContaining` lived here: it scraped the last eight chat lines for a rendered sentence.
    // Both of its callers now await production's own `chat_message_sent` record by translation KEY —
    // which sees a message the ring has already dropped, does not move when the language file does,
    // and says the server SENT it rather than that a scrape happened to catch it.

    /**
     * The pilot-input gate discriminators — the delivery chain, both halves, this scenario's — and
     * what the server and the client say about the ship. The client half's record carries the client
     * tick it was taken on in its envelope, which is what the reflective read of the harness's tick
     * counter used to add here.
     */
    private String clientGateStats() throws Exception {
        return "delivery=" + seatDelivery()
                + " wallMs=" + System.currentTimeMillis()
                + " shipData=" + read("stellurgytest vs player-ship-data").raw()
                + " riding=" + bot().reportRidingEntity();
    }

    /**
     * Why a ship that IS being commanded is not moving — read only on the failing path.
     *
     * <p>The delivery trace exonerates the packet chain (received == delivered, the guard and the AFC
     * both resolved), and the climb trace shows the ship pinned. What those two cannot separate is
     * what happens AFTER the input lands: the tile being reconstructed under the ship (a fresh
     * {@code afcIdentity} between reads means a command written to one instance is invisible to the
     * next), the controller never being invoked ({@code controllerTicks} flat), this ship's computer
     * never being collected as a force controller at all ({@code controllers} 0), the physics loop
     * skipping the ship on one of its three conjuncts, or a command that never became a velocity
     * ({@code pilotCmdVel}). Those need opposite fixes, which is why they are separate fields — and
     * why a red that reports none of them can only be answered by guessing.
     *
     * <p>Read HERE and not in the climb loop on purpose: {@code phys-diag} force-loads the computer's
     * chunk, so sampling it along the way would make the watcher a load source in the very climb it
     * is watching.
     */
    private String physDiag(String gateJson, String shipUuid) throws Exception {
        Reply gate = Reply.of("the entry gate readout", gateJson);
        if (!gate.has(AFC_X) || !gate.has(AFC_Y) || !gate.has(AFC_Z)) {
            return "(the gate readout named no flight computer, so its state cannot be read)";
        }
        return read("stellurgytest vs phys-diag 0 " + shipUuid + " "
                + gate.integer(AFC_X) + " " + gate.integer(AFC_Y) + " " + gate.integer(AFC_Z)).raw();
    }

    private static boolean isRiding(JsonObject riding) {
        return riding != null && riding.has("riding") && riding.get("riding").getAsBoolean();
    }

    /**
     * The dimension of the LAST {@code client_dimension_changed} record in a reply — where the client
     * is now — or {@link Integer#MIN_VALUE} when it holds none.
     *
     * <p>The last one, because the records are a sequence and a crossing can rebuild the world more
     * than once: a reader taking the first would answer with the world he passed through.
     * {@link Integer#MIN_VALUE} rather than a dimension id for "no record", so an unanswered window
     * can never be mistaken for a world.</p>
     */
    private static int lastDimOf(String dimChangeReply) {
        int dim = Integer.MIN_VALUE;
        for (String record : Events.records(String.valueOf(dimChangeReply))) {
            double value = Events.number(record, "dim");
            if (!Double.isNaN(value)) {
                dim = (int) value;
            }
        }
        return dim;
    }
}
