package dev.stannismod.stellurgy.test.milestone;

import com.github.stannismod.forge.testing.junit.AbstractPlayerE2ETest;
import com.github.stannismod.forge.testing.junit.PlayerStart;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.space.TerrainHeightFinder;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Chains;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.LedgerEntry;
import dev.stannismod.stellurgy.test.OrbitLine;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.client.ClientEvents;
import dev.stannismod.stellurgy.test.contract.NewPath;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The comparator's Tier-1 expedition walked the way a player walks it, under the e2e gate's own law:
 * nothing is built, given or arranged once his first input reaches the client, and after that every
 * act is his own keyboard and mouse.
 *
 * <p><b>Before his first input (the gate's BUILD window).</b> A jump-capable fixture ship is laid
 * loose on its pad with a comparator machine on its deck (controller on a SOUTH front line: reference
 * arm one south, measurement arm two north through the beam, so the arms' midpoint sits on the
 * controller's Z line), two range modules on the far arm's free faces, a coal generator face-adjacent
 * east of the controller, a working ledge along the deck's west edge and half-block steps up to it.
 * His start inventory holds his space suit (the chest handed full by the gate's named exception),
 * coal, a carrier stick and an iron block.</p>
 *
 * <p><b>His walk, and only his acts after it.</b> He walks the floor, puts his suit on piece by piece,
 * loads the coal into the generator through its own container screen, and works the controller on
 * the unassembled deck by hand: sneaking empty-hand cycles MANUAL to PLAN to TRIGGERED, an iron block
 * switches power on over the empty dock, and the carrier stick docks last. He then walks to the
 * assembler, opens its screen with a use press, clicks Scan and — on the machine's own
 * pass-finished record — Build, and closes the screen. The ship assembles around his configured,
 * powered, docked machine. He walks around the deck to the pilot seat, boards by a use press, turns
 * Flight Assist off with N and climbs past the orbit line on R into a space cell.</p>
 *
 * <p><b>The flight is raw Newtonian on his translation keys, parked on hover in between.</b> Arrival
 * puts the hull just outside the primary's atmosphere shell with the assist off, so it is caught at
 * once on Flight Assist ON with X held (setpoint zeroed, hover with gravity feed-forward) before any
 * probe sweep runs, and held there whenever it is not flying. Flight Assist state is read off its
 * velocity setpoint's response to S and W (under the assist off a throttle key never writes the
 * setpoint), never assumed from a press count. For the transfer N switches the assist off and a
 * closed loop steers his translation keys (W/S surge, Q/E sway, R/F heave along the hull's body
 * axes) on the arms' live midpoint and reported velocity, metering each burn in physics steps on
 * the ship's own physics clock: a desired speed bounded by the square-root braking curve against
 * the distance left carries the hull across the tail transfer, brakes it and settles it inside the
 * magnetotail. Flight Assist and X are then re-engaged so the hull holds station through the record.
 * On a site whose own future per-tick field series simulates a qualifying TRIGGERED window (chosen
 * by the machine's trigger law replayed in plain arithmetic on fieldsample's span), the machine arms
 * and closes a window there, writing to the docked stick; he then stands off the seat on sneak, walks
 * the deck to the controller's ledge and takes the stick back into his own inventory with a sneaking
 * empty-hand press.</p>
 */
@NewPath("a player flies his comparator-bearing ship from the pad into the magnetotail, records a "
        + "triggered window on the tail's own rise, and retrieves the carrier by hand on the deck in space")
public class E2ComparatorExpeditionE2ETest extends AbstractPlayerE2ETest {

    /** A constant: the home world. */
    private static final int HOME = 0;
    /** A constant: the use key, as the key bindings name the mouse's use button. */
    private static final int USE_KEY = -99;
    /** A constant: left shift, vanilla's sneak key. */
    private static final int KEY_SNEAK = 42;
    /** A constant: W, forward translation. */
    private static final int KEY_FORWARD = Keyboard.KEY_W;
    /** A constant: the eye's height above the feet, in blocks (vanilla's 1.62). */
    private static final double EYE_HEIGHT = 1.62d;
    /** A constant: how near a walk must land, in blocks. */
    private static final double STAND_WITHIN = 0.35d;
    /** A constant: the one rocket fixture an e2e may lay. */
    private static final String VARIANT = "with-powered-jump-drive";
    /** A constant: controller block registry id. */
    private static final String CONTROLLER_ID = "stellurgy:comparatorcontroller";
    /** A constant: arm block registry id. */
    private static final String ARM_ID = "stellurgy:comparatorarm";
    /** A constant: libVulpes beam block registry id. */
    private static final String BEAM_ID = "libvulpes:structuremachine";
    /** A constant: libVulpes coal generator registry id — the machine's own survival power. */
    private static final String GENERATOR_ID = "libvulpes:coalGenerator";
    /** A constant: range module registry id — the machine's survival reach. */
    private static final String RANGE_ID = "stellurgy:comparatorrange";
    /** A constant: data stick carrier registry id. */
    private static final String STICK_ID = "stellurgy:dataunit";
    /** A constant: coal item registry id fed to the generator by hand. */
    private static final String COAL_ID = "minecraft:coal";
    /** A constant: the non-carrier item the player toggles power with. */
    private static final String TOGGLE_ITEM = "minecraft:iron_block";
    /** A constant: the suit's helmet (armor window slot 5). */
    private static final String HELMET_ID = "stellurgy:spacehelmet";
    /** A constant: the suit's chest (armor window slot 6), handed filled by the gate's exception. */
    private static final String CHEST_ID = "stellurgy:spacechestplate";
    /** A constant: the suit's leggings (armor window slot 7). */
    private static final String LEGS_ID = "stellurgy:spaceleggings";
    /** A constant: the suit's boots (armor window slot 8). */
    private static final String BOOTS_ID = "stellurgy:spaceboots";
    /** A constant: controller meta for a SOUTH front line. */
    private static final int META_SOUTH = 0;
    /** A constant: coal handed to the player for the deck generator, in items. */
    private static final int COAL_COUNT = 64;
    /** A constant: ticks of coal burning before the generator's charge of the battery is read. */
    private static final int POWER_CHECK_TICKS = 80;
    /** A constant: ticks after giving items for the client inventory sync to land. */
    private static final int INVENTORY_SETTLE_TICKS = 20;
    /** A constant: ticks after ship creation for its subspace shipyard blocks to be readable. */
    private static final int SUBSPACE_SETTLE_TICKS = 20;
    /** A constant: left mouse button on a container or button. */
    private static final int LEFT_BUTTON = 0;
    /** A constant: the scan button's id on the rocket assembler's screen. */
    private static final int BUTTON_SCAN = 0;
    /** A constant: the build button's id on the rocket assembler's screen. */
    private static final int BUTTON_BUILD = 1;
    /** A constant: budget for one assembler scan pass to finish, in ticks. */
    private static final int SCAN_PASS_BUDGET = 8000;
    /** A constant: budget for a ship to be registered after Build, in ticks. */
    private static final int BUILD_SHIP_BUDGET = 8000;
    /** A constant: the player-use record type published by the test mixin. */
    private static final String TYPE_USE = "comparator_player_use";
    /** A constant: the window-decision record type published by the test mixin. */
    private static final String TYPE_WINDOW = "comparator_window_decided";
    /** A constant: the measurement quantity key a comparator window writes to its carrier. */
    private static final String GRADIENT_QUANTITY = "gravityGradient";
    /** A constant: how long a click's own verdict may take to be recorded, in ticks. */
    private static final int USE_BUDGET = 150;
    /** A constant: budget for opening a machine's container screen, in ticks. */
    private static final int GUI_BUDGET = 200;
    /** A constant: how many input passes one walk leg may take, each advancing 2 or 6 client ticks. */
    private static final int WALK_BUDGET = 120;
    /** A constant: how many passes the stand-and-aim chase takes. */
    private static final int AIM_ATTEMPTS = 5;
    /** A constant: ticks between the last look and reading the crosshair, for the pick to refresh. */
    private static final int PICK_REFRESH_TICKS = 5;
    /** A constant: ticks the use key is held down in one click — below vanilla's held-use repeat. */
    private static final int CLICK_HOLD_TICKS = 2;
    /** A constant: ticks sneak is held before a sneaking click, so the sneak flag is on the server. */
    private static final int SNEAK_SYNC_TICKS = 5;
    /** A constant: ticks between the two hotbar slot clicks that move coal into the generator. */
    private static final int SLOT_CLICK_SETTLE_TICKS = 3;
    /** A constant: how long the assembled hull may take to become usable, in ticks. */
    private static final int USABLE_BUDGET = 1200;
    /** A constant: server-tick budget for the auto-takeoff climb's granted-entry chain from the pad. */
    private static final int L4_CLIMB_CHAIN_BUDGET_TICKS = 1200;
    /** A constant: server ticks of the first outward climb away from the arrival shell under Flight Assist ON.
     *  Sized to park near {@link #ESCAPE_TARGET_CLEARANCE_BLOCKS}: the assist's climb rate measured on
     *  the 2026-12-26 leg-7 run covered ~4900 blocks in the old 3200-tick window, so twice the target
     *  needs roughly twice the window. */
    private static final int OUTWARD_CLIMB_TICKS = 7000;
    /** A constant: server ticks of the second outward climb when the first left shell clearance short. */
    private static final int OUTWARD_CLIMB_SECOND_TICKS = 1600;
    /** A constant: server ticks of keyless coast measuring local gravity's velocity gain before the transfer. */
    private static final int GRAV_COAST_SERVER_TICKS = 10;
    /** A constant: server ticks of the calibration push spinning thrust up before the measure window. */
    private static final int CALIB_BURN_SERVER_TICKS = 8;
    /** A constant: server ticks of the calibration measure window, held across both its velocity reads;
     *  the step-counter span of this window is the exact time the measured velocity delta took. */
    private static final int CALIB_MEASURE_SERVER_TICKS = 8;
    /** A constant: server ticks after the calibration push for its key-release packets to clear. */
    private static final int CALIB_SETTLE_SERVER_TICKS = 8;
    /** A constant: bound on coarse-approach passes; the loop's goal exit is entering the coarse radius.
     *  An offline sweep of the whole coarse law on the run-1 geometry needed at most 385 passes. */
    private static final int COARSE_PASSES = 500;
    /** A constant: how near the target block the coarse Flight Assist OFF approach must come, in blocks. */
    private static final double COARSE_RADIUS = 600.0d;
    /** A constant: floor of the body-axis required-acceleration threshold, in blocks/s^2. */
    private static final double COARSE_AXIS_DEADBAND_A = 5.0d;
    /** A constant: fraction of the largest body-axis required acceleration below which a smaller axis
     *  is left unpressed. */
    private static final double COARSE_REL_AXIS_FRACTION = 0.12d;
    /** A constant: initial estimate of one coarse pass's whole cycle in engine seconds, replaced by the
     *  measured previous-pass cycle once the loop runs. */
    private static final double COARSE_TC_INIT_SEC = 2.5d;
    /** A constant: least measured pass cycle the coarse law trusts, in engine seconds. */
    private static final double COARSE_TC_MIN_SEC = 1.2d;
    /** A constant: most measured pass cycle the coarse law trusts, in engine seconds. */
    private static final double COARSE_TC_MAX_SEC = 12.0d;
    /** A constant: server ticks W is held to measure Flight Assist's setpoint ramp per server tick. */
    private static final int RAMP_MEASURE_TICKS = 10;
    /** A constant: bound on fine-approach passes; the loop's goal exit is standing near the site at low speed. */
    private static final int FINE_PASSES = 220;
    /** A constant: how near the arms' midpoint must stand to the target for fine-approach exit, in blocks. */
    private static final double FINE_PARK_WITHIN = 6.0d;
    /** A constant: speed ceiling of the fine-approach desired velocity under Flight Assist, in blocks/s. */
    private static final double FINE_SPEED_CAP = 20.0d;
    /** A constant: braking-curve deceleration of the fine approach, in blocks/s^2. */
    private static final double FINE_DECEL = 2.5d;
    /** A constant: setpoint error along a body axis below which no fine key on that axis is held, in blocks/s. */
    private static final double FINE_DEADBAND = 0.25d;
    /** A constant: fraction of the setpoint error one fine dose asks for, under one so a cruise
     *  integrator that holds its setpoint on release converges without overshooting. */
    private static final double FINE_GAIN = 0.4d;
    /** A constant: largest body-axis setpoint error, in blocks/s, settled by a short X zeroing hold
     *  instead of a minimum-dose throttle tap that would overshoot it. */
    private static final double FINE_ZERO_BAND = 2.5d;
    /** A constant: least server ticks one fine pass runs so its key packets reach the server. */
    private static final int MIN_FINE_TICKS = 2;
    /** A constant: most server ticks one fine-approach pass may run. */
    private static final int MAX_FINE_TICKS = 30;
    /** A constant: game ticks X is held to brake the climb's outward speed to rest on hover. */
    private static final int ESCAPE_BRAKE_TICKS = 400;
    /** A constant: game ticks of the second brake window if the first climb brake left drift. */
    private static final int ESCAPE_BRAKE_RETRY_TICKS = 400;
    /** A constant: ceiling on the coarse approach's braking-curve deceleration, in blocks/s^2. */
    private static final double TRANSFER_DECEL = 28.0d;
    /** A constant: cruise speed ceiling of the coarse desired velocity, in blocks/s. */
    private static final double CRUISE_SPEED_CAP = 1500.0d;
    /** A constant: radius above the blocking body's upper shell bound the coarse tangent arc keeps, in blocks. */
    private static final double COARSE_SHELL_GUARD_BLOCKS = 11000.0d;
    /** A constant: band inside the guard-sphere radius where the coarse heading turns straight outward, in blocks. */
    private static final double COARSE_GUARD_TANGENT_BAND = 200.0d;
    /** A constant: minimum segment clearance above upper shell bounds for straight-line coarse flight, in blocks. */
    private static final double COARSE_CHORD_SAFE_MARGIN = 11000.0d;
    /** A constant: lookahead horizon for checking where the hull's CURRENT velocity vector runs, in engine seconds. */
    private static final double COARSE_VEL_LOOKAHEAD_SEC = 8.0d;
    /** A constant: velocity-ray clearance below which a coarse pass enters the outward climb, in blocks. */
    private static final double COARSE_VEL_ENTER_MARGIN = 14000.0d;
    /** A constant: velocity-ray clearance above which a coarse pass may leave the outward climb, in blocks. */
    private static final double COARSE_VEL_EXIT_MARGIN = 26000.0d;
    /** A constant: point shell-margin below which a coarse pass enters the outward climb, in blocks. */
    private static final double COARSE_CLIMB_ALT_ENTER = 9000.0d;
    /** A constant: point shell-margin above which a coarse pass may leave the outward climb, in blocks. */
    private static final double COARSE_CLIMB_ALT_EXIT = 17000.0d;
    /** A constant: outward climb speed of the coarse climb heading, in blocks/s. */
    private static final double COARSE_CLIMB_VR = 700.0d;
    /** A constant: radial velocity below the climb-exit altitude that alone re-enters the climb, in blocks/s. */
    private static final double COARSE_CLIMB_ENTER_VR = -150.0d;
    /** A constant: radial velocity that must hold for the climb to leave, in blocks/s. */
    private static final double COARSE_CLIMB_LEAVE_VR = -50.0d;
    /** A constant: fraction of measured single-axis acceleration used by the coarse braking curve (dimensionless). */
    private static final double COARSE_DECEL_FRACTION = 0.65d;
    /** A constant: how many burn doses the coarse pass scores before picking one (a validated ladder
     *  of 3, 5, 8, 12, 18, 26 and 40 server-tick advances, inline in the scoring loop). */
    private static final int COARSE_MPC_CANDIDATES = 7;
    /** A constant: burn dose the coarse pass holds before any candidate scored, in server ticks. */
    private static final int COARSE_MPC_MIN_CAND_TICKS = 3;
    /** A constant: thrust scale one pressed key keeps while others share the burn (dimensionless). */
    private static final double COARSE_MPC_KEYS_OVERLAP = 0.92d;
    /** A constant: predicted-path shell clearance below which a candidate's score is penalized, in blocks. */
    private static final double COARSE_MPC_MIN_PRED_CLEAR = 2000.0d;
    /** A constant: weight of the squared predicted-clearance shortfall in a candidate's score
     *  (blocks/s)^2 per block^2. */
    private static final double COARSE_MPC_CLEAR_PENALTY = 5.0d;
    /** A constant: score cost per server tick of burn dose, biasing ties toward the shorter burn
     *  ((blocks/s)^2 per tick). */
    private static final double COARSE_MPC_BURN_TIEBREAK = 0.5d;
    /** A constant: cap on the inverse-square rescaling of measured gravity along the coarse route
     *  (dimensionless). */
    private static final double COARSE_GRAV_SCALE_MAX = 3.0d;
    /** A constant: how slow the craft must be to count as parked, in engine velocity units. */
    private static final double PARK_SPEED = 1.5d;
    /** A constant: game ticks after N toggles Flight Assist for the toggle packet to land on the server. */
    private static final int FA_SWITCH_TICKS = 10;
    /** A constant: second toggle settle window in game ticks, distinct from the first claim line. */
    private static final int FA_SETTLE_TICKS = 10;
    /** A constant: brake window before the second hover attempt's drift reads. */
    private static final int BRAKE_RETRY_TICKS = 50;
    /** A constant: game ticks S is held during one setpoint-based Flight Assist read. */
    private static final int FA_PROBE_DOWN_TICKS = 10;
    /** A constant: game ticks W is held during one setpoint-based Flight Assist read. */
    private static final int FA_PROBE_UP_TICKS = 10;
    /** A constant: ticks X is held under Flight Assist to zero the setpoint and brake the hover to rest. */
    private static final int BRAKE_SETTLE_TICKS = 80;
    /** A constant: ticks for the hover's first position read to settle after the brake window. */
    private static final int HOLD_SAMPLE_TICKS = 60;
    /** A constant: ticks between the hover's two drift reads. */
    private static final int HOVER_CHECK_TICKS = 40;
    /** A constant: most blocks a hovering hull's position may drift between the two hover reads. */
    private static final double HOVER_DRIFT_WITHIN = 3.0d;
    /** A constant: metres per chart block in the cell's environment frame. */
    private static final double METRES_PER_CHART_BLOCK = 250.0d;
    /** A constant: margin in chart blocks added above a body's computed atmosphere shell for candidate sites. */
    private static final double SHELL_SAFETY_MARGIN_BLOCKS = 40000.0d;
    /** A constant: future per-tick field span read when screening candidate sites, in space ticks. */
    private static final int SITE_SPAN_TICKS = 12000;
    /** A constant: future per-tick field span read for leg 6's candidate site screening, in space ticks. */
    private static final int SCREEN_SPAN_TICKS = 12000;
    /** A constant: future per-tick field span read at the final parked block, in space ticks. */
    private static final int MAX_SITE_SPAN_TICKS = 18000;
    /** A constant: predicted close-offset ceiling in ticks under which the parked site is kept as is. */
    private static final int PREFERRED_CLOSE_TICKS = 6000;
    /** A constant: predicted close offset above which a fan candidate is not preferred, in ticks. */
    private static final int MAX_FAN_CLOSE_OFFSET_TICKS = 8600;
    /** A constant: ticks added past the predicted close to a LINK deadline (a deadline, not a verdict). */
    private static final int WINDOW_LINK_SLACK = 1200;
    /** A constant: floor on the window LINK's deadline budget, in game ticks. */
    private static final int MIN_WINDOW_AWAIT_TICKS = 1800;
    /** A constant: cap on the window LINK's deadline budget, in game ticks. */
    private static final int MAX_WINDOW_AWAIT_TICKS = 15000;
    /** A constant: least lead in ticks past a probe's own space clock at which a matched window may arm. */
    private static final int ARM_LEAD_OVER_READ = 60;
    /** A constant: largest absolute world coordinate a candidate block may take, in blocks (cell half-width is 16M). */
    private static final long MAX_SITE_COORD = 10000000L;
    /** A constant: target clearance above every landable body's upper shell bound after the outward climb, in blocks.
     *  Measured, not a round number: the framing body's gravity falls off as the inverse square, so at
     *  10000 blocks above the shell it pulls ~16 blocks/s^2 against ~22 at 5000 - the free fall that
     *  follows Flight Assist OFF, and its reversal on the pilot's own keys, keep clear of the shell on
     *  every hull orientation (an offline sweep of the whole coarse law on the run-1 geometry: 600/600
     *  landings parked at 10000 against 597/600 at 4921, whose three failures sank on the thin
     *  single-axis-outward orientations). */
    private static final double ESCAPE_TARGET_CLEARANCE_BLOCKS = 10000.0d;
    /** A constant: least clearance above every landable body's upper shell bound the climb must leave, in blocks. */
    private static final double ESCAPE_MIN_CLEARANCE_BLOCKS = 3500.0d;
    /** A constant: least clearance above a body's upper shell bound along every flown route, in blocks. */
    private static final double ROUTE_SHELL_MARGIN_BLOCKS = 3000.0d;
    /** A constant: farthest site from the hull a tail transfer may choose, in blocks. */
    private static final double MAX_TRANSFER_DIST_BLOCKS = 700000.0d;
    /** A constant: most blocks the parked arms' midpoint may stand from the chosen site block centre. */
    private static final double PARK_SITE_WITHIN_BLOCKS = 25.0d;

    /** A constant: failure-message prefix for the ship-load hold verdict. */
    private static final String HOLD_FAILS =
            "CMP25 a comparator standing on a ship holds that ship loaded";
    /** A constant: failure-message prefix for the trigger-ring arm verdict. */
    private static final String TRIGGER_FAILS =
            "CMP27 a TRIGGERED comparator's ring arms a window on the local field's own rise";

    /** The eviction announcements already made for this test's own logs. */
    private final EvictionReports evictions = new EvictionReports();

    /**
     * The player's start: fuel off, device gravity aboard by default, and the home world's orbit line
     * stated in its planet file at the world's build ceiling. Unmetered thrust makes the magnetotail
     * transfer a flight of minutes rather than an hour.
     */
    @Override
    protected PlayerStart playerStart() {
        return PlayerStart.asShipped()
                .config("advRocketry/stellurgy.cfg", "rockets", "rocketsRequireFuel", "false")
                .config("advRocketry/stellurgy.cfg", "general", "shipGravityByDefault", "true")
                .harvested("advRocketry/planetDefs.xml",
                        PlayerStart.XmlInsertion.under("planet", "DIMID", "0", "orbitHeight",
                                Integer.toString(TerrainHeightFinder.MAX_BUILD_Y)));
    }

    private Events serverEvents() {
        return new Events(c -> read(c).raw(),
                GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks),
                evictions);
    }

    /** The client's own ordered event log, behind the same verbs the server's is read through. */
    private Events clientEvents() {
        return ClientEvents.of(client(),
                GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks),
                evictions);
    }

    /** A server command that OBSERVES, sent in its role. */
    private Reply read(String command) throws Exception {
        return Reply.answering(command, server().read(command));
    }

    /** A server command that SETS THE SCENE before the walk begins, sent in its role. */
    private Reply arrange(String command) throws Exception {
        return Reply.answering(command, server().arrange(command));
    }

    /** A window in which the server and the client tick together. */
    private void advanceServerAndClient(int ticks) throws Exception {
        GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks)
                .ticks(ticks);
    }

    private static void requireArranged(String what, boolean condition) {
        ArrangementFailure.requireArranged(what, condition);
    }

    private static boolean isWorldReady(JsonObject report) {
        return report != null && report.has("worldReady") && report.get("worldReady").getAsBoolean();
    }

    /**
     * Contract: fails if the running comparator stops holding its ship (the first witness breaks the
     * machine's held-ship tracking in {@code updateHold}, so {@code holdShipLoad} reads false while
     * the machine runs on a ship in a cell), and fails if the TRIGGERED ring never arms on the local
     * field's own rise (the second witness disables the ring's arm decision — the window check
     * accepts only a window that armed AFTER parking, so no pre-existing window can satisfy it under
     * the break). Each click's verdict is the machine's own player-use record; the assembly's is the
     * registry's ship-created record after real screen clicks; the crossing's verdict is the
     * server's own chain; the window's verdict is the instrument's own RECORDED decision; the
     * retrieval's verdict is the player's own inventory as his client reports it.
     */
    @Test
    @Pins({"CMP-25", "CMP-27"})
    @RedWitness(member = "TileComparatorController#updateHold",
            at = "heldShipId = shipId;",
            replacedBy = "heldShipId = null;",
            verdict = "CMP-25 ship-load hold tracked while the machine runs",
            fails = HOLD_FAILS,
            on = "2026-12-23")
    @RedWitness(member = "TileComparatorController#triggeredPoweredTick",
            at = "if (EventTriggerLaw.shouldTrigger(priorSamples, ringCap, currentB,",
            replacedBy = "if (Boolean.FALSE && EventTriggerLaw.shouldTrigger(priorSamples, ringCap, currentB,",
            verdict = "CMP-27 trigger ring arms on the local field's rise",
            fails = TRIGGER_FAILS,
            on = "2026-12-23")
    public void playerFliesHisComparatorIntoTheMagnetotailAndRecordsThere() throws Exception {
        long tLeg = System.currentTimeMillis();

        OrbitLine homeLine = OrbitLine.of(cmd -> read(cmd).raw(), HOME);
        requireArranged("the home world's orbit line must be the one the start's planet file states —"
                        + " an unstated line means the seeded file was never loaded: line="
                        + homeLine.line(),
                homeLine.stated && homeLine.line() == TerrainHeightFinder.MAX_BUILD_Y);

        // ---- LEG 1: the pre-walk arrangement. No input() call may happen in this leg: the gate's
        // first input() verb closes BUILD and START_ITEM for the rest of the run.

        JsonObject state = client().reportState();
        requireArranged("the client must report where the player stands before anything is built"
                + " around him: " + state,
                isWorldReady(state) && state.has("playerX") && state.has("playerY")
                        && state.has("playerZ"));
        int fx = (int) Math.floor(state.get("playerX").getAsDouble());
        int fy = (int) Math.floor(state.get("playerY").getAsDouble() + 1e-3d) - 1;
        int fz = (int) Math.floor(state.get("playerZ").getAsDouble());
        int bx = fx + 10, by = fy, bz = fz - 2;
        int rocketX = bx + 3, rocketY = by + 1, rocketZ = bz + 3;

        // Clear air and lay one flat walking floor flush with the launchpad's top surface.
        fillBuild(fx - 2, fy + 1, bz - 4, bx + 8, fy + 24, bz + 17, "minecraft:air", 0);
        fillBuild(fx - 2, fy, bz - 4, bx + 8, fy, bz + 17, "minecraft:iron_block", 0);

        FixtureSite site = FixtureSite.onGround(HOME, bx, by, bz,
                "the ship stands on the floor the player walks, because he boards it from there");
        int[] builderPos = RocketFixture.placeAt(site, c -> arrange(c).raw(), VARIANT, 2, 20,
                "the jump-capable craft, and the deck the comparator stands on");

        // The comparator machine on a west ledge column OUTSIDE the deck's walking columns: every
        // machine block sits on x = bx (the pad's westernmost column, inside the scan box and on our
        // ledge iron that touches the deck slab), leaving column x = bx+1 free from north to south.
        // Controller meta SOUTH: reference arm one south, beam one north, measurement arm two north
        // through the beam, so the arms' midpoint is (ctrlX+0.5, ctrlY+0.5, ctrlZ) in build coordinates.
        int ctrlX = bx, ctrlY = by + 5, ctrlZ = bz + 4;
        for (int dz = 1; dz <= 5; dz++) {
            placeBuild(bx, by + 4, bz + dz, "minecraft:iron_block", 0);
        }
        placeBuild(ctrlX, ctrlY, ctrlZ, CONTROLLER_ID, META_SOUTH);
        placeBuild(ctrlX, ctrlY, ctrlZ + 1, ARM_ID, 0);
        placeBuild(ctrlX, ctrlY, ctrlZ - 1, BEAM_ID, 0);
        placeBuild(ctrlX, ctrlY, ctrlZ - 2, ARM_ID, 0);
        // Two range modules on the measurement arm's own faces: above it and one north of it. Neither
        // takes a deck cell.
        placeBuild(ctrlX, ctrlY + 1, ctrlZ - 2, RANGE_ID, 0);
        placeBuild(ctrlX, ctrlY, ctrlZ - 3, RANGE_ID, 0);
        // The coal generator directly ABOVE the controller: face-adjacent to its top face (pushes RF
        // down into the controller), off every walkway, inside the scan box and below the ship's
        // highest block. The pilot opens it from the deck square east of the controller and clicks
        // the controller from two squares east, where the sightline passes under the generator.
        placeBuild(ctrlX, ctrlY + 1, ctrlZ, GENERATOR_ID, 0);
        // Half-block steps south of the pad (outside the scan box) rising onto deck cell (bx+1, bz+5)
        // of the free west deck lane x = bx+1. Each rise is half a block, which walking climbs.
        for (int k = 1; k <= 7; k++) {
            int z = bz + 5 + k;
            double surface = (by + 5) - 0.5d * k;
            int topFull = (int) Math.floor(surface) - 1;
            fillBuild(bx + 1, by, z, bx + 1, topFull, z, "minecraft:stone", 0);
            if (surface != Math.floor(surface)) {
                fillBuild(bx + 1, topFull + 1, z, bx + 1, topFull + 1, z, "minecraft:stone_slab", 0);
            }
        }

        arrange("clear @a");
        arrange("give @a " + COAL_ID + " " + COAL_COUNT);
        arrange("give @a " + STICK_ID + " 1");
        arrange("give @a " + TOGGLE_ITEM + " 1");
        arrange("give @a " + HELMET_ID + " 1");
        arrange("give @a " + LEGS_ID + " 1");
        arrange("give @a " + BOOTS_ID + " 1");
        arrange("stellurgytest e2e filled-space-chest").requireOk();
        settleInventoryAndForm(HOME, new int[]{ctrlX, ctrlY, ctrlZ});
        System.out.println("[E2C] leg 1 (arranged, pre-walk gate closed) " + elapsed(tLeg));

        // ---- LEG 2: suit, coal into the generator by hand, and the machine's click grammar by hand.

        tLeg = System.currentTimeMillis();
        walkTo(fx + 0.5d, bz + 15.5d, "open floor south of the steps");
        walkTo(bx + 1.5d, bz + 15.5d, "the foot of the half-block steps, south of the pad");
        putOnTheSpaceSuit();
        walkTo(bx + 1.5d, bz + 5.5d, "the deck's west lane, up the half-block steps");
        System.out.println("[E2C] leg 2a (walked and suited) " + elapsed(tLeg));

        // The generator sits directly above the controller; its own screen opens from the deck
        // square east of the controller, which is on the free west deck lane.
        int[] genPos = {ctrlX, ctrlY + 1, ctrlZ};
        int[] genStand = {ctrlX + 1, ctrlY, ctrlZ};
        holdNothingInHand();
        aimWorldBlock(genPos, genStand, 0.5d, "coalgenerator", "the deck coal generator he fuels");
        openScreenByUse(genPos, "coalgenerator", "the coal generator's screen");
        fuelGeneratorThroughScreen(coalHotbarOrFail());
        int[] ctrlWorld = {ctrlX, ctrlY, ctrlZ};
        seedGeneratorPower(HOME, ctrlWorld);
        System.out.println("[E2C] leg 2b (coal loaded by hand, battery charging) " + elapsed(tLeg));

        // Click the grammar on the still-loose deck from two squares east of the controller (the
        // sightline to its centre passes under the generator above it): empty dock for both mode
        // cycles and the power toggle, carrier LAST.
        int[] ctrlStand = {ctrlX + 2, ctrlY, ctrlZ};
        aimWorldBlock(ctrlWorld, ctrlStand, 0.5d, "comparatorcontroller",
                "the controller on the unassembled deck");

        holdNothingInHand();
        cycleModeClick(ctrlWorld, "PLAN", "MANUAL to PLAN");
        cycleModeClick(ctrlWorld, "TRIGGERED", "PLAN to TRIGGERED");
        Reply modes = infoAt(HOME, ctrlWorld);
        assertEquals("two sneaking empty-hand presses on the empty dock must leave the machine in"
                + " TRIGGERED mode — the click grammar's own cycle, read off the machine: " + modes,
                "TRIGGERED", modes.text("planMode"));

        holdInHand(TOGGLE_ITEM, "the iron block he switches power with");
        long enableMark = serverEvents().markInstrumented();
        pressUse();
        serverEvents().awaitRecordWithFields(enableMark, TYPE_USE,
                "a real use-key press with a non-carrier item on the EMPTY dock must SWITCH THE"
                        + " MACHINE ON — the click grammar's power branch, read off its own record",
                USE_BUDGET, useFields(ctrlWorld, "handled", "true", "enabled", "true",
                        "hasCarrier", "false"));

        holdInHand(STICK_ID, "the data stick he docks");
        long dockMark = serverEvents().markInstrumented();
        pressUse();
        serverEvents().awaitRecordWithFields(dockMark, TYPE_USE,
                "a real use-key press with the carrier in hand on the enabled machine must DOCK it —"
                        + " the carrier branch of the click grammar, read off its own record",
                USE_BUDGET, useFields(ctrlWorld, "handled", "true", "hasCarrier", "true",
                        "enabled", "true"));
        Reply on = infoAt(HOME, ctrlWorld);
        assertTrue("the machine must stand in TRIGGERED, enabled, with its carrier docked before he"
                + " assembles and boards: " + on,
                on.bool("enabled") && on.bool("hasCarrier")
                        && "TRIGGERED".equals(on.text("planMode"))
                        && on.integer("rangeModules") == 2 && on.bool("formed"));
        System.out.println("[E2C] leg 2c (machine TRIGGERED, on, carrier docked by hand) " + elapsed(tLeg));

        // ---- LEG 3: assemble through the assembler's own screen, then board the seat by key press.

        tLeg = System.currentTimeMillis();
        // Off the west lane, down the south steps, then around the OUTSIDE of the pad's east edge
        // (x = bx+7.5: the corner motor stacks stand at x = bx+5 under rows bz+1 and bz+5, so no
        // under-deck row reaches the assembler from the east) and north of the pad to its east face.
        walkTo(bx + 1.5d, bz + 4.5d, "the deck's west lane, stepping back from the machine stand");
        walkTo(bx + 1.5d, bz + 5.5d, "the head of the south half-block steps");
        walkTo(bx + 1.5d, bz + 14.5d, "down the steps to the walking floor");
        walkTo(bx + 7.5d, bz + 14.5d, "open floor south-east of the steps' foot");
        walkTo(bx + 7.5d, bz - 0.5d, "open floor east of the pad, north of its last row");
        // Stand two squares EAST of the builder on the open floor row z = bz-1: the sightline to the
        // builder's centre crosses y = builder top OUTSIDE the builder's column and enters the
        // builder's east face below the creative plug that sits on top of it.
        aimWorldBlock(builderPos,
                new int[]{builderPos[0] + 2, builderPos[1], builderPos[2]},
                0.5d, "rocketbuilder", "the rocket assembler he builds his ship on");
        holdNothingInHand();
        String builderGui = openScreenByUse(builderPos, "rocketbuilder",
                "the rocket assembler's screen");
        requireArranged("the assembler's own modular screen must be open for his Scan/Build clicks:"
                        + " screen=" + builderGui,
                builderGui.startsWith("dev.stannismod.stellurgy.libvulpes.inventory.GuiModular"));

        String machinePosKey = builderPos[0] + "," + builderPos[1] + "," + builderPos[2];
        long scanMark = serverEvents().markInstrumented();
        input().clickButtonAt(BUTTON_SCAN);
        serverEvents().awaitRecordWithFields(scanMark, "assembler_pass_finished",
                "the SCAN pass his Scan click started must END — production discards a Build press"
                        + " made during a scan pass", SCAN_PASS_BUDGET,
                "pos", machinePosKey, "building", "false", "remote", "false");
        requireArranged("the assembler screen must still be open for his Build click: screen="
                        + screenOf(client().reportState()),
                screenOf(client().reportState()).startsWith(
                        "dev.stannismod.stellurgy.libvulpes.inventory.GuiModular"));
        // A Build press starts a timed build pass (building=true) that always ends on
        // assembler_pass_finished — or, on a low-thrust-warned hull (C10 STAT-12), ends with only a
        // chat warning and no ship. Await that pass end by record (never a poll), and press Build a
        // second time only if the first pass ended without creating a ship.
        long buildPassMark = serverEvents().markInstrumented();
        input().clickButtonAt(BUTTON_BUILD);
        serverEvents().awaitRecordWithFields(buildPassMark, "assembler_pass_finished",
                "the BUILD pass his Build click started must END on its own record",
                BUILD_SHIP_BUDGET, "pos", machinePosKey, "building", "true", "remote", "false");
        List<String> shipsAfterFirst = Events.records(
                serverEvents().since(buildPassMark, "ship_spawned"));
        String spawnedRecord;
        if (shipsAfterFirst.isEmpty()) {
            requireArranged("the low-thrust warning's second Build press must be made on the open"
                            + " assembler screen: screen=" + screenOf(client().reportState()),
                    screenOf(client().reportState()).startsWith(
                            "dev.stannismod.stellurgy.libvulpes.inventory.GuiModular"));
            long secondBuildMark = serverEvents().markInstrumented();
            input().clickButtonAt(BUTTON_BUILD);
            String secondReply = serverEvents().await(secondBuildMark, "ship_spawned",
                    "the second Build press on a low-thrust-warned build must BUILD a ship — C10"
                            + " STAT-12's build-when-asked-twice rule", BUILD_SHIP_BUDGET);
            spawnedRecord = Events.lastRecord(secondReply);
        } else {
            spawnedRecord = shipsAfterFirst.get(shipsAfterFirst.size() - 1);
        }
        String spawnedVsId = Events.text(spawnedRecord, "vsShip");
        requireArranged("the ship_spawned record must name the new hull's physics id: " + spawnedRecord,
                spawnedVsId != null && spawnedVsId.length() > 0);
        closeScreenByEscape();
        System.out.println("[E2C] leg 3a (assembled by hand at the assembler screen) " + elapsed(tLeg));

        Reply seatProbe = resolveAssembledShip(HOME, spawnedVsId);
        int[] afcSub = {seatProbe.integer("afcX"), seatProbe.integer("afcY"),
                seatProbe.integer("afcZ")};
        int[] seatSub = {seatProbe.integer("seatX"), seatProbe.integer("seatY"),
                seatProbe.integer("seatZ")};
        int[] afcWorld = {rocketX - 1, rocketY + 4, rocketZ};
        int shiftX = afcSub[0] - afcWorld[0], shiftY = afcSub[1] - afcWorld[1],
                shiftZ = afcSub[2] - afcWorld[2];
        int[] ctrlSub = {ctrlX + shiftX, ctrlY + shiftY, ctrlZ + shiftZ};
        assertEquals("CONTROL: the subspace copy must preserve the seat's offset from the flight"
                + " computer along X: " + seatProbe, 1, seatSub[0] - afcSub[0]);
        assertEquals("CONTROL: the subspace copy must preserve the seat's offset along Z",
                0, seatSub[2] - afcSub[2]);

        String durableId = read("stellurgytest vs ship-name " + HOME + " " + afcSub[0] + " "
                + afcSub[1] + " " + afcSub[2]).requireOk().text("shipId");
        String physicsId = ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), serverEvents(),
                HOME, durableId, USABLE_BUDGET);

        Reply aboardPad = infoAt(HOME, ctrlSub);
        requireArranged("the machine must stand formed aboard the ASSEMBLED ship with its range"
                        + " modules welded on, its carrier still docked, enabled and in TRIGGERED —"
                        + " assembly moves blocks and tile NBT as one body: " + aboardPad,
                aboardPad.bool("formed") && aboardPad.bool("enabled")
                        && aboardPad.bool("hasCarrier")
                        && "TRIGGERED".equals(aboardPad.text("planMode"))
                        && aboardPad.integer("rangeModules") == 2);

        // From the assembler's east stand back along the outside of the pad's east edge to the
        // steps' south foot, up the half-block steps onto the assembled hull, then along the free
        // west lane and the row south of the seat to the square directly south of the pilot seat.
        walkTo(bx + 7.5d, bz - 0.5d, "open floor north-east of the assembler");
        walkTo(bx + 7.5d, bz + 14.5d, "open floor east of the pad, walking south to the steps");
        walkTo(bx + 1.5d, bz + 14.5d, "the foot of the south half-block steps");
        walkTo(bx + 1.5d, bz + 5.5d, "up the half-block steps onto the assembled ship's deck");
        walkLocal(HOME, physicsId, seatSub, -1.5d, 1.5d, "the west deck lane beside the machine");
        walkLocal(HOME, physicsId, seatSub, -0.5d, 1.5d, "the deck row south of the machine stand");
        walkLocal(HOME, physicsId, seatSub, 0.5d, 1.5d, "the square immediately south of the seat");
        // The pilot seat's raytrace box is 0.125 blocks tall: aim inside it, not at block centre.
        aimAtBlock(HOME, physicsId, seatSub, "pilotseat", boardSubOf(seatSub), 0.06d,
                "the pilot seat he boards, from the square south of it");
        holdNothingInHand();
        long seatMark = serverEvents().markInstrumented();
        long seatClientMark = clientEvents().mark();
        pressUse();
        serverEvents().awaitRecordWithFields(seatMark, "pilot_seat_sit_decided",
                "a real use-key press aimed at the ship's PILOT SEAT must REACH that seat and seat"
                        + " him on a ship-managed seat (not an unmanaged loose chair)",
                USE_BUDGET * 5, "managed", "true");
        clientEvents().awaitMatching(seatClientMark, "mount",
                seen -> Events.countRecords(seen, "ok", "true") > 0,
                "a mount the client's own startRiding accepted (ok:true)",
                "a real use-key press aimed at the ship's PILOT SEAT must seat the pilot, as the"
                        + " CLIENT itself performs it",
                USE_BUDGET * 5);
        Reply ridingServer = read("stellurgytest player riding-entity");
        assertTrue("the seated pilot must ride a mount entity on the server too: " + ridingServer,
                ridingServer.integer("ridingEntityId") >= 0 && isRiding(client().reportRidingEntity()));
        System.out.println("[E2C] leg 3b (boarded by key press) " + elapsed(tLeg));

        // ---- LEG 4: pilot taps auto-takeoff (K) on the pad. The slot's GO_TO(orbit) order flies the
        // vertical corridor and crosses the entry line by itself (MECH-GDN-11); L5's X input then
        // takes the craft back from the motion slot on arrival (SHIPCTL-22).

        tLeg = System.currentTimeMillis();
        long entryMark = serverEvents().markInstrumented();
        long entryClientMark = clientEvents().mark();
        input().setKey(Keyboard.KEY_X, false);
        climbThroughTheSeam(entryMark, physicsId, afcSub);
        String entryDecisions = serverEvents().since(entryMark, "entry_decided");
        assertEquals("the entry gate must have GRANTED this entry (STARTED): " + entryDecisions,
                "STARTED", Events.text(Events.lastRecord(entryDecisions), "decision"));
        System.out.println("[E2C] leg 4 (climbed, crossed) " + elapsed(tLeg));

        // ---- LEG 5: the arrival — his client's own world, and the ship re-addressed by name.

        tLeg = System.currentTimeMillis();
        // X goes down before any read round-trip: under Flight Assist ON it zeroes the cruise setpoint
        // and engages the gravity-compensated hover brake on the hull's own next server tick.
        input().holdKey(Keyboard.KEY_X);
        int slotDim = awaitClientSlotDim(entryClientMark);
        assertTrue("the pilot must be riding on his client's own report after the crossing: "
                        + client().reportRidingEntity(),
                isRiding(client().reportRidingEntity()));

        Reply afc2 = read("stellurgytest space find-afc " + slotDim + " " + durableId).requireOk();
        String vsId2 = afc2.textOr("vsId", "");
        requireArranged("the ship the pilot flew up must be findable in the space cell he arrived in,"
                        + " with a live physics id for the vs verbs: " + afc2,
                afc2.bool("found") && afc2.bool("afcFound") && vsId2.length() > 0
                        && !"null".equals(vsId2));
        // Arrival stands just outside the primary's atmosphere shell on FA ON cruise: X is already
        // braking it to hover, and this proves the hover holds before any further leg.
        brakeArrivalToHover(slotDim, vsId2);
        String shipId = afc2.text("shipId");
        int[] afcSub2 = {afc2.integer("afcX"), afc2.integer("afcY"), afc2.integer("afcZ")};
        String cellKey = LedgerEntry.forShip(c -> read(c).raw(), shipId)
                .requireFound("the ledger must name the cell the ship settled in — the tail pose"
                        + " probe is keyed on it. shipId=" + shipId)
                .cellKey();

        int[] shift2 = {afcSub2[0] - afcSub[0], afcSub2[1] - afcSub[1], afcSub2[2] - afcSub[2]};
        int[] ctrlSub2 = {ctrlSub[0] + shift2[0], ctrlSub[1] + shift2[1], ctrlSub[2] + shift2[2]};
        int[] seatSub2 = {seatSub[0] + shift2[0], seatSub[1] + shift2[1], seatSub[2] + shift2[2]};
        assertEquals("CONTROL: the crossing must preserve the build's geometry — the seat's offset"
                + " from the flight computer cannot change: " + afc2,
                1, seatSub2[0] - afcSub2[0]);

        Reply aboard = infoAt(slotDim, ctrlSub2);
        requireArranged("the machine must stand formed aboard the ARRIVED ship, with its carrier, its"
                + " mode and its environment carried through the crossing — crossing tile NBT is what"
                + " keeps every one of these: " + aboard,
                aboard.bool("present") && aboard.bool("formed") && aboard.bool("hasCarrier")
                        && aboard.bool("enabled") && "TRIGGERED".equals(aboard.text("planMode"))
                        && aboard.bool("environmentAvailable"));
        assertTrue(HOLD_FAILS + " — an enabled, formed machine in the slot world it is bound to takes"
                        + " the hold on its ship and keeps its own hold active: " + aboard,
                aboard.bool("holdShipLoad") && aboard.bool("holdActive"));
        System.out.println("[E2C] leg 5 (arrived, re-addressed, holding) " + elapsed(tLeg)
                + " slotDim=" + slotDim);

        // Arrival parks just outside the descent shell; lift the hull clear of it before any long
        // screening read so no unpowered second can put the ship into an uncommanded descent.
        int[] refArmSub2 = {ctrlSub2[0], ctrlSub2[1], ctrlSub2[2] + 1};
        int[] measArmSub2 = {ctrlSub2[0], ctrlSub2[1], ctrlSub2[2] - 2};
        Reply bodiesAtArrival = read("stellurgytest machine comparator-bodies " + cellKey).requireOk();
        climbClearOfDescentShell(slotDim, vsId2, bodiesAtArrival);

        // ---- LEG 6: the staging pose inside the magnetotail to fly to first.

        tLeg = System.currentTimeMillis();
        int ring = read("stellurgytest config get comparatorTriggerRingTicks").requireOk()
                .integer("value");
        double thresholdF = read("stellurgytest config get comparatorTriggerRelativeThreshold")
                .requireOk().number("value");
        int refractoryTicks = read("stellurgytest config get comparatorTriggerRefractoryTicks")
                .requireOk().integer("value");
        requireArranged("the trigger ring size, refractory and threshold must be valid configuration values",
                ring >= 1 && thresholdF > 0.0d && refractoryTicks >= 0);
        double[] fromPos = liveMidpoint(slotDim, vsId2, refArmSub2, measArmSub2);
        requireArranged("the arms' midpoint must map to live world coordinates after the shell-clearance climb",
                fromPos != null);
        StagingSite staging = chooseTailSite(cellKey, slotDim, ctrlSub2, ring, thresholdF, refractoryTicks,
                fromPos);
        Reply pose = staging.pose;
        double[] target = staging.target;
        verifyHoverHolding(slotDim, vsId2);
        System.out.println("[E2C] leg 6 (tail staging site chosen) " + elapsed(tLeg)
                + " along=" + pose.number("alongFraction")
                + " vertical=" + pose.integer("verticalBlocks")
                + " target=" + java.util.Arrays.toString(target));

        // ---- LEG 7: the flight — his own keys, a closed loop on the hull's own reports.

        tLeg = System.currentTimeMillis();
        flyTheTransfer(slotDim, vsId2, refArmSub2, measArmSub2, target, cellKey);
        System.out.println("[E2C] leg 7 (flown and parked) " + elapsed(tLeg));

        // ---- LEG 8: the record — the machine's own window on the field series its ring is fed.

        tLeg = System.currentTimeMillis();
        Reply parked = infoAt(slotDim, ctrlSub2);
        requireArranged("the parked machine must stand IN the tail with its field present and its"
                + " reach intact — two range modules aboard: " + parked,
                parked.bool("tailPresent") && parked.bool("magneticFieldPresent")
                        && parked.bool("formed") && parked.bool("environmentAvailable")
                        && parked.bool("hasCarrier") && parked.bool("enabled")
                        && parked.integer("rangeModules") == 2);
        assertTrue(HOLD_FAILS + " — through the flight and the parking alike: " + parked,
                parked.bool("holdShipLoad") && parked.bool("holdActive"));
        requireArranged("the planned TRIGGERED window length is the machine's dwell unless a target"
                + " uncertainty was set: " + parked, parked.number("targetUncertaintyS2") <= 0.0d);
        Reply bodies = read("stellurgytest machine comparator-bodies " + cellKey).requireOk();
        double[] midPark = liveMidpoint(slotDim, vsId2, refArmSub2, measArmSub2);
        requireArranged("the parked arms' midpoint must map to live world coordinates", midPark != null);
        long[] firstProbe = probeNextWindow(slotDim, ctrlSub2, midPark, ring, thresholdF,
                refractoryTicks, SITE_SPAN_TICKS);

        if (firstProbe[2] < 0L || firstProbe[4] != 1L || firstProbe[5] != 1L
                || firstProbe[2] - firstProbe[0] > PREFERRED_CLOSE_TICKS) {
            // Read EVERY candidate of the fixed fan and choose after the loop (never stop at first fit).
            List<double[]> fanTargets = tailFanTargets(pose, midPark, bodies);
            double bestScore = Double.MAX_VALUE;
            double[] bestTarget = midPark;
            boolean bestIsCurrent = true;
            String fanTrace = "";
            for (int i = -1; i < fanTargets.size(); i++) {
                double[] candTarget = i < 0 ? midPark : fanTargets.get(i);
                long[] candProbe = i < 0 ? firstProbe
                        : probeNextWindow(slotDim, ctrlSub2, candTarget, ring, thresholdF,
                                refractoryTicks, SITE_SPAN_TICKS);
                boolean siteOk = candProbe[4] == 1L && candProbe[5] == 1L && candProbe[2] >= 0L
                        && candProbe[3] >= 1L;
                double hopDist = i < 0 ? 0.0d : distance(candTarget, midPark);
                boolean routeOk = i < 0 || (outsideAllDescentShells(candTarget, bodies)
                        && segmentClearOfShells(midPark, candTarget, bodies)
                        && hopDist <= MAX_TRANSFER_DIST_BLOCKS);
                double hopTicksEstimate = i < 0 ? 0.0d
                        : Math.ceil(hopDist / CRUISE_SPEED_CAP * 20.0d) + 400.0d;
                double closeOffset = candProbe[2] >= 0L ? (double) (candProbe[2] - candProbe[0])
                        : (double) (MAX_SITE_SPAN_TICKS * 4.0d);
                boolean closeInBudget = candProbe[2] >= 0L
                        && (candProbe[2] - candProbe[0]) <= MAX_FAN_CLOSE_OFFSET_TICKS;
                double score = siteOk && closeInBudget && routeOk
                        ? closeOffset + hopTicksEstimate : Double.MAX_VALUE;
                fanTrace += (i < 0 ? " cur" : " f" + i) + ":off=" + (candProbe[2] >= 0L ? (long) closeOffset : -1L)
                        + (siteOk ? "" : "x") + (routeOk ? "" : "r");
                if (score < bestScore) {
                    bestScore = score;
                    bestTarget = candTarget;
                    bestIsCurrent = i < 0;
                }
            }
            requireArranged("the tail fan must contain at least one tail site outside every descent"
                    + " shell whose own future field series simulates a TRIGGERED window that"
                    + " integrates and closes within the link budget: trace=" + fanTrace,
                    bestScore < Double.MAX_VALUE);
            if (!bestIsCurrent) {
                System.out.println("[E2C] leg 8 moving to better window site " + elapsed(tLeg)
                        + " bestScore=" + (long) bestScore
                        + " target=" + java.util.Arrays.toString(bestTarget));
                flyTheTransfer(slotDim, vsId2, refArmSub2, measArmSub2, bestTarget, cellKey);
            } else {
                // Confirm the hover still holds after the fan's read-only probes, without touching N.
                verifyHoverHolding(slotDim, vsId2);
            }
        }

        Reply parkedFinal = infoAt(slotDim, ctrlSub2);
        requireArranged("the final parked machine stands in the tail with its field present: " + parkedFinal,
                parkedFinal.bool("tailPresent") && parkedFinal.bool("magneticFieldPresent")
                        && parkedFinal.bool("formed") && parkedFinal.bool("environmentAvailable")
                        && parkedFinal.bool("hasCarrier") && parkedFinal.bool("enabled")
                        && parkedFinal.integer("rangeModules") == 2);
        assertTrue(HOLD_FAILS + " — on the site the window runs on: " + parkedFinal,
                parkedFinal.bool("holdShipLoad") && parkedFinal.bool("holdActive"));

        double[] midFinal = liveMidpoint(slotDim, vsId2, refArmSub2, measArmSub2);
        requireArranged("the final parked arms' midpoint must map to live world coordinates", midFinal != null);
        int finalSpan = Math.min(MAX_SITE_SPAN_TICKS, MAX_WINDOW_AWAIT_TICKS - WINDOW_LINK_SLACK);
        long[] finalProbe = probeNextWindow(slotDim, ctrlSub2, midFinal, ring, thresholdF, refractoryTicks,
                finalSpan);
        if (finalProbe[2] < 0L || finalProbe[3] < 1L
                || finalProbe[1] < finalProbe[0] + ring) {
            // One bounded local fan pass measured with the final await span, chosen after reading all.
            List<double[]> retryFan = tailFanTargets(pose, midFinal, bodies);
            double retryBestScore = Double.MAX_VALUE;
            double[] retryTarget = null;
            for (int i = 0; i < retryFan.size(); i++) {
                double[] candTarget = retryFan.get(i);
                double hopDist = distance(candTarget, midFinal);
                boolean routeOk = outsideAllDescentShells(candTarget, bodies)
                        && segmentClearOfShells(midFinal, candTarget, bodies)
                        && hopDist <= MAX_TRANSFER_DIST_BLOCKS;
                long[] candProbe = probeNextWindow(slotDim, ctrlSub2, candTarget, ring, thresholdF,
                        refractoryTicks, finalSpan);
                long closeOffset = candProbe[2] >= 0L ? candProbe[2] - candProbe[0] : -1L;
                boolean good = routeOk && candProbe[4] == 1L && candProbe[5] == 1L && closeOffset >= 0L
                        && closeOffset <= MAX_FAN_CLOSE_OFFSET_TICKS && candProbe[3] >= 1L;
                double score = good ? closeOffset + Math.ceil(hopDist / CRUISE_SPEED_CAP * 20.0d)
                        : Double.MAX_VALUE;
                if (score < retryBestScore) {
                    retryBestScore = score;
                    retryTarget = candTarget;
                }
            }
            if (retryTarget != null) {
                System.out.println("[E2C] leg 8 re-siting to predicted window target="
                        + java.util.Arrays.toString(retryTarget));
                flyTheTransfer(slotDim, vsId2, refArmSub2, measArmSub2, retryTarget, cellKey);
                midFinal = liveMidpoint(slotDim, vsId2, refArmSub2, measArmSub2);
                requireArranged("the re-sited arms' midpoint must map to live world coordinates",
                        midFinal != null);
                finalProbe = probeNextWindow(slotDim, ctrlSub2, midFinal, ring, thresholdF,
                        refractoryTicks, finalSpan);
            }
        }
        // [0] = machine's space clock read right after the fieldsample span; the simulation accepts
        // only an arm at least ARM_LEAD_OVER_READ ticks after its ring has refilled past startSpaceTick.
        final long minTriggerStartSpaceTick = finalProbe[0] + ring;
        long windowMark = serverEvents().markInstrumented();
        requireArranged("the final parked block's own future field series must simulate a window"
                        + " that arms after its ring refills and closes with integrated ticks: armTick="
                        + finalProbe[1] + " closeSpaceTick=" + finalProbe[2]
                        + " simWindowTicks=" + finalProbe[3] + " mid=" + java.util.Arrays.toString(midFinal),
                finalProbe[1] >= minTriggerStartSpaceTick && finalProbe[2] >= 0L && finalProbe[3] >= 1L);

        Reply infoNow = infoAt(slotDim, ctrlSub2);
        long spaceTickNow = infoNow.longInteger("spaceTick");
        long remainingCloseTicks = finalProbe[2] - spaceTickNow;
        int awaitTicks = (int) Math.min(MAX_WINDOW_AWAIT_TICKS,
                Math.max(MIN_WINDOW_AWAIT_TICKS, remainingCloseTicks + WINDOW_LINK_SLACK));
        System.out.println("[E2C] leg 8 calibrated window armTick=" + finalProbe[1]
                + " closeSpaceTick=" + finalProbe[2] + " simWindowTicks=" + finalProbe[3]
                + " spaceTickNow=" + spaceTickNow + " awaitLinkTicks=" + awaitTicks);

        String windowReply = serverEvents().awaitMatching(windowMark, TYPE_WINDOW,
                reply -> anyWindowMatches(reply, ctrlSub2, slotDim, minTriggerStartSpaceTick),
                "a RECORDED window on our controller that ARMED at or after the simulated arm lead",
                TRIGGER_FAILS + " — the machine stands formed, powered from its own deck generator,"
                        + " carrier docked and enabled by hand, TRIGGERED by hand, flown there by its"
                        + " pilot and parked on a site whose own future field series simulates a"
                        + " window arming at space tick " + finalProbe[1] + " and closing at "
                        + finalProbe[2],
                awaitTicks);
        String window = findMatchingRecord(windowReply, ctrlSub2, slotDim, minTriggerStartSpaceTick);
        assertTrue("the window the machine recorded in the tail must have integrated real ticks: "
                + window, Events.number(window, "windowTicks") >= 1.0d);
        Reply after = infoAt(slotDim, ctrlSub2);
        assertTrue("the stick must carry gravitational-gradient measurement records after the tail"
                        + " window — the docked carrier is where the instrument writes: before="
                        + parkedFinal + " after=" + after,
                after.integer("heldRawCount") >= 1 && after.integer("heldRecords") >= 1);
        assertTrue("the coal generator on the deck must still feed the machine's battery — the flight"
                + " is what it paid for: " + after, after.longInteger("storedFe") > 0L);
        assertTrue(HOLD_FAILS + " — the hold must survive the record, the running machine's own"
                + " decision: " + after, after.bool("holdShipLoad") && after.bool("holdActive"));
        System.out.println("[E2C] leg 8 (recorded in the tail) " + elapsed(tLeg) + " window=" + window);

        // ---- LEG 9: the EVA — out of the seat, and the carrier back into his own hands.

        tLeg = System.currentTimeMillis();
        input().releaseKey(Keyboard.KEY_X);
        standUpFromSeat(slotDim);
        // The dismount seed sets him down in the seat column at deck height. He steps north out of
        // the seat column onto the clear row z = seatZ-1, west onto the free west deck lane (column
        // seatX-2, clear on every row), south along it past the machine, and onto the controller's
        // stand square two blocks east of the controller (south of the row, never crossing AFC).
        walkLocal(slotDim, vsId2, seatSub2, 0.5d, -0.5d, "the clear row north of the pilot seat");
        walkLocal(slotDim, vsId2, seatSub2, -1.5d, -0.5d,
                "the clear row north of the seat, reaching the west deck lane");
        walkLocal(slotDim, vsId2, seatSub2, -1.5d, 1.5d,
                "the west deck lane beside the machine, south to the machine row");
        walkLocal(slotDim, vsId2, seatSub2, -0.5d, 1.5d,
                "the stand square two east of the controller");
        aimAtBlock(slotDim, vsId2, ctrlSub2, "comparatorcontroller",
                new int[]{ctrlSub2[0] + 2, ctrlSub2[1], ctrlSub2[2]}, 0.5d,
                "the controller he takes the carrier from, in space");
        holdNothingInHand();
        sneakRetrieveClick(ctrlSub2, slotDim);
        JsonObject items = client().reportPlayerItems();
        boolean carrying = false;
        boolean stickCarriesGradient = false;
        JsonArray main = items.getAsJsonArray("main");
        for (int slot = 0; slot < main.size(); slot++) {
            JsonObject stack = main.get(slot).getAsJsonObject();
            if (stack.has("id") && !stack.get("id").isJsonNull()
                    && STICK_ID.equalsIgnoreCase(stack.get("id").getAsString())) {
                carrying = true;
                JsonObject tag = stack.has("tag") && stack.get("tag").isJsonObject()
                        ? stack.getAsJsonObject("tag") : null;
                if (tag != null && tag.has("heldMeasurements")
                        && tag.get("heldMeasurements").isJsonArray()) {
                    JsonArray measurements = tag.getAsJsonArray("heldMeasurements");
                    for (int i = 0; i < measurements.size(); i++) {
                        JsonObject one = measurements.get(i).getAsJsonObject();
                        if (one.has("quantity") && one.get("quantity").isJsonPrimitive()
                                && GRADIENT_QUANTITY.equals(one.get("quantity").getAsString())) {
                            stickCarriesGradient = true;
                        }
                    }
                }
            }
        }
        assertTrue("the retrieved carrier must be in his personal inventory, as his own client reports"
                + " it: " + items, carrying);
        assertTrue("the gravity-gradient measurement recorded in the tail must ride ON THE STICK into"
                + " his own inventory — read off the retrieved stack's heldMeasurements tag as his"
                + " client reports it: " + items, stickCarriesGradient);
        Reply emptied = infoAt(slotDim, ctrlSub2);
        assertFalse("the dock must be empty after the hand retrieval: " + emptied,
                emptied.bool("hasCarrier"));
        System.out.println("[E2C] leg 9 (carrier retrieved in space) " + elapsed(tLeg));
    }

    // ---- the machine's reads and the calibration --------------------------------------------

    private Reply infoAt(int dim, int[] sub) throws Exception {
        return read("stellurgytest machine comparator-info " + dim + " " + sub[0] + " " + sub[1]
                + " " + sub[2]).requireOk();
    }

    private Reply shipInfo(int dim, String vsId) throws Exception {
        Reply info = read("stellurgytest vs ship-info " + dim + " id " + vsId);
        requireArranged("the hull must answer its own state in dim " + dim + " — a ship that reports"
                + " none went away mid-flight: " + info, info.bool("managed"));
        return info;
    }

    private static double speed(Reply info) {
        double vx = info.number("velX"), vy = info.number("velY"), vz = info.number("velZ");
        return Math.sqrt(vx * vx + vy * vy + vz * vz);
    }

    private static String[] useFields(int[] sub, String... extra) {
        return fields(sub, extra);
    }

    private static String[] fields(int[] sub, String... extra) {
        String[] out = new String[6 + extra.length];
        out[0] = "x";
        out[1] = String.valueOf(sub[0]);
        out[2] = "y";
        out[3] = String.valueOf(sub[1]);
        out[4] = "z";
        out[5] = String.valueOf(sub[2]);
        System.arraycopy(extra, 0, out, 6, extra.length);
        return out;
    }

    private boolean windowMatches(String record, int[] sub, int dim, long minTriggerStartSpaceTick) {
        if (record == null || !"RECORDED".equals(Events.text(record, "status"))) {
            return false;
        }
        String dimText = Events.text(record, "dim");
        if (dimText == null || readIntOr(dimText, Integer.MIN_VALUE) != dim) {
            return false;
        }
        if (readIntOr(Events.text(record, "x"), Integer.MIN_VALUE) != sub[0]
                || readIntOr(Events.text(record, "y"), Integer.MIN_VALUE) != sub[1]
                || readIntOr(Events.text(record, "z"), Integer.MIN_VALUE) != sub[2]) {
            return false;
        }
        double windowTicks = Events.number(record, "windowTicks");
        double endTick = Events.number(record, "endTick");
        // endTick - windowTicks == triggerStartSpaceTick on both close branches (release passes
        // nowSpaceTick - 1 and cap passes nowSpaceTick). Requiring it >= minTriggerStartSpaceTick
        // accepts only a window that armed at or after the predicted arm lead, so a window that
        // was already running or armed before that lead can never stand in for it.
        return windowTicks >= 1.0d && endTick - windowTicks >= (double) minTriggerStartSpaceTick;
    }

    private boolean anyWindowMatches(String sinceReply, int[] sub, int dim, long minTriggerStartSpaceTick) {
        for (String record : Events.records(sinceReply)) {
            if (windowMatches(record, sub, dim, minTriggerStartSpaceTick)) {
                return true;
            }
        }
        return false;
    }

    private String findMatchingRecord(String reply, int[] sub, int dim, long minTriggerStartSpaceTick) {
        List<String> list = Events.records(reply);
        for (String record : list) {
            if (windowMatches(record, sub, dim, minTriggerStartSpaceTick)) {
                return record;
            }
        }
        return Events.lastRecord(reply);
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(POWER_CHECK_TICKS);",
            why = "the generator burns coal on its own tick to charge the controller's battery — no"
                    + " record announces the buffer filling, so the battery charge is read after a"
                    + " fixed burn window long enough for many 40 RF ticks to land")
    private void seedGeneratorPower(int dim, int[] ctrlSub) throws Exception {
        advanceServerAndClient(POWER_CHECK_TICKS);
        Reply powered = infoAt(dim, ctrlSub);
        requireArranged("the deck coal generator must charge the controller's battery through adjacency"
                        + " — without it the flight starves the machine (coal did not reach slot 0 or"
                        + " the generator does not feed the controller): " + powered,
                powered.longInteger("storedFe") > 0L);
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(INVENTORY_SETTLE_TICKS);",
            why = "vanilla inventory sync after clear/give and the controller's first structure check"
                    + " run on their own ticks before the player touches a key — the item hotbar and"
                    + " the formed flag are read once after that fixed window, and the walk begins after")
    private void settleInventoryAndForm(int dim, int[] worldCtrl) throws Exception {
        advanceServerAndClient(INVENTORY_SETTLE_TICKS);
        for (String id : new String[]{COAL_ID, STICK_ID, TOGGLE_ITEM, HELMET_ID, LEGS_ID, BOOTS_ID, CHEST_ID}) {
            requireArranged("the start item " + id + " must be in his hotbar for his hand keys to"
                            + " select it: " + client().reportPlayerItems(),
                    hotbarSlotHolding(id) >= 0);
        }
        Reply formed = infoAt(dim, worldCtrl);
        requireArranged("the comparator machine laid on the deck must form by its own structure"
                        + " check before the player touches it: " + formed,
                formed.bool("present") && formed.bool("formed"));
    }

    /**
     * The client's own world after the crossing, read off its record of the worlds its connection
     * has built — never off a sample of where it is now, which cannot see a world built and left
     * between two reads. The record's {@code dim} field arrives through the string field accessor.
     */
    private int awaitClientSlotDim(long clientMark) throws Exception {
        String reply = clientEvents().awaitMatching(clientMark, "client_dimension_changed",
                records -> {
                    String dim = Events.lastField(records, "dim");
                    return dim != null && readIntOr(dim, HOME) != HOME;
                },
                "a change into the space cell's own dimension",
                "after the crossing the CLIENT itself must be in a space-cell dimension — a pilot"
                        + " whose ship left without him is the exact failure this read exists to"
                        + " catch",
                USABLE_BUDGET * 5);
        return readIntOr(Events.lastField(reply, "dim"), HOME);
    }

    private static int readIntOr(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException notAnInt) {
            return fallback;
        }
    }

    private static boolean isRiding(JsonObject riding) {
        return riding != null && riding.has("riding") && riding.get("riding").getAsBoolean();
    }

    private static String screenOf(JsonObject report) {
        if (report == null || !report.has("screen") || report.get("screen").isJsonNull()) {
            return "";
        }
        return report.get("screen").getAsString();
    }

    private int coalHotbarOrFail() throws Exception {
        int slot = hotbarSlotHolding(COAL_ID);
        requireArranged("the coal stack must be in his hotbar before he opens the generator screen",
                slot >= 0);
        return slot;
    }

    // ---- tail site and trigger-window simulation ----------------------------------------------

    /** A chosen staging site: the slot-world target block triple and the tailpose geometry behind it. */
    private static final class StagingSite {
        final double[] target;
        final Reply pose;

        StagingSite(double[] target, Reply pose) {
            this.target = target;
            this.pose = pose;
        }
    }

    /**
     * A magnetotail staging site whose own future field series simulates a TRIGGERED window arming
     * after ring refill and closing in budget, standing outside every landable body's descent shell
     * and within the transfer distance budget of {@code fromPos} (the closed-loop pilot steers its
     * own route clear of shells in flight). The tailpose
     * probe restricts world Y to its buildable band, which cannot reach the off-sheet offsets where
     * local {@code |B|} swings past the trigger threshold; tailpose therefore supplies only the tail
     * axis, length, nose and primary origin, and candidate blocks are laid off the sheet-normal
     * direction in the environment frame and converted to slot-world blocks by {@code siteContext}'s
     * inverse (the machine rides the ship, so its site follows the hull's pose anywhere in the cell).
     * Every candidate is probed read-only first and the choice is made after all screening, never on
     * first fit; when no grid candidate qualifies, a fixed fan around one is screened the same way.
     */
    private StagingSite chooseTailSite(String cellKey, int slotDim, int[] ctrlSub, int ring,
                                       double thresholdF, int refractoryTicks, double[] fromPos)
            throws Exception {
        Reply anchor = tailAnchorForCell(cellKey);
        Reply bodies = read("stellurgytest machine comparator-bodies " + cellKey).requireOk();
        List<double[]> candidates = buildTailCandidateGrid(anchor);

        long bestScore = Long.MAX_VALUE;
        double[] bestTarget = null;
        StringBuilder screen = new StringBuilder();
        screen.append(" fromPos=").append(String.format(Locale.ROOT, "%.0f,%.0f,%.0f", fromPos[0], fromPos[1], fromPos[2]))
                .append(" fromMargin=").append(String.format(Locale.ROOT, "%.0f", minShellMarginBlocks(fromPos, bodies)));
        for (int i = 0; i < candidates.size(); i++) {
            double[] candTarget = candidates.get(i);
            double hopDist = distance(candTarget, fromPos);
            // Straight-chord clearance is not required: flyTheTransfer steers closed-loop around shells.
            if (!outsideAllDescentShells(candTarget, bodies)) {
                screen.append(" p").append(i).append(":outside");
                continue;
            }
            if (hopDist > MAX_TRANSFER_DIST_BLOCKS) {
                screen.append(" p").append(i).append(":far=").append((long) hopDist);
                continue;
            }
            long[] probe = probeNextWindow(slotDim, ctrlSub, candTarget, ring, thresholdF,
                    refractoryTicks, SCREEN_SPAN_TICKS);
            long closeOffset = probe[2] >= 0L ? probe[2] - probe[0] : -1L;
            boolean good = probe[4] == 1L && probe[5] == 1L && closeOffset >= 0L
                    && closeOffset <= MAX_FAN_CLOSE_OFFSET_TICKS;
            long score = closeOffset + (long) Math.ceil(hopDist / (CRUISE_SPEED_CAP * 0.5d) * 20.0d);
            screen.append(" p").append(i).append(":off=").append(closeOffset).append(":d=").append((long) hopDist)
                    .append(good ? "" : "x");
            if (good && score < bestScore) {
                bestScore = score;
                bestTarget = candTarget;
            }
        }

        if (bestTarget == null) {
            List<double[]> fan = tailFanTargets(anchor, candidates.get(0), bodies);
            for (int i = 0; i < fan.size(); i++) {
                double[] candTarget = fan.get(i);
                double hopDist = distance(candTarget, fromPos);
                if (!outsideAllDescentShells(candTarget, bodies)) {
                    screen.append(" l").append(i).append(":outside");
                    continue;
                }
                if (hopDist > MAX_TRANSFER_DIST_BLOCKS) {
                    screen.append(" l").append(i).append(":far=").append((long) hopDist);
                    continue;
                }
                long[] probe = probeNextWindow(slotDim, ctrlSub, candTarget, ring, thresholdF,
                        refractoryTicks, SCREEN_SPAN_TICKS);
                long closeOffset = probe[2] >= 0L ? probe[2] - probe[0] : -1L;
                boolean good = probe[4] == 1L && probe[5] == 1L && closeOffset >= 0L
                        && closeOffset <= MAX_FAN_CLOSE_OFFSET_TICKS;
                long score = closeOffset + (long) Math.ceil(hopDist / (CRUISE_SPEED_CAP * 0.5d) * 20.0d);
                screen.append(" l").append(i).append(":off=").append(closeOffset).append(":d=").append((long) hopDist)
                        .append(good ? "" : "x");
                if (good && score < bestScore) {
                    bestScore = score;
                    bestTarget = candTarget;
                }
            }
        }

        requireArranged("at least one candidate tail site reachable outside every descent shell must"
                + " simulate a TRIGGERED window arming after ring refill and closing in budget: candidates="
                + candidates.size() + " screen=" + screen, bestTarget != null);
        return new StagingSite(bestTarget, anchor);
    }

    private static void addTailCandidate(List<double[]> candidates, List<String> seenBlocks,
                                         Reply anchor, double[] tA, double[] dir, double alongM,
                                         long sBlocks) {
        double mpb = METRES_PER_CHART_BLOCK;
        double[] posEnv = new double[]{
                tA[0] * alongM + dir[0] * sBlocks * mpb,
                tA[1] * alongM + dir[1] * sBlocks * mpb,
                tA[2] * alongM + dir[2] * sBlocks * mpb};
        double[] target = worldBlockOfEnv(anchor, posEnv);
        long qx = (long) target[0], qy = (long) target[1], qz = (long) target[2];
        if (Math.abs(qx) >= MAX_SITE_COORD || Math.abs(qy) >= MAX_SITE_COORD
                || Math.abs(qz) >= MAX_SITE_COORD) {
            return;
        }
        String blockKey = qx + "," + qy + "," + qz;
        if (!seenBlocks.contains(blockKey)) {
            seenBlocks.add(blockKey);
            candidates.add(target);
        }
    }

    /** Unit tail axis (pointing away from the star) in the environment's {@code positionM} frame. */
    private static double[] tailAxisDirection(Reply pose) {
        double mpb = METRES_PER_CHART_BLOCK;
        return norm3(new double[]{pose.number("ex"), pose.number("ey"),
                pose.number("ez") - pose.number("verticalBlocks") * mpb});
    }

    /** Spin-axis projection perpendicular to {@code tA} — the sheet normal's direction family. */
    private static double[] sheetNormalDir(double[] tA) {
        double dZ = tA[2];
        double[] p = {-dZ * tA[0], -dZ * tA[1], 1.0d - dZ * dZ};
        double len = Math.sqrt(dot3(p, p));
        return len > 1.0e-6d ? norm3(p) : new double[]{1.0d, 0.0d, 0.0d};
    }

    /**
     * Slot-world integer block whose {@code siteContext} position equals {@code posEnvM}:
     * {@code positionM = (localX - primaryLocal.dx, -(localZ - primaryLocal.dz), localY - primaryLocal.dy) * mpb}
     * and {@code localX/Y/Z} of {@code coordOfPoseWithin} are the rounded slot-world coordinates.
     */
    private static double[] worldBlockOfEnv(Reply pose, double[] posEnvM) {
        double mpb = METRES_PER_CHART_BLOCK;
        return new double[]{Math.round(pose.number("lx") + posEnvM[0] / mpb),
                Math.round(pose.number("ly") + posEnvM[2] / mpb),
                Math.round(pose.number("lz") - posEnvM[1] / mpb)};
    }

    /** Distance in chart blocks from a world point to a body position read as {@code (lx, ly, lz)}. */
    private static double shellClearanceBlocks(double[] worldPoint, Reply bodyOrPose, String lxKey,
                                               String lyKey, String lzKey) {
        double dx = Math.round(worldPoint[0]) - bodyOrPose.number(lxKey);
        double dy = Math.round(worldPoint[1]) - bodyOrPose.number(lyKey);
        double dz = Math.round(worldPoint[2]) - bodyOrPose.number(lzKey);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Conservative upper bound on {@code DescentShell.radiusAround}: surfaceBlocks (Earth radius in
     * chart blocks times radiusEarths) plus stated atmosphere line in chart blocks (world Y divided
     * by metres per chart block — bounded here by the atmosphere-fraction term with generous
     * headroom, since a world whose line is raised also has its shell at that line; bounded by the
     * surfaceBlocks formula plus the stated line margin) plus a fixed safety margin. Candidates sit
     * hundreds of thousands of blocks from every body, far outside both terms.
     */
    private static boolean outsideAllDescentShells(double[] worldPoint, Reply bodiesReply) {
        Reply[] bodies = bodiesReply.elements("bodies");
        if (bodies == null) {
            return false;
        }
        for (int i = 0; i < bodies.length; i++) {
            Reply b = bodies[i];
            String kind = b.textOr("kind", "");
            if (!"PLANET".equals(kind) && !"MOON".equals(kind)) {
                continue;
            }
            double radiusEarths = b.number("radiusEarths");
            double surfaceBlocks = radiusEarths * 25512.548d;
            double shell = Math.max(512.0d, surfaceBlocks * (1.0d + 100.0d / 6371.0d) + 65536.0d);
            double safe = shell + SHELL_SAFETY_MARGIN_BLOCKS;
            if (shellClearanceBlocks(worldPoint, b, "lx", "ly", "lz") <= safe) {
                return false;
            }
        }
        return true;
    }

    /**
     * Conservative upper bound on {@code DescentShell.radiusAround} for a body row of
     * {@code comparator-bodies}: the stated atmosphere line in {@code playerStart} is
     * {@code TerrainHeightFinder.MAX_BUILD_Y}, so its depth term is bounded by both that line in
     * chart blocks and the Kármán fraction term taken additively rather than as alternatives.
     */
    private static double shellUpperBoundBlocks(Reply b) {
        double surfaceBlocks = b.number("radiusEarths") * 25512.548d;
        double karmanDepth = surfaceBlocks * (100.0d / 6371.0d);
        double statedDepth = TerrainHeightFinder.MAX_BUILD_Y / METRES_PER_CHART_BLOCK;
        return Math.max(512.0d, surfaceBlocks + karmanDepth + statedDepth);
    }

    private static boolean isLandableRow(Reply b) {
        String kind = b.textOr("kind", "");
        return "PLANET".equals(kind) || "MOON".equals(kind);
    }

    /** Least clearance in blocks above any landable body's upper shell bound at {@code pos}. */
    private static double minShellMarginBlocks(double[] pos, Reply bodiesReply) {
        Reply[] bodies = bodiesReply.elements("bodies");
        if (bodies == null) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        for (int i = 0; i < bodies.length; i++) {
            Reply b = bodies[i];
            if (!isLandableRow(b)) {
                continue;
            }
            double dx = pos[0] - b.number("lx"), dy = pos[1] - b.number("ly"), dz = pos[2] - b.number("lz");
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            best = Math.min(best, d - shellUpperBoundBlocks(b));
        }
        return best;
    }

    /** In-cell position of the landable body whose shell {@code pos} stands closest above, or origin. */
    private static double[] nearestShellBodyLocal(double[] pos, Reply bodiesReply) {
        Reply[] bodies = bodiesReply.elements("bodies");
        double[] out = {0.0d, 0.0d, 0.0d};
        if (bodies == null) {
            return out;
        }
        double bestMargin = Double.MAX_VALUE;
        for (int i = 0; i < bodies.length; i++) {
            Reply b = bodies[i];
            if (!isLandableRow(b)) {
                continue;
            }
            double dx = pos[0] - b.number("lx"), dy = pos[1] - b.number("ly"), dz = pos[2] - b.number("lz");
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz) - shellUpperBoundBlocks(b);
            if (d < bestMargin) {
                bestMargin = d;
                out[0] = b.number("lx");
                out[1] = b.number("ly");
                out[2] = b.number("lz");
            }
        }
        return out;
    }

    /**
     * The framing body of {@code bodiesReply} as {@code {lx, ly, lz, surfaceRadiusBlocks}} - the body
     * whose captured law the cell's gravity realizes, so the radial gravity model points at its centre
     * and floors its distance at the body's own surface. Falls back to the cell origin and an
     * Earth-radius surface when no row defines the frame. Pure arithmetic over one reply.
     */
    private static double[] frameBodyOf(Reply bodiesReply) {
        Reply[] bodies = bodiesReply.elements("bodies");
        double[] out = {0.0d, 0.0d, 0.0d, 25512.548d};
        if (bodies == null) {
            return out;
        }
        for (int i = 0; i < bodies.length; i++) {
            if (bodies[i].boolOr("definesFrame", false)) {
                out[0] = bodies[i].number("lx");
                out[1] = bodies[i].number("ly");
                out[2] = bodies[i].number("lz");
                out[3] = Math.max(1.0d, bodies[i].number("radiusEarths") * 25512.548d);
                return out;
            }
        }
        return out;
    }

    private static double[] unitSafe(double[] v, double[] fallback) {
        double len = Math.sqrt(dot3(v, v));
        return len > 1.0e-6d ? norm3(v) : new double[]{fallback[0], fallback[1], fallback[2]};
    }

    /**
     * Least segment clearance above landable bodies' upper shell bounds and the limiting body:
     * {@code [margin, bodyLx, bodyLy, bodyLz, bodyShellUpper]}; {@code margin = MAX_VALUE} when no
     * landable row is listed. Pure arithmetic over one probe reply - never re-reads the world.
     */
    private static double[] minSegmentMarginAndBody(double[] from, double[] to, Reply bodiesReply) {
        Reply[] bodies = bodiesReply.elements("bodies");
        double[] out = {Double.MAX_VALUE, 0.0d, 0.0d, 0.0d, 0.0d};
        if (bodies == null) {
            return out;
        }
        double bestMargin = Double.MAX_VALUE;
        double sx = to[0] - from[0], sy = to[1] - from[1], sz = to[2] - from[2];
        double segLen2 = sx * sx + sy * sy + sz * sz;
        for (int i = 0; i < bodies.length; i++) {
            Reply b = bodies[i];
            if (!isLandableRow(b)) {
                continue;
            }
            double bx = b.number("lx"), by = b.number("ly"), bz = b.number("lz");
            double su = shellUpperBoundBlocks(b);
            double t = segLen2 > 1.0e-9d
                    ? ((bx - from[0]) * sx + (by - from[1]) * sy + (bz - from[2]) * sz) / segLen2 : 0.0d;
            double u = Math.max(0.0d, Math.min(1.0d, t));
            double cx = from[0] + u * sx - bx, cy = from[1] + u * sy - by, cz = from[2] + u * sz - bz;
            double margin = Math.sqrt(cx * cx + cy * cy + cz * cz) - su;
            if (margin < bestMargin) {
                bestMargin = margin;
                out[0] = margin;
                out[1] = bx;
                out[2] = by;
                out[3] = bz;
                out[4] = su;
            }
        }
        return out;
    }

    /** Unit tangent direction perpendicular to {@code uOut} toward {@code toTargetFromCenter}. */
    private static double[] tangentUnitAround(double[] uOut, double[] toTargetFromCenter) {
        double along = dot3(toTargetFromCenter, uOut);
        double[] tRaw = {toTargetFromCenter[0] - along * uOut[0],
                toTargetFromCenter[1] - along * uOut[1],
                toTargetFromCenter[2] - along * uOut[2]};
        double[] altAxis = Math.abs(uOut[1]) < 0.9d
                ? new double[]{0.0d, 1.0d, 0.0d} : new double[]{1.0d, 0.0d, 0.0d};
        return unitSafe(tRaw, unitSafe(cross3(uOut, altAxis), new double[]{1.0d, 0.0d, 0.0d}));
    }

    /**
     * Whether the whole straight segment from {@code from} to {@code to} keeps at least
     * {@link #ROUTE_SHELL_MARGIN_BLOCKS} above every landable body's upper shell bound — not just
     * its endpoints, since a tail site on the far azimuth could otherwise draw a straight line
     * across the planet's shell and hand the ship an uncommanded descent.
     */
    private static boolean segmentClearOfShells(double[] from, double[] to, Reply bodiesReply) {
        Reply[] bodies = bodiesReply.elements("bodies");
        if (bodies == null) {
            return false;
        }
        double sx = to[0] - from[0], sy = to[1] - from[1], sz = to[2] - from[2];
        double segLen2 = sx * sx + sy * sy + sz * sz;
        for (int i = 0; i < bodies.length; i++) {
            Reply b = bodies[i];
            if (!isLandableRow(b)) {
                continue;
            }
            double bx = b.number("lx"), by = b.number("ly"), bz = b.number("lz");
            double t = segLen2 > 0.0d
                    ? ((bx - from[0]) * sx + (by - from[1]) * sy + (bz - from[2]) * sz) / segLen2 : 0.0d;
            double u = Math.max(0.0d, Math.min(1.0d, t));
            double cx = from[0] + u * sx - bx, cy = from[1] + u * sy - by, cz = from[2] + u * sz - bz;
            double minDist = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (minDist <= shellUpperBoundBlocks(b) + ROUTE_SHELL_MARGIN_BLOCKS) {
                return false;
            }
        }
        return true;
    }

    /**
     * A fixed local fan of candidate integer world blocks around {@code center} (in slot-world
     * coordinates), laid out in the environment's {@code positionM} frame along the sheet-normal
     * direction and the tail axis and converted by {@code siteContext}'s exact inverse. Ship flight
     * is not bounded by {@code tailpose}'s buildable-Y band: only cell-interior coordinates that stay
     * outside every landable body's descent shell qualify.
     */
    private List<double[]> tailFanTargets(Reply pose, double[] center, Reply bodies) {
        List<double[]> out = new ArrayList<>();
        double mpb = METRES_PER_CHART_BLOCK;
        double lx = pose.number("lx"), ly = pose.number("ly"), lz = pose.number("lz");
        double[] tA = tailAxisDirection(pose);
        double[] n1 = sheetNormalDir(tA);
        double[] p0Env = {(center[0] - lx) * mpb, -(center[2] - lz) * mpb, (center[1] - ly) * mpb};
        for (long sB : new long[]{-35000L, -20000L, -8000L, -3000L, 0L, 3000L, 8000L, 20000L, 35000L}) {
            for (long aB : new long[]{-8000L, 0L, 8000L}) {
                double sM = sB * mpb, aM = aB * mpb;
                double[] posEnv = {
                        p0Env[0] + n1[0] * sM + tA[0] * aM,
                        p0Env[1] + n1[1] * sM + tA[1] * aM,
                        p0Env[2] + n1[2] * sM + tA[2] * aM};
                double[] cand = worldBlockOfEnv(pose, posEnv);
                if (Math.abs(cand[0]) < MAX_SITE_COORD && Math.abs(cand[1]) < MAX_SITE_COORD
                        && Math.abs(cand[2]) < MAX_SITE_COORD
                        && outsideAllDescentShells(cand, bodies)) {
                    out.add(cand);
                }
            }
        }
        return out;
    }

    private static double dot3(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross3(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] norm3(double[] v) {
        double len = Math.sqrt(dot3(v, v));
        return new double[]{v[0] / len, v[1] / len, v[2] / len};
    }

    /**
     * The future per-tick field series at one slot-world site (the block {@code Math.round} of
     * {@code worldPoint}) and the controller's TRIGGERED state machine replayed on it in plain
     * arithmetic (never calling production's trigger methods, so a witness breaking production
     * arming still lets this predictor name the window the unbroken machine would record):
     * {@code |currentB - mean| / mean >= f} over the {@code ring} samples BEFORE {@code currentB} and
     * after refractory arms; release strictly below half {@code f} against the arm-time mean closes
     * with the integrated ticks (recording nothing if released at zero integrated ticks); otherwise
     * the window closes at the dwell cap.
     *
     * <p>fieldsample maps integer {@code x} through {@code x + 0.5} before rounding, so passing
     * {@code round(worldPoint) - 1} makes it sample the exact block {@code siteContext} maps to.
     * The machine info read follows the fieldsample read so {@code startSpaceTick} is at or after the
     * space clock the span was read at; the simulation starts from the machine's own reported trigger
     * state at {@code startSpaceTick} (running flag, reference, integrated count, start tick, last
     * close tick, and the trailing ring samples recovered from the span's own field history) over
     * {@code [startSpaceTick + 1, startSpaceTick + spanTicks]}. Only a simulated recorded window
     * arming at or after {@code startSpaceTick + ring + ARM_LEAD_OVER_READ} is reported as found —
     * earlier windows still run to their close in the simulation so refractory, ring refill and the
     * subsequent window sequence stay faithful to the live machine.</p>
     *
     * @return {@code {startSpaceTick, armSpaceTick, closeSpaceTick, simulatedWindowTicks, tailFlag,
     *         magneticFieldFlag}} — on a miss the arm tick and close tick are -1 and windowTicks 0
     */
    private long[] probeNextWindow(int slotDim, int[] ctrlSub, double[] worldPoint, int ring, double f,
                                   int refractoryTicks, int spanTicks) throws Exception {
        int bx = (int) Math.round(worldPoint[0]);
        int by = (int) Math.round(worldPoint[1]);
        int bz = (int) Math.round(worldPoint[2]);
        int tickOffset = -(2 * ring + 100);
        int count = spanTicks + 4 * ring + 256;
        Reply span = read("stellurgytest machine comparator-fieldsample " + slotDim + " "
                + (bx - 1) + " " + (by - 1) + " " + (bz - 1) + " " + tickOffset + " " + count).requireOk();
        Reply[] samples = span.elements("samples");
        requireArranged("the field-span probe must answer its full sample array: " + span.textOr("error", ""),
                samples != null && samples.length >= count);
        long firstTick = span.longInteger("tick");
        Reply machineInfo = infoAt(slotDim, ctrlSub);
        requireArranged("the machine at the candidate block must still be present, formed and"
                        + " enabled for its window simulation to mean anything: " + machineInfo,
                machineInfo.bool("present") && machineInfo.bool("formed")
                        && machineInfo.bool("enabled") && machineInfo.number("targetUncertaintyS2") <= 0.0d);
        long startSpaceTick = machineInfo.longInteger("spaceTick");
        long targetPlanned = Math.max(1L, machineInfo.longInteger("dwellTicks"));
        requireArranged("the field span must cover every simulated tick from startSpaceTick + 1 to"
                        + " startSpaceTick + spanTicks: firstTick=" + firstTick
                        + " startSpaceTick=" + startSpaceTick + " spanCount=" + count,
                firstTick <= startSpaceTick + 1L && firstTick + samples.length - 1L >= startSpaceTick + spanTicks);
        double[] fields = new double[samples.length];
        for (int i = 0; i < samples.length; i++) {
            // fieldT is always a finite number in handleFieldSample's per-tick entries.
            fields[i] = samples[i].numberOr("fieldT", Double.NaN);
        }
        long tailFlag = span.boolOr("tailPresent", false) ? 1L : 0L;
        long magFlag = span.boolOr("magneticFieldPresent", false) ? 1L : 0L;

        List<Double> ringBuf = new ArrayList<Double>(ring + 1);
        int initSize = Math.min(ring, machineInfo.integer("triggerRingSize"));
        for (int i = initSize; i >= 1; i--) {
            int idx = (int) (startSpaceTick - i - firstTick);
            if (idx >= 0 && idx < fields.length) {
                ringBuf.add(fields[idx]);
            }
        }
        boolean running = machineInfo.bool("triggeredWindowRunning");
        // triggerReferenceB is written as a finite double whenever a window runs (ComparatorVerbs),
        // so 0 is only the unused placeholder when no window runs.
        double triggerRef = running ? machineInfo.numberOr("triggerReferenceB", 0.0d) : 0.0d;
        long windowElapsed = running ? Math.max(0L, machineInfo.longInteger("windowElapsedTicks")) : 0L;
        long armTick = running ? machineInfo.longInteger("triggerStartSpaceTick") : -1L;
        long lastIntegrated = running && armTick >= 0L ? armTick + windowElapsed : Long.MIN_VALUE;
        long lastClosed = machineInfo.longInteger("lastClosedSpaceTick");
        double releaseThreshold = 0.5d * f;
        long minArmAccepted = startSpaceTick + ring + ARM_LEAD_OVER_READ;

        for (long nowT = startSpaceTick + 1L; nowT <= startSpaceTick + spanTicks; nowT++) {
            double currentB = fields[(int) (nowT - firstTick)];
            if (running) {
                if (lastIntegrated == Long.MIN_VALUE) {
                    lastIntegrated = nowT;
                    windowElapsed = 0L;
                } else {
                    long delta = nowT - lastIntegrated;
                    if (delta != 1L) {
                        if (delta != 0L) {
                            lastIntegrated = nowT;
                            windowElapsed = 0L;
                        }
                    } else if (triggerRef > 0.0d
                            && Math.abs(currentB - triggerRef) / triggerRef < releaseThreshold) {
                        if (windowElapsed >= 1L && armTick >= minArmAccepted) {
                            return new long[]{startSpaceTick, armTick, nowT - 1L, windowElapsed,
                                    tailFlag, magFlag};
                        }
                        running = false;
                        lastClosed = nowT;
                        ringBuf.clear();
                        windowElapsed = 0L;
                        triggerRef = 0.0d;
                        armTick = -1L;
                        lastIntegrated = Long.MIN_VALUE;
                    } else {
                        lastIntegrated = nowT;
                        windowElapsed++;
                        if (windowElapsed >= targetPlanned) {
                            if (armTick >= minArmAccepted && windowElapsed >= 1L) {
                                return new long[]{startSpaceTick, armTick, nowT, windowElapsed,
                                        tailFlag, magFlag};
                            }
                            running = false;
                            lastClosed = nowT;
                            ringBuf.clear();
                            windowElapsed = 0L;
                            triggerRef = 0.0d;
                            armTick = -1L;
                            lastIntegrated = Long.MIN_VALUE;
                        }
                    }
                }
            } else {
                int sizeBefore = ringBuf.size();
                double meanBefore = 0.0d;
                if (sizeBefore >= ring) {
                    double sum = 0.0d;
                    for (int j = 0; j < sizeBefore; j++) {
                        sum += ringBuf.get(j);
                    }
                    meanBefore = sum / sizeBefore;
                }
                ringBuf.add(currentB);
                if (ringBuf.size() > ring) {
                    ringBuf.remove(0);
                }
                boolean refractoryOk = lastClosed < 0L
                        || (nowT >= lastClosed && nowT - lastClosed >= refractoryTicks);
                if (sizeBefore >= ring && refractoryOk && meanBefore > 0.0d
                        && Math.abs(currentB - meanBefore) / meanBefore >= f) {
                    running = true;
                    triggerRef = meanBefore;
                    windowElapsed = 0L;
                    armTick = nowT;
                    lastIntegrated = nowT;
                    ringBuf.clear();
                }
            }
        }
        return new long[]{startSpaceTick, -1L, -1L, 0L, tailFlag, magFlag};
    }

    // ---- the flight ---------------------------------------------------------------------------

    /**
     * Prove the arrived hull stands on Flight Assist ON hover with X held — no N press (L4 and the
     * crossing left Flight Assist ON, so N would switch it OFF and release the hull to gravity).
     * X is held throughout; two position reads across a fixed window judge the hover, and a second
     * fixed brake window retries only when the first pair still showed motion.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(BRAKE_SETTLE_TICKS);",
            why = "X's zero setpoint and hover force brake the arrival cruise over a fixed window on"
                    + " the game's clock before the first position read")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(HOLD_SAMPLE_TICKS);",
            why = "two position reads across a fixed window name both ends of the first hover claim")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(BRAKE_RETRY_TICKS);",
            why = "the retry brake window runs only when the first pair still showed motion")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(HOVER_CHECK_TICKS);",
            why = "two position reads across a fixed window name both ends of the retry hover claim")
    private void brakeArrivalToHover(int dim, String vsId) throws Exception {
        input().holdKey(Keyboard.KEY_X);
        advanceServerAndClient(BRAKE_SETTLE_TICKS);
        Reply a0 = shipInfo(dim, vsId);
        double[] p0 = {a0.number("posX"), a0.number("posY"), a0.number("posZ")};
        advanceServerAndClient(HOLD_SAMPLE_TICKS);
        Reply b0 = shipInfo(dim, vsId);
        double[] q0 = {b0.number("posX"), b0.number("posY"), b0.number("posZ")};
        double drift0 = distance(p0, q0);
        double speed0 = speed(b0);
        boolean held = drift0 <= HOVER_DRIFT_WITHIN && speed0 <= PARK_SPEED * 2.0d;
        double drift1 = -1.0d;
        double speed1 = -1.0d;
        if (!held) {
            input().holdKey(Keyboard.KEY_X);
            advanceServerAndClient(BRAKE_RETRY_TICKS);
            Reply a1 = shipInfo(dim, vsId);
            double[] p1 = {a1.number("posX"), a1.number("posY"), a1.number("posZ")};
            advanceServerAndClient(HOVER_CHECK_TICKS);
            Reply b1 = shipInfo(dim, vsId);
            double[] q1 = {b1.number("posX"), b1.number("posY"), b1.number("posZ")};
            drift1 = distance(p1, q1);
            speed1 = speed(b1);
            held = drift1 <= HOVER_DRIFT_WITHIN && speed1 <= PARK_SPEED * 2.0d;
        }
        requireArranged("the arrived hull under Flight Assist ON with X held must stand on hover"
                        + " outside the descent shell: firstDrift=" + String.format(Locale.ROOT, "%.3f", drift0)
                        + " firstSpeed=" + String.format(Locale.ROOT, "%.3f", speed0)
                        + " secondDrift=" + String.format(Locale.ROOT, "%.3f", drift1)
                        + " secondSpeed=" + String.format(Locale.ROOT, "%.3f", speed1),
                held);
    }

    /**
     * Verify that a hull already on Flight Assist ON hover with X held is still standing on that
     * hover. Presses no N and never releases X first, so a hull that is holding is left untouched.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(HOLD_SAMPLE_TICKS);",
            why = "two position reads across a fixed window name both ends of the hover-persistence claim")
    private void verifyHoverHolding(int dim, String vsId) throws Exception {
        input().holdKey(Keyboard.KEY_X);
        Reply a = shipInfo(dim, vsId);
        double[] p = {a.number("posX"), a.number("posY"), a.number("posZ")};
        advanceServerAndClient(HOLD_SAMPLE_TICKS);
        Reply b = shipInfo(dim, vsId);
        double[] q = {b.number("posX"), b.number("posY"), b.number("posZ")};
        double drift = distance(p, q);
        requireArranged("hover on Flight Assist ON with X held must keep the hull standing where it"
                        + " was parked across the read-only probes: drift=" + String.format(Locale.ROOT, "%.3f", drift)
                        + " endSpeed=" + String.format(Locale.ROOT, "%.3f", speed(b)),
                drift <= HOVER_DRIFT_WITHIN && speed(b) <= PARK_SPEED * 2.0d);
    }

    /**
     * Lift a hull hovering just outside the arrival shell to an altitude far outside every landable
     * body's descent shell, then leave it parked there on Flight Assist ON hover with X held.
     * Outward direction is away from the landable body the hull stands closest above. Flight Assist
     * stays ON for the whole climb: held translation keys ramp the cruise setpoint outward to the
     * assist's speed ceiling while the controller's own gravity feed-forward keeps the hull from
     * sinking — no N toggle and no keyless coast near the shell. Two fixed server-tick windows bound
     * the climb, with no read-terminated loop.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(server(), GameTicks.server(), OUTWARD_CLIMB_TICKS);",
            why = "the first outward climb under Flight Assist ON runs a fixed count of server ticks"
                    + " before its clearance read — dosed on server ticks without a single client"
                    + " bridge waitWorldTicks call, whose own 90 s budget is shorter than this climb,"
                    + " while the client ticks its own loop with the translation key held")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(server(), GameTicks.server(), OUTWARD_CLIMB_SECOND_TICKS);",
            why = "the second outward climb runs a fixed count of server ticks only when the first"
                    + " left shell clearance short, on the server clock for the same bridge budget reason")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(ESCAPE_BRAKE_TICKS);",
            why = "Flight Assist ON with X held brakes the climb's outward speed before the hold window")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(HOLD_SAMPLE_TICKS);",
            why = "two position reads after the brake name both ends of the post-climb hover claim")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(ESCAPE_BRAKE_RETRY_TICKS);",
            why = "the retry brake window runs only if the first post-climb brake left residual drift")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(HOVER_CHECK_TICKS);",
            why = "two position reads across a fixed window judge the retry post-climb hover")
    private void climbClearOfDescentShell(int dim, String vsId, Reply bodies) throws Exception {
        Reply start = shipInfo(dim, vsId);
        double[] pos0 = {start.number("posX"), start.number("posY"), start.number("posZ")};
        if (minShellMarginBlocks(pos0, bodies) < ESCAPE_TARGET_CLEARANCE_BLOCKS) {
            double[] near0 = nearestShellBodyLocal(pos0, bodies);
            double[] uOut0 = norm3(new double[]{pos0[0] - near0[0], pos0[1] - near0[1], pos0[2] - near0[2]});
            double[][] axes0 = basisFromInfo(start);
            double pf0 = dot3(uOut0, axes0[0]);
            double pr0 = dot3(uOut0, axes0[1]);
            double pu0 = dot3(uOut0, axes0[2]);
            input().releaseKey(Keyboard.KEY_X);
            input().setKey(KEY_FORWARD, pf0 > 0.15d);
            input().setKey(Keyboard.KEY_S, pf0 < -0.15d);
            input().setKey(Keyboard.KEY_Q, pr0 > 0.15d);
            input().setKey(Keyboard.KEY_E, pr0 < -0.15d);
            input().setKey(Keyboard.KEY_R, pu0 > 0.15d);
            input().setKey(Keyboard.KEY_F, pu0 < -0.15d);
            try {
                GameTicks.advance(server(), GameTicks.server(), OUTWARD_CLIMB_TICKS);
            } finally {
                input().setKey(KEY_FORWARD, false);
                input().setKey(Keyboard.KEY_S, false);
                input().setKey(Keyboard.KEY_Q, false);
                input().setKey(Keyboard.KEY_E, false);
                input().setKey(Keyboard.KEY_R, false);
                input().setKey(Keyboard.KEY_F, false);
            }

            Reply midCheck = shipInfo(dim, vsId);
            double[] pos1 = {midCheck.number("posX"), midCheck.number("posY"), midCheck.number("posZ")};
            if (minShellMarginBlocks(pos1, bodies) < ESCAPE_TARGET_CLEARANCE_BLOCKS) {
                double[] near1 = nearestShellBodyLocal(pos1, bodies);
                double[] uOut1 = norm3(new double[]{pos1[0] - near1[0], pos1[1] - near1[1], pos1[2] - near1[2]});
                double[][] axes1 = basisFromInfo(midCheck);
                double pf1 = dot3(uOut1, axes1[0]);
                double pr1 = dot3(uOut1, axes1[1]);
                double pu1 = dot3(uOut1, axes1[2]);
                input().setKey(KEY_FORWARD, pf1 > 0.15d);
                input().setKey(Keyboard.KEY_S, pf1 < -0.15d);
                input().setKey(Keyboard.KEY_Q, pr1 > 0.15d);
                input().setKey(Keyboard.KEY_E, pr1 < -0.15d);
                input().setKey(Keyboard.KEY_R, pu1 > 0.15d);
                input().setKey(Keyboard.KEY_F, pu1 < -0.15d);
                try {
                    GameTicks.advance(server(), GameTicks.server(), OUTWARD_CLIMB_SECOND_TICKS);
                } finally {
                    input().setKey(KEY_FORWARD, false);
                    input().setKey(Keyboard.KEY_S, false);
                    input().setKey(Keyboard.KEY_Q, false);
                    input().setKey(Keyboard.KEY_E, false);
                    input().setKey(Keyboard.KEY_R, false);
                    input().setKey(Keyboard.KEY_F, false);
                }
            }
        }

        input().holdKey(Keyboard.KEY_X);
        advanceServerAndClient(ESCAPE_BRAKE_TICKS);
        Reply hA = shipInfo(dim, vsId);
        double[] hpA = {hA.number("posX"), hA.number("posY"), hA.number("posZ")};
        advanceServerAndClient(HOLD_SAMPLE_TICKS);
        Reply hB = shipInfo(dim, vsId);
        double[] hpB = {hB.number("posX"), hB.number("posY"), hB.number("posZ")};
        double drift = distance(hpA, hpB);
        double clearAfter = minShellMarginBlocks(hpB, bodies);
        boolean parked = clearAfter >= ESCAPE_MIN_CLEARANCE_BLOCKS && drift <= HOVER_DRIFT_WITHIN
                && speed(hB) <= PARK_SPEED * 2.0d;
        if (!parked) {
            input().holdKey(Keyboard.KEY_X);
            advanceServerAndClient(ESCAPE_BRAKE_RETRY_TICKS);
            Reply hC = shipInfo(dim, vsId);
            double[] hpC = {hC.number("posX"), hC.number("posY"), hC.number("posZ")};
            advanceServerAndClient(HOVER_CHECK_TICKS);
            Reply hD = shipInfo(dim, vsId);
            double[] hpD = {hD.number("posX"), hD.number("posY"), hD.number("posZ")};
            drift = distance(hpC, hpD);
            clearAfter = minShellMarginBlocks(hpD, bodies);
            parked = clearAfter >= ESCAPE_MIN_CLEARANCE_BLOCKS && drift <= HOVER_DRIFT_WITHIN
                    && speed(hD) <= PARK_SPEED * 2.0d;
        }
        requireArranged("after the outward climb the hull must stand on hover clear of every body's"
                        + " descent shell margin: clearAboveShellBound="
                        + String.format(Locale.ROOT, "%.1f", clearAfter)
                        + " drift=" + String.format(Locale.ROOT, "%.3f", drift),
                parked);
    }

    /**
     * Switch Flight Assist to {@code wantOn} by his own N key, deciding whether to press from a
     * measured read of the mode rather than from a press count. Called when the hull is already on
     * a hover (or far from any shell): each probe pair is short, and up to two toggles cover a
     * missed N packet with the final mode verified by the last read.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(FA_SWITCH_TICKS);",
            why = "the first N toggle packet must reach the server and apply on its tile tick before"
                    + " the next setpoint-response read measures the mode")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(FA_SETTLE_TICKS);",
            why = "the retry's N toggle packet has its own fixed settle window before its read")
    private void setFlightAssist(boolean wantOn, int dim, String vsId) throws Exception {
        input().setKey(Keyboard.KEY_X, false);
        input().setKey(KEY_FORWARD, false);
        input().setKey(Keyboard.KEY_S, false);
        boolean matched = flightAssistEnabled(dim, vsId) == wantOn;
        if (!matched) {
            pressKeyOnce(Keyboard.KEY_N);
            advanceServerAndClient(FA_SWITCH_TICKS);
            matched = flightAssistEnabled(dim, vsId) == wantOn;
        }
        if (!matched) {
            pressKeyOnce(Keyboard.KEY_N);
            advanceServerAndClient(FA_SETTLE_TICKS);
            matched = flightAssistEnabled(dim, vsId) == wantOn;
        }
        requireArranged("Flight Assist must settle to the requested mode on this hull, read off the"
                + " setpoint response to S then W: wantOn=" + wantOn + " settled=" + matched,
                matched);
    }

    /**
     * Whether Flight Assist is ON on this hull, read from {@code vs ff-cruise-read-by-id} (the
     * flight computer's cruise velocity setpoint). Under Flight Assist ON a held throttle ramps
     * the setpoint every server tick by SHIP_SETPOINT_RAMP; under Flight Assist OFF the ramp
     * block never runs, so throttle keys leave the setpoint bit-for-bit unchanged. S then W for
     * equal short windows: under FA ON the S drop is strictly followed by a W rise larger than
     * 2 (capped vectors can only rise under W once S has left the +40 forward cap); under FA OFF
     * the change is exactly 0.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(FA_PROBE_DOWN_TICKS);",
            why = "S held over a fixed server-tick count ramps the setpoint under Flight Assist and"
                    + " leaves it untouched without it — the server clock is the ramp's own clock")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(FA_PROBE_UP_TICKS);",
            why = "W held over the matching fixed server-tick count names the rise after the S drop")
    private boolean flightAssistEnabled(int dim, String vsId) throws Exception {
        input().setKey(Keyboard.KEY_X, false);
        input().setKey(KEY_FORWARD, false);
        input().setKey(Keyboard.KEY_S, false);
        input().setKey(Keyboard.KEY_S, true);
        try {
            advanceServerAndClient(FA_PROBE_DOWN_TICKS);
        } finally {
            input().setKey(Keyboard.KEY_S, false);
        }
        Reply midReply = read("stellurgytest vs ff-cruise-read-by-id " + dim + " " + vsId).requireOk();
        requireArranged("the setpoint probe must resolve this hull's flight computer for the"
                + " setpoint-after-S read: " + midReply,
                midReply.boolOr("ok", false) && midReply.boolOr("afcResolved", false));
        double midCruise = midReply.number("cruiseForward");
        input().setKey(KEY_FORWARD, true);
        try {
            advanceServerAndClient(FA_PROBE_UP_TICKS);
        } finally {
            input().setKey(KEY_FORWARD, false);
        }
        Reply endReply = read("stellurgytest vs ff-cruise-read-by-id " + dim + " " + vsId).requireOk();
        requireArranged("the setpoint probe must resolve this hull's flight computer for the"
                + " setpoint-after-W read: " + endReply,
                endReply.boolOr("ok", false) && endReply.boolOr("afcResolved", false));
        double endCruise = endReply.number("cruiseForward");
        return endCruise - midCruise > 2.0d;
    }

    private long physicsStepCount(int dim, String vsId) throws Exception {
        Reply reply = read("stellurgytest vs physics-steps-by-id " + dim + " " + vsId);
        requireArranged("the physics-step counter must resolve this hull's flight computer in dim "
                + dim + ": " + reply, reply.boolOr("afcResolved", false));
        return reply.longInteger("tick");
    }

    private double physicsStepSeconds(int dim, String vsId) throws Exception {
        Reply reply = read("stellurgytest vs physics-steps-by-id " + dim + " " + vsId);
        requireArranged("the physics step length must come from this hull's resolved flight"
                + " computer in dim " + dim + ": " + reply, reply.boolOr("afcResolved", false));
        return reply.number("stepSeconds");
    }

    /** {@code {forward, right, up}} unit vectors in world coordinates from the hull's quaternion. */
    private static double[][] basisFromInfo(Reply info) {
        double qw = info.number("qw"), qx = info.number("qx"),
                qy = info.number("qy"), qz = info.number("qz");
        return new double[][]{
                rotate(qw, qx, qy, qz, 0.0d, 0.0d, 1.0d),
                rotate(qw, qx, qy, qz, 1.0d, 0.0d, 0.0d),
                rotate(qw, qx, qy, qz, 0.0d, 1.0d, 0.0d)};
    }

    private static double[] velocityOf(Reply info) {
        return new double[]{info.number("velX"), info.number("velY"), info.number("velZ")};
    }

    /** {@code v} rotated by the unit quaternion {@code (qw,qx,qy,qz)}. */
    private static double[] rotate(double qw, double qx, double qy, double qz,
                                   double x, double y, double z) {
        double tx = 2.0d * (qy * z - qz * y);
        double ty = 2.0d * (qz * x - qx * z);
        double tz = 2.0d * (qx * y - qy * x);
        return new double[]{
                x + qw * tx + (qy * tz - qz * ty),
                y + qw * ty + (qz * tx - qx * tz),
                z + qw * tz + (qx * ty - qy * tx)};
    }

    /** Live world midpoint of the two arm block centres through the hull's current transform. */
    private double[] liveMidpoint(int dim, String vsId, int[] refArmSub, int[] measArmSub)
            throws Exception {
        double[] ref = toWorld(dim, vsId, refArmSub[0] + 0.5d, refArmSub[1] + 0.5d,
                refArmSub[2] + 0.5d);
        double[] meas = toWorld(dim, vsId, measArmSub[0] + 0.5d, measArmSub[1] + 0.5d,
                measArmSub[2] + 0.5d);
        if (ref == null || meas == null) {
            return null;
        }
        return new double[]{(ref[0] + meas[0]) * 0.5d, (ref[1] + meas[1]) * 0.5d,
                (ref[2] + meas[2]) * 0.5d};
    }

    /**
     * Two-phase transfer flown on the pilot's own translation keys. Phase 1 flies under Flight
     * Assist OFF with continuously held keys: a calibration push on the outward-best body axis,
     * held across a fixed measure window between two velocity reads (with the physics step counter
     * read ahead of the velocity at both ends, so the step span is the velocity-delta window),
     * yields the sustained single-axis thrust, and a keyless coast before it yields local gravity.
     * Each coarse pass reads the hull's live state and the cell's bodies, chooses a desired
     * velocity - an outward climb while low over a shell or falling toward one, a tangent arc
     * around the guard sphere of a body the straight chord would cut, else the braking-curve
     * cruise along the chord - then scores a fixed ladder of burn doses under the measured thrust
     * and gravity, keeping the held-key set and dose whose PREDICTED end-of-cycle velocity best
     * matches the desire while its predicted path stays clear of every shell. Held keys persist
     * across passes (each pass re-asserts its own set), so the burn is the whole pass cycle.
     * Phase 2 switches Flight Assist ON, brakes on X and then servos Flight Assist's
     * own body-frame cruise setpoint (read passively via ff-cruise-read-by-id) toward a gentle
     * braking-curve velocity so the hull arrives near the site on a station-keeping hover that
     * holds across a final hold window.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int pass = 0; pass < COARSE_PASSES; pass++) {",
            why = "every pass chooses its held translation keys and server-tick burn dose from the live"
                    + " position and velocity error — the iterations ARE the pilot's hands on the"
                    + " translation keys, and the goal exit is entering the target's coarse radius")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int pass = 0; pass < FINE_PASSES; pass++) {",
            why = "every pass chooses its held translation key and server-tick ramp dose from the live"
                    + " position, velocity and cruise setpoint — the iterations ARE the pilot's hands"
                    + " on the keys, and the goal exit is standing near the site at low speed")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(GRAV_COAST_SERVER_TICKS);",
            why = "keyless coast over a fixed server-tick window measures gravity's velocity gain with thrust absent")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CALIB_BURN_SERVER_TICKS);",
            why = "the calibration push holds one axis's key over a fixed server-tick window on the game's clock")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CALIB_MEASURE_SERVER_TICKS);",
            why = "the calibration key stays held over a fixed server-tick window between the two velocity"
                    + " reads that measure the sustained thrust gain")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CALIB_SETTLE_SERVER_TICKS);",
            why = "after the calibration push its key-release packets clear over a fixed server-tick window")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(RAMP_MEASURE_TICKS);",
            why = "W held over a fixed server-tick window measures Flight Assist's setpoint ramp per server tick")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(BRAKE_SETTLE_TICKS);",
            why = "with Flight Assist ON and X held after the coarse leg the hover brakes the hull toward rest")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(ESCAPE_BRAKE_TICKS);",
            why = "with Flight Assist ON and X held after the fine leg the setpoint stays zero and the hover settles")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(HOLD_SAMPLE_TICKS);",
            why = "two reads name both ends of the final hover claim — a craft that only looks parked fails the window")
    private void flyTheTransfer(int dim, String vsId, int[] refArmSub, int[] measArmSub, double[] target,
                                String cellKey) throws Exception {
        input().releaseKey(Keyboard.KEY_X);
        setFlightAssist(false, dim, vsId);
        input().releaseKey(Keyboard.KEY_X);
        double stepSeconds = physicsStepSeconds(dim, vsId);

        input().setKey(KEY_FORWARD, false);
        input().setKey(Keyboard.KEY_S, false);
        input().setKey(Keyboard.KEY_Q, false);
        input().setKey(Keyboard.KEY_E, false);
        input().setKey(Keyboard.KEY_R, false);
        input().setKey(Keyboard.KEY_F, false);
        long gravSteps0 = physicsStepCount(dim, vsId);
        Reply gA = shipInfo(dim, vsId);
        double[] gvA = velocityOf(gA);
        advanceServerAndClient(GRAV_COAST_SERVER_TICKS);
        Reply gB = shipInfo(dim, vsId);
        long gravSteps1 = physicsStepCount(dim, vsId);
        double[] gvB = velocityOf(gB);
        double gravSeconds = (double) Math.max(1L, gravSteps1 - gravSteps0) * stepSeconds;
        double[] gVec = {(gvB[0] - gvA[0]) / gravSeconds, (gvB[1] - gvA[1]) / gravSeconds,
                (gvB[2] - gvA[2]) / gravSeconds};

        // Calibration push on the OUTWARD-BEST body axis, away from the landable body the hull stands
        // closest above: the same press spins thrust to its sustained rate and, held across the measure
        // window between two velocity reads, gives the exact-window gain the coarse law steers by. The
        // step counter is read ahead of the velocity at BOTH ends, so the step span is the
        // velocity-delta window; gravity over that window is subtracted from the velocity change.
        double[] mid0 = liveMidpoint(dim, vsId, refArmSub, measArmSub);
        requireArranged("the initial arms' midpoint must map to world coordinates before calibration",
                mid0 != null);
        Reply calBodies = read("stellurgytest machine comparator-bodies " + cellKey).requireOk();
        double[] calNear = nearestShellBodyLocal(mid0, calBodies);
        double[] uOut0 = unitSafe(new double[]{mid0[0] - calNear[0], mid0[1] - calNear[1],
                mid0[2] - calNear[2]}, new double[]{0.0d, 1.0d, 0.0d});
        Reply calInfo = shipInfo(dim, vsId);
        double[][] calAxes = basisFromInfo(calInfo);
        double[] calProjections = {dot3(uOut0, calAxes[0]), -dot3(uOut0, calAxes[0]),
                dot3(uOut0, calAxes[1]), -dot3(uOut0, calAxes[1]),
                dot3(uOut0, calAxes[2]), -dot3(uOut0, calAxes[2])};
        int calKey = 0;
        for (int i = 1; i < 6; i++) {
            if (calProjections[i] > calProjections[calKey]) {
                calKey = i;
            }
        }
        boolean cbw = calKey == 0;
        boolean cbs = calKey == 1;
        boolean cbq = calKey == 2;
        boolean cbe = calKey == 3;
        boolean cbr = calKey == 4;
        boolean cbf = calKey == 5;
        double[] calExpect = calKey == 0 ? calAxes[0]
                : calKey == 1 ? new double[]{-calAxes[0][0], -calAxes[0][1], -calAxes[0][2]}
                : calKey == 2 ? calAxes[1]
                : calKey == 3 ? new double[]{-calAxes[1][0], -calAxes[1][1], -calAxes[1][2]}
                : calKey == 4 ? calAxes[2]
                : new double[]{-calAxes[2][0], -calAxes[2][1], -calAxes[2][2]};

        long stepsA = 0L;
        double[] velA = null;
        long stepsB = 0L;
        double[] velB = null;
        try {
            input().setKey(KEY_FORWARD, cbw);
            input().setKey(Keyboard.KEY_S, cbs);
            input().setKey(Keyboard.KEY_Q, cbq);
            input().setKey(Keyboard.KEY_E, cbe);
            input().setKey(Keyboard.KEY_R, cbr);
            input().setKey(Keyboard.KEY_F, cbf);
            advanceServerAndClient(CALIB_BURN_SERVER_TICKS);
            stepsA = physicsStepCount(dim, vsId);
            velA = velocityOf(shipInfo(dim, vsId));
            advanceServerAndClient(CALIB_MEASURE_SERVER_TICKS);
            stepsB = physicsStepCount(dim, vsId);
            velB = velocityOf(shipInfo(dim, vsId));
        } finally {
            input().setKey(KEY_FORWARD, false);
            input().setKey(Keyboard.KEY_S, false);
            input().setKey(Keyboard.KEY_Q, false);
            input().setKey(Keyboard.KEY_E, false);
            input().setKey(Keyboard.KEY_R, false);
            input().setKey(Keyboard.KEY_F, false);
        }
        advanceServerAndClient(CALIB_SETTLE_SERVER_TICKS);

        double calibSeconds = (double) Math.max(1L, stepsB - stepsA) * stepSeconds;
        double cdvx = (velB[0] - velA[0]) - gVec[0] * calibSeconds;
        double cdvy = (velB[1] - velA[1]) - gVec[1] * calibSeconds;
        double cdvz = (velB[2] - velA[2]) - gVec[2] * calibSeconds;
        double dvAlong = cdvx * calExpect[0] + cdvy * calExpect[1] + cdvz * calExpect[2];
        double dvMag = Math.sqrt(cdvx * cdvx + cdvy * cdvy + cdvz * cdvz);
        double match = dvMag > 1.0e-9d ? dvAlong / dvMag : 0.0d;
        double aAxis = Math.max(5.0d, dvAlong / calibSeconds);
        double secPerAdvTick = calibSeconds / (double) CALIB_MEASURE_SERVER_TICKS;
        double decelCap = Math.min(TRANSFER_DECEL, COARSE_DECEL_FRACTION * aAxis);
        double gMag0 = Math.sqrt(gVec[0] * gVec[0] + gVec[1] * gVec[1] + gVec[2] * gVec[2]);
        double[] frameBody = frameBodyOf(calBodies);
        double[] frameCenter = {frameBody[0], frameBody[1], frameBody[2]};
        double frameRadiusBlocks = frameBody[3];
        double r0Grav = Math.max(1.0d, Math.sqrt(
                (mid0[0] - frameCenter[0]) * (mid0[0] - frameCenter[0])
                        + (mid0[1] - frameCenter[1]) * (mid0[1] - frameCenter[1])
                        + (mid0[2] - frameCenter[2]) * (mid0[2] - frameCenter[2])));
        requireArranged("the calibration push with Flight Assist OFF must accelerate this hull along"
                        + " the commanded outward axis: dvMag=" + String.format(Locale.ROOT, "%.2f", dvMag)
                        + " dvAlong=" + String.format(Locale.ROOT, "%.2f", dvAlong)
                        + " match=" + String.format(Locale.ROOT, "%.3f", match)
                        + " calibSeconds=" + String.format(Locale.ROOT, "%.3f", calibSeconds)
                        + " aAxis=" + String.format(Locale.ROOT, "%.2f", aAxis)
                        + " secPerAdvTick=" + String.format(Locale.ROOT, "%.4f", secPerAdvTick),
                dvMag > 5.0d && match > 0.5d && calibSeconds > 0.0d);

        // Phase 1: coarse approach under Flight Assist OFF, one predicted best burn dose per pass.
        boolean climbing = false;
        double tCycleEst = COARSE_TC_INIT_SEC;
        long prevSteps = physicsStepCount(dim, vsId);
        try {
            for (int pass = 0; pass < COARSE_PASSES; pass++) {
                long stepsNow = physicsStepCount(dim, vsId);
                double[] mid = liveMidpoint(dim, vsId, refArmSub, measArmSub);
                requireArranged("the coarse arms' midpoint must map off the hull's live pose", mid != null);
                Reply info = shipInfo(dim, vsId);
                double[] v = velocityOf(info);
                double speedV = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                double dx = target[0] - mid[0], dy = target[1] - mid[1], dz = target[2] - mid[2];
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist <= COARSE_RADIUS) {
                    break;
                }
                double measuredCycle = (double) Math.max(0L, stepsNow - prevSteps) * stepSeconds;
                prevSteps = stepsNow;
                if (measuredCycle >= COARSE_TC_MIN_SEC && measuredCycle <= COARSE_TC_MAX_SEC) {
                    tCycleEst = measuredCycle;
                }

                Reply bodies = read("stellurgytest machine comparator-bodies " + cellKey).requireOk();
                double shellMargin = minShellMarginBlocks(mid, bodies);
                double[] nb = nearestShellBodyLocal(mid, bodies);
                double[] uOutN = unitSafe(new double[]{mid[0] - nb[0], mid[1] - nb[1], mid[2] - nb[2]},
                        new double[]{0.0d, 1.0d, 0.0d});
                double[] velEnd = {mid[0] + v[0] * COARSE_VEL_LOOKAHEAD_SEC,
                        mid[1] + v[1] * COARSE_VEL_LOOKAHEAD_SEC,
                        mid[2] + v[2] * COARSE_VEL_LOOKAHEAD_SEC};
                double[] velSeg = minSegmentMarginAndBody(mid, velEnd, bodies);
                double velM = velSeg[0];
                double[] vb = {velSeg[1], velSeg[2], velSeg[3]};
                double[] chordSeg = minSegmentMarginAndBody(mid, target, bodies);
                double chordM = chordSeg[0];
                double[] cb = {chordSeg[1], chordSeg[2], chordSeg[3]};

                double vrN = dot3(v, uOutN);
                boolean enterClimb = velM < COARSE_VEL_ENTER_MARGIN || shellMargin < COARSE_CLIMB_ALT_ENTER
                        || (shellMargin < COARSE_CLIMB_ALT_EXIT && vrN < COARSE_CLIMB_ENTER_VR);
                boolean leaveClimb = velM > COARSE_VEL_EXIT_MARGIN && shellMargin > COARSE_CLIMB_ALT_EXIT
                        && vrN > COARSE_CLIMB_LEAVE_VR;
                if (enterClimb) {
                    climbing = true;
                } else if (leaveClimb) {
                    climbing = false;
                }

                double[] vDes = new double[3];
                if (climbing) {
                    double[] cBody = velM < COARSE_VEL_ENTER_MARGIN ? vb : nb;
                    double[] uOutC = unitSafe(new double[]{mid[0] - cBody[0], mid[1] - cBody[1],
                            mid[2] - cBody[2]}, uOutN);
                    vDes[0] = COARSE_CLIMB_VR * uOutC[0];
                    vDes[1] = COARSE_CLIMB_VR * uOutC[1];
                    vDes[2] = COARSE_CLIMB_VR * uOutC[2];
                } else {
                    double vMag = Math.min(CRUISE_SPEED_CAP,
                            Math.sqrt(2.0d * decelCap * Math.max(0.0d, dist - COARSE_RADIUS * 0.5d)));
                    double[] rVec = {mid[0] - cb[0], mid[1] - cb[1], mid[2] - cb[2]};
                    double r = Math.max(1.0d, Math.sqrt(dot3(rVec, rVec)));
                    double[] uRC = unitSafe(rVec, new double[]{1.0d, 0.0d, 0.0d});
                    double rGuard = chordSeg[4] + COARSE_SHELL_GUARD_BLOCKS;
                    double[] d;
                    if (chordM >= COARSE_CHORD_SAFE_MARGIN) {
                        d = dist > 1.0e-6d ? new double[]{dx / dist, dy / dist, dz / dist}
                                : new double[]{0.0d, 0.0d, 0.0d};
                    } else if (r < rGuard + COARSE_GUARD_TANGENT_BAND) {
                        d = uRC;
                        vMag = COARSE_CLIMB_VR;
                    } else {
                        double[] toTgtCb = {target[0] - cb[0], target[1] - cb[1], target[2] - cb[2]};
                        double dPlane = dot3(toTgtCb, uRC);
                        double[] e2Raw = {toTgtCb[0] - dPlane * uRC[0], toTgtCb[1] - dPlane * uRC[1],
                                toTgtCb[2] - dPlane * uRC[2]};
                        if (Math.sqrt(dot3(e2Raw, e2Raw)) < 1.0e-3d * Math.sqrt(dot3(toTgtCb, toTgtCb))) {
                            double[] toTgtPos = {target[0] - mid[0], target[1] - mid[1], target[2] - mid[2]};
                            double dp2 = dot3(toTgtPos, uRC);
                            e2Raw = new double[]{toTgtPos[0] - dp2 * uRC[0], toTgtPos[1] - dp2 * uRC[1],
                                    toTgtPos[2] - dp2 * uRC[2]};
                        }
                        double[] e2 = unitSafe(e2Raw, tangentUnitAround(uRC, new double[]{1.0d, 0.0d, 0.0d}));
                        double phi = Math.acos(Math.max(-1.0d, Math.min(1.0d, rGuard / r)));
                        double cosPhi = Math.cos(phi);
                        double sinPhi = Math.sin(phi);
                        double[] t1 = {cb[0] + rGuard * (uRC[0] * cosPhi + e2[0] * sinPhi),
                                cb[1] + rGuard * (uRC[1] * cosPhi + e2[1] * sinPhi),
                                cb[2] + rGuard * (uRC[2] * cosPhi + e2[2] * sinPhi)};
                        d = unitSafe(new double[]{t1[0] - mid[0], t1[1] - mid[1], t1[2] - mid[2]}, uRC);
                    }
                    vDes[0] = d[0] * vMag;
                    vDes[1] = d[1] * vMag;
                    vDes[2] = d[2] * vMag;
                }

                // local gravity: radial toward the framing body, inverse-square rescaled from the coast
                double rMid = Math.max(frameRadiusBlocks, Math.sqrt(
                        (mid[0] - frameCenter[0]) * (mid[0] - frameCenter[0])
                                + (mid[1] - frameCenter[1]) * (mid[1] - frameCenter[1])
                                + (mid[2] - frameCenter[2]) * (mid[2] - frameCenter[2])));
                double gScale = Math.min(COARSE_GRAV_SCALE_MAX, (r0Grav / rMid) * (r0Grav / rMid));
                double[] uToC = unitSafe(new double[]{frameCenter[0] - mid[0], frameCenter[1] - mid[1],
                        frameCenter[2] - mid[2]},
                        new double[]{-uOutN[0], -uOutN[1], -uOutN[2]});
                double[] gLoc = {uToC[0] * gMag0 * gScale, uToC[1] * gMag0 * gScale,
                        uToC[2] * gMag0 * gScale};

                double[][] axes = basisFromInfo(info);
                boolean bestW = false;
                boolean bestS = false;
                boolean bestQ = false;
                boolean bestE = false;
                boolean bestR = false;
                boolean bestF = false;
                int bestTicks = COARSE_MPC_MIN_CAND_TICKS;
                double bestScore = Double.MAX_VALUE;
                for (int k = 0; k < COARSE_MPC_CANDIDATES; k++) {
                    int cand = k == 0 ? 3 : k == 1 ? 5 : k == 2 ? 8 : k == 3 ? 12 : k == 4 ? 18
                            : k == 5 ? 26 : 40;
                    double burnSec = (double) cand * secPerAdvTick;
                    double duty = Math.min(1.0d, Math.max(0.05d, burnSec / tCycleEst));
                    double bxF = (vDes[0] - v[0]) / tCycleEst - gLoc[0];
                    double byF = (vDes[1] - v[1]) / tCycleEst - gLoc[1];
                    double bzF = (vDes[2] - v[2]) / tCycleEst - gLoc[2];
                    double tF = (bxF / duty) * axes[0][0] + (byF / duty) * axes[0][1]
                            + (bzF / duty) * axes[0][2];
                    double tR = (bxF / duty) * axes[1][0] + (byF / duty) * axes[1][1]
                            + (bzF / duty) * axes[1][2];
                    double tU = (bxF / duty) * axes[2][0] + (byF / duty) * axes[2][1]
                            + (bzF / duty) * axes[2][2];
                    double maxT = Math.max(Math.abs(tF), Math.max(Math.abs(tR), Math.abs(tU)));
                    double dead = Math.max(COARSE_AXIS_DEADBAND_A, COARSE_REL_AXIS_FRACTION * maxT);
                    boolean cw = tF > dead;
                    boolean cs = tF < -dead;
                    boolean cq = tR > dead;
                    boolean ce = tR < -dead;
                    boolean cr = tU > dead;
                    boolean cf = tU < -dead;
                    int pressed = (cw ? 1 : 0) + (cs ? 1 : 0) + (cq ? 1 : 0)
                            + (ce ? 1 : 0) + (cr ? 1 : 0) + (cf ? 1 : 0);
                    double lam = pressed <= 1 ? 1.0d : COARSE_MPC_KEYS_OVERLAP;
                    double sF = (cw ? 1.0d : 0.0d) - (cs ? 1.0d : 0.0d);
                    double sR = (cq ? 1.0d : 0.0d) - (ce ? 1.0d : 0.0d);
                    double sU = (cr ? 1.0d : 0.0d) - (cf ? 1.0d : 0.0d);
                    double dvx = aAxis * lam * (sF * axes[0][0] + sR * axes[1][0] + sU * axes[2][0]);
                    double dvy = aAxis * lam * (sF * axes[0][1] + sR * axes[1][1] + sU * axes[2][1]);
                    double dvz = aAxis * lam * (sF * axes[0][2] + sR * axes[1][2] + sU * axes[2][2]);
                    double vpx = v[0] + burnSec * dvx + tCycleEst * gLoc[0];
                    double vpy = v[1] + burnSec * dvy + tCycleEst * gLoc[1];
                    double vpz = v[2] + burnSec * dvz + tCycleEst * gLoc[2];
                    double ex = vpx - vDes[0], ey = vpy - vDes[1], ez = vpz - vDes[2];
                    double score = ex * ex + ey * ey + ez * ez;
                    double[] posPred = {mid[0] + 0.5d * (v[0] + vpx) * tCycleEst,
                            mid[1] + 0.5d * (v[1] + vpy) * tCycleEst,
                            mid[2] + 0.5d * (v[2] + vpz) * tCycleEst};
                    double[] pEnd = {posPred[0] + vpx * COARSE_VEL_LOOKAHEAD_SEC,
                            posPred[1] + vpy * COARSE_VEL_LOOKAHEAD_SEC,
                            posPred[2] + vpz * COARSE_VEL_LOOKAHEAD_SEC};
                    double minPm = Math.min(minSegmentMarginAndBody(posPred, pEnd, bodies)[0],
                            minSegmentMarginAndBody(posPred, posPred, bodies)[0]);
                    if (minPm < COARSE_MPC_MIN_PRED_CLEAR) {
                        double shortfall = COARSE_MPC_MIN_PRED_CLEAR - minPm;
                        score += shortfall * shortfall * COARSE_MPC_CLEAR_PENALTY;
                    }
                    score += (double) cand * COARSE_MPC_BURN_TIEBREAK;
                    if (score < bestScore) {
                        bestScore = score;
                        bestW = cw;
                        bestS = cs;
                        bestQ = cq;
                        bestE = ce;
                        bestR = cr;
                        bestF = cf;
                        bestTicks = cand;
                    }
                }

                if (pass % 10 == 0 || pass < 5) {
                    System.out.println("[E2C] coarse pass=" + pass
                            + " dist=" + String.format(Locale.ROOT, "%.1f", dist)
                            + " speed=" + String.format(Locale.ROOT, "%.1f", speedV)
                            + " passTicks=" + bestTicks
                            + " keys=" + (bestW ? "W" : bestS ? "S" : "") + (bestQ ? "Q" : bestE ? "E" : "")
                            + (bestR ? "R" : bestF ? "F" : "")
                            + " climb=" + (climbing ? 1 : 0)
                            + " tCycle=" + String.format(Locale.ROOT, "%.2f", tCycleEst)
                            + " shellMargin=" + String.format(Locale.ROOT, "%.0f", shellMargin)
                            + " mid=" + String.format(Locale.ROOT, "%.0f,%.0f,%.0f", mid[0], mid[1], mid[2]));
                }
                input().setKey(KEY_FORWARD, bestW);
                input().setKey(Keyboard.KEY_S, bestS);
                input().setKey(Keyboard.KEY_Q, bestQ);
                input().setKey(Keyboard.KEY_E, bestE);
                input().setKey(Keyboard.KEY_R, bestR);
                input().setKey(Keyboard.KEY_F, bestF);
                advanceServerAndClient(bestTicks);
            }
        } finally {
            input().setKey(KEY_FORWARD, false);
            input().setKey(Keyboard.KEY_S, false);
            input().setKey(Keyboard.KEY_Q, false);
            input().setKey(Keyboard.KEY_E, false);
            input().setKey(Keyboard.KEY_R, false);
            input().setKey(Keyboard.KEY_F, false);
        }

        double[] midCoarse = liveMidpoint(dim, vsId, refArmSub, measArmSub);
        Reply coarseInfo = shipInfo(dim, vsId);
        double coarseDist = midCoarse == null ? Double.MAX_VALUE : distance(midCoarse, target);
        requireArranged("the coarse Flight Assist OFF approach must reach the target's coarse radius"
                        + " within its pass budget: coarseDist=" + String.format(Locale.ROOT, "%.1f", coarseDist)
                        + " speed=" + String.format(Locale.ROOT, "%.1f", speed(coarseInfo))
                        + " target=" + java.util.Arrays.toString(target),
                midCoarse != null && coarseDist <= COARSE_RADIUS);

        // Phase 2: Flight Assist verified ON, X brakes to hover, then cruise-setpoint servo to site.
        setFlightAssist(true, dim, vsId);
        input().holdKey(Keyboard.KEY_X);
        advanceServerAndClient(BRAKE_SETTLE_TICKS);

        input().setKey(Keyboard.KEY_X, false);
        Reply c0 = read("stellurgytest vs ff-cruise-read-by-id " + dim + " " + vsId).requireOk();
        requireArranged("the cruise setpoint read before the ramp measurement must resolve the AFC: " + c0,
                c0.boolOr("afcResolved", false));
        double cf0 = c0.number("cruiseForward");
        input().setKey(KEY_FORWARD, true);
        try {
            advanceServerAndClient(RAMP_MEASURE_TICKS);
        } finally {
            input().setKey(KEY_FORWARD, false);
        }
        Reply c1 = read("stellurgytest vs ff-cruise-read-by-id " + dim + " " + vsId).requireOk();
        requireArranged("the cruise setpoint read after the ramp measurement must resolve the AFC: " + c1,
                c1.boolOr("afcResolved", false));
        double rampPerTick = (c1.number("cruiseForward") - cf0) / RAMP_MEASURE_TICKS;
        requireArranged("Flight Assist must ramp cruiseForward under a held W on server ticks for the"
                        + " fine setpoint servo to steer by: rampPerTick=" + rampPerTick,
                rampPerTick > 0.1d && rampPerTick < 5.0d);

        for (int pass = 0; pass < FINE_PASSES; pass++) {
            double[] mid = liveMidpoint(dim, vsId, refArmSub, measArmSub);
            Reply info = shipInfo(dim, vsId);
            Reply cruise = read("stellurgytest vs ff-cruise-read-by-id " + dim + " " + vsId).requireOk();
            requireArranged("the fine pass must read both the hull's midpoint and its cruise setpoint",
                    mid != null && cruise.boolOr("afcResolved", false));
            double[] v = velocityOf(info);
            double speedV = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            double dx = target[0] - mid[0], dy = target[1] - mid[1], dz = target[2] - mid[2];
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist <= FINE_PARK_WITHIN && speedV <= PARK_SPEED * 2.0d) {
                break;
            }
            double vDesiredMag = Math.min(FINE_SPEED_CAP,
                    Math.sqrt(2.0d * FINE_DECEL * Math.max(0.0d, dist - FINE_PARK_WITHIN)));
            double vxDes = dist > 1.0e-6d ? dx / dist * vDesiredMag : 0.0d;
            double vyDes = dist > 1.0e-6d ? dy / dist * vDesiredMag : 0.0d;
            double vzDes = dist > 1.0e-6d ? dz / dist * vDesiredMag : 0.0d;
            double[][] axes = basisFromInfo(info);
            double dF = (vxDes * axes[0][0] + vyDes * axes[0][1] + vzDes * axes[0][2])
                    - cruise.number("cruiseForward");
            double dR = (vxDes * axes[1][0] + vyDes * axes[1][1] + vzDes * axes[1][2])
                    - cruise.number("cruiseRight");
            double dU = (vxDes * axes[2][0] + vyDes * axes[2][1] + vzDes * axes[2][2])
                    - cruise.number("cruiseUp");
            double maxAbsD = Math.max(Math.abs(dF), Math.max(Math.abs(dR), Math.abs(dU)));
            if (maxAbsD <= FINE_ZERO_BAND) {
                input().setKey(Keyboard.KEY_X, true);
                try {
                    advanceServerAndClient(MIN_FINE_TICKS * 2);
                } finally {
                    input().setKey(Keyboard.KEY_X, false);
                }
            } else {
                int axisChoice = Math.abs(dF) >= Math.abs(dR) && Math.abs(dF) >= Math.abs(dU)
                        ? 0 : (Math.abs(dR) >= Math.abs(dU) ? 1 : 2);
                double chosenD = axisChoice == 0 ? dF : (axisChoice == 1 ? dR : dU);
                int activeKey = axisChoice == 0
                        ? (chosenD > 0.0d ? KEY_FORWARD : Keyboard.KEY_S)
                        : (axisChoice == 1
                                ? (chosenD > 0.0d ? Keyboard.KEY_Q : Keyboard.KEY_E)
                                : (chosenD > 0.0d ? Keyboard.KEY_R : Keyboard.KEY_F));
                long rawTicks = Math.round(FINE_GAIN * Math.abs(chosenD) / rampPerTick);
                int passTicks = (int) Math.min((long) MAX_FINE_TICKS,
                        Math.max((long) MIN_FINE_TICKS, rawTicks));
                if (pass % 10 == 0 || pass < 5) {
                    System.out.println("[E2C] fine pass=" + pass
                            + " dist=" + String.format(Locale.ROOT, "%.2f", dist)
                            + " speed=" + String.format(Locale.ROOT, "%.2f", speedV)
                            + " passTicks=" + passTicks + " axis=" + axisChoice);
                }
                input().setKey(activeKey, true);
                try {
                    advanceServerAndClient(passTicks);
                } finally {
                    input().setKey(activeKey, false);
                }
            }
        }

        input().holdKey(Keyboard.KEY_X);
        advanceServerAndClient(ESCAPE_BRAKE_TICKS);
        double[] first = liveMidpoint(dim, vsId, refArmSub, measArmSub);
        requireArranged("the first hold read must map off the hull's live pose", first != null);
        double firstSpeed = speed(shipInfo(dim, vsId));
        advanceServerAndClient(HOLD_SAMPLE_TICKS);
        double[] second = liveMidpoint(dim, vsId, refArmSub, measArmSub);
        requireArranged("the second hold read must map off the hull's live pose", second != null);
        double secondSpeed = speed(shipInfo(dim, vsId));
        String trace = "first=" + java.util.Arrays.toString(first) + " speed=" + firstSpeed
                + " second=" + java.util.Arrays.toString(second) + " speed=" + secondSpeed
                + " drift=" + distance(first, second) + " target=" + java.util.Arrays.toString(target);
        assertTrue("the craft must STAND on its hover at the tail site across the whole hold window,"
                + " not pass it: " + trace,
                distance(second, target) <= PARK_SITE_WITHIN_BLOCKS
                        && distance(first, second) <= HOVER_DRIFT_WITHIN
                        && firstSpeed <= PARK_SPEED * 2.0d && secondSpeed <= PARK_SPEED * 2.0d);
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void climbThroughTheSeam(long entryMark, String vsId, int[] afcSub) throws Exception {
        System.out.println("[E2C] l4 pre-takeoff " + l4Snapshot(vsId, afcSub));
        // One momentary K press: set_key(K, true) fires one isPressed edge synchronously, and K up
        // adds none. From there the slot's GO_TO(orbit) order owns the climb until L5's X input.
        input().setKey(Keyboard.KEY_K, true);
        input().setKey(Keyboard.KEY_K, false);
        serverEvents().assertChain(entryMark, "a ship whose pilot tapped auto-takeoff (K) on its"
                        + " launchpad must climb past the orbit line under the take-off order and"
                        + " SETTLE in a space cell (MECH-GDN-11)",
                L4_CLIMB_CHAIN_BUDGET_TICKS, Chains.grantedEntry());
        System.out.println("[E2C] l4 granted entry chain complete");
    }

    private String l4Snapshot(String vsId, int[] afcSub) throws Exception {
        Reply info = read("stellurgytest vs ship-info 0 id " + vsId);
        Reply diag = read("stellurgytest vs phys-diag 0 " + vsId + " "
                + afcSub[0] + " " + afcSub[1] + " " + afcSub[2]);
        Reply cruise = read("stellurgytest vs ff-cruise-read-by-id 0 " + vsId);
        Reply model = read("stellurgytest vs flight-model-by-id 0 " + vsId);
        return "pos=" + info.reported("posX") + "," + info.reported("posY") + "," + info.reported("posZ")
                + " vel=" + info.reported("velX") + "," + info.reported("velY") + "," + info.reported("velZ")
                + " q=" + info.reported("qw") + "," + info.reported("qx") + "," + info.reported("qy") + "," + info.reported("qz")
                + " om=" + info.reported("omegaX") + "," + info.reported("omegaY") + "," + info.reported("omegaZ")
                + " blocks=" + info.reported("blocks") + " massKg=" + info.reported("massKg")
                + " cUp=" + cruise.reported("cruiseUp")
                + " cF=" + cruise.reported("cruiseForward")
                + " cR=" + cruise.reported("cruiseRight")
                + " pVel=" + diag.reported("pilotCmdVel")
                + " pAtt=" + diag.reported("pilotCmdAtt")
                + " pAng=" + diag.reported("pilotCmdAngVel")
                + " probe=" + diag.reported("probeActive")
                + " cTicks=" + diag.reported("controllerTicks")
                + " physEn=" + diag.reported("physicsEnabled")
                + " sat=" + model.reported("saturated")
                + " wheel=" + model.reported("wheelFill");
    }

    // ---- his acts ----------------------------------------------------------------------------

    /** One sneaking empty-hand press on the empty dock, and the machine's own record of the cycle. */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(SNEAK_SYNC_TICKS);",
            why = "sneak must be on the wire before the click reaches the server — five client ticks"
                    + " cover the sneak flag's sync; the verdict is the use record awaited after")
    private void cycleModeClick(int[] sub, String expectedMode, String what) throws Exception {
        input().holdKey(KEY_SNEAK);
        try {
            client().waitWorldTicks(SNEAK_SYNC_TICKS);
            long mark = serverEvents().markInstrumented();
            pressUse();
            serverEvents().awaitRecordWithFields(mark, TYPE_USE,
                    "a sneaking empty-hand use-key press on the empty dock must CYCLE the plan mode"
                            + " (" + what + ") — the crosshair was proven on that very controller",
                    USE_BUDGET, useFields(sub, "handled", "true", "mode", expectedMode,
                            "hasCarrier", "false"));
        } finally {
            input().releaseKey(KEY_SNEAK);
        }
    }

    /**
     * One real use-key press, held two client ticks: one click reaches the server with no chance of
     * vanilla's held-button repeat turning a mode cycle, power toggle or dock press into two.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "client().waitWorldTicks(CLICK_HOLD_TICKS);",
            why = "the use key held across client ticks as a mouse button is — the press is the stimulus")
    private void pressUse() throws Exception {
        input().setKey(USE_KEY, true);
        client().waitWorldTicks(CLICK_HOLD_TICKS);
        input().setKey(USE_KEY, false);
    }

    /** Sneak held across the whole retrieval click and its own record, released in finally. */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(SNEAK_SYNC_TICKS);",
            why = "sneak must be on the wire before the retrieval click — the machine's player-use"
                    + " record, awaited before sneak releases, is the verdict")
    private void sneakRetrieveClick(int[] sub, int dim) throws Exception {
        input().holdKey(KEY_SNEAK);
        try {
            client().waitWorldTicks(SNEAK_SYNC_TICKS);
            long mark = serverEvents().markInstrumented();
            pressUse();
            serverEvents().awaitRecordWithFields(mark, TYPE_USE,
                    "a sneaking empty-hand use-key press on an occupied dock must TAKE THE CARRIER"
                            + " BACK — the click grammar's retrieval branch, read off its own record",
                    USE_BUDGET, useFields(sub, "handled", "true", "hasCarrier", "false",
                            "dim", String.valueOf(dim)));
        } finally {
            input().releaseKey(KEY_SNEAK);
        }
    }

    /** One edge press of one keyboard key, settled two client ticks for its handler. */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(CLICK_HOLD_TICKS);",
            why = "the seat's key bindings are polled on client ticks and N's press edge on key input"
                    + " — two ticks hold and release one clean press")
    private void pressKeyOnce(int key) throws Exception {
        input().setKey(key, true);
        client().waitWorldTicks(CLICK_HOLD_TICKS);
        input().setKey(key, false);
    }

    /**
     * He walks to a point the way a player does: faces it and holds forward, reading where his own
     * client puts him, until he stands within reach of it. Within a block and a half he sneaks —
     * how a player closes the last step without running past it or off a ledge.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int tick = 0; tick < WALK_BUDGET; tick++) {",
            why = "the iterations ARE the input — each pass turns his head toward the point and holds"
                    + " the forward key against his own client-read position, and the goal exit is"
                    + " the arrival he steered to")
    private void walkTo(double x, double z, String what) throws Exception {
        for (int tick = 0; tick < WALK_BUDGET; tick++) {
            JsonObject now = client().reportState();
            requireArranged("the client must report where he stands on the way to " + what + ": " + now,
                    isWorldReady(now));
            double px = now.get("playerX").getAsDouble();
            double pz = now.get("playerZ").getAsDouble();
            double distance = Math.hypot(x - px, z - pz);
            if (distance <= STAND_WITHIN) {
                return;
            }
            boolean sneak = distance < 1.5d;
            input().setLook((float) (Math.toDegrees(Math.atan2(z - pz, x - px)) - 90.0d), 0.0f);
            if (sneak) {
                input().holdKey(KEY_SNEAK);
            }
            input().holdKey(KEY_FORWARD);
            try {
                client().waitWorldTicks(sneak ? 2 : 6);
            } finally {
                input().releaseKey(KEY_FORWARD);
                if (sneak) {
                    input().releaseKey(KEY_SNEAK);
                }
            }
        }
        requireArranged("he must reach " + what + " inside " + WALK_BUDGET + " ticks of walking — the"
                + " route is a lane laid clear, so a walk that cannot arrive is obstruction, not distance",
                false);
    }

    private static int[] boardSubOf(int[] seatSub) {
        return new int[]{seatSub[0], seatSub[1], seatSub[2] + 1};
    }

    /**
     * Walks to one point in the deck's local coordinates relative to the seat block's min corner,
     * mapped through the hull's live transform so a hull rotation cannot point the leg at a block.
     */
    private void walkLocal(int dim, String vsId, int[] seatSub, double dx, double dz, String what)
            throws Exception {
        double[] world = toWorld(dim, vsId, seatSub[0] + dx, seatSub[1] + 0.05d, seatSub[2] + dz);
        requireArranged("the route square he walks to (" + what + ") must map to world coordinates off"
                + " the hull's live pose — a hull that reports none went away under him", world != null);
        walkTo(world[0], world[2], what);
    }

    /**
     * Turns his head to a world point from where he stands, and lets five client ticks pass:
     * vanilla's crosshair pick re-refreshes from the head on its own loop, and a mouse press after
     * an unconfirmed look is refused by the harness's input layer — reading reportMouseOver in the
     * caller after this refresh both confirms the pick and asserts what it hit.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(PICK_REFRESH_TICKS);",
            why = "the crosshair pick refreshes on the client loop after a look — five client ticks is"
                    + " the measured step before the pick read; the pick read follows in the caller")
    private void lookFrom(double[] targetWorld, double px, double py, double pz) throws Exception {
        double dx = targetWorld[0] - px;
        double dy = targetWorld[1] - (py + EYE_HEIGHT);
        double dz = targetWorld[2] - pz;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        input().setLook((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0d),
                (float) (-Math.toDegrees(Math.atan2(dy, horizontal))));
        client().waitWorldTicks(PICK_REFRESH_TICKS);
    }

    /**
     * Puts one item into his main hand the way a player does: presses the number key of the hotbar
     * slot his own client shows it in, and reads the hand back after the key's own tick.
     */
    private void holdInHand(String needle, String what) throws Exception {
        int slot = hotbarSlotHolding(needle);
        requireArranged("he must hold " + what + " somewhere in his hotbar to work with: "
                + client().reportPlayerItems(), slot >= 0);
        JsonObject after = pressHotbarKey(slot);
        String held = after.has("held") && after.get("held").isJsonObject()
                && after.getAsJsonObject("held").has("id")
                && !after.getAsJsonObject("held").get("id").isJsonNull()
                ? after.getAsJsonObject("held").get("id").getAsString() : "";
        requireArranged("the hotbar key must put " + what + " into his main hand: " + after,
                needle.equalsIgnoreCase(held));
    }

    /** An empty main hand: the number key of the first hotbar slot his client shows as empty. */
    private void holdNothingInHand() throws Exception {
        JsonObject items = client().reportPlayerItems();
        int slot = -1;
        JsonArray main = items.getAsJsonArray("main");
        for (int i = 0; i < 9; i++) {
            JsonObject stack = main.get(i).getAsJsonObject();
            if (!stack.has("id") || stack.get("id").isJsonNull()
                    || stack.get("id").getAsString().isEmpty()) {
                slot = i;
                break;
            }
        }
        requireArranged("his hotbar must hold an empty slot for an empty hand: " + items, slot >= 0);
        JsonObject after = pressHotbarKey(slot);
        String held = after.has("held") && after.get("held").isJsonObject()
                && after.getAsJsonObject("held").has("id")
                && !after.getAsJsonObject("held").get("id").isJsonNull()
                ? after.getAsJsonObject("held").get("id").getAsString() : "";
        requireArranged("his main hand must be EMPTY so the use press reaches the block rather than"
                + " being consumed by a held item: " + after, held.isEmpty());
    }

    private int hotbarSlotHolding(String needle) throws Exception {
        JsonObject items = client().reportPlayerItems();
        int found = -1;
        JsonArray main = items.getAsJsonArray("main");
        for (int i = 0; i < 9; i++) {
            JsonObject stack = main.get(i).getAsJsonObject();
            if (stack.has("id") && !stack.get("id").isJsonNull()
                    && needle.equalsIgnoreCase(stack.get("id").getAsString())) {
                found = i;
            }
        }
        return found;
    }

    /** One hotbar number key, read back through the client's own inventory report. */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(CLICK_HOLD_TICKS);",
            why = "no record of a hand selection exists — the inventory report IS the read, and one"
                    + " to two client ticks is vanilla's own latency for a hotbar press to land")
    private JsonObject pressHotbarKey(int slot) throws Exception {
        input().setKey(Keyboard.KEY_1 + slot, true);
        client().waitWorldTicks(CLICK_HOLD_TICKS);
        input().setKey(Keyboard.KEY_1 + slot, false);
        JsonObject items = client().reportPlayerItems();
        int selected = items.has("selectedHotbar") ? items.get("selectedHotbar").getAsInt() : -1;
        requireArranged("the hotbar key " + (slot + 1) + " must select slot " + slot + " — vanilla"
                + " takes the press in a client tick, and only with no screen up: selected=" + selected
                + " items=" + items, selected == slot);
        return items;
    }

    /**
     * One suit piece on, the way a player puts armor on: the piece into his main hand by its hotbar
     * key, one use press aimed at nothing but the sky, and the server's set-slot record naming the
     * armor slot it landed in.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(PICK_REFRESH_TICKS);",
            why = "the crosshair re-picks on the client loop after a look — five ticks before the"
                    + " MISS the equip press needs is read back")
    private void putOnOneSuitPiece(String itemId, String armorSlot) throws Exception {
        input().setLook(0.0f, -90.0f);
        client().waitWorldTicks(PICK_REFRESH_TICKS);
        JsonObject pick = client().reportMouseOver();
        requireArranged("he must be looking at nothing before he uses a suit piece, so the use key"
                + " reaches the item in his hand and not a block: " + pick,
                pick.has("typeOfHit") && "MISS".equals(pick.get("typeOfHit").getAsString()));
        int slot = hotbarSlotHolding(itemId);
        requireArranged("the suit piece " + itemId + " must ride in his hotbar: "
                + client().reportPlayerItems(), slot >= 0);
        pressHotbarKey(slot);
        long wearMark = clientEvents().mark();
        pressUse();
        clientEvents().awaitMatching(wearMark, "client_slot_set",
                records -> slotSetTo(records, armorSlot, itemId),
                "the server equipping the piece into armor slot " + armorSlot,
                "a use press with the suit piece " + itemId + " in his hand must PUT IT ON",
                GUI_BUDGET);
    }

    private static boolean slotSetTo(String records, String armorSlot, String itemId) {
        List<String> matching = Events.recordsWhereAll(records, "window", "0", "slot", armorSlot);
        for (String record : matching) {
            String item = Events.text(record, "item");
            if (item != null && itemId.equalsIgnoreCase(item)) {
                return true;
            }
        }
        return false;
    }

    /** The whole suit, piece by piece — his air for the flight and the EVA, on before the climb. */
    private void putOnTheSpaceSuit() throws Exception {
        putOnOneSuitPiece(HELMET_ID, "5");
        putOnOneSuitPiece(CHEST_ID, "6");
        putOnOneSuitPiece(LEGS_ID, "7");
        putOnOneSuitPiece(BOOTS_ID, "8");
        JsonObject worn = client().reportPlayerItems();
        String head = worn.getAsJsonArray("armor").get(3).getAsJsonObject().get("id").getAsString();
        String chest = worn.getAsJsonArray("armor").get(2).getAsJsonObject().get("id").getAsString();
        String legs = worn.getAsJsonArray("armor").get(1).getAsJsonObject().get("id").getAsString();
        String feet = worn.getAsJsonArray("armor").get(0).getAsJsonObject().get("id").getAsString();
        assertTrue("his client must show every piece of the suit WORN in its armor slot: " + worn,
                HELMET_ID.equalsIgnoreCase(head) && CHEST_ID.equalsIgnoreCase(chest)
                        && LEGS_ID.equalsIgnoreCase(legs) && BOOTS_ID.equalsIgnoreCase(feet));
    }

    /**
     * Stand-and-aim at a loose block in world coordinates (no ship transform): walks to the stand
     * cell's world XZ, turns his head at the block's centre and reads the crosshair back. Every pass
     * ends on a crosshair read, so the look's pick is confirmed before any use press and the last
     * pass's crosshair is asserted.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {",
            why = "each pass walks to the stand square, turns his head at the block and reads back the"
                    + " crosshair — the iterations re-aim after any settle, and the last pass's"
                    + " crosshair is the asserted verdict")
    private void aimWorldBlock(int[] blockWorld, int[] standCell, double aimHeightInBlock,
                               String needle, String what) throws Exception {
        JsonObject mouseOver = null;
        for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {
            walkTo(standCell[0] + 0.5d, standCell[2] + 0.5d, "the square he works " + what + " from");
            JsonObject now = client().reportState();
            requireArranged("the client must report where he stands before he aims: " + now,
                    isWorldReady(now));
            lookFrom(new double[]{blockWorld[0] + 0.5d, blockWorld[1] + aimHeightInBlock,
                            blockWorld[2] + 0.5d},
                    now.get("playerX").getAsDouble(), now.get("playerY").getAsDouble(),
                    now.get("playerZ").getAsDouble());
            mouseOver = client().reportMouseOver();
        }
        assertTrue("the crosshair must rest on the " + what + " at " + java.util.Arrays.toString(blockWorld)
                        + " as the CLIENT's own world reports it — without this the use press is"
                        + " discarded before the block ever sees it. mouseOver=" + mouseOver,
                isOnBlock(mouseOver, blockWorld, needle));
    }

    /**
     * The same stand-and-aim on a ship's block addressed by its subspace coordinate: stand and block
     * are mapped through to-world on each pass, and the crosshair's blockX/Y/Z (which the raytrace
     * reports in the ship's subspace) must equal blockSub. The aim point stands aimHeightInBlock
     * above the block's lower face, so a block whose raytrace box is thinner than a full cube is
     * aimed inside its own box.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {",
            why = "each pass re-derives stand and target through to-world from the live hull pose,"
                    + " walks to the stand and turns his head at the block — the verdict is the last"
                    + " pass's crosshair read on the client")
    private void aimAtBlock(int dim, String vsId, int[] blockSub, String needle, int[] standSub,
                            double aimHeightInBlock, String what) throws Exception {
        JsonObject mouseOver = null;
        for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {
            double[] standWorld = toWorld(dim, vsId, standSub[0] + 0.5d, standSub[1] + 0.05d,
                    standSub[2] + 0.5d);
            requireArranged("the working square must map to world coordinates off the hull's live"
                    + " pose — a hull that reports none went away mid-walk", standWorld != null);
            double[] blockWorld = toWorld(dim, vsId, blockSub[0] + 0.5d,
                    blockSub[1] + aimHeightInBlock, blockSub[2] + 0.5d);
            requireArranged("the block he aims at must map to world coordinates off the hull's live"
                    + " pose", blockWorld != null);
            walkTo(standWorld[0], standWorld[2], "the square he works " + what + " from");
            JsonObject now = client().reportState();
            requireArranged("the client must report where he stands before he aims: " + now,
                    isWorldReady(now));
            lookFrom(blockWorld, now.get("playerX").getAsDouble(),
                    now.get("playerY").getAsDouble(), now.get("playerZ").getAsDouble());
            mouseOver = client().reportMouseOver();
        }
        assertTrue("the crosshair must rest on the " + what + ", at the subspace address it is known"
                        + " by, as the CLIENT's own world reports it — without this the use press is"
                        + " discarded before the block ever sees it. mouseOver=" + mouseOver,
                isOnBlock(mouseOver, blockSub, needle));
    }

    /**
     * One real use-key press aimed at an already-confirmed block opens its machine screen: awaited on
     * the client's own gui-opened record and returned as the open screen's class name.
     */
    private String openScreenByUse(int[] pos, String needle, String what) throws Exception {
        long mark = clientEvents().mark();
        pressUse();
        String opened = clientEvents().awaitMatching(mark, "client_gui_opened",
                reply -> Events.records(reply).size()
                        > Events.recordsWhere(reply, "gui", "none").size(),
                "opening a container screen (any gui other than none)", what + " must open on his"
                        + " use press with the crosshair confirmed on " + needle, GUI_BUDGET);
        String screen = screenOf(client().reportState());
        requireArranged("a screen must be open on the client after client_gui_opened: last="
                + opened + " screen=" + screen, !screen.isEmpty());
        return screen;
    }

    /** Escape on the open screen closes it — awaited on the client's own gui=none record. */
    private void closeScreenByEscape() throws Exception {
        long mark = clientEvents().mark();
        input().pressScreenKey(Keyboard.KEY_ESCAPE);
        clientEvents().awaitMatching(mark, "client_gui_opened",
                reply -> Events.recordsWhere(reply, "gui", "none").size() > 0,
                "the client closing its open screen on Escape",
                "his Escape press on the machine's screen must close it — with a screen open the"
                        + " world's use key never reaches a block", GUI_BUDGET);
        requireArranged("the client must report no open screen after closing it: "
                        + client().reportState(),
                screenOf(client().reportState()).isEmpty());
    }

    /**
     * Moves his 64-coal stack from its hotbar slot into the generator's slot 0 through two real
     * container clicks on the open screen: left click picks the stack up on the cursor, left click
     * on the machine slot puts it down on release. Slot numbers are found by each slot's own
     * {@code playerSlot} and {@code index} fields in reportSlots — never hard-coded.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(SLOT_CLICK_SETTLE_TICKS);",
            why = "between the pickup click and the placement click the server processes the window"
                    + " click packet — a fixed few client ticks between the two real clicks")
    private void fuelGeneratorThroughScreen(int coalHotbarSlot) throws Exception {
        JsonArray slots = client().reportSlots().getAsJsonArray("slots");
        requireArranged("the open generator screen must report its container slots: " + slots,
                slots != null && slots.size() > 1);
        int coalContainerSlot = -1, machineContainerSlot = -1, machineSlots = 0;
        for (int i = 0; i < slots.size(); i++) {
            JsonObject s = slots.get(i).getAsJsonObject();
            if (s.get("playerSlot").getAsBoolean()) {
                if (s.get("index").getAsInt() == coalHotbarSlot) {
                    coalContainerSlot = s.get("slot").getAsInt();
                }
            } else {
                machineSlots++;
                if (s.get("index").getAsInt() == 0) {
                    machineContainerSlot = s.get("slot").getAsInt();
                }
            }
        }
        requireArranged("the generator's one input slot and his coal's own slot must both be in the"
                        + " open container: slots=" + slots,
                machineSlots == 1 && coalContainerSlot >= 0 && machineContainerSlot >= 0);
        input().clickSlotAt(coalContainerSlot, LEFT_BUTTON);
        client().waitWorldTicks(SLOT_CLICK_SETTLE_TICKS);
        input().clickSlotAt(machineContainerSlot, LEFT_BUTTON);
        closeScreenByEscape();
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(SUBSPACE_SETTLE_TICKS);",
            why = "ship_spawned fires at the ship registry's addShip head — subspace blocks and the"
                    + " seat's flight-computer link are read after a fixed short settle, and the"
                    + " usability chain is awaited on ship_usable after it")
    private Reply resolveAssembledShip(int dim, String spawnedVsId) throws Exception {
        advanceServerAndClient(SUBSPACE_SETTLE_TICKS);
        Reply seat = read("stellurgytest vs find-seat " + dim + " id " + spawnedVsId).requireOk();
        requireArranged("the assembled ship must expose its pilot seat and the flight computer it"
                + " was linked to: " + seat, seat.bool("seatFound") && seat.has("afcX"));
        return seat;
    }

    /**
     * He leaves the seat on the dismount key: sneak held until the SERVER's dismount record answers
     * and the CLIENT's own dismount record answers, because "he is on his feet" has to be true where
     * he is rendered and not only on the side that received the key.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "input().holdKey(KEY_SNEAK);",
            why = "the sneak key held across the awaits is the dismount's whole input — the dismount"
                    + " records on both sides are the links that end it")
    private void standUpFromSeat(int dim) throws Exception {
        long standMark = serverEvents().markInstrumented();
        long standClientMark = clientEvents().mark();
        input().holdKey(KEY_SNEAK);
        try {
            serverEvents().await(standMark, "dismount",
                    "a seated pilot must be able to LEAVE his seat on the dismount key — the carrier"
                            + " retrieval is deck work, and a seat he cannot stand up from strands him",
                    USE_BUDGET * 5);
            clientEvents().await(standClientMark, "dismount",
                    "the client must APPLY the dismount the server recorded, or his own position is"
                            + " read where he is no longer rendered seated",
                    USE_BUDGET * 5);
        } finally {
            input().releaseKey(KEY_SNEAK);
        }
        JsonObject riding = client().reportRidingEntity();
        assertFalse("he must STAND off the mount on his client's own report after the dismount: "
                + riding, isRiding(riding));
    }

    // ---- pre-walk arrangement and small reads ------------------------------------------------

    private void placeBuild(int x, int y, int z, String id, int meta) throws Exception {
        arrange("stellurgytest place " + HOME + " " + x + " " + y + " " + z + " " + id + " " + meta)
                .requireOk();
    }

    private void fillBuild(int x1, int y1, int z1, int x2, int y2, int z2, String id, int meta)
            throws Exception {
        arrange("stellurgytest fill " + HOME + " " + x1 + " " + y1 + " " + z1 + " "
                + x2 + " " + y2 + " " + z2 + " " + id + " " + meta).requireOk();
    }

    private double[] toWorld(int dim, String vsId, double x, double y, double z) throws Exception {
        Reply mapped = read("stellurgytest vs to-world " + dim + " id " + vsId + " " + x + " " + y
                + " " + z);
        if (!mapped.ok() || !mapped.has("worldX")) {
            return null;
        }
        return new double[]{mapped.number("worldX"), mapped.number("worldY"), mapped.number("worldZ")};
    }

    private static boolean isOnBlock(JsonObject mouseOver, int[] sub, String needle) {
        return mouseOver != null
                && mouseOver.has("typeOfHit") && "BLOCK".equals(mouseOver.get("typeOfHit").getAsString())
                && mouseOver.has("blockX") && mouseOver.get("blockX").getAsInt() == sub[0]
                && mouseOver.has("blockY") && mouseOver.get("blockY").getAsInt() == sub[1]
                && mouseOver.has("blockZ") && mouseOver.get("blockZ").getAsInt() == sub[2]
                && mouseOver.has("block")
                && mouseOver.get("block").getAsString().toLowerCase(Locale.ROOT).contains(needle);
    }

    private static String elapsed(long since) {
        return "took " + ((System.currentTimeMillis() - since) / 1000L) + "s";
    }

    private Reply tailAnchorForCell(String cellKey) throws Exception {
        List<Reply> anchors = new ArrayList<>();
        StringBuilder trace = new StringBuilder();
        for (double along : new double[]{0.02d, 0.05d, 0.08d}) {
            for (int vertical : new int[]{20, 60, 120, -60, -120}) {
                Reply pose = read("stellurgytest machine comparator-tailpose " + cellKey
                        + " " + along + " " + vertical);
                trace.append(" a").append(along).append("/v").append(vertical).append(':')
                        .append(pose.boolOr("ok", false) ? "ok" : "err").append(';');
                if (pose.boolOr("ok", false)
                        && pose.boolOr("tailPresent", false) && pose.boolOr("magneticFieldPresent", false)) {
                    anchors.add(pose);
                }
            }
        }
        requireArranged("at least one magnetotail pose must answer ok with tail and field present to"
                + " anchor the tail geometry: " + trace, !anchors.isEmpty());
        return anchors.get(0);
    }

    private List<double[]> buildTailCandidateGrid(Reply anchor) {
        double noseM = anchor.number("noseM"), lengthM = anchor.number("lengthM");
        double[] tA = tailAxisDirection(anchor);
        double[] n1 = sheetNormalDir(tA);
        double[] n2 = norm3(cross3(tA, n1));
        double[] nMix = norm3(new double[]{n1[0] + 0.5d * n2[0], n1[1] + 0.5d * n2[1],
                n1[2] + 0.5d * n2[2]});
        List<double[]> candidates = new ArrayList<>();
        List<String> seenBlocks = new ArrayList<>();
        for (double alongFrac : new double[]{0.035d, 0.05d, 0.08d, 0.12d}) {
            for (long sBlocks : new long[]{8000L, -8000L, 20000L, -20000L, 50000L, -50000L}) {
                addTailCandidate(candidates, seenBlocks, anchor, tA, n1, noseM + alongFrac * lengthM,
                        sBlocks);
            }
        }
        for (double alongFrac : new double[]{0.05d, 0.08d}) {
            for (long sBlocks : new long[]{15000L, -15000L}) {
                addTailCandidate(candidates, seenBlocks, anchor, tA, nMix, noseM + alongFrac * lengthM,
                        sBlocks);
            }
        }
        requireArranged("the tail candidate grid must produce at least one block inside the cell",
                !candidates.isEmpty());
        return candidates;
    }
}
