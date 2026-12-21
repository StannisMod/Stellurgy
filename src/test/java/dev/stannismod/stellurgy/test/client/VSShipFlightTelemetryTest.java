package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.ServerOnly;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The full-path tier-2 flight e2e: a bot flies a real Valkyrien Skies ship with real keys, a real
 * mouse and a real camera, and every assertion reads something the CLIENT itself produced.
 *
 * <p>Each test pins one behaviour a hands-on playtest found broken, so each would have failed before
 * the fix that carries it:</p>
 * <ul>
 *   <li><b>The flight panel shows the ship's real speed.</b> The HUD is rendered from the client's own
 *       snapshot of the craft; a tier-1 rocket has always drawn a three-axis velocity + Flight-Assist
 *       setpoint panel, and a tier-2 ship drew nothing because neither number reached the client.</li>
 *   <li><b>Centring the flight cursor stops the ship turning.</b> A ship is a rigid body carrying
 *       angular momentum; unlike a rocket it does not stop just because the pilot stopped asking it to
 *       turn. Its controller must actively brake the residual spin.</li>
 *   <li><b>The camera turns over with the ship, and the eye stays out of the deck.</b> Vanilla adds the
 *       eye height along the WORLD up, so on an inverted ship the pilot's eye ends up inside the deck
 *       hanging above his seat and he sees nothing at all.</li>
 *   <li><b>A crew member stays on a steeply rolled deck.</b> Vanilla's vertical drag (0.98) and its
 *       horizontal friction (0.91) are not the same number, so a deck-down pull with world X/Z
 *       components is bent steeply toward world +Y: the crew member is flung up a wall.</li>
 *   <li><b>The ship's readout goes to the pilot at its helm, and to nobody else aboard.</b> Who
 *       RECEIVES is the client's fact: a test-only recorder at the readout packet's own client handler
 *       writes one record per readout that arrives, naming the flight computer it is for.</li>
 *   <li><b>The readout's other two channels: the console and the assembler's Scan.</b> A stranger with
 *       the computer's console open receives, the same stranger with it closed is sent nothing, and the
 *       Scan is one snapshot to its requester with no revisions — the same recorder, the address in
 *       each record naming which channel carried it.</li>
 * </ul>
 *
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSShipFlightTelemetryTest extends AbstractSharedVsClientTest {

    /** The cursor deflection a RAW mouse delta must produce. The test's own sensitivity bar; see
     *  {@link #CURSOR_DEFLECTED}, which is the same quantity for the harness's own deltas. */
    private static final double RAW_CURSOR_DEFLECTED = 0.2;

    @Override
    protected String subsystem() {
        return "vs-flight-telemetry";
    }


    /**
     * Ticks the brake is given to act before anything is judged.
     *
     * <p>300 is the budget this scenario has always given it — the replaced poll's ceiling was 150
     * iterations two ticks apart. It is kept unchanged on purpose: the instrument is
     * what is being fixed here, and moving the allowance in the same change would confound "the
     * question is now askable" with "the question got easier".</p>
     *
     * <p>A TICK COUNT: it says how much WORLD the brake gets, not how long we are willing to wait
     * for an answer.</p>
     */
    private static final int BRAKE_SETTLE_TICKS = 300;

    /**
     * The hold that decides: how many readings, and how many ticks apart.
     *
     * <p>Sized from the oscillation it has to outlast rather than picked. Measured 2026-09-14, the
     * rate swung from 0.123 to 0.393 within 25 poll iterations of two ticks each — one visible swing
     * is on the order of fifty ticks — so a hold of {@code (10 - 1) * 10 = 90} ticks spans well over
     * a full swing and cannot be straddled by a single trough.</p>
     */
    private static final int HOLD_SAMPLES = 10;
    /** @see #HOLD_SAMPLES */
    private static final int HOLD_TICKS_BETWEEN = 10;

    /** How long the CLIENT is given to PERFORM a seating the server has already done, in ticks — a
     *  deadline on a round trip and the input path's first tick after it, not a settling time. */
    private static final int SEAT_LINK_BUDGET_TICKS = 200;

    /**
     * How long a seated client may go without writing a ship-path cursor sample, in ticks.
     *
     * <p>A deadline, not a wait: that path writes one on every tick it runs, so a healthy client
     * answers on the next tick and this only bounds how long a DEAD input path takes to be
     * reported.</p>
     */
    private static final int CURSOR_RECORD_BUDGET_TICKS = 20;

    /** How long the computer is given to record the cut's zero cruise once the key has been held,
     *  in ticks — a deadline on a delivered packet. */
    private static final int CUT_LINK_BUDGET_TICKS = 100;
    private static final String DUMMY_ID = "dummyId";
    private static final String CRUISE_FWD = "cruiseForward";
    private static final String CRUISE_RIGHT = "cruiseRight";
    private static final String CRUISE_UP = "cruiseUp";
    private static final String LOCAL_X = "localX";
    private static final String LOCAL_Y = "localY";
    private static final String LOCAL_Z = "localZ";
    private static final String ENTITY_ID = "entityId";

    /** The deck-capture recorder's instrument name — what proves an EMPTY release log was listening. */
    private static final String DECK_INSTRUMENT = "deck_capture_events";

    /** THIS scenario's ship, by identity — the address every question below is keyed on. */
    private String scenarioShipId;

    /** The world {@link #scenarioShipId} lives in: the shared overworld, unless a scenario built its
     *  craft in a space cell of its own. */
    private int scenarioDim = 0;

    private static final String VARIANT = "with-pilot-seat";
    private static final String KEY_BINDINGS = "dev.stannismod.stellurgy.client.KeyBindings";
    /** How long the client may take to draw a boarded pilot's HUD: a deadline, never a settle. */
    private static final int HUD_LINK_BUDGET_TICKS = 200;
    /** The client's own flight-cursor dead-zone: inside it the ship is commanded no rotation at all. */
    private static final double CURSOR_DEADZONE = 0.05;

    /**
     * How far a raw mouse delta must push the client's flight cursor for the deflection to have
     * REGISTERED, in the cursor's own normalised units.
     *
     * <p>The TEST'S OWN sensitivity bar: a hard deflection drives the cursor toward 1, so what this
     * refuses is an input that did not arrive at all — not a small one.</p>
     */
    private static final double CURSOR_DEFLECTED = 0.2;

    /**
     * The angular rate that separates a ship a deflection MOVED from one it left dead, in rad/s.
     *
     * <p>The TEST'S OWN sensitivity bar. The commanded rate is an order of magnitude above it, so
     * this refuses zero rather than a slow turn.</p>
     */
    private static final double SHIP_IS_TURNING_RAD_PER_S = 0.05;

    /**
     * The spin-up window: readings of the hull's rate, each at least {@link #SPIN_WINDOW_GAP} ticks
     * of its world after the last — 120 ticks in all, the stretch the poll it replaced was allowed
     * before it gave up. A window cannot end early, so it always costs the full stretch; the gap is
     * short beside a commanded rate an order of magnitude over the bar, so a spin-up is not
     * stepped over.
     */
    private static final int SPIN_WINDOW_SAMPLES = 25;
    private static final int SPIN_WINDOW_GAP = 5;

    /**
     * What counts as ZERO for a rate this scenario has just cancelled.
     *
     * <p>The TEST'S OWN, and it is float noise rather than a tolerance: the arrangement sets the
     * value to zero and the assertion reads it back through a double round-trip, so the only
     * honest allowance is the last bits.</p>
     */
    private static final double EXACTLY_ZERO = 1e-6;

    /**
     * How level an UPRIGHT ship must leave the pilot's camera, in degrees of roll.
     *
     * <p>The TEST'S OWN. The contract is "level", so the honest statement is zero; fifteen degrees
     * is the slack of reading an Euler roll off an interpolated camera quaternion, and the defect
     * it refuses is a camera rolled with a hull that is not.</p>
     */
    private static final double UPRIGHT_CAMERA_ROLL_DEG = 15.0;

    /**
     * How far past vertical the craft must be rolled before the inverted-camera leg means anything
     * — the world-frame Y of its up.
     *
     * <p>The TEST'S OWN arrangement fact: production has no opinion about "past vertical"; the
     * scenario commands the roll and this says the command took.</p>
     */
    private static final double ROLLED_PAST_VERTICAL_UP_Y = -0.3;

    /** How many mouse pushes may take the cursor hard over; twenty of sixty units is several times enough. */
    private static final int CURSOR_PUSHES = 20;

    /** The cursor counts as hard over at this deflection: near its clamp, the fastest roll it asks for. */
    private static final double CURSOR_HARD_OVER = 0.9;

    /**
     * Where the stick is let go: the hull is still turning at more than a radian a second and coasts on
     * into the brake, so the roll is stopped short of inverted and lands near it.
     */
    private static final double STOP_ROLLING_UP_Y = -0.45;

    /** The deadline on the hull rolling that far: the 240 passes of 2 ticks the roll always allowed. */
    private static final int ROLL_OVER_BUDGET_TICKS = 480;

    /**
     * How far the pilot's camera must have rolled WITH an inverted hull, in degrees.
     *
     * <p>The TEST'S OWN: past a hundred degrees the camera is unmistakably over with the ship
     * rather than lagging it, and the defect it refuses is a camera that stayed world-level while
     * the hull turned over.</p>
     */
    private static final double INVERTED_CAMERA_ROLL_DEG = 100.0;

    /**
     * How far the camera's roll may sit from the SHIP's own, as a fraction of the ship's roll.
     *
     * <p>The TEST'S OWN: the two are the same quantity read on different frames, one of them
     * interpolated, so the allowance is a fraction rather than a number of degrees — which keeps it
     * meaningful at any roll.</p>
     */
    private static final double CAMERA_ROLL_AGREEMENT_FRACTION = 0.15;

    /**
     * The band an eye offset must fall in for it to be AN EYE HEIGHT, in blocks.
     *
     * <p>Vanilla's standing eye height is 1.62 above the feet, and both ends are the test's own
     * slack around it: under 0.8 the offset is too small to be an eye at all, over 2.5 it is
     * something other than a standing body's head.</p>
     */
    private static final double EYE_HEIGHT_MIN_BLOCKS = 0.8;
    /** @see #EYE_HEIGHT_MIN_BLOCKS */
    private static final double EYE_HEIGHT_MAX_BLOCKS = 2.5;

    /**
     * How many distinct colours a captured frame must carry to be a VIEW rather than a wall.
     *
     * <p>The TEST'S OWN, and the number is small because the discrimination is: a frame rendered
     * from inside a solid block is one flat colour plus compression noise, while any view of the
     * world is hundreds. Eight is far above the first and far below the second.</p>
     */
    private static final int DISTINCT_COLOURS_OF_A_VIEW = 8;

    /**
     * How far a crew member may move from where he stands on a rolled deck, in blocks.
     *
     * <p>The TEST'S OWN — the contract is that he stays put, so this is slack rather than a budget:
     * two blocks is about a body's width, and a body sliding off a 75-degree deck travels many.</p>
     */
    private static final double CREW_STAYS_PUT_BLOCKS = 2.0;

    /**
     * How many times the aboard-body capture may be dropped and retaken while the deck ROTATES.
     *
     * <p>The TEST'S OWN. The contract is that a rotating deck does not hand its crew back at all;
     * the allowance covers the genuine boundaries this scenario crosses, and the defect it refuses
     * is thrash — a capture cycling every few ticks.</p>
     */
    private static final int ROTATION_CAPTURE_DROPS = 8;

    /**
     * How fast a station-keeping hull may be moving vertically at its worst sample, in blocks/tick.
     *
     * <p>The TEST'S OWN: the contract is that it does not sink, so the honest statement is zero
     * and this is the residual of a hold correcting itself. Vanilla gravity alone passes it within
     * a couple of ticks.</p>
     */
    private static final double STATION_KEEPING_MAX_SINK_RATE = 0.05;

    /**
     * How far a station-keeping hull may drift from the altitude it is holding, in blocks.
     *
     * <p>The TEST'S OWN, for the same reason: a hold corrects around its target rather than
     * sitting exactly on it, and a third of a block is under the hull's own block size.</p>
     */
    private static final double STATION_KEEPING_MAX_DRIFT_BLOCKS = 0.3;

    /**
     * What counts as STOPPED for a hull whose flight cursor has been centred, in rad/s.
     *
     * <p>The TEST'S OWN, and numerically the same as {@link #CURSOR_DEADZONE} by coincidence rather
     * than by derivation — that one is a cursor deflection and this is an angular rate, two
     * different quantities that happen to share a number. They are separate constants so that
     * moving the dead zone cannot silently move what "stopped turning" means.</p>
     */
    private static final double CURSOR_DEADZONE_OMEGA = 0.05;

    // ---- Test 1: the flight panel and the cursor's turn (its stop: the space-cell test below) ----

    /**
     * A seated pilot's throttle lifts the ship, his HUD shows its speed, and his flight cursor turns
     * it.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the HUD", member = "KeyBindings#freeFlightHudLines",
            at = "java.util.List<String> lines = new java.util.ArrayList<>(); if (!state.inFlight) {",
            replacedBy = "java.util.List<String> lines = new java.util.ArrayList<>(); if (state.tier == 2) return lines;"
                    + " if (!state.inFlight) {",
            fails = "a seated tier-2 pilot must get a Free Flight HUD at all", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the lift", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "force.set(command.force()).mul(k);", replacedBy = "force.set(command.force()).mul(k * 0.0);",
            fails = "ticks must lift the ship", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the speed readout", member = "KeyBindings#freeFlightHudLines",
            at = "lines.add(I18n.format(\"msg.ff.hud.speed\", String.format(\"%.1f\", state.speed() * 20.0)));",
            replacedBy = "lines.add(I18n.format(\"msg.ff.hud.speed\", String.format(\"%.1f\","
                    + " state.tier == 2 ? 0.0 : state.speed() * 20.0)));",
            fails = "whose latest line carries a non-zero speed readout", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the cursor", member = "KeyBindings#acceptShipPilotMouseDelta",
            at = "float degPerUnit = f * f * f * 8.0F * 0.15F;", replacedBy = "float degPerUnit = 0.0F;",
            fails = "a raw mouse delta must deflect the client's flight cursor", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the turn", member = "TileAdvancedFlightComputer#update",
            at = "double rollRate = in.rollInput * FreeFlightPhysics.MAX_ROLL_RATE;",
            replacedBy = "double rollRate = in.rollInput * FreeFlightPhysics.MAX_ROLL_RATE * 0.0;",
            fails = "a deflected flight cursor must actually spin the ship", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "climbOnPilotKey(0, PILOT_THRUST_DOSE_TICKS,",
            why = "a dose of thrust from the key's arrival, then one reading with it cut. The key REACHING the"
                    + " computer is a link inside it, awaited before a tick of the dose is counted: a red on"
                    + " the climb alone could not tell a throttle that never arrived (a broken key binding,"
                    + " seat packet or dummy) from a ship that got it and did not rise.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 12; i++) {",
            why = "the deflection — an input, not a wait.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.observe(worldAndClient(0), SPIN_WINDOW_SAMPLES, SPIN_WINDOW_GAP,",
            why = "the hull's angular rate over SPIN_WINDOW_SAMPLES readings SPIN_WINDOW_GAP ticks of its world"
                    + " apart, with the cursor still deflected; the claim is on the LARGEST of them. No record"
                    + " says \"it turned\" — the attitude law integrates a torque every tick and nothing"
                    + " decides an arrival — so the rate is measured. Each gap is the later of the hull's world"
                    + " and the client's ticks: the world integrates the torque, the client sends the deflected"
                    + " cursor that drives it, and a gap counted on either alone is short when the other lags.")
    public void seatedPilotSeesLiveVelocityAndHisCursorTurnsTheShip() throws Exception {
        // IN THE AIR. This site was lifted before its neighbours were, as an EXPERIMENT with one
        // variable. Measured 2026-09-14 at four client forks: with the flight cursor provably inside
        // its dead-zone (worst deflection 0.016 against 0.05), this craft went on turning at
        // 0.2-0.5 rad/s, oscillating, with nothing commanding it — and it was the only scenario in
        // the suite that spins a hull while the hull still stands on its pad at the bottom of the
        // shared pre-clear's ten-block shaft, where a contact impulse on an asymmetric hull is
        // off-axis. Same pad, same craft, same load, no shaft: if the turning stopped, the rock was
        // turning it.
        //
        // THE CONTRAST THIS PARAGRAPH DESCRIBES NO LONGER EXISTS IN THE TREE: every site in this
        // class stands in the band now, and so does every other ship fixture in the suite. The note
        // is kept because it says why this one moved first and what its lift was an answer to — not
        // because a reader can still see the other half of the comparison here.
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        long boardedHudMark = clientEvents().mark();
        double[] ship = buildAndBoardShip(site);

        // --- The HUD panel. Climb, then read the text the CLIENT actually rendered. Before the ship's
        // velocity reached the client the panel had no speed line at all, and no bars.
        // THIS pilot's HUD, from a mark taken before he boarded: the recorder writes a HUD that
        // appears, so a record is owed the moment it is drawn for him — and one drawn for somebody
        // in an earlier scenario is outside the window.
        clientEvents().awaitMatching(boardedHudMark, "ff_hud",
                seen -> {
                    String last = Events.lastRecord(seen);
                    String text = last == null ? null : Events.text(last, "text");
                    return text != null && !text.isEmpty();
                },
                "carrying a non-empty HUD line",
                "a seated tier-2 pilot must get a Free Flight HUD at all", HUD_LINK_BUDGET_TICKS);

        Events events = serverEvents();
        long climbHudMark = clientEvents().mark();
        climbOnPilotKey(0, PILOT_THRUST_DOSE_TICKS,
                "the real held throttle must reach a ship's flight computer at all");
        double climbed = shipInfo().y;
        assertTrue("holding vertical-up for " + PILOT_THRUST_DOSE_TICKS + " ticks must lift the ship: "
                + ship[1] + " -> " + climbed, climbed - ship[1] > 1.0);

        // The client's own velocity readout must be non-zero while the ship is moving. Read it from the
        // rendered HUD text: that is the string the pilot is looking at, not an internal field. The
        // HUD is recorded each time its line CHANGES, so a speed readout appearing is a record, from
        // a mark taken before the climb began — the link, where a poll of the latest line stood.
        // The LATEST line, not any: a readout that showed speed for one frame and then fell back to
        // zero while the ship still moves is the failure, and "some line had a speed" hides it.
        String climbHud = clientEvents().awaitMatching(climbHudMark, "ff_hud",
                seen -> {
                    String last = Events.lastRecord(seen);
                    return last != null && hasNonZeroSpeedReadout(Events.text(last, "text"));
                },
                "whose latest line carries a non-zero speed readout",
                "the tier-2 flight HUD must show the ship's real speed while it is moving",
                HUD_LINK_BUDGET_TICKS);
        String hudMoving = Events.text(Events.lastRecord(climbHud), "text");

        // --- The spin brake. Deflect the flight cursor sideways through the client's OWN raw-mouse
        // entry point, so the ship rolls, then centre the cursor and watch the spin die.
        for (int i = 0; i < 12; i++) {
            mouseDelta(60, 0);
            bot().waitWorldTicks(2);
        }
        double cursorDeflected = flightCursorX("after twelve raw mouse deltas");
        assertTrue("a raw mouse delta must deflect the client's flight cursor (got "
                + cursorDeflected + ")", Math.abs(cursorDeflected) > RAW_CURSOR_DEFLECTED);

        java.util.List<Double> spinRates = new java.util.ArrayList<Double>();
        GameTicks.observe(worldAndClient(0), SPIN_WINDOW_SAMPLES, SPIN_WINDOW_GAP,
                () -> spinRates.add(shipInfo().omega));
        double spinning = java.util.Collections.max(spinRates);
        assertTrue("a deflected flight cursor must actually spin the ship (largest omega over the"
                        + " window=" + spinning + ", every reading " + spinRates + ")",
                spinning > SHIP_IS_TURNING_RAD_PER_S);

        // The STOP half of this scenario is aCentredCursorStopsTheShipTurningWhereNoAirCanDoItForHim,
        // in a space cell: in this world air drag alone takes a spin under the line within the brake
        // dose, so a stop asked here is answered with or without a brake (measured 2026-09-28).

        arrange("stellurgytest player dismount").raw();
        reportClientHealth("seatedPilotSeesLiveVelocityAndHisCursorTurnsTheShip");
    }

    /**
     * A pilot who centres his flight cursor stops the ship turning — asked in a SPACE CELL, where
     * nothing but the flight computer can stop it.
     *
     * <p><b>Why a cell.</b> In an atmosphere the substrate multiplies a hull's angular velocity by an
     * air-drag factor every physics step ({@code PhysicsCalculations.applyAirDrag}, the factor from
     * {@code FreeFlightPhysics.ambientDragFactor}). Measured 2026-09-28 in the overworld, with the
     * flight computer forbidden to apply any torque against the spin: a ship left at ~1.0 rad/s
     * decayed by about 12 % per ten ticks and was under the "not turning" line well inside the brake
     * dose — the brake verdict was green with no brake at all. A cell's density is zero, the drag
     * factor is 1, and a hull nobody brakes keeps its spin.</p>
     *
     * <p><b>What stops it, when it works.</b> The seated pilot's own input: as the cursor comes back
     * the commanded rate falls and the attitude law follows it down, and inside the dead-zone the
     * reference is pinned where the ship is, which brakes any residue. Measured the same day: the rate
     * is already near zero on the tick the cursor reaches the dead-zone.</p>
     */
    @dev.stannismod.stellurgy.test.contract.NotYetRed(prose = "{@code TileAdvancedFlightComputer#onPhysicsTick} at"
            + " {@code Vector3d alpha = angAccel == null ? new Vector3d() : new Vector3d(angAccel[0], angAccel[1], angAccel[2]).div(k);}"
            + " -> the wanted angular acceleration zeroed whenever it opposes the spin (spin-up allowed, braking not),"
            + " then at {@code if (attCmd != null && attCmd.length >= 4)} -> the attitude"
            + " hold run only while the pilot commands a turn — green under both (logs/fix-tests/w3-replay-12.log, -13.log),"
            + " 2026-10-19: on the actuator form something besides the commanded torque stops the spin once the cursor"
            + " is centred.")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 12; i++) {",
            why = "the deflection — an input, not a wait.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(serverClient(), scenarioDim,"
            + " BRAKE_SETTLE_TICKS);",
            why = "BRAKE_SETTLE_TICKS of the cell's world are the brake's dose. With no air the dose is not a"
                    + " hiding place: a hull nobody brakes keeps its spin however long it runs.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), scenarioDim, BRAKE_SETTLE_TICKS);",
            why = "the brake is the flight computer's, with the centred input linked above; the read is the"
                    + " server's ship report.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.observe(serverClient(), GameTicks.world(scenarioDim), HOLD_SAMPLES,",
            why = "HOLD_SAMPLES readings HOLD_TICKS_BETWEEN ticks of the cell's world apart; the claim is on the"
                    + " worst of them, so a rate that dips and rises back is caught.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.observe(worldAndClient(scenarioDim), SPIN_WINDOW_SAMPLES,",
            why = "the premise's measurement: the hull's angular rate sampled with the cursor deflected, and the"
                    + " LARGEST reading is what says it spins. Nothing decides that a hull turned -- the attitude"
                    + " law integrates a torque every tick -- so no record answers.")
    @ServerOnly(at = "GameTicks.observe(serverClient(), GameTicks.world(scenarioDim), HOLD_SAMPLES,",
            why = "the brake is the flight computer's, with the centred input linked above; the read is the"
                    + " server's ship report.")
    public void aCentredCursorStopsTheShipTurningWhereNoAirCanDoItForHim() throws Exception {
        scenarioDim = TransitSetup.empty(c -> arrange(c).raw()).originDim;
        final FixtureSite site = FixtureSite.openAir(scenarioDim, 40, 40);
        Events events = serverEvents();
        ShipAssembly built = ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), events, VARIANT, 2, 16,
                "the craft the pilot turns and then stops");
        String assembled = built.reply;
        scenario().requireArranged("a with-pilot-seat build must route to a ship, making no rocket: " + built,
                built.madeNoRocket());
        String durableName = ShipIdentity.nameFromAssembly(assembled);
        disposeOfShipAtEnd(durableName);
        // Loaded in its cell before anyone sits in it: the link is this craft's own `ship_usable`.
        scenarioShipId = ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events, scenarioDim,
                durableName, 200);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), scenarioDim, scenarioShipId)
                .requireFound("the pilot seat inside THIS scenario's ship");

        // Into the cell, at the craft: it has just been assembled and nothing has commanded it, so
        // its world pose is where it was built.
        long enterMark = clientEvents().mark();
        scenario().requireArranged("the bot must enter the cell",
                Reply.of(arrange("stellurgytest space enter " + PlayerState.botName(c -> read(c).raw()) + " "
                        + scenarioDim + " " + Math.round(seat.shipWorldX) + " "
                        + Math.round(seat.shipWorldY) + " " + Math.round(seat.shipWorldZ)).raw()).bool("ok"));
        awaitClientDim(enterMark, scenarioDim, "the client must follow the bot into the cell");

        // Seated on the PILOT seat, and taken by the client's ship-pilot input path as its pilot.
        String mountInfo = arrange("stellurgytest vs seat-mount-at " + scenarioDim + " " + seat.seatX + " "
                + seat.seatY + " " + seat.seatZ).raw();
        int dummyId = Reply.of("stellurgytest vs seat-mount-at", mountInfo).integer(DUMMY_ID);
        long seatMark = clientEvents().mark();
        String mount = arrange("stellurgytest player mount-entity " + dummyId).raw();
        scenario().requireArranged("bot must mount the seat dummy: " + mount,
                Reply.of(mount).bool("mounted"));
        awaitClientMount(seatMark, "the client must be riding the pilot seat", SEAT_LINK_BUDGET_TICKS,
                " | server said: " + mount);
        clientEvents().awaitField(seatMark, "flight_cursor", "path", "ship",
                "the client's ship-pilot input path must take the seated bot as its pilot",
                SEAT_LINK_BUDGET_TICKS);

        // THE SPIN, which is this scenario's premise — its own verdict lives in the overworld method.
        for (int i = 0; i < 12; i++) {
            mouseDelta(60, 0);
            bot().waitWorldTicks(2);
        }
        double cursorDeflected = flightCursorX("after twelve raw mouse deltas");
        scenario().requireArranged("the cursor must be deflected before a stop means anything (got "
                + cursorDeflected + ")", Math.abs(cursorDeflected) > RAW_CURSOR_DEFLECTED);
        java.util.List<Double> spinRates = new java.util.ArrayList<Double>();
        GameTicks.observe(worldAndClient(scenarioDim), SPIN_WINDOW_SAMPLES,
                SPIN_WINDOW_GAP, () -> spinRates.add(shipInfo().omega));
        double spinning = java.util.Collections.max(spinRates);
        scenario().requireArranged("the ship must be SPINNING before its stop is judged (largest"
                        + " omega=" + spinning + ", every reading " + spinRates + ")",
                spinning > SHIP_IS_TURNING_RAD_PER_S);

        // Marked BEFORE the centring: the "stop" is an idle input sent ONCE, on the tick the cursor
        // enters its dead-zone, so these marks hold everything the computer was ever told to stop
        // for — and the client's own cursor record says whether it STAYED centred.
        long centreMark = events.markInstrumented();
        long cursorMark = clientEvents().mark();
        double cursorCentred = centreFlightCursor();
        scenario().requireArranged("the flight cursor must come back inside its dead-zone (got "
                + cursorCentred + ")", Math.abs(cursorCentred) < CURSOR_DEADZONE);

        GameTicks.advanceWorld(serverClient(), scenarioDim, BRAKE_SETTLE_TICKS);
        java.util.List<Double> hold = new java.util.ArrayList<Double>();
        GameTicks.observe(serverClient(), GameTicks.world(scenarioDim), HOLD_SAMPLES,
                HOLD_TICKS_BETWEEN, () -> hold.add(shipInfo().omega));
        double worst = java.util.Collections.max(hold);
        // Read only for the message — they tell three faults apart that the rate alone cannot: the
        // pilot kept steering (cursor outside the dead-zone), the stop never reached the computer
        // (no idle input), or it did and the craft turned anyway; and `writers` above 1 in the
        // physics recorder is a stale computer still commanding beside the live one.
        String pilotInputs = events.since(centreMark, "pilot_input_set");
        String cursorAfter = clientEvents().since(cursorMark, "flight_cursor");
        PilotSeat seatNow = PilotSeat.byId(c -> read(c).raw(), scenarioDim, scenarioShipId);
        assertTrue("with the flight cursor centred the ship must STOP turning and stay stopped — in a"
                        + " cell, where no air can stop it instead: it was spinning at " + spinning
                        + " rad/s, and after " + BRAKE_SETTLE_TICKS + " ticks its worst rate over the"
                        + " hold was " + worst + " (every reading " + hold + ")."
                        + "\n  worst cursor deflection since the centring="
                        + Math.max(maxAbsField(cursorAfter, "x"), maxAbsField(cursorAfter, "y"))
                        + " against a dead-zone of " + CURSOR_DEADZONE
                        + "\n  idle inputs handed to the computer="
                        + matchingRecords(pilotInputs, "\"input\":\"idle\"")
                        + ", every input since the centring began: " + pilotInputs
                        + "\n  who drove the ship: " + (seatNow.hasAfc
                                ? read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.MotionTrace"
                                        + " serverReading " + scenarioDim + " " + seatNow.afcX
                                        + " " + seatNow.afcY + " " + seatNow.afcZ + " 20000").raw()
                                : "(no afc address in: " + seatNow.raw() + ")"),
                worst <= CURSOR_DEADZONE_OMEGA);

        arrange("stellurgytest player dismount");
    }

    // ---- Test 2: the camera turns with the ship, and the eye stays out of the deck ------------

    /**
     * An inverted ship turns its seated pilot's camera over with it, and his eye stays on the ship's
     * side of the deck.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "RocketEventHandler#onFreeFlightCameraSetup",
            at = "eulerFromQuat(cq); event.setYaw(e[0] + 180f); event.setPitch(e[1]); event.setRoll(e[2]);",
            replacedBy = "eulerFromQuat(cq); event.setYaw(e[0] + 180f); event.setPitch(e[1]); event.setRoll(e[2] + 30.0F);",
            fails = "an upright ship must leave the camera level", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the pilot's cursor held hard over must roll his ship past vertical",
            member = "KeyBindings#handleShipPilotInput", at = "float roll = deadzone(command.cursorX);",
            replacedBy = "float roll = 0f;",
            fails = "the pilot's cursor held hard over must roll his ship past vertical (cursor=1.0) — no"
                    + " `afc_attitude`", on = "2026-10-13")
    @Test
    public void anInvertedShipTurnsThePilotsCameraOverAndKeepsHisEyeOutOfTheDeck() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        buildAndBoardShip(site);

        // THIS pilot's camera and not a previous scenario's, although the roll is client memory:
        // buildAndBoardShip linked on his client's `flight_cursor` on the ship path, written in a
        // client tick, and the client draws that tick's frame before it serves a request queued
        // after the record was read — so the roll below was computed with him in the seat.
        double rollUpright = deckCamera("roll");
        assertTrue("an upright ship must leave the camera level (roll=" + rollUpright + ")",
                Math.abs(rollUpright) < UPRIGHT_CAMERA_ROLL_DEG);

        // Roll the ship all the way over. The pilot's own attitude reference owns the angular channel
        // while he is seated, so steer it the way he does: hold the cursor hard over until it is there.
        rollShipUpsideDownWithTheMouse(bx, by, bz);

        // Where exactly a rigid body coasts to is not the contract; that it went over, and that the
        // camera went with it, is. Read the pair from ONE peek, so they describe the same instant
        // whether or not the hull is still turning.
        double[] upAndRoll = deckCameraAtOnce("shipUpY", "roll");
        double shipUpY = upAndRoll[0];
        double rollInverted = upAndRoll[1];
        assertTrue("the ship must actually have rolled past vertical (its up points " + shipUpY + ")",
                shipUpY < ROLLED_PAST_VERTICAL_UP_Y);

        // 1. The camera turns over with the deck. Vanilla has no roll for a player camera at all, so it
        //    is zero unless Stellurgy supplies it - and it must be the SHIP's roll, not merely some roll: for a
        //    craft rolled about its nose, the cosine of the camera roll IS the world Y of the ship's up.
        assertTrue("an inverted ship must turn the pilot's camera over with it (roll=" + rollInverted
                + " deg)", Math.abs(rollInverted) > INVERTED_CAMERA_ROLL_DEG);
        double impliedUpY = Math.cos(Math.toRadians(rollInverted));
        assertTrue("the camera roll must BE the ship's roll: a camera rolled " + rollInverted
                        + " deg implies a ship up of " + impliedUpY + ", but the ship's is " + shipUpY,
                Math.abs(impliedUpY - shipUpY) < CAMERA_ROLL_AGREEMENT_FRACTION);

        // 2. The eye follows the SHIP's up, not the world's. This is the "camera sinks into the floor"
        //    bug: with the eye pinned to world +Y, an inverted pilot's eye is a metre and a half INSIDE
        //    the deck above his seat. The contract: the eye is displaced along the ship's up.
        double eyeY = deckCamera("eyeY");
        double playerY = bot().reportState().get("playerY").getAsDouble();
        System.out.println("[tier2] shipUpY=" + shipUpY + " playerY=" + playerY + " eyeY=" + eyeY);
        assertTrue("the eye must be offset along the SHIP's up, not the world's: shipUpY=" + shipUpY
                        + " but the eye sits " + (eyeY - playerY) + " above the body",
                (eyeY - playerY) * shipUpY > 0.0);
        assertTrue("the eye offset must be about an eye height (" + Math.abs(eyeY - playerY) + ")",
                Math.abs(eyeY - playerY) > EYE_HEIGHT_MIN_BLOCKS
                        && Math.abs(eyeY - playerY) < EYE_HEIGHT_MAX_BLOCKS);

        // 3. And the client is actually DRAWING something: capture the frame. An eye buried in a solid
        //    block renders a single flat colour; a cockpit does not. The capture needs the framebuffer,
        //    which the harness leaves off for driver safety; turn it on for these few frames, then back.
        boolean framebufferWasOn = bot().setFramebuffer(true).get("previous").getAsBoolean();
        JsonObject shot;
        try {
            // Taken at the end of the next rendered frame, which is drawn into the framebuffer just bound.
            shot = bot().screenshot("tier2-inverted");
        } finally {
            bot().setFramebuffer(framebufferWasOn);
        }
        assertTrue("the client must write the screenshot: " + shot, shot.get("exists").getAsBoolean());
        assertTrue("the capture must come from the framebuffer, or its pixels prove nothing: " + shot,
                shot.get("framebuffer").getAsBoolean());
        File png = new File(shot.get("path").getAsString());
        BufferedImage frame = ImageIO.read(png);
        assertTrue("the screenshot must decode as an image", frame != null);
        System.out.println("[tier2] captured " + png + " (" + frame.getWidth() + "x" + frame.getHeight()
                + ", distinct colours=" + distinctColours(frame) + ")");
        assertTrue("a rendered frame from inside a solid block is one flat colour; the pilot must see "
                + "the world (distinct colours=" + distinctColours(frame) + ")", distinctColours(frame) > DISTINCT_COLOURS_OF_A_VIEW);

        arrange("stellurgytest player dismount");
        reportClientHealth("anInvertedShipTurnsThePilotsCameraOverAndKeepsHisEyeOutOfTheDeck");
    }

    // ---- Test 3: a crew member stays on a steeply rolled deck ---------------------------------

    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(200);",
            why = "the claim is what the slew and the held roll did to the body standing on the deck. Overshoot"
                    + " only keeps him on the tilted deck longer, which is the strict direction for \"he stayed"
                    + " put\".")
    public void crewStaysOnASteeplyRolledDeckInsteadOfBeingFlungIntoACorner() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        double[] ship = buildShip(site);

        // Stand a living body on the level deck and let it settle. An armour stand is a living entity
        // with a player's movement rules, and unlike a player it has no client sending positions - so
        // what happens to it is purely what the server's movement frame does. The capture is awaited
        // as an event carrying THIS body's id: a hook that never applied and one that applied and
        // declined are then different answers, and neither can be given by another body.
        int crewId = dropStandAndAwaitItsCapture(ship);

        double[] restingOnDeck = localOf(crewId);

        // Roll the deck steeply. Past 45 degrees the world-frame drag anisotropy dominates: the pull
        // toward the deck acquires a world X/Z component damped four times harder than its world Y one.
        double half = Math.toRadians(75.0) / 2.0;
        String point = arrange("stellurgytest vs point-by-id 0 " + scenarioShipId
                + " " + Math.cos(half) + " 0.0 0.0 " + Math.sin(half)).raw();
        assertTrue("attitude hold must accept the roll: " + point, Reply.of(point).bool("commanded"));
        advanceServerAndClient(200);

        // The dose is ASSERTED, not just recorded: "he barely moved across the deck" is vacuous on a
        // deck that never rolled, and a slow slew delivers less roll in the same ticks, which would
        // turn this into a pass on a level deck. The line is the scenario's own — past 45 degrees
        // is where the drag anisotropy it pins starts to dominate — and a 75-degree roll reads
        // cos(75) = 0.26.
        double upYAfterRoll = shipInfo().upY();
        scenario().record("upYAfterRoll", upYAfterRoll);
        scenario().requireArranged("the deck must actually have rolled past 45 degrees before a crew"
                + " member's drift across it says anything (ship up Y=" + upYAfterRoll
                + ", past 45 degrees is below " + Math.cos(Math.toRadians(45.0)) + ")",
                upYAfterRoll < Math.cos(Math.toRadians(45.0)));

        double[] afterRoll = localOf(crewId);

        // Measured on a real client run - the frame the deck MOVES a body in (VS
        // ShipTransform.rotate) and the frame the camera LEVELS to (the attitude quaternion) are ONE
        // rotation, so "keys/mouse feel inverted" is NOT a frame-source split - it is the world-frame aim
        // under a deck-levelled camera. Pin it: at 75 degrees the disagreement is ~0.
        // Asked of THIS crew member, and computed on demand. The two numbers used to be read out of
        // a pair of production statics that were written by whichever body the resolver had last
        // handled and left at a -1.0 sentinel until it first ran — and -1.0 satisfies the "< 1e-6"
        // assertion below, so the pin could go green on an instrument that had never measured
        // anything. `ship-frame-check` takes the subject and answers about it or says it cannot.
        // The stronger arrangement gate the on-demand form allows: not "the number is not the
        // sentinel" but "the measurement ran, for this body" — which is the reader's own refusal,
        // and it says which of the TWO states an `available:false` could be.
        ShipFrameCheck rolledStats = ShipFrameCheck.byId(c -> read(c).raw(), 0, crewId)
                .requireMeasured("the ship-frame check must MEASURE the two frames for this crew"
                        + " member before their agreement can mean anything");
        double tcUp = rolledStats.upDisagreement();
        double tcFwd = rolledStats.fwdDisagreement();
        System.out.println("[tier2][TC] rolled-deck frame disagreement up=" + tcUp + " fwd=" + tcFwd);
        assertTrue("the movement frame and the camera frame must be ONE rotation on a 75-degree deck, so "
                + "the keys/mouse inversion is the aim-frame (Path B), not a frame-source split "
                + "(up=" + tcUp + " fwd=" + tcFwd + ")", tcUp < EXACTLY_ZERO && tcFwd < EXACTLY_ZERO);

        double drift = distance(restingOnDeck, afterRoll);
        System.out.println("[tier2] crew on rolled deck: start=" + java.util.Arrays.toString(restingOnDeck)
                + " end=" + java.util.Arrays.toString(afterRoll) + " drift=" + drift);

        // The measurement is in the SHIP's coordinates: a body that genuinely rides the deck barely
        // moves there, whatever the ship does in the world. Before the movement frame followed the
        // deck, this body slid off and lodged in a corner metres away.
        assertTrue("a crew member must stay where he stands on a deck rolled 75 degrees; he moved "
                + drift + " blocks across it", drift < CREW_STAYS_PUT_BLOCKS);

        // And he must still be standing on it, not falling.
        PlayerShipData data = PlayerShipData.byId(c -> read(c).raw(), 0, crewId);
        assertTrue("the crew member must still be resting on the deck: " + data.raw(),
                data.onGround);
        reportClientHealth("crewStaysOnASteeplyRolledDeckInsteadOfBeingFlungIntoACorner");
    }

    // ---- Test 3b: a crew member rides a ROTATING deck without the capture thrashing ------------
    // The maintainer's fall-through: a body loses an inverted/spinning ship's deck. The real driver is
    // ship ANGULAR VELOCITY, not the inversion ANGLE - a STATICALLY inverted deck rides fine (the 75deg
    // test), but the deck ROTATING under the body carries it faster than a tight external-move guard
    // tolerates, so the guard mistakes the deck's own rotation for a teleport and drops the capture every
    // tick until the body loses the deck. Reproduced by a free spin; the omega-aware guard fixes it.

    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(30);",
            why = "the claim counts the drops inside the spin. Overshoot only lengthens it, which gives a"
                    + " thrashing capture more drops to show.")
    public void aCrewMemberRidesARotatingDeckWithoutTheCaptureThrashing() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        double[] ship = buildShip(site);
        int crewId = dropStandAndAwaitItsCapture(ship);

        // Everything from here is counted off THIS body's own release records, since a mark taken
        // before the spin: every drop is a `deck_released` carrying the entity it dropped and
        // production's own reason. The JVM-global counter it replaces summed every body's churn —
        // the bot's included — and could not say whose deck was thrashing.
        //
        // Counted over ALL reasons since 2026-09-16. It used to filter on `externalMove`, the guard
        // that compared a committed deck point against the live one; that guard is gone, so the
        // filter would now return zero for a deck that thrashed its crew off through any other gate.
        // The contract has not changed — a rotating deck must not drop the body it carries — and
        // narrowing it to one mechanism was always describing the suspect rather than the crime.
        Events events = serverEvents();
        long spinMark = events.markInstrumented();

        // Spin the ship about a horizontal axis via free VS physics - the deck ROTATES under the standing
        // body. A body that rides the rotation stays captured; a tight external-move guard mistakes the
        // deck's OWN rotation for a teleport and drops the capture every tick, so the body loses the deck.
        // This isolates the fall-through's real driver: ship ANGULAR VELOCITY, not the inversion angle (a
        // STATICALLY inverted deck rides fine - the 75deg test). Reproduces the maintainer's ~174deg case,
        // which was a ship oscillating/hunting near the unstable inverted attitude (nonzero omega).
        arrange("stellurgytest vs spin-ship-by-id 0 " + scenarioShipId + " 2.0 0.0 0.0").raw();
        advanceServerAndClient(30);
        arrange("stellurgytest vs spin-ship-by-id 0 " + scenarioShipId + " 0.0 0.0 0.0");

        String released = events.since(spinMark, "deck_released");
        // A LOW count and a dead recorder produce the same number, so the recorder is asked first.
        Events.assertInstrumentRan(released, DECK_INSTRUMENT,
                "few drops means the deck's own rotation was tolerated");
        int drops = matchingRecords(released, "\"e\":" + crewId + ",", "\"reason\":");
        System.out.println("[tier2][SPIN] capture drops for entity " + crewId
                + " during a 2 rad/s roll spin: " + drops);
        System.out.println("[tier2][SPIN] releases since the spin began: " + released);

        // A rotating deck must NOT thrash the capture. Without the omega-aware guard this ratchets ~1 drop
        // per tick (tens over the window) and the body loses the deck; with it, the deck's own carry is
        // tolerated and the body rides the spin.
        assertTrue("a rotating deck must not thrash the aboard-body capture (external-move drops for"
                + " entity " + crewId + "=" + drops + " during a 2 rad/s spin). Every release"
                + " recorded for any body since the spin began, with production's own reason: "
                + released, drops < ROTATION_CAPTURE_DROPS);
        // This scenario leaves the bot standing on a hull that was just spun at 2 rad/s and is left
        // steeply tilted, and the scenario that follows it opens on the shared base's full-health
        // gate. Read out what the client renders here, so a leftover is attributed to the window
        // that produced it instead of to the reset that could not clear it.
        reportClientHealth("aCrewMemberRidesARotatingDeckWithoutTheCaptureThrashing");
    }

    // ---- Test 4: a body on a GROUNDED ship's deck stays on the deck, not through it -----------

    /**
     * The subject is the PLAYER, because the playtest was a player's.
     *
     * <p>Its subject, since 2026-10-07, is the deck frame keeping a held player whose deck has world
     * terrain right under it.</p>
     */
    @LegacyWitness(prose = "2026-10-07, THE HOLD — with {@code DeckFrameTick#updatePlayer} at"
            + " {@code release(player, \"noDeckBelow\");} followed by a release of any held player with world"
            + " collision within 0.3 under his feet: \"a player on the deck of a grounded ship must still be held"
            + " by that deck, not be handed to vanilla because there is now ground below: before the floor"
            + " 1bab92d4-…, after null\". THE NO-RELEASE verdict: NOT YET — that break fires the hold verdict"
            + " first, and none was found that releases him and takes him back inside the window, since the"
            + " admission refuses a body standing on terrain.")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "the player stands 60 ticks over ground that was not there before, then which deck holds him is"
                    + " read again, and no tick of the exposure may have released him. A released body is not"
                    + " taken back while it stands on terrain, so the second read names it. Overshoot only"
                    + " lengthens the exposure — the strict direction for an absence.")
    public void aBodyOnADeckWithWorldGroundBelowStaysOnTheDeck() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        // Playtest report: standing on the deck of a DOCKED tier-2 ship (one resting on the ground), the
        // player fell through the deck. A ship's world bounding box overlaps the terrain it sits on, and
        // the movement takeover was declined for any body with world ground near its feet - so a body on
        // the deck of a grounded ship was handed to vanilla, which cannot see the subspace deck and let
        // it fall. The fix keys the takeover on standing on a SHIP block, not on the absence of world
        // ground: a body on the deck is resolved in the ship frame whatever the terrain below does.
        double[] ship = buildShip(site);

        // The player settled on the actual deck - the exact thing the pilot stands on.
        int botId = standTheBotOnTheDeck(ship);

        PlayerShipData onDeck = PlayerShipData.byId(c -> read(c).raw(), 0, botId);
        // On THIS scenario's deck. `deckY` below is taken out of this same reply and every later
        // assertion is a comparison against it, so a neighbour's hull answering here does not merely
        // mislabel the settle — it moves the baseline the grounded-deck claim is measured from.
        onDeck.requireAboard(scenarioShipId,
                "the player must have settled on the deck of the ship this scenario built");
        double deckY = onDeck.playerY;
        String heldBefore = deckHolding(botId);
        scenario().requireArranged("before the floor goes in, THIS ship's deck must hold the player,"
                + " or nothing below is about a deck letting go: " + heldBefore,
                scenarioShipId.equals(heldBefore));

        // Now make the ship "grounded": lay a world stone floor right under the deck, so the deck has
        // real terrain close beneath it - the overlap that broke the playtest.
        int fy = (int) Math.floor(deckY) - 1;
        int sx = (int) Math.floor(ship[0]);
        int sz = (int) Math.floor(ship[2]);
        // The regression is a RELEASE — a deck handing the body to vanilla the moment world ground
        // appears under its feet, and vanilla cannot see a subspace deck. So mark before the floor
        // goes in and read the silence afterwards.
        Events events = serverEvents();
        long floorMark = events.markInstrumented();
        // ONE block, in the column the body stands in, and not a slab: the ground belongs UNDER his
        // feet, not THROUGH the hull. The body stands on the pilot seat, and the cell under the seat is
        // empty in the fixture, while the flight computer and the hull's other blocks sit in that same
        // layer beside it — so a 7x7 floor at this height is laid through the craft. Measured
        // 2026-09-30 on a hull whose actuators hold it at its attitude: the floor struck the hull, which
        // was left rolled ~46° (qx 0.39), 1.26 blocks lower and turning at 0.64 rad/s, and the body on
        // it 2 blocks down — a collision, not the gate this scenario is about.
        scenario().requireArranged("must lay the world floor under the deck",
                Reply.of(arrange("stellurgytest fill 0 " + sx + " " + fy + " " + sz + " "
                        + sx + " " + fy + " " + sz + " minecraft:stone").raw()).ok());
        advanceServerAndClient(60);

        String heldAfter = deckHolding(botId);
        String releases = events.since(floorMark, "deck_released");
        PlayerShipData afterFloor = PlayerShipData.byId(c -> read(c).raw(), 0, botId);
        System.out.println("[tier2] grounded-deck: deckY=" + deckY + " afterFloor y=" + afterFloor.playerY
                + " floorTop=" + (fy + 1) + " before=" + heldBefore + " after=" + heldAfter);
        assertTrue("a player on the deck of a grounded ship must still be held by that deck, not be"
                + " handed to vanilla because there is now ground below: before the floor " + heldBefore
                + ", after " + heldAfter, scenarioShipId.equals(heldAfter));
        // ANY release of him in the exposure is the regression, whatever reason production gave it:
        // he is standing on his deck the whole time. The recorder is asked first: "nothing was
        // released" and "nobody was recording" are the same empty reply until it is.
        Events.assertInstrumentRan(releases, DECK_INSTRUMENT,
                "no release means the player kept his deck when the ground appeared");
        assertTrue("laying world ground under the deck must not release the player (entity " + botId
                        + "): every release since the floor went in: " + releases,
                Events.countRecords(releases, "e", String.valueOf(botId)) == 0);
        // Height and ground contact are NOT discriminators here: the floor is flush with the deck
        // (its top is at deckY), so a player handed to vanilla would stand on the stone at the same
        // height, on the ground. The two reads above are what can tell.
        reportClientHealth("aBodyOnADeckWithWorldGroundBelowStaysOnTheDeck");
    }

    // ---- Test 5: a station-keeping ship holds altitude, it does not sink ----------------------
    // Playtest report: a flown tier-2 ship left to hold station could not be brought
    // to a full stop - the HUD showed a persistent ~-0.01/tick vertical velocity and the ship slowly
    // sank. The force controller was a bare velocity deadbeat with no gravity feed-forward, so against
    // the constant gravity the physics solver adds each tick it settled at vCmd + gravity*dt instead of
    // vCmd (a steady -g*dt ~ -0.16 blk/s). With the feed-forward, a ship commanded to hover - here flown
    // and then left UNMANNED, which makes the flight computer command a zero world velocity while holding
    // attitude - holds its altitude. Read the CLIENT-loaded ship's own world velocity + position.

    /**
     * A parked, unmanned ship holds its altitude instead of sinking.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "gx = g.x(); gy = g.y(); gz = g.z();", replacedBy = "gx = 0.0; gy = 0.0; gz = 0.0;",
            fails = "a station-keeping ship must not sink", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(60);",
            why = "the hold brakes out the climb's residual motion before the window below judges it. The defect"
                    + " is a STEADY sink, which extra ticks cannot hide; what overshoot forgives is only a hold"
                    + " that settles a little late.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int i = 0; i < 40; i++) {",
            why = "its measurement is the WORST vertical velocity while the hold is supposed to be holding: a"
                    + " craft that drifts and corrects reads zero at the end, so the extremum is the quantity"
                    + " and a last read would miss it. The hold never decides it is holding, so no record"
                    + " answers. What it cannot see: an excursion inside one 3-tick sample.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "climbOnPilotKey(0, PILOT_THRUST_DOSE_TICKS,",
            why = PilotThrust.THRUST_DOSE_CLAIM)
    @Wait(shape = Wait.Shape.STIMULUS, at = "cutTheCruise(10, \"the cut key must zero the cruise",
            why = "how long the cut key is held; what it did -- the cruise zeroed -- is linked inside on the"
                    + " computer's own cruise_setpoint_changed, so nothing after it waits on a state.")
    public void aStationKeepingShipHoldsAltitudeInsteadOfSinking() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        double[] ship = buildAndBoardShip(site);

        // Fly it a couple of blocks up so it is genuinely airborne (and mark it "flown", which arms the
        // unmanned station-keeping hold), then release the throttle.
        Events events = serverEvents();
        // As in test 1: a dose of thrust from the key's arrival, the arrival itself a link, so a climb
        // that never happens is not reported as a control failure when the control never got there.
        // ARRANGEMENT here, not the subject: this scenario is about the hold that follows.
        climbOnPilotKey(0, PILOT_THRUST_DOSE_TICKS,
                "the real held throttle must reach a ship's flight computer at all");
        double climbed = shipInfo().y;
        scenario().requireArranged("the ship must be airborne before its station hold is judged:"
                + " holding vertical-up for " + PILOT_THRUST_DOSE_TICKS + " ticks took it "
                + ship[1] + " -> " + climbed, climbed - ship[1] > 1.0);

        // Park before standing up: cut (X) zeroes the Flight-Assist cruise setpoint. A dismount
        // with a NON-zero setpoint deliberately leaves the ship CRUISING (the autopilot contract,
        // pinned by VSShipUnmannedCruiseTest); the station-hold this test pins is the parked
        // pilot's case - zero setpoint - whose regression mode is the -g*dt sink measured below.
        // The zero is awaited, not assumed: a dismount that overtook the cut would leave exactly the
        // cruising ship this scenario is not about.
        cutTheCruise(10, "the cut key must zero the cruise before the pilot stands up, or the"
                + " unmanned ship below is the cruising autopilot and not the parked hold");

        // Stand up. A parked ship that has been flown holds station while unmanned: the flight computer
        // commands a ZERO world velocity and holds the attitude - the exact path this bug lives on.
        long dismountMark = events.markInstrumented();
        arrange("stellurgytest player dismount");
        // Two links the 60-tick wait used to hide, and both are premises for the measurement below:
        // the computer is told the pilot has gone, and it then DECIDES to hold station. "It did not
        // sink" says nothing about a station hold that was never armed — an inert computer does not
        // sink either, it is simply not flying.
        events.awaitField(dismountMark, "pilot_input_set", "input", "null",
                "the flight computer must be told the pilot stood up", 120);
        String hold;
        try {
            hold = events.await(dismountMark, "unmanned_hold_decided",
                    "with nobody flying, the computer must reach its unmanned decision", 200);
        } catch (AssertionError never) {
            // Typed as arrangement: this seam is the one anchor in the flight computer's recorder
            // that can go stale in silence (an INVOKE descriptor), and its own instrument name is
            // what tells a dead seam from a ship that never went unmanned.
            scenario().arrangementFailed(never.getMessage());
            return;
        }
        scenario().requireArranged("the unmanned ship must decide to HOLD STATION before 'it did not"
                + " sink' is a statement about the hold: " + hold,
                matchingRecords(hold, "\"held\":true") > 0);
        advanceServerAndClient(60);

        double yStart = shipInfo().y;
        double worstVelY = 0.0;
        for (int i = 0; i < 40; i++) {
            advanceServerAndClient(3);
            double velY = shipInfo().velY;
            if (Math.abs(velY) > Math.abs(worstVelY)) {
                worstVelY = velY;
            }
        }
        double yEnd = shipInfo().y;
        System.out.println("[tier2][STATIONKEEP] yStart=" + yStart + " yEnd=" + yEnd
                + " drift=" + (yEnd - yStart) + " worstVelY=" + worstVelY);

        // The bug held a steady -0.16 blk/s sink; the fix holds ~0. A threshold well under the bug and
        // well over solver noise separates them cleanly.
        assertTrue("a station-keeping ship must not sink: its vertical velocity peaked at " + worstVelY
                + " blk/s (the bug held ~-0.16)", Math.abs(worstVelY) < STATION_KEEPING_MAX_SINK_RATE);
        assertTrue("a station-keeping ship must hold its altitude: it drifted " + (yEnd - yStart)
                + " blocks over ~6 s (the bug sank ~1 block)", Math.abs(yEnd - yStart) < STATION_KEEPING_MAX_DRIFT_BLOCKS);

        arrange("stellurgytest player dismount");
        reportClientHealth("aStationKeepingShipHoldsAltitudeInsteadOfSinking");
    }

    // ---- helpers ------------------------------------------------------------------------------

    /**
     * Build a ship at this test's own base and wait for it to load with the client present; returns its
     * world position.
     *
     * <p>The harness server is shared by every test method, so "the ship near my base" is a question
     * a neighbour can answer. The ship's IDENTITY comes off the registry's own {@code ship_spawned}
     * record, taken since a mark set before this assembly was queued, and {@link #shipInfo()}
     * carries it for the rest of the scenario.</p>
     */
    private double[] buildShip(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int bx = site.x, by = site.y, bz = site.z;
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (bx + 600) + " 120 " + (bz + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, bx + 600, bz + 600,
                "the assembly below must run with no observer near it, and the observer is a client");

        // The mark is taken BEFORE the assembly is queued, so the record it waits for is this
        // scenario's own ship by construction — where the count increment it replaces asked a
        // question every neighbour that ever assembled a ship also answers, and then had to recover
        // the identity from a nearest-ship lookup at the build site.
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site);
        String assemble = assembleBuilt.reply;
        assertTrue("a with-pilot-seat build must route to a ship: " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        scenarioShipId = awaitShipSpawned(events, spawnMark,
                "a with-pilot-seat assembly must create a VS ship in the queryable registry");

        long approachMark = clientEvents().mark();
        arrange("tp @a " + (bx + 0.5) + " " + (by + 6) + " " + (bz + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, bx + 0.5, bz + 0.5,
                "the client's ARRIVAL is what pulls the ship's chunks, so what is asked of the"
                        + " ship below is only answerable because a client got here");

        // READINESS, as production's own event. This was a bounded poll of `ship-info` for
        // `managed:true`, under a comment calling that the one gate no event records — which stopped
        // being true: `ShipLifecycleEvent.ShipUsable` is published on the tick a craft becomes ready to
        // be flown, recorded as `ship_usable`, and the base waits on it.
        //
        // And `managed` answers a WEAKER question than this scenario needs. It is true once a
        // PhysicsObject for the id exists in this world; readiness is that object being physics-ready
        // with its surrounding chunks cached, which is what makes it step. A craft that is loaded and
        // not yet ready answers `managed:true` and does not move — and this scenario immediately
        // flies, spins and drops it. The mark is `spawnMark`, taken before the assembly: readiness is
        // an EDGE that fires once, so a mark taken here could miss it entirely.
        awaitShipUsable(events, spawnMark, scenarioShipId);
        ShipInfo info = shipInfo();
        double[] where = new double[]{info.x, info.y, info.z};
        System.out.println("[tier2] ship at base (" + bx + "," + by + "," + bz + ") -> "
                + java.util.Arrays.toString(where));
        return where;
    }

    /** Build the ship and sit the bot on its pilot seat; returns the ship's world position. */
    private double[] buildAndBoardShip(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int bx = site.x, by = site.y, bz = site.z;
        double[] ship = buildShip(site);
        // The seat is located INSIDE this scenario's own ship: `vs seat-mount <dim>` takes the first
        // pilot seat in the world's loaded-tile list with no position filter, which is unambiguous
        // only while the world holds one ship, and mounts a neighbour's once scenarios share one.
        // By identity: the positional form resolves the yard of the ship NEAREST the base, over the
        // whole registry and with no distance bound, so a neighbour's craft answers it in the same
        // shape. This scenario was told which ship it built.
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("find-seat must locate the pilot seat inside THIS scenario's ship ("
                        + scenarioShipId + ", built at " + bx + "," + by + "," + bz + ")");
        String mountInfo = arrange("stellurgytest vs seat-mount-at 0 " + seat.seatX + " "
                + seat.seatY + " " + seat.seatZ).raw();
        int dummyId = Reply.of("stellurgytest vs seat-mount-at", mountInfo).integer(DUMMY_ID);
        long seatMark = clientEvents().mark();
        String mount = arrange("stellurgytest player mount-entity " + dummyId).raw();
        assertTrue("bot must mount the seat dummy: " + mount, Reply.of(mount).bool("mounted"));
        // Two facts every scenario then leans on, each the CLIENT's own record: he is riding the
        // dummy, and the ship-pilot input path has taken him as its pilot. The second is a
        // `flight_cursor` on the "ship" path, which that path writes on every tick it runs and on
        // no other — so it is owed on every healthy seating, and its absence is a seat the client
        // never recognised rather than a slow one.
        awaitClientMount(seatMark, "the client must be riding the seat dummy before anything is"
                + " flown from it", SEAT_LINK_BUDGET_TICKS, " | server said: " + mount);
        clientEvents().awaitField(seatMark, "flight_cursor", "path", "ship",
                "the client's ship-pilot input path must take the seated bot as its pilot",
                SEAT_LINK_BUDGET_TICKS);
        return ship;
    }

    /**
     * Cut the Flight-Assist cruise with the pilot's own key, and return once THIS ship's computer
     * has recorded the zero.
     *
     * <p>The zeroing reaches {@code cruise_setpoint_changed} through the pilot ramp, which records
     * only a tick on which the setpoint CHANGED. So a cruise that is already zero writes nothing,
     * and waiting for one would expire on a healthy run: the setpoint is read first and the link is
     * taken only when a change is owed. The predicate is over the LAST record, because the window
     * can hold a ramp on its way down and only its end is the zero the caller relies on.</p>
     *
     * <p>No ship filter: the computers of this class's earlier scenarios are riderless, and a
     * riderless computer's ramp has no input to change a setpoint with.</p>
     *
     * @param holdTicks how long the cut key is held, in client ticks
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(holdTicks);",
            why = "how long the cut is held — the key is sampled per client tick and sent.")
    private void cutTheCruise(int holdTicks, String what) throws Exception {
        String before = read("stellurgytest vs ff-cruise-read-by-id " + scenarioDim + " " + scenarioShipId).raw();
        // afcResolved is written on every branch of the verb; the three numbers only when it is
        // true, so they are read only then. An unresolved computer owes no record here, and the
        // caller's own read after the cut is what reports it.
        boolean owed = Reply.of(before).bool("afcResolved")
                && !(Math.abs(readDouble(before, CRUISE_FWD)) < EXACTLY_ZERO
                        && Math.abs(readDouble(before, CRUISE_RIGHT)) < EXACTLY_ZERO
                        && Math.abs(readDouble(before, CRUISE_UP)) < EXACTLY_ZERO);
        Events events = serverEvents();
        long cutMark = events.markInstrumented();
        bot().holdKey(Keyboard.KEY_X);
        try {
            bot().waitWorldTicks(holdTicks);
        } finally {
            bot().releaseKey(Keyboard.KEY_X);
        }
        if (owed) {
            events.awaitMatching(cutMark, "cruise_setpoint_changed",
                    reply -> {
                        String last = Events.lastRecord(reply);
                        return last != null
                                && Math.abs(Events.number(last, "forward")) < EXACTLY_ZERO
                                && Math.abs(Events.number(last, "right")) < EXACTLY_ZERO
                                && Math.abs(Events.number(last, "up")) < EXACTLY_ZERO;
                    },
                    "whose LAST record is a zero cruise (forward, right and up all zero)",
                    what + " (cruise before the cut: " + before + ")", CUT_LINK_BUDGET_TICKS);
        }
    }

    /**
     * Steer the ship all the way over with the pilot's own controls: push the flight cursor hard to one
     * side, keep it there until the ship's up points down, then centre it so the controller stops the
     * roll there.
     *
     * <p>Two halves, because only the first is input. The cursor is an absolute deflection that stays
     * where it is put ({@code KeyBindings}: each delta is added and clamped, nothing returns it), so once
     * it is hard over the pilot's hand is still and the ship rolls by itself. That half is a wait, and it
     * waits on the hull's own attitude as its computer publishes it on every tick the pilot's command
     * turns it ({@code afc_attitude}) — not on a sample of the camera.</p>
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < CURSOR_PUSHES && Math.abs(cursor) < CURSOR_HARD_OVER;"
            + " i++) {",
            why = "each pass IS a push of the pilot's mouse, sized by how far the cursor read short of the stop,"
                    + " and the loop ends on its goal, the cursor hard over —"
                    + " delete it and the stick stays centred and nothing turns. The pilot's own controls are the"
                    + " path this rolls the ship with, so a probe attitude command would roll it by a different"
                    + " route.")
    private void rollShipUpsideDownWithTheMouse(int bx, int by, int bz) throws Exception {
        long cursorMark = clientEvents().mark();
        clientEvents().awaitField(cursorMark, "flight_cursor", "path", "ship",
                "the ship-pilot input path must be running before the ship is rolled with it",
                CURSOR_RECORD_BUDGET_TICKS);
        Events rollLog = serverEvents();
        long rollMark = rollLog.markInstrumented();
        double cursor = flightCursorX("before the roll");
        for (int i = 0; i < CURSOR_PUSHES && Math.abs(cursor) < CURSOR_HARD_OVER; i++) {
            // Toward the stop the cursor is clamped at, by what is left to go.
            mouseDelta(cursorPush(dev.stannismod.stellurgy.api.FreeFlightInput.MAX, CURSOR_HARD_OVER, cursor), 0);
            cursor = flightCursorX("pushing the cursor over, pass " + i);
        }
        // Stop asking for roll BEFORE the ship is over: it is a rigid body turning at more than a
        // radian a second, and it coasts on into the brake. Aiming early lands it near inverted.
        rollLog.awaitMatching(rollMark, "afc_attitude",
                reply -> Events.recordsWhereAll(reply, "vsShip", scenarioShipId, "via", "pilot").stream()
                        .anyMatch(record -> Events.number(record, "upY") < STOP_ROLLING_UP_Y),
                "a pilot-turned attitude of THIS ship with up.y < " + STOP_ROLLING_UP_Y,
                "the pilot's cursor held hard over must roll his ship past vertical (cursor=" + cursor + ")",
                ROLL_OVER_BUDGET_TICKS);
        // No settle after centring: the caller reads the attitude and the camera from one peek, so
        // the two agree about one instant whether or not the brake has finished.
        centreFlightCursor();
    }

    /**
     * Bring the client's flight cursor back inside its centre dead-zone, the way a pilot does: shove the
     * mouse the other way, coarsely at first and then in small nudges, watching the client's own value.
     * Inside the dead-zone the ship is commanded zero rotation, which is what "centred" means to it.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 200 && Math.abs(cursor) >= CURSOR_DEADZONE * 0.5;"
            + " i++) {",
            why = "a feedback controller on the client's own recorded cursor — each nudge IS the pilot's input,"
                    + " sized by where the last one left the cursor; delete the loop and the cursor is not"
                    + " centred at all.")
    private double centreFlightCursor() throws Exception {
        double cursor = flightCursorX("before centring");
        for (int i = 0; i < 200 && Math.abs(cursor) >= CURSOR_DEADZONE * 0.5; i++) {
            int step = Math.abs(cursor) > CURSOR_DEFLECTED ? 30 : 2;
            mouseDelta(cursor > 0 ? -step : step, 0);
            bot().waitWorldTicks(1);
            cursor = flightCursorX("while centring, nudge " + i);
        }
        return cursor;
    }

    /**
     * The flight cursor as the client last RECORDED it, or a failure that says the input path did not
     * run in that window.
     *
     * <p>Replaces a reflective read of a private production static. The cursor keeps its last value
     * when the input path stops running, so a poll cannot tell "it is where I left it" from "nothing
     * has updated it since" — and the loop above, against a dead input path, would nudge two hundred
     * times and return a stale number that looks like a measurement. A record exists only if
     * production ran this tick; a fresh mark each call keeps the window to that.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "bot().waitWorldTicks(1);",
            why = "the ship path runs once per CLIENT tick, so one tick holds exactly one run however slow the box"
                    + " is. Not a link on purpose: a link steps five ticks, and the centring loop's nudges are"
                    + " the stimulus — slowing them five-fold lets the ship roll on under a cursor still being"
                    + " brought home.")
    private double flightCursorX(String what) throws Exception {
        long mark = clientEvents().mark();
        bot().waitWorldTicks(1);
        String rec = Events.lastRecord(clientEvents().since(mark, "flight_cursor"));
        if (rec == null) {
            // Which of the path's conditions failed, read only on this path: the gate's own answers
            // (a seated tick that did not pilot says `open:false`; no answer at all means he was not
            // on a seat mount, or a screen kept the tick from reaching it), the screens opened, and
            // what he rides now.
            throw new AssertionError("no flight_cursor record " + what + " between client mark " + mark
                    + " and now — the client's flight-input path did not run in that window, so there is"
                    + " no cursor reading to act on | the pilot gate's answers: "
                    + clientEvents().since(mark, "ship_pilot_gate_decided")
                    + " | screens opened: " + clientEvents().since(mark, "client_gui_opened")
                    + " | riding now: " + bot().reportRidingEntity());
        }
        return Events.number(rec, "x");
    }

    /** Feed a raw mouse delta to the client's own ship-pilot handler, as the window's mouse would. */
    private void mouseDelta(int dx, int dy) throws Exception {
        bot().invokeStaticInt(KEY_BINDINGS, "acceptShipPilotMouseDelta", dx, dy);
    }

    /**
     * The SPEED line the pilot reads ({@code msg.ff.hud.speed}, "SPD <n> m/s").
     *
     * <p>A constant: a compiled {@code Pattern} is immutable and thread-safe; each use makes its own
     * matcher.</p>
     */
    private static final Pattern HUD_SPEED = Pattern.compile("SPD ([0-9]+\\.[0-9]+) m/s");

    /**
     * Whether the rendered HUD's SPEED line reads a non-zero value.
     *
     * <p>The speed line itself, and nothing else on the HUD. This used to accept ANY decimal above
     * 0.05 anywhere in the text, and the vector line beside the speed line carries the ship's
     * per-axis velocity — so, measured 2026-09-28, a HUD whose speed line was forced to read
     * {@code SPD 0.0 m/s} still passed on the vector line's numbers.</p>
     */
    private static boolean hasNonZeroSpeedReadout(String hud) {
        if (hud == null) {
            return false;
        }
        Matcher m = HUD_SPEED.matcher(hud);
        return m.find() && Double.parseDouble(m.group(1)) > 0.05;
    }

    /** How many distinct colours a captured frame contains - one means nothing was drawn. */
    private static int distinctColours(BufferedImage image) {
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        int stepX = Math.max(1, image.getWidth() / 64);
        int stepY = Math.max(1, image.getHeight() / 64);
        for (int x = 0; x < image.getWidth(); x += stepX) {
            for (int y = 0; y < image.getHeight(); y += stepY) {
                seen.add(image.getRGB(x, y));
                if (seen.size() > 64) {
                    return seen.size();
                }
            }
        }
        return seen.size();
    }

    /**
     * Print what the CLIENT renders as the harness player's health, tagged with the scenario that
     * has just finished.
     *
     * <p>The shared base opens every scenario by asserting full health as the client renders it, and
     * that gate lives in its {@code @Before} — so a scenario that leaves the player short is not the
     * one that goes red: the NEXT one is, before its own body has run and before anything it could
     * record. Nothing then names the culprit. This goes to stdout and not to the scenario journal on
     * purpose: the journal is printed only for a scenario that FAILS, and the scenario that leaves
     * the leftover behind is by construction one that passed.</p>
     *
     * <p>It asserts nothing. The base's contract is "full health at the START, after a heal", which
     * is weaker than "full health at the end of every scenario" — pinning the stronger one here
     * would red a scenario the shared reset was always going to fix.</p>
     */
    private void reportClientHealth(String afterScenario) throws Exception {
        JsonObject state = bot().reportState();
        System.out.println("[tier2][HEALTH] after " + afterScenario + " the client renders health="
                + (state != null && state.has("health") ? state.get("health").getAsString() : "?"));
    }

    /** This scenario's ship, asked by identity — captured once by {@link #buildShip}. */
    private ShipInfo shipInfo() throws Exception {
        assertTrue("shipInfo() before buildShip() captured an identity", scenarioShipId != null);
        return ShipInfo.byId(c -> read(c).raw(), scenarioDim, scenarioShipId);
    }

    private double[] localOf(int entityId) throws Exception {
        PlayerShipData json = PlayerShipData.byId(c -> read(c).raw(), 0, entityId);
        // TWO different failures wear the same message unless they are split, and the reader now
        // splits them: a subject that is NOT THERE is an arrangement failure it raises by type, and
        // a body whose ship frame did not resolve is the AssertionError `localX()` throws. What was
        // two hand-written guards here is the same distinction, made once for every caller.
        return new double[]{json.localX(), json.localY(), json.localZ()};
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // WHY EVERY WAIT HERE NAMES A FIELD. `Events.await` matches on the TYPE alone, and every deck
    // link this class waits for is about ONE body: the harness world holds the bot, this scenario's
    // armour stand and every earlier scenario's, and all of them are captured and released by the
    // same resolver. A wait answerable by any of them would be measuring the crowd. The join is the
    // `e` / `ship` FIELDS, through Events.awaitField and awaitRecordWithFields.
    //
    // `matchingRecords` below survives for the READS that count records after the fact; it is a
    // substring reader and each of them is a candidate for the same field treatment.

    /**
     * The largest absolute value of a numeric {@code field} across every record in a {@code since}
     * reply, or {@code -1} when no record carries one.
     *
     * <p>The WORST and not the last, deliberately: this is asked of a stream that says what the
     * client was commanding over a whole window, and "it ended up centred" is not the same claim as
     * "it never left centre" — the second is the one a still-turning craft has to be judged against.
     * A {@code -1} is distinguishable from a real reading, so "the recorder said nothing" cannot be
     * mistaken for "the cursor was at zero".</p>
     */
    private static double maxAbsField(String sinceReply, String field) {
        double worst = -1.0;
        for (String record : Events.records(String.valueOf(sinceReply))) {
            double value = Events.number(record, field);
            if (!Double.isNaN(value)) {
                // A field that is not a number is not this reading; the -1 above still says so.
                worst = Math.max(worst, Math.abs(value));
            }
        }
        return worst;
    }

    /** How many records of a {@code since} reply carry EVERY one of {@code needles}. */
    private static int matchingRecords(String sinceReply, String... needles) {
        int n = 0;
        // Events.records is the one definition of "a record": it reads the parsed `events` array, so
        // the envelope cannot be counted as one and no local guard is needed.
        for (String record : Events.records(sinceReply)) {
            boolean all = true;
            for (String needle : needles) {
                if (!record.contains(needle)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                n++;
            }
        }
        return n;
    }

    /**
     * Drop an armour stand over the deck and wait for the DECK to take it — the capture as a link,
     * named for this body.
     *
     * <p>What it replaces read three JVM-global statics ({@code resolvedTicks},
     * {@code lastObstacleCount}, {@code lastOnDeck}) after a blind 70-tick wait. Those are written
     * for whichever entity resolved LAST, which on this shared world is as likely to be the bot —
     * teleported onto the ship's footprint by {@code buildShip} — or a previous scenario's stand. A
     * green there could be about a body this scenario never dropped.</p>
     *
     * @return the stand's entity id
     */
    private int dropStandAndAwaitItsCapture(double[] ship) throws Exception {
        Events events = serverEvents();
        long dropMark = events.markInstrumented();
        int crewId = readInt(arrange("stellurgytest vs drop-stand 0 " + ship[0] + " " + (ship[1] + 3)
                + " " + ship[2]).raw(), ENTITY_ID);
        // A stand is moved by the server, so its landing is on the server's log.
        awaitTheDeckTakes(events, dropMark, crewId, events, dropMark);
        return crewId;
    }

    /**
     * Put the BOT - the player - three blocks over the deck, where the stand is dropped, and wait
     * for the deck to take him.
     *
     * @return the player's entity id
     */
    private int standTheBotOnTheDeck(double[] ship) throws Exception {
        int botId = Reply.of(read("stellurgytest vs player-ship-data").raw()).integer("entityId");
        Events events = serverEvents();
        long dropMark = events.markInstrumented();
        long placedMark = clientEvents().mark();
        arrange("tp @a " + ship[0] + " " + (ship[1] + 3) + " " + ship[2] + " 0 0");
        awaitClientPlacedNear(placedMark, ship[0], ship[2],
                "the player must arrive over the deck before the deck can take him");
        // A player is moved by his own client, and the deck frame writes his landing there: on the
        // server his held update (DeckFrameTick#updatePlayer) records no landing at all. The local
        // player carries the server's entity id.
        awaitTheDeckTakes(events, dropMark, botId, clientEvents(), placedMark);
        return botId;
    }

    /**
     * The deck takes {@code bodyId}, as a link, and it comes to rest there — its landing read off
     * {@code landingLog}, the log of the side that moves the body.
     */
    private void awaitTheDeckTakes(Events events, long dropMark, int crewId, Events landingLog,
                                   long landingMark) throws Exception {
        // Keyed on the body AND on the ship: the entity needle alone says a deck took him, never
        // which deck, and every reading below is expressed in the taking ship's own frame.
        events.awaitRecordWithFields(dropMark, "deck_entered",
                "THIS ship's deck must TAKE the dropped body (entity " + crewId + "): the ship-frame"
                        + " resolver never captured it for this craft, so nothing below is about how"
                        + " a captured body rides THIS deck", 200,
                "e", String.valueOf(crewId), "ship", scenarioShipId);
        // The LANDING is a link too: `deck_contact` is the deck frame putting this body on a surface it
        // was not on at the previous tick it saw it. It is an EDGE, and a body that touched down
        // before the deck took it never writes one — so the state is read first, and the landing is
        // awaited only when one is still owed. Once held, a body's moves are the deck frame's, so an
        // airborne held body cannot land unrecorded — on the side that moves it.
        PlayerShipData resting = PlayerShipData.byId(c -> read(c).raw(), 0, crewId);
        if (!resting.onGround) {
            landingLog.awaitField(landingMark, "deck_contact", "e", String.valueOf(crewId),
                    "the dropped body (entity " + crewId + ") must LAND on the deck that took it",
                    200);
            resting = PlayerShipData.byId(c -> read(c).raw(), 0, crewId);
        }
        scenario().requireArranged("the dropped body must come to REST on the deck before its drift"
                + " across that deck can mean anything: " + resting.raw(),
                resting.onGround);
    }

    /** The ship whose deck holds {@code bodyId}, or {@code "null"}. */
    private String deckHolding(int bodyId) throws Exception {
        // absence is the answer: the probe writes `deckHeldBy` as JSON null for a body no deck holds.
        return Reply.of(read("stellurgytest vs player-ship-data 0 " + bodyId + " " + scenarioShipId).raw())
                .textOr("deckHeldBy", "null");
    }

    private double readDouble(String json, String field) {
        double value = Reply.of(json).number(field);
        return value;
    }

    private int readInt(String json, String field) {
        return Reply.of(json).integer(field);
    }

    private ShipAssembly assembleFixture(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int baseX = site.x, baseY = site.y, baseZ = site.z;
        // FIRST link: the volume is EMPTY, measured by the air fill's own `placed`. Open air, so
        // this ASSERTS rather than digging the shaft it replaces.
        //
        // The grounded-deck scenario in this class is not an exception to that and never was: the
        // "world ground below" it is about is a stone floor IT LAYS under the deck at run time. At a
        // fixed y=64 the seed's own surface sat near the deck as well, so that experiment had two
        // floors and controlled one of them. In the band the only world ground is the one the
        // scenario puts there, which is what makes it an experiment.
        //
        // HEIGHT 24 is the ENVELOPE: ~10 of hull, the deck on top, a body standing and jumping on
        // it, and the room a craft rolled upside down by the mouse sweeps.
        return ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(), VARIANT, 2, 24,
                "the hull, the deck a body rides, and the air the craft rolls and climbs through");
    }

    // ---- who is sent the readout ---------------------------------------------------------------

    /**
     * The deadline of a LINK on a record either side writes about the readout scenario's craft — a
     * naming, a flight model, a mount, a readout's arrival. Expiry means it never came. Measured
     * 2026-10-04, server ticks from each link's mark to its record: naming 4, first model 6, the
     * client's mount 53 (probe round trips included), first readout one tick after the mount, the
     * dismount 1 — the slowest is about a quarter of the budget.
     */
    private static final int READOUT_LINK_TICKS = 200;

    /**
     * EXPERIMENT dose: the ticks each role is held for while its readouts are counted — the same for
     * both, so the helm's count is the rate the deck's silence is compared against. Measured
     * 2026-09-30: 5 and 4 readouts arrived at the helm in forty ticks, on two runs.
     */
    private static final int ROLE_DOSE_TICKS = 40;

    /** The deck leg's dose: {@link #ROLE_DOSE_TICKS}, so the deck's count is taken over the helm's span. */
    private static final int DECK_ROLE_DOSE_TICKS = ROLE_DOSE_TICKS;

    /**
     * The use key's code: mouse buttons enter {@code KeyBinding} as {@code -100 + button}, so the
     * right — use — button is {@code -99}.
     */
    private static final int USE_KEY = -99;

    /** Client ticks the use key is held for, one mouse-button press. */
    private static final int USE_PRESS_TICKS = 5;

    /** Vanilla eye height of a standing player: the raytrace starts at the eye, not the feet. */
    private static final double EYE_HEIGHT = 1.62;

    /**
     * How close to the flight computer the stranger must observably stand, in blocks squared: the
     * server drops a block interaction beyond reach + 3, and 8 blocks squared is that reach with the
     * deck's own geometry inside it.
     */
    private static final double INTERACT_REACH_SQ = 64.0;

    /**
     * Aim attempts at the flight computer, each one re-deriving the craft's live pose: a freshly
     * assembled ship settles for a while, and the settling is wall-clock physics work a busy box
     * needs more game ticks to finish. Measured on this fixture family 2026-09-23 (the boarding
     * test, at eight forks): forty attempts bounded it; the same number is kept because the physics
     * is the same and re-deriving is cheap.
     */
    private static final int AIM_BUDGET_ATTEMPTS = 40;

    /**
     * Client ticks the look is given to reach the server's controller before the crosshair is read.
     * Measured 2026-09-23 (the boarding test): one tick is not enough — the stand's own pos-look
     * packet is the only move applied and the aim still misses; the mechanism is the controller's
     * own step, not established further.
     */
    private static final int AIM_STEP_TICKS = 5;

    /**
     * A LINK budget for the scan pass the Scan button starts, in server ticks: the pass counts
     * {@code buildSpeedMultiplier * volume} ticks of the machine's own energy-gated work, and a
     * decked fixture's volume is in the tens of blocks — the budget bounds the pass and the send
     * that follows it with room for a slow box.
     */
    private static final int SCAN_PASS_TICKS = 600;

    /**
     * EXPERIMENT dose: the ticks the scan's silence is counted over. The first snapshot arrived on
     * this same instrument moments before, so a zero here is a silence about revisions, not about
     * an instrument that never fires.
     */
    private static final int SCAN_QUIESCE_TICKS = 40;

    /**
     * EXPERIMENT dose: the ticks the open console's delivery is counted over. The subscription IS
     * the container's listener set while it is open, and the computer pushes at most every ten
     * ticks, so forty must hold more than one.
     */
    private static final int CONSOLE_OPEN_DOSE_TICKS = 40;

    /**
     * EXPERIMENT dose: the closed console's window, the same span as the open leg's so its zero is
     * compared against the open console's count over the same ticks.
     */
    private static final int CONSOLE_CLOSED_DOSE_TICKS = 40;

    /**
     * The pilot receives the readout; the same player, off the helm and standing on the deck, does
     * not.
     *
     * <p>The flight computer sends its readout to exactly two kinds of player — the occupant of the
     * ship's pilot seat, and anyone with its console open — and nobody else is sent a byte. One client,
     * two roles in sequence: the same player at the helm and then standing on the deck. The order is
     * the control's: the helm leg proves the recorder fires and that this server does send readouts to
     * someone on this ship, so the silence in the deck leg that follows is a silence about HIM, not
     * about an instrument or a ship that sends nothing. The two legs last the same number of ticks.</p>
     *
     * <p>Chain: the craft is built and named (server log), its flight computer announces its first
     * model (server log — the address the readouts will name); the player is seated in the pilot seat
     * and the client mounts (client log); a readout for this flight computer arrives (client log, the
     * LINK); over the next {@link #ROLE_DOSE_TICKS} more arrive (counted). He is dismounted, the client
     * applies it (client log), the server's deck capture says he stands aboard this craft, and over
     * the same number of ticks NONE arrives.</p>
     *
     * <p>What this does NOT see: the console viewer (the other half of the audience), and what the
     * pilot is SHOWN — the HUD lines drawn from what arrived.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a ship's readout is sent to its
     * pilot and to no passenger.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the pilot receives", member = "TileAdvancedFlightComputer#isReadoutAudience",
            at = "return seat != null && seat.getFlightComputer() == this;", replacedBy = "return false;",
            fails = "seated at the helm, the pilot must receive his ship's readout", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "a passenger receives none", member = "TileAdvancedFlightComputer#isReadoutAudience",
            at = "return seat != null && seat.getFlightComputer() == this;", replacedBy = "return true;",
            fails = "a passenger must receive none of his ship's readouts", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(ROLE_DOSE_TICKS);",
            why = "the dose both legs are compared over; the server sends, the client records.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(DECK_ROLE_DOSE_TICKS);",
            why = "the same dose as at the helm.")
    public void aShipsReadoutReachesItsPilotAndNotAPassenger() throws Exception {
        FixtureSite site = site();
        long serverMark = serverEvents().mark();
        site.makeRoom(c -> arrange(c).raw(), 2, 12, "a decked craft with a pilot seat, and a body on its deck");
        Reply fixture = Reply.of(arrange("stellurgytest fixture rocket " + site.dim + " " + site.x + " "
                + site.y + " " + site.z + " with-pilot-deck").raw());
        requireArranged("the decked craft must be laid: " + fixture,
                fixture.ok() && fixture.blockPos("builderPos") != null);
        int[] builder = fixture.blockPos("builderPos");
        Reply press = Reply.of(act("stellurgytest rocket assemble " + site.dim + " " + builder[0] + " "
                + builder[1] + " " + builder[2]).raw());
        requireArranged("the decked craft can hover and must be built on the first press: " + press,
                press.ok() && press.bool("built"));
        String durable = press.text("shipId");
        disposeOfShipAtEnd(durable);
        // ARRANGEMENT links, typed as such: the naming and the first model are the premise that
        // gives this scenario its addresses, not the audience it is about.
        String named = ArrangementFailure.arranged(() -> serverEvents().awaitRecordWithFields(serverMark,
                "ship_lifecycle", "the craft must be named once it is assembled", READOUT_LINK_TICKS,
                "durable", durable, "edge", "named"));
        String physicsId = Events.text(named, "ship");
        String model = ArrangementFailure.arranged(() -> serverEvents().awaitRecordWithFields(serverMark,
                "flight_model_changed", "the craft's flight computer must build its first flight model",
                READOUT_LINK_TICKS, "ship", durable));
        String afcX = Events.text(model, "afcX");
        String afcY = Events.text(model, "afcY");
        String afcZ = Events.text(model, "afcZ");

        // THE HELM.
        Reply seat = Reply.of(arrange("stellurgytest vs seat-mount " + site.dim + " id " + physicsId).raw());
        requireArranged("the craft's own pilot seat must be found: " + seat, seat.bool("seatFound"));
        long helmMark = clientEvents().mark();
        Reply mounted = Reply.of(arrange("stellurgytest player mount-entity " + seat.integer("dummyId")).raw());
        requireArranged("the player must be seated at the helm: " + mounted,
                mounted.ok() && mounted.bool("mounted"));
        // The client seating him is the helm leg's premise, not its subject: an arrangement.
        ArrangementFailure.arranged(() -> awaitClientMount(helmMark, "the client must seat him at the helm",
                READOUT_LINK_TICKS, ""));
        clientEvents().awaitMatching(helmMark, "client_ship_readout_received",
                reply -> Events.anyRecordHasAll(reply, "afcX", afcX, "afcY", afcY, "afcZ", afcZ),
                "for this craft's flight computer at " + afcX + "," + afcY + "," + afcZ,
                "seated at the helm, the pilot must receive his ship's readout", READOUT_LINK_TICKS);
        long helmWindow = clientEvents().mark();
        advanceServerAndClient(ROLE_DOSE_TICKS);
        int atTheHelm = Events.recordsWhereAll(clientEvents().since(helmWindow, "client_ship_readout_received"),
                "afcX", afcX, "afcY", afcY, "afcZ", afcZ).size();
        requireArranged("held at the helm for " + ROLE_DOSE_TICKS + " ticks the pilot must go on"
                + " receiving readouts, or the deck's silence below has no rate to be compared with",
                atTheHelm > 0);

        // THE DECK.
        long deckMark = clientEvents().mark();
        Reply off = Reply.of(arrange("stellurgytest player dismount").raw());
        requireArranged("the player must come off the helm: " + off, off.ok());
        // Likewise the deck leg's premise: he is off the helm on the client.
        ArrangementFailure.arranged(() -> awaitClientDismount(deckMark, "the client must take him off the helm",
                READOUT_LINK_TICKS));
        deckCaptureOfThisShip(physicsId, "off the helm, the player must be standing aboard this"
                + " craft — a passenger, not a bystander");
        long deckWindow = clientEvents().mark();
        advanceServerAndClient(DECK_ROLE_DOSE_TICKS);
        String onDeck = clientEvents().since(deckWindow, "client_ship_readout_received");
        Events.assertInstrumentRan(onDeck, "client_ship_readout_received",
                "a passenger received no readout — the recorder must be one that fires, as it did"
                        + " at the helm");
        List<String> strays = Events.recordsWhereAll(onDeck, "afcX", afcX, "afcY", afcY, "afcZ", afcZ);
        System.out.println("[measured] readouts in " + ROLE_DOSE_TICKS + " ticks: at the helm "
                + atTheHelm + ", on the deck " + strays.size());
        assertEquals("standing on the deck, off the helm and with no console open, a passenger must"
                        + " receive none of his ship's readouts; the pilot received " + atTheHelm
                        + " in the same " + ROLE_DOSE_TICKS + " ticks. Received: " + strays,
                0, strays.size());
    }

    /**
     * The readout's other two channels: the console and the assembler's Scan. A stranger — not the
     * pilot, nobody at the helm — opens the flight computer's own console by a real use-key press on
     * the assembled craft, and receives; the same player, console closed, is sent nothing; and the
     * Scan a player asks the pad's assembler for is answered with ONE snapshot that no revision
     * follows. Together with {@link #aShipsReadoutReachesItsPilotAndNotAPassenger()} — the HUD's
     * pilot and passenger halves — this closes the readout's four delivery channels.
     *
     * <p>One site, one craft, in the order a player meets them. The structure stands un-assembled on
     * its pad and the player scans it: one snapshot to the requester, the ASSEMBLER's own position
     * in the record. The craft is then assembled, and the same player — a stranger to the helm —
     * walks its deck, aims at the flight computer and opens its console: the record names the
     * COMPUTER's own position. He closes it, and the same instrument that just fired goes silent.
     * The channels are told apart by the address each record carries, which is why both legs can
     * share one recorder.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a ship's readout is delivered
     * to whoever holds the computer's console open and to the Scan's requester, and to nobody
     * else.</p>
     */
    @dev.stannismod.stellurgy.test.contract.Pins("STAT-21")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the console viewer receives",
            member = "TileAdvancedFlightComputer#isReadoutAudience", at = "return true;",
            replacedBy = "return false;",
            fails = "with the console open, a stranger who is nobody's pilot must receive this ship's readout", on = "2026-12-21")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "nobody is sent a byte",
            member = "TileAdvancedFlightComputer#isReadoutAudience",
            at = "return seat != null && seat.getFlightComputer() == this;", replacedBy = "return true;",
            fails = "with the console closed and nobody at the helm, nobody must be sent a byte", on = "2026-12-21")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the Scan requester receives",
            member = "TileRocketAssemblingMachine#sendTier2Readout",
            at = "if (tier2Readout == null || scanRequester == null || world.getMinecraftServer() == null) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "the Scan must deliver the readout it computed to the player who asked for it", on = "2026-12-21")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(SCAN_QUIESCE_TICKS);",
            why = "the dose the scan's silence is counted over; the first snapshot arrived on this same"
                    + " instrument moments before, so the window's zero is a silence about revisions,"
                    + " not about an instrument that never fires.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CONSOLE_OPEN_DOSE_TICKS);",
            why = "the dose the open console's delivery is counted over; the subscription persists while"
                    + " the container is open, at most one push every ten ticks, so the count is the"
                    + " rate the closed console's silence below is compared with.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CONSOLE_CLOSED_DOSE_TICKS);",
            why = "the same dose as the open leg, so the closed console's zero is compared against the"
                    + " open console's count over the same span.")
    @Wait(shape = Wait.Shape.STIMULUS,
            at = "for (int attempt = 0; attempt < AIM_BUDGET_ATTEMPTS && !isTheFlightComputerUnderCrosshair(aim, afcX, afcY, afcZ); attempt++) {",
            why = "the aim loop: each pass re-derives the craft's live pose and stands and aims against"
                    + " it — the settling it waits out is wall-clock physics work, and the crosshair read"
                    + " is the pass's own goal exit.")
    @Test
    public void aShipsReadoutReachesAConsoleViewerAndAScanRequesterButNobodyElse() throws Exception {
        FixtureSite site = site();
        long serverMark = serverEvents().mark();
        site.makeRoom(c -> arrange(c).raw(), 2, 12,
                "a decked craft with its flight computer on the deck, and the air a stranger aims through");
        Reply fixture = Reply.of(arrange("stellurgytest fixture rocket " + site.dim + " " + site.x + " "
                + site.y + " " + site.z + " with-pilot-deck").raw());
        requireArranged("the decked craft must be laid: " + fixture,
                fixture.ok() && fixture.blockPos("builderPos") != null);
        int[] builder = fixture.blockPos("builderPos");
        String builderPos = builder[0] + "," + builder[1] + "," + builder[2];

        // ---- THE SCAN CHANNEL: the pad phase, the structure still un-assembled. ------------------
        // The player stands within reach of the assembler, opens its GUI by a real click, and presses
        // its Scan button: the packet is accepted only from a player whose screen is open, and the
        // pass it starts is the machine's own energy-gated work.
        long padStandMark = clientEvents().mark();
        arrange("tp @a " + (builder[0] + 0.5) + " " + (builder[1] + 1) + " " + (builder[2] + 1.5) + " 0 0");
        awaitClientPlacedNear(padStandMark, builder[0] + 0.5, builder[2] + 1.5,
                "the player must arrive within reach of the assembler before its GUI is opened from"
                        + " there");
        // Two marks, one per stream: the client's recorder and the server's are two logs with two
        // sequences of their own, so a mark taken on the wrong one reads "nothing was recorded"
        // forever — and the interaction below produces records on both.
        long guiMark = clientEvents().mark();
        long guiOpenMark = serverEvents().mark();
        bot().interactBlock(builder[0], builder[1], builder[2]);
        clientEvents().await(guiMark, "client_gui_opened",
                "right-clicking the assembler must open its GUI on the CLIENT — the Scan below is"
                        + " pressed on that screen", READOUT_LINK_TICKS);
        serverEvents().await(guiOpenMark, "container_opened",
                "the assembler's container must be open on the SERVER — the scan packet is accepted"
                        + " only from a player whose screen is", READOUT_LINK_TICKS);
        arrange("stellurgytest energy inject " + site.dim + " " + builderPos.replace(',', ' ')
                + " 100000000");
        long scanMark = serverEvents().mark();
        long scanOnClient = clientEvents().mark();
        bot().clickButtonById(0);
        serverEvents().awaitRecordWithFields(scanMark, "assembler_pass_finished",
                "the SCAN press must start a pass the machine runs to its end — production discards a"
                        + " press made during one, so a pass that never ends is a press that never took",
                SCAN_PASS_TICKS, "pos", builderPos, "building", "false");
        clientEvents().awaitMatching(scanOnClient, "client_ship_readout_received",
                reply -> Events.anyRecordHasAll(reply, "afcX", String.valueOf(builder[0]),
                        "afcY", String.valueOf(builder[1]), "afcZ", String.valueOf(builder[2])),
                "for the assembler at " + builderPos,
                "the Scan must deliver the readout it computed to the player who asked for it",
                READOUT_LINK_TICKS);
        long scanWindow = clientEvents().mark();
        advanceServerAndClient(SCAN_QUIESCE_TICKS);
        List<String> revisions = Events.recordsWhereAll(
                clientEvents().since(scanWindow, "client_ship_readout_received"),
                "afcX", String.valueOf(builder[0]), "afcY", String.valueOf(builder[1]),
                "afcZ", String.valueOf(builder[2]));
        assertEquals("the Scan is one request and one snapshot, with no revisions: nothing may follow"
                + " the first snapshot — the assembler has no cadence and nothing to revise."
                + " Received: " + revisions, 0, revisions.size());
        long scanCloseMark = serverEvents().mark();
        bot().closeScreen();
        serverEvents().await(scanCloseMark, "container_closed",
                "closing the assembler's screen must reach the SERVER — the console leg below opens"
                        + " its own", READOUT_LINK_TICKS);

        // ---- THE CONSOLE CHANNEL: the craft assembled, a stranger walks its deck. ----------------
        Reply press = Reply.of(act("stellurgytest rocket assemble " + site.dim + " " + builder[0] + " "
                + builder[1] + " " + builder[2]).raw());
        requireArranged("the decked craft can hover and must be built on the first press: " + press,
                press.ok() && press.bool("built"));
        String durable = press.text("shipId");
        disposeOfShipAtEnd(durable);
        // ARRANGEMENT links, typed as such: the naming and the first model are the premise that
        // gives this scenario its addresses — the computer's own subspace address, which every
        // readout record names.
        String named = ArrangementFailure.arranged(() -> serverEvents().awaitRecordWithFields(serverMark,
                "ship_lifecycle", "the craft must be named once it is assembled", READOUT_LINK_TICKS,
                "durable", durable, "edge", "named"));
        String physicsId = Events.text(named, "ship");
        String model = ArrangementFailure.arranged(() -> serverEvents().awaitRecordWithFields(serverMark,
                "flight_model_changed", "the craft's flight computer must build its first flight model",
                READOUT_LINK_TICKS, "ship", durable));
        final int afcX = (int) Events.number(model, "afcX");
        final int afcY = (int) Events.number(model, "afcY");
        final int afcZ = (int) Events.number(model, "afcZ");
        String afcPos = afcX + "," + afcY + "," + afcZ;

        // An EMPTY hand: a held stack consumes the press before the block ever sees it. A freshly
        // joined player does not start empty-handed, so the hand is cleared and verified from the
        // client, never assumed.
        emptyTheHandOnClient("the stranger's main hand must be EMPTY so the use press reaches the"
                + " flight computer block rather than being consumed by a held item");

        // The aim, re-derived every attempt from the craft's LIVE pose: a freshly assembled ship
        // settles for a while, so an aim computed once against a stale pose misses by design. The
        // order inside each pass is load-bearing — stand first, aim last — because a teleport
        // arrives as a pos-look packet vanilla applies with setPositionAndRotation, overwriting any
        // look set before it.
        JsonObject aim = null;
        PilotSeat pose = null;
        double afcWorldX = Double.NaN, afcWorldY = Double.NaN, afcWorldZ = Double.NaN;
        double distSq = Double.POSITIVE_INFINITY;
        double px = Double.NaN, py = Double.NaN, pz = Double.NaN;
        for (int attempt = 0; attempt < AIM_BUDGET_ATTEMPTS && !isTheFlightComputerUnderCrosshair(aim, afcX, afcY, afcZ); attempt++) {
            pose = PilotSeat.byId(c -> read(c).raw(), site.dim, physicsId).requireFound(
                    "find-seat must resolve the assembled craft's pilot seat");
            requireArranged("the seat must be linked to this craft's flight computer, or the aim below"
                    + " has no target: " + pose.raw(), pose.hasAfc);
            // The flight computer's WORLD position: the seat's live world position plus the two
            // blocks' subspace offset — the two frames move together while the craft sits unrotated,
            // which a freshly assembled pad craft does while it settles.
            afcWorldX = pose.shipWorldX + (pose.afcX - pose.seatX);
            afcWorldY = pose.shipWorldY + (pose.afcY - pose.seatY);
            afcWorldZ = pose.shipWorldZ + (pose.afcZ - pose.seatZ);
            // The stand: the deck cell WEST of the flight computer, its centre — the decked
            // fixture's deck is a 5x5 whose only occupant on that side is the computer itself.
            long standMark = clientEvents().mark();
            double standX = afcWorldX - 0.5;
            double standZ = afcWorldZ + 0.5;
            arrange("tp @a " + standX + " " + (afcWorldY + 1.0) + " " + standZ + " 0 0");
            awaitClientPlacedNear(standMark, standX, standZ,
                    "the stranger must arrive on the deck beside the flight computer before he aims"
                            + " from there");
            JsonObject state = bot().reportState();
            px = state.get("playerX").getAsDouble();
            py = state.get("playerY").getAsDouble();
            pz = state.get("playerZ").getAsDouble();
            // The aim target: the computer block's own centre — from the eye, where a raytrace starts.
            double dx = (afcWorldX + 0.5) - px;
            double dy = (afcWorldY + 0.5) - (py + EYE_HEIGHT);
            double dz = (afcWorldZ + 0.5) - pz;
            distSq = dx * dx + dy * dy + dz * dz;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horizontal)));
            bot().setLook(yaw, pitch);
            bot().waitWorldTicks(AIM_STEP_TICKS);
            aim = bot().reportMouseOver();
        }
        String aimDiag = " observedPlayer=(" + px + "," + py + "," + pz + ")"
                + " afcWorld=(" + afcWorldX + "," + afcWorldY + "," + afcWorldZ + ")"
                + " afcSubspace=(" + afcX + "," + afcY + "," + afcZ + ")"
                + " distSq=" + distSq + " mouseOver=" + aim + " findSeat=" + pose;
        requireArranged("the stranger must OBSERVABLY stand within the server's interaction reach of"
                + " the flight computer, or the press is discarded before the block ever sees it."
                + aimDiag, distSq < INTERACT_REACH_SQ);
        assertTrue("the crosshair must resolve to a BLOCK — a MISS here means the aim maths or the"
                        + " sightline is wrong, not that the computer is unclickable." + aimDiag,
                aim != null && aim.has("typeOfHit") && "BLOCK".equals(aim.get("typeOfHit").getAsString()));
        assertTrue("the block under the crosshair must be the FLIGHT COMPUTER the craft's own model"
                        + " named — the physics mod resolves the pick against the ship, so the position"
                        + " handed to the interaction is the ship's own block address." + aimDiag,
                aim.has("blockX") && aim.get("blockX").getAsInt() == afcX
                        && aim.get("blockY").getAsInt() == afcY
                        && aim.get("blockZ").getAsInt() == afcZ);

        // The press, exactly as a human's right mouse button: the marks go BEFORE it, so nothing
        // between the press and its records can be missed.
        long pressMark = serverEvents().mark();
        long pressOnClient = clientEvents().mark();
        pressUseKey();
        serverEvents().assertChain(pressMark,
                "a real use-key press aimed at the craft's flight computer must reach the server and"
                + " open its console — the crosshair was proven to be on that very block, so a break"
                + " here is the interaction itself, not a missed aim." + aimDiag,
                READOUT_LINK_TICKS, "right_click_block", "container_opened");

        // THE RECORD: with the console open, a stranger — nobody at the helm — receives.
        clientEvents().awaitMatching(pressOnClient, "client_ship_readout_received",
                reply -> Events.anyRecordHasAll(reply, "afcX", String.valueOf(afcX),
                        "afcY", String.valueOf(afcY), "afcZ", String.valueOf(afcZ)),
                "for this craft's flight computer at " + afcPos,
                "with the console open, a stranger who is nobody's pilot must receive this ship's"
                        + " readout", READOUT_LINK_TICKS);
        long openWindow = clientEvents().mark();
        advanceServerAndClient(CONSOLE_OPEN_DOSE_TICKS);
        int atTheConsole = Events.recordsWhereAll(
                clientEvents().since(openWindow, "client_ship_readout_received"),
                "afcX", String.valueOf(afcX), "afcY", String.valueOf(afcY),
                "afcZ", String.valueOf(afcZ)).size();
        requireArranged("held at the console for " + CONSOLE_OPEN_DOSE_TICKS + " ticks the stranger"
                + " must go on receiving readouts — the subscription IS the container's listener set —"
                + " or the closed console's silence below has no rate to be compared with",
                atTheConsole > 0);

        // NOBODY: the console closed, nobody at the helm — the same instrument, the same deck, the
        // same stranger, and the channel's own silence.
        long closeMark = serverEvents().mark();
        bot().closeScreen();
        serverEvents().await(closeMark, "container_closed",
                "closing the console must reach the SERVER: the silence below is about the channel,"
                        + " and the server's own container state is what the push reads",
                READOUT_LINK_TICKS);
        long closedWindow = clientEvents().mark();
        advanceServerAndClient(CONSOLE_CLOSED_DOSE_TICKS);
        List<String> strays = Events.recordsWhereAll(
                clientEvents().since(closedWindow, "client_ship_readout_received"),
                "afcX", String.valueOf(afcX), "afcY", String.valueOf(afcY),
                "afcZ", String.valueOf(afcZ));
        System.out.println("[measured] readouts in " + CONSOLE_CLOSED_DOSE_TICKS + " ticks: console open "
                + atTheConsole + ", console closed " + strays.size());
        assertEquals("with the console closed and nobody at the helm, nobody must be sent a byte of"
                        + " this ship's readout; the same stranger received " + atTheConsole + " in the"
                        + " same " + CONSOLE_CLOSED_DOSE_TICKS + " ticks with it open. Received: "
                        + strays,
                0, strays.size());
    }

    /** The use key pressed, held across client ticks and let go — as a mouse button is. */
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(USE_PRESS_TICKS);",
            why = "the use key held across client ticks, as a mouse button is; what the press did is"
                    + " the chain and the record above, from marks taken before it.")
    private void pressUseKey() throws Exception {
        bot().setKey(USE_KEY, true);
        bot().waitWorldTicks(USE_PRESS_TICKS);
        bot().setKey(USE_KEY, false);
    }

    /**
     * Whether the crosshair's raytrace reports the flight computer's own SUBSPACE position — the
     * physics mod reports a ship hit at the ship's own block address, so a world block cannot match
     * it: the subspace sits millions of blocks out along X.
     */
    private static boolean isTheFlightComputerUnderCrosshair(JsonObject aim, int afcX, int afcY, int afcZ) {
        return aim != null && aim.has("blockX") && aim.get("blockX").getAsInt() == afcX
                && aim.has("blockY") && aim.get("blockY").getAsInt() == afcY
                && aim.has("blockZ") && aim.get("blockZ").getAsInt() == afcZ;
    }
}
