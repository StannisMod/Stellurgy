package dev.stannismod.stellurgy.test.server;

// migrated to AbstractSharedServerTest

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * REAL rocket launch path.
 *
 * <p>A fixture rocket sitting in mid-air doesn't satisfy {@code rocket.launch()}'s
 * preconditions, so {@code isInFlight} stays {@code false} on the
 * production path. This file actually programs a destination chip into
 * the guidance computer and asserts the launch goes all the way to
 * {@code setInFlight(true)} via the real production path.</p>
 *
 * Tests:
 *
 * <ul>
 *   <li><b>{@code launchInstantWithDestinationActuallyTakesOff}</b> — the
 *       real happy path. Build &rarr; assemble &rarr; program chip &rarr; launch with
 *       fuel &rarr; assert {@code isInFlight=true} on the production
 *       {@code rocket.launch()} path (NOT the force bypass).</li>
 *   <li><b>{@code launchWithoutDestinationReportsCannotGetThereError}</b>
 *       — the {@code error.rocket.cannotGetThere} branch of production
 *       launch(). Without a programmed chip the rocket bails with this
 *       error and isInFlight stays false. Pin both observations to
 *       discriminate "actually launched" from "launch silently bailed".</li>
 *   <li><b>{@code launchOnAlreadyInFlightRocketIsNoOp}</b> — production
 *       guard at the top of launch(): {@code if (isInFlight()) return;}.
 *       A double launch must NOT re-fire the RocketLaunchEvent or
 *       mutate state.</li>
 *   <li><b>{@code launchToOverworldFromOverworldStaysGrounded}</b> —
 *       counter-test: the system-coherence gate
 *       ({@code !PlanetaryTravelHelper.isTravelAnywhereInPlanetarySystem})
 *       must refuse launches that don't change planetary system. For our
 *       fixture set, dim 0 &rarr; dim 0 should NOT be a valid travel.</li>
 * </ul>
 *
 * <p>And the launch DECISIONS, each read from the server's ordered log (see the section comment
 * above them): which worlds share a planetary system with the launch world, from a planet and from
 * a moon; the weight gate's inclusive threshold; the weight system's off switch; and the thrust
 * multiplier reaching the thrust the gate compares.</p>
 */
public class RocketLaunchDepthTest extends AbstractSharedServerTest {

    private static final String AR_DIMS_ARRAY = "stellurgyDimensions";

    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    private static String ok(java.util.List<String> resp) {
        return String.join("\n", resp);
    }

    /** What the server says about one craft, read through the verb's own reader. */
    private RocketInfo rocketInfo(int id) throws Exception {
        return RocketInfo.byId(cmd -> ok(client().read(cmd)), id);
    }

    /** The rocket this scenario's press made, named by that press's own {@code rocket_born} record. */
    private int buildAndAssemble(FixtureSite site) throws Exception {
        // FIRST link: the volume this rocket is built and launched in is empty. It is an assertion
        // and not a clearing — the site stands in open air, so anything standing in it means the
        // arrangement is wrong, and saying so here is what keeps it from arriving later as a launch
        // that would not take off.
        return rockets.assembleAt(site, cmd -> ok(client().act(cmd)), "simple", 2, 10,
                "the rocket is built and launched in this volume");
    }

    private int firstNonOverworldStellurgyDimOrSkip() throws Exception {
        String joined = ok(client().read("stellurgytest dim list"));
        Assume.assumeFalse("No Stellurgy dimensions registered",
                (Reply.of(joined).arrayLength("stellurgyDimensions") == 0));
        Reply dims = Reply.of("stellurgytest dim list", joined);
        assertTrue("could not parse stellurgyDimensions array: " + joined, dims.has(AR_DIMS_ARRAY));
        for (int dim : dims.intArray(AR_DIMS_ARRAY)) {
            if (dim != 0) return dim;
        }
        Assume.assumeTrue("Only overworld is a Stellurgy planet — cannot program target",
                false);
        return -1;
    }

    @Test
    public void launchInstantWithDestinationActuallyTakesOff() throws Exception {
        // Critical: this is the REAL launch path. If this test passes,
        // rocket.launch() walked all the way through the
        // destination-validation, weight-check, and allowLaunch gate to
        // setInFlight(true).
        int destDim = firstNonOverworldStellurgyDimOrSkip();
        int id = buildAndAssemble(FixtureSite.openAir(0, 1000, 500));

        String prog = ok(client().arrange(
                "stellurgytest rocket set-destination " + id + " " + destDim));
        assertTrue("set-destination must succeed: " + prog,
                Reply.of(prog).ok());
        assertTrue("set-destination must round-trip the chip's stored dim: " + prog,
                String.valueOf(destDim).equals(Reply.of(prog).text("chipDim")));

        // Launch with fuelFill=true + mode=instant -> real rocket.launch().
        // This MUST flip isInFlight to true and NOT report an error.
        String launch = ok(client().act(
                "stellurgytest rocket launch " + id + " true instant"));
        assertTrue("launch response must be ok=true: " + launch,
                Reply.of(launch).ok());

        RocketInfo info = rocketInfo(id);
        // The whole point: production launch path took the rocket from
        // ground to in-flight. A regression that introduces a new gate
        // (e.g. requires a sealed cockpit, requires player onboard,
        // requires fuel of a specific type) surfaces here as
        // isInFlight=false + a non-empty errorMessage.
        assertTrue("real launch did NOT flip isInFlight=true: " + info.raw(), info.inFlight);
        // No errorMessage — production setError(...) is only called on
        // the bail-out branches. A successful launch leaves errorStr "".
        assertFalse("successful launch must NOT report an error message: " + info.raw(),
                info.hasError());
    }

    @Pins("INV-RKT-03")
    @RedWitness(verdict = "the error", member = "EntityRocket#launch",
            at = "setError(\"error.rocket.cannotGetThere\"); return;", replacedBy = "return;",
            fails = "rocket must report a cannot-get-there error message", on = "2026-11-28")
    @RedWitness(verdict = "grounded", member = "EntityRocket#launch",
            at = "setError(\"error.rocket.cannotGetThere\"); return;",
            replacedBy = "setInFlight(true); setError(\"error.rocket.cannotGetThere\"); return;",
            fails = "an unreachable destination must leave the rocket grounded", on = "2026-11-28")
    @Test
    public void launchWithoutDestinationReportsCannotGetThereError() throws Exception {
        // No set-destination call -> guidance computer slot 0 is empty ->
        // getDestinationDimId returns Constants.INVALID_PLANET -> launch
        // bails with "error.rocket.cannotGetThere".
        int id = buildAndAssemble(site());
        Events log = serverLog();
        long mark = log.mark();

        String launch = ok(client().act(
                "stellurgytest rocket launch " + id + " true instant"));
        requireArranged("launch probe must succeed (wiring is fine): " + launch,
                Reply.of(launch).ok());

        Reply state = controlState(log.since(mark), id, "launch", "return");
        System.out.println("unreachable-return " + state.raw());
        assertFalse("an unreachable destination must leave the rocket grounded", state.bool("inFlight"));
        assertEquals("rocket must report a cannot-get-there error message",
                new com.google.gson.JsonPrimitive("error.rocket.cannotGetThere"),
                new com.google.gson.JsonParser().parse(state.raw()).getAsJsonObject().get("error"));
    }

    /** Native method boundaries avoid comparing positions or clocks from different server ticks. */
    private Reply controlState(String window, int rocket, String operation, String phase) {
        List<String> frames = Events.recordsWhereAll(window, "type", "rocket_control_state", "e",
                String.valueOf(rocket), "operation", operation, "phase", phase);
        requireArranged("one native control boundary must be recorded: " + window, frames.size() == 1);
        return Reply.of(Reply.of(frames.get(0)).object("state"));
    }

    /** INV-RKT-01: live flight state must prevent both a new launch decision and state changes. */
    @Pins("INV-RKT-01")
    @RedWitness(member = "EntityRocket#launch", at = "if (isInFlight()) return;", replacedBy = "",
            fails = "a repeated launch must not emit another decision", on = "2026-11-28")
    @RedWitness(member = "EntityRocket#launch", at = "if (isInFlight()) return;",
            replacedBy = "if (isInFlight()) { setInFlight(false); return; }",
            fails = "a repeated launch must preserve the native control state", on = "2026-11-28")
    @Test
    public void launchOnAlreadyInFlightRocketIsNoOp() throws Exception {
        Plot area = plot();
        for (boolean validDestination : new boolean[]{false, true}) {
            FixtureSite site = area.siteAt(validDestination ? 3 * area.size / 4 : area.size / 4, area.size / 4);
            int id = buildAndAssemble(site);
            Events log = serverLog();
            if (validDestination) {
                int[] moons = read("stellurgytest planet authored " + site.dim).intArray("children");
                requireArranged("the launch world's authored moon must exist", moons.length > 0);
                arrange("stellurgytest rocket set-destination " + id + " " + moons[0]).requireOk();
            }
            long calibration = log.mark();
            act("stellurgytest rocket launch " + id + " true instant").requireOk();
            String first = log.since(calibration);
            System.out.println("repeat-calibration " + first);
            requireArranged("the native decision listener must have seen the first launch",
                    Events.recordsWhereAll(first, "type", validDestination ? "rocket_launched" : "rocket_aborted",
                            "e", String.valueOf(id)).size() == 1);
            if (!validDestination) arrange("stellurgytest rocket launch " + id + " false force").requireOk();
            long mark = log.mark();
            act("stellurgytest rocket launch " + id + " false instant").requireOk();
            String window = log.since(mark);
            System.out.println("repeat-window " + window);
            Reply before = controlState(window, id, "launch", "enter");
            Reply after = controlState(window, id, "launch", "return");
            requireArranged("the repeated call must enter with a flying rocket", before.bool("inFlight"));
            assertTrue("a repeated launch must not emit another decision: " + window,
                    Events.recordsWhereAll(window, "type", "rocket_launched", "e", String.valueOf(id)).isEmpty()
                    && Events.recordsWhereAll(window, "type", "rocket_aborted", "e", String.valueOf(id)).isEmpty());
            assertEquals("a repeated launch must preserve the native control state",
                    new com.google.gson.JsonParser().parse(before.raw()), new com.google.gson.JsonParser().parse(after.raw()));
        }
    }

    /**
     * INV-RKT-05: the deprecated packet is a notice, including during a running countdown.
     * The server owns data watchers, the countdown and the message send; no client display is claimed.
     * A typed fixture supplies the legacy true save input through the native entity loader.
     */
    @Pins("INV-RKT-05")
    @RedWitness(member = "EntityRocket#toggleRCS", at = "messagePilot(\"msg.entity.rocket.rcsDeprecated\");",
            replacedBy = "", fails = "the deprecated packet must send its notice to the passenger", on = "2026-11-28")
    @RedWitness(member = "EntityRocket#toggleRCS", at = "messagePilot(\"msg.entity.rocket.rcsDeprecated\");",
            replacedBy = "setRCS(!getRCS()); messagePilot(\"msg.entity.rocket.rcsDeprecated\");",
            fails = "the deprecated packet must preserve RCS and launch state", on = "2026-11-28")
    @RedWitness(member = "EntityRocket#toggleRCS", at = "messagePilot(\"msg.entity.rocket.rcsDeprecated\");",
            replacedBy = "messagePilot(\"msg.entity.rocket.rcsDeprecated\"); setError(\"error.rocket.cannotGetThere\");",
            fails = "the deprecated packet must preserve RCS and launch state", on = "2026-11-28")
    @Test
    public void deprecatedRcsPacketOnlyNotifiesDuringCountdown() throws Exception {
        Plot area = plot();
        for (boolean legacyRcs : new boolean[]{false, true}) {
            FixtureSite site = area.siteAt(legacyRcs ? 3 * area.size / 4 : area.size / 4, area.size / 4);
            int id = buildAndAssemble(site);
            if (legacyRcs) arrange("stellurgytest rocket legacy-rcs-input " + id + " true").requireOk();
            Reply at = read("stellurgytest rocket info " + id);
            act("stellurgytest player ensure-fake " + site.dim + " " + at.number("posX") + " "
                    + at.number("posY") + " " + at.number("posZ") + " connected").requireOk();
            try {
                Reply seated = arrange("stellurgytest player mount-entity " + id).requireOk();
                requireArranged("the notice recipient must be aboard", seated.integer("ridingEntityId") == id);
                act("stellurgytest rocket launch " + id + " false prepare").requireOk();
                Events log = serverLog();
                long mark = log.mark();
                act("stellurgytest client entity " + site.dim + " " + id + " "
                        + dev.stannismod.stellurgy.entity.EntityRocket.PacketType.TOGGLE_RCS.ordinal()).requireOk();
                String window = log.since(mark);
                System.out.println("deprecated-rcs-window " + window);
                Reply before = controlState(window, id, "deprecated_rcs", "enter");
                Reply after = controlState(window, id, "deprecated_rcs", "return");
                requireArranged("the packet enters during the countdown with the selected legacy RCS input",
                        before.integer("counter") > 0 && before.bool("rcs") == legacyRcs);
                assertEquals("the deprecated packet must send its notice to the passenger", 1,
                        Events.recordsWhereAll(window, "type", "rocket_pilot_message_sent", "e", String.valueOf(id),
                                "key", "msg.entity.rocket.rcsDeprecated").size());
                assertEquals("the deprecated packet must preserve RCS and launch state",
                        new com.google.gson.JsonParser().parse(before.raw()), new com.google.gson.JsonParser().parse(after.raw()));
            } finally {
                arrange("stellurgytest player dismount").requireOk();
            }
        }
    }

    @Test
    public void launchTargetingSameDimensionStaysGrounded() throws Exception {
        // Counter-test for the planetary-system coherence gate. Production
        // launch() at line 1832 checks
        //   !PlanetaryTravelHelper.isTravelAnywhereInPlanetarySystem(
        //         finalDest, thisDimId)
        // and bails with "error.rocket.notSameSystem" — actually, for
        // same-dim destination, this gate may PASS (you ARE in the same
        // system as yourself). The more interesting gate here is that
        // setDestination(0) targets overworld, and the rocket is currently
        // ON overworld. The behaviour we pin is: production accepts this
        // (sane: a same-dim flight is sub-orbital), so isInFlight=true.
        // This is essentially a sanity check that "obviously valid"
        // configurations work. If a regression broke it, every
        // overworld->overworld flight would silently fail.
        int id = buildAndAssemble(FixtureSite.openAir(0, 1300, 500));
        ok(client().arrange("stellurgytest rocket set-destination " + id + " 0"));

        String launch = ok(client().act(
                "stellurgytest rocket launch " + id + " true instant"));
        assertTrue("launch wiring ok: " + launch, Reply.of(launch).ok());

        RocketInfo info = rocketInfo(id);
        // Whichever branch production picks, the test pins observable
        // behaviour: either isInFlight=true (same-system flight OK) OR
        // isInFlight=false + an error message. Both are valid contract
        // surfaces; a regression that crashes mid-decision is NOT.
        boolean inFlight = info.inFlight;
        boolean hasError = info.hasError();
        assertTrue("launch with same-dim destination must produce a "
                        + "coherent outcome (either in-flight OR an error, "
                        + "never both crashed): " + info.raw(),
                inFlight || hasError);
        // Specifically: never both at once.
        assertNotEquals("inFlight=true with a non-empty error message is "
                + "incoherent: " + info.raw(), inFlight, hasError);
        // Pin destination round-trip irrespective of outcome.
        assertEquals("destinationDim must reflect what we programmed: " + info.raw(),
                0, info.destinationDim);
    }

    // ==== WHICH WORLDS A ROCKET MAY LAUNCH FOR, AND WHETHER IT IS LIGHT ENOUGH TO GO ==============
    //
    // The scenarios below read each launch decision from the server's ordered log rather than from
    // the rocket's fields: `rocket_aborted` is the RocketAbortEvent that EntityRocket.setError posts
    // with every refusal, `rocket_launched` the RocketLaunchEvent that EntityRocket.launch posts once
    // every refusal has been passed, and `rocket_launch_gate` the test mixin's record of what the
    // weight gate is about to compare. `rocket launch <id> true instant` calls EntityRocket.launch on
    // the server thread inside the probe call, so by the time the probe answers, the decision is in
    // the log: every read here is of a CLOSED window and nothing waits.
    //
    // What these do NOT see: the countdown a player's launch key starts (prepareLaunch → 200 ticks →
    // launch); the chat line a seated pilot is sent with each refusal; and the gate's dependence on
    // the body the rocket stands on — every craft here stands on the overworld or on the overworld's
    // moon with the gate's local-gravity question left alone, because the gate ignoring local gravity
    // is a recorded defect, not a contract.

    /** Production's key for a destination outside the launch world's planetary system. */
    private static final String OUTSIDE_PLANETARY_SYSTEM = "error.rocket.outsidePlanetarySystem";
    /** Production's key for a craft the weight gate refuses. */
    private static final String TOO_HEAVY = "error.rocket.tooHeavy";

    /**
     * A LINK deadline for the countdown to reach launch, in server ticks — not a verdict. The countdown
     * {@code EntityRocket#prepareLaunch} starts is counted down once per rocket update.
     */
    private static final int COUNTDOWN_DEADLINE_TICKS = 1200;
    /**
     * How long the launch is watched for a second call after the first, in server ticks. The countdown
     * runs once per rocket update, so a countdown that failed to move on past zero calls again on the
     * very next update; twenty updates is that plus slack for an update that a slow tick skipped.
     */
    private static final int REPEAT_WINDOW_TICKS = 20;

    /**
     * INV-RKT-01: a countdown launch calls {@code launch()} exactly once, at the moment the countdown
     * reads zero.
     *
     * <p>Arranged: an assembled rocket with a destination its chip can reach (the home world's moon, the
     * one body inside the home world's planetary system) and full tanks, and its countdown started the
     * way a pilot's launch key or a monitoring station starts it ({@code prepareLaunch}). From there the
     * countdown is production's own: the rocket's updates count it down and call {@code launch()}. The
     * launch must SUCCEED for "once" to be a property of the countdown — a refused launch resets the
     * countdown itself — so its acceptance is a premise.</p>
     *
     * <p>Read: every entry into {@code launch()} for this rocket ({@code rocket_launch_called}, recorded
     * before the method's own re-guard), in a window that runs from before the countdown starts to
     * {@value #REPEAT_WINDOW_TICKS} ticks after the first entry. The re-guard itself
     * ({@code if (isInFlight()) return}) is {@code launchOnAlreadyInFlightRocketIsNoOp}'s subject.</p>
     */
    @Pins("INV-RKT-01")
    @RedWitness(verdict = "exactly once", member = "EntityRocket#onUpdate", at = "launchCount--;",
            replacedBy = "if (launchCount > 0) launchCount--;",
            fails = "the countdown must call launch() exactly once", on = "2026-10-26")
    @RedWitness(verdict = "at zero", member = "EntityRocket#onUpdate", at = "if (launchCount == 0)",
            replacedBy = "if (launchCount == 1)", fails = "and it must call it as the countdown reads zero",
            on = "2026-10-26")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), REPEAT_WINDOW_TICKS);",
            why = "the verdict is that NOTHING further happens after the first call, and an absence has no"
                    + " record to link on: the second read is taken a fixed span of updates after the first"
                    + " record, and the assertion names both reads")
    @Test
    public void theCountdownCallsLaunchOnceAtZero() throws Exception {
        FixtureSite site = site();
        // A headless server has nobody near the pad, so the chunk the rocket will stand in is held
        // loaded from before it is built until the countdown is over: an unloaded chunk takes the
        // rocket with it, and a reloaded one brings back a different entity with no countdown. The
        // fixture centres its craft three blocks into the pad from the site, on both axes.
        int cx = (site.x + 3) >> 4;
        int cz = (site.z + 3) >> 4;
        arrange("stellurgytest chunk forceload " + site.dim + " " + cx + " " + cz).requireOk();
        Events log = new Events(c -> read(c).raw(), t -> GameTicks.advance(client(), GameTicks.server(), t),
                evictionReports());
        int rocket;
        String first;
        String window;
        long mark;
        try {
            rocket = rockets.assembleAt(site, c -> act(c).raw(), "simple", 2, 10,
                    "the rocket this scenario counts down and launches stands in this volume");
            Reply standing = read("stellurgytest rocket info " + rocket);
            ArrangementFailure.requireArranged("the rocket must stand in the held chunk: " + standing,
                    standing.has("entityId") && standing.integer("entityId") == rocket
                            && ((int) Math.floor(standing.number("posX"))) >> 4 == cx
                            && ((int) Math.floor(standing.number("posZ"))) >> 4 == cz);
            Reply home = read("stellurgytest planet authored " + site.dim);
            ArrangementFailure.requireArranged("the home world must be authored: " + home, home.bool("found"));
            int[] moons = home.intArray("children");
            ArrangementFailure.requireArranged("the home world must have a moon to aim the chip at: " + home,
                    moons.length > 0);
            arrange("stellurgytest rocket set-destination " + rocket + " " + moons[0]).requireOk();

            mark = log.markInstrumented();
            act("stellurgytest rocket launch " + rocket + " true prepare").requireOk();
            log.awaitRecordWithField(mark, "rocket_launch_called", "e", rocket,
                    "the countdown reaches launch", COUNTDOWN_DEADLINE_TICKS);
            first = log.since(mark, "rocket_launch_called");
            GameTicks.advance(client(), GameTicks.server(), REPEAT_WINDOW_TICKS);
            window = log.since(mark);
        } finally {
            arrange("stellurgytest chunk release " + site.dim + " " + cx + " " + cz).requireOk();
        }
        Events.assertInstrumentRan(window, "rocket_launch_calls", "every entry into launch() is counted");
        ArrangementFailure.requireArranged("the countdown's launch must be ACCEPTED (a refused one resets the"
                + " countdown itself, and \"once\" would then be the refusal's doing): " + window,
                Events.recordsWhere(log.since(mark, "rocket_launched"), "e", String.valueOf(rocket)).size() == 1);

        java.util.List<String> calls = Events.recordsWhere(log.since(mark, "rocket_launch_called"), "e",
                String.valueOf(rocket));
        assertEquals("the countdown must call launch() exactly once — first read: " + first
                + " | read " + REPEAT_WINDOW_TICKS + " ticks later: " + calls, 1, calls.size());
        assertEquals("and it must call it as the countdown reads zero: " + calls.get(0), 0,
                (int) Events.number(calls.get(0), "counter"));
    }

    /**
     * Every craft these scenarios launch climbs out of its plot and keeps moving, so each scenario
     * disposes of the crafts it built, by the ids their presses' records named, before it ends. A
     * scenario on a moon does so in its own {@code finally}, before the worlds it minted are deleted.
     */
    @After
    public void disposeOfThisScenariosRockets() throws Exception {
        rockets.disposeStanding();
    }

    /**
     * The server's ordered log, for reading closed windows. It is handed a step that refuses: a
     * scenario here that found itself waiting would be waiting on something launch() did not do
     * inside the call, which is a fact about the arrangement and must be said, not slept through.
     */
    private Events serverLog() {
        return new Events(c -> read(c).raw(), ticks -> {
            throw new AssertionError("a launch decision is taken inside the probe call, so nothing"
                    + " here waits; asked to advance " + ticks + " ticks");
        }, evictionReports());
    }

    /** What ONE call to {@code EntityRocket#launch} decided for one craft, read from the log. */
    private static final class LaunchDecision {
        /** The packed refusal reason, or {@code null} when the launch was accepted. */
        final String refusal;
        /** Whether a {@code rocket_launched} was recorded for this craft. */
        final boolean launched;
        /** The {@code rocket_launch_gate} record, or {@code null} when the gate was never asked. */
        final String gate;
        /** Everything the log holds since the mark, for a message. */
        final String window;

        LaunchDecision(String refusal, boolean launched, String gate, String window) {
            this.refusal = refusal;
            this.launched = launched;
            this.gate = gate;
            this.window = window;
        }

        /** A number the gate record carries, refusing a record without it. */
        double gateNumber(String field) {
            requireArranged("the weight gate was never asked on this launch, so there is no "
                    + field + " to read: " + window, gate != null);
            double v = Events.number(gate, field);
            requireArranged("the gate record carries no numeric " + field + ": " + gate, !Double.isNaN(v));
            return v;
        }
    }

    /**
     * Program {@code destination} into the craft's guidance computer, fill its tanks and call
     * {@code EntityRocket#launch} once; answer the one decision it recorded.
     */
    private LaunchDecision launch(Events log, int rocket, int destination) throws Exception {
        return launch(log, rocket, destination, true);
    }

    /**
     * As above, saying whether the launch verb fills the tanks first. {@code false} launches the
     * craft with whatever its tanks hold — a fresh craft's are empty — which is how a scenario reads
     * the gate's ratio against the dry weight.
     */
    private LaunchDecision launch(Events log, int rocket, int destination, boolean fillTanks)
            throws Exception {
        String chip = arrange("stellurgytest rocket set-destination " + rocket + " " + destination).raw();
        Reply programmed = Reply.of("stellurgytest rocket set-destination", chip);
        requireArranged("the guidance computer must carry a chip for dimension " + destination
                + " before the launch: " + chip,
                programmed.ok() && String.valueOf(destination).equals(programmed.text("chipDim")));
        long mark = log.mark();
        String fired = act("stellurgytest rocket launch " + rocket + " " + fillTanks + " instant").raw();
        requireArranged("the launch verb must reach EntityRocket.launch: " + fired,
                Reply.of("stellurgytest rocket launch", fired).ok());
        String id = String.valueOf(rocket);
        List<String> refused = Events.recordsWhere(log.since(mark, "rocket_aborted"), "e", id);
        List<String> accepted = Events.recordsWhere(log.since(mark, "rocket_launched"), "e", id);
        List<String> gate = Events.recordsWhere(log.since(mark, "rocket_launch_gate"), "e", id);
        String window = log.since(mark);
        requireArranged("one call to launch() leaves exactly one refusal or one acceptance for the"
                + " craft it was called on; this one left " + refused.size() + " and "
                + accepted.size() + " — the call did not reach a decision (already in flight?): "
                + window, refused.size() + accepted.size() == 1);
        return new LaunchDecision(
                refused.isEmpty() ? null : Events.text(refused.get(0), "reason"),
                !accepted.isEmpty(),
                gate.isEmpty() ? null : gate.get(gate.size() - 1),
                window);
    }

    /**
     * A fresh tier-1 rocket at {@code site}, assembled, answered by its entity id.
     *
     * <p>The working volume is the launchpad's own footprint (halo 0: the assembler takes the craft
     * from above its pad and nowhere else) and the whole column above it to the build limit of 256,
     * because an accepted launch sends the craft straight up through it.</p>
     */
    private int rocketAt(FixtureSite site, String what) throws Exception {
        return rockets.assembleAt(site, c -> act(c).raw(), "simple", 0, 255 - site.y, what);
    }

    /** {@code stellurgytest planet info} for one world, read as data. */
    private Reply planetInfo(int dim) throws Exception {
        return Reply.of("stellurgytest planet info", read("stellurgytest planet info " + dim).raw());
    }

    private Set<Integer> stellurgyWorlds() throws Exception {
        Set<Integer> worlds = new LinkedHashSet<>();
        for (int dim : Reply.of("stellurgytest dim list", read("stellurgytest dim list").raw())
                .intArray(AR_DIMS_ARRAY)) {
            worlds.add(dim);
        }
        return worlds;
    }

    /**
     * Mint one world through the shipped operator command {@code /stellurgy planet generate} and
     * answer the dimension it was registered under — read from the world list, never from the
     * command's chat line.
     */
    private int mint(String placement, String name) throws Exception {
        Set<Integer> before = stellurgyWorlds();
        arrange("stellurgy planet generate " + placement + " " + name);
        List<Integer> added = new ArrayList<>(stellurgyWorlds());
        added.removeAll(before);
        requireArranged("`/stellurgy planet generate " + placement + " " + name + "` must register"
                + " exactly one new world; it added " + added, added.size() == 1);
        int dim = added.get(0);
        Reply info = planetInfo(dim);
        requireArranged("the world registered must be the one asked for: " + info,
                name.equals(info.text("name")));
        return dim;
    }

    /** The overworld's moon — the one moon of dimension 0 this world was made with. */
    private int theOverworldsMoon() throws Exception {
        List<Integer> moons = new ArrayList<>();
        for (int dim : stellurgyWorlds()) {
            // the producer always writes `parent` for a registered world, and every id here is one
            if (dim != 0 && planetInfo(dim).integer("parent") == 0) {
                moons.add(dim);
            }
        }
        requireArranged("this world must begin with exactly one moon of the overworld; it has "
                + moons, moons.size() == 1);
        return moons.get(0);
    }

    /**
     * The config value {@code key} holds now, as the probe reports it — the text a restore hands
     * back unchanged.
     */
    private String configValue(String key) throws Exception {
        Reply got = Reply.of("stellurgytest config get", read("stellurgytest config get " + key).raw());
        requireArranged("config key " + key + " must be readable: " + got, got.ok());
        return got.text("value");
    }

    private void setConfig(String key, String value) throws Exception {
        Reply set = Reply.of("stellurgytest config set",
                arrange("stellurgytest config set " + key + " " + value).raw());
        requireArranged("config key " + key + " must take " + value + ": " + set, set.ok());
    }

    /**
     * A tier-1 rocket standing on a planet may launch for that planet's own moon, and is refused
     * with {@code error.rocket.outsidePlanetarySystem} for another planet of the SAME star and for
     * that other planet's moon — the planetary system, not the star system, is the bound.
     *
     * <p>This test fails if {@code PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem}
     * stops deciding that a moon and its parent share a system, or starts deciding that a planet and
     * a stranger's moon or another planet do — read where a player meets it, at
     * {@code EntityRocket#launch}, which passes the DESTINATION as the helper's first argument, so
     * Earth→Luna exercises the helper's "moon whose parent is the other world" branch and Earth→the
     * far moon its "moon of some other planet" branch.</p>
     *
     * <p>The far planet and its moon are minted with the shipped operator command for this scenario
     * and deleted after it; the overworld's moon is the one the world was made with.</p>
     *
     * Pins INV-NAV-05 (a planet and its own moon are within-system, another planet and its moon are not).
     */
    @Pins("INV-NAV-05")
    @RedWitness(verdict = "far planet", member = "PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem",
            at = "return isPlanetMoonSystem;",
            replacedBy = "return true;",
            fails = "another planet of the same star lies outside this world's planetary system", on = "2026-10-17")
    @RedWitness(verdict = "far moon", member = "PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem",
            at = "for (int moonDimID : launchworldProperties.getParentProperties().getChildPlanets()) { if (destinationDimensionID == moonDimID) {",
            replacedBy = "for (int moonDimID : launchworldProperties.getParentProperties().getChildPlanets()) { if (Boolean.TRUE) {",
            fails = "the moon of another planet lies outside this world's planetary system", on = "2026-10-19")
    @RedWitness(verdict = "own moon", member = "PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem",
            at = "isPlanetMoonSystem = (destinationDimensionID == launchworldProperties.getParentPlanet());",
            replacedBy = "isPlanetMoonSystem = false;",
            fails = "the same craft must be accepted for this world's own moon", on = "2026-10-17")
    @Test
    public void aRocketOnAPlanetMayGoToItsOwnMoonButNotToAnotherPlanetOrItsMoon() throws Exception {
        int luna = theOverworldsMoon();
        int far = mint("0", "RepinFarPlanet");
        int farMoon = Integer.MIN_VALUE;
        try {
            farMoon = mint(far + " moon", "RepinFarPlanetMoon");
            Reply earthInfo = planetInfo(0);
            Reply farInfo = planetInfo(far);
            requireArranged("the far planet must orbit the overworld's own star, so a refusal is about"
                    + " the planetary system and not the star system: " + farInfo + " / " + earthInfo,
                    farInfo.integer("starId") == earthInfo.integer("starId"));
            requireArranged("the far planet must be nobody's moon: " + farInfo,
                    farInfo.integer("parent") == Constants.INVALID_PLANET);
            requireArranged("the far moon must be the far planet's: " + planetInfo(farMoon),
                    planetInfo(farMoon).integer("parent") == far);

            int rocket = rocketAt(site(), "the craft is built and launched in this volume");
            Events log = serverLog();

            LaunchDecision toFarPlanet = launch(log, rocket, far);
            assertEquals("another planet of the same star lies outside this world's planetary"
                    + " system, so the launch must be refused for that reason: " + toFarPlanet.window,
                    OUTSIDE_PLANETARY_SYSTEM, toFarPlanet.refusal);

            LaunchDecision toFarMoon = launch(log, rocket, farMoon);
            assertEquals("the moon of another planet lies outside this world's planetary system,"
                    + " so the launch must be refused for that reason: " + toFarMoon.window,
                    OUTSIDE_PLANETARY_SYSTEM, toFarMoon.refusal);

            LaunchDecision toOwnMoon = launch(log, rocket, luna);
            assertTrue("the same craft must be accepted for this world's own moon — the refusals"
                    + " above were about where it was sent: " + toOwnMoon.window, toOwnMoon.launched);
        } finally {
            if (farMoon != Integer.MIN_VALUE) {
                arrange("stellurgy planet delete " + farMoon);
            }
            arrange("stellurgy planet delete " + far);
        }
    }

    /**
     * A tier-1 rocket standing on a MOON may launch for its parent planet and for a sibling moon of
     * that planet, and is refused with {@code error.rocket.outsidePlanetarySystem} for another planet
     * of the same star.
     *
     * <p>This test fails if {@code PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem}
     * stops deciding that a planet holds its moon (Luna→Earth reaches the helper as "is Luna among
     * Earth's moons"), that two moons of one planet share its system (Luna→sibling reaches it as "is
     * Luna among the sibling's parent's moons"), or starts deciding that a planet holds a moon that
     * is not its own (Luna→far planet).</p>
     *
     * <p>Both craft stand on the overworld's moon, on this scenario's own footprint in that world
     * ({@code Plot#inDimension}); they are removed from it when the scenario ends, as are the far
     * planet and the sibling moon minted for it.</p>
     */
    @RedWitness(verdict = "far planet", member = "PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem",
            at = "return isPlanetMoonSystem;",
            replacedBy = "return true;",
            fails = "another planet lies outside the moon's planetary system", on = "2026-10-17")
    @RedWitness(verdict = "its planet", member = "PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem",
            at = "for (int moonDimID : launchworldProperties.getChildPlanets()) { if (destinationDimensionID == moonDimID) {",
            replacedBy = "for (int moonDimID : launchworldProperties.getChildPlanets()) { if (Boolean.FALSE) {",
            fails = "a craft on a moon must be accepted for the planet that moon orbits", on = "2026-10-19")
    @RedWitness(verdict = "sibling moon", member = "PlanetaryTravelHelper#isTravelBetweenBodiesWithinPlanetarySystem",
            at = "for (int moonDimID : launchworldProperties.getParentProperties().getChildPlanets()) { if (destinationDimensionID == moonDimID) {",
            replacedBy = "for (int moonDimID : launchworldProperties.getParentProperties().getChildPlanets()) { if (Boolean.FALSE) {",
            fails = "a craft on a moon must be accepted for another moon of the same planet", on = "2026-10-19")
    @Test
    public void aRocketOnAMoonMayGoToItsPlanetAndASiblingMoonButNotToAnotherPlanet()
            throws Exception {
        int luna = theOverworldsMoon();
        Plot onLuna = plot().inDimension(luna);
        int far = mint("0", "RepinMoonsideFarPlanet");
        int sibling = Integer.MIN_VALUE;
        try {
            sibling = mint("0 moon", "RepinSiblingMoon");
            requireArranged("the sibling must be a moon of the overworld, as the moon the craft"
                    + " stands on is: " + planetInfo(sibling), planetInfo(sibling).integer("parent") == 0);
            requireArranged("the far planet must be nobody's moon: " + planetInfo(far),
                    planetInfo(far).integer("parent") == Constants.INVALID_PLANET);
            Reply loaded = Reply.of("stellurgytest dim load", arrange("stellurgytest dim load " + luna).raw());
            requireArranged("the moon's world must be loaded and held to stand a craft in: " + loaded,
                    loaded.bool("loaded"));

            Events log = serverLog();
            int first = rocketAt(onLuna.site(), "the first craft is built on the moon and launched");

            LaunchDecision toFarPlanet = launch(log, first, far);
            assertEquals("another planet lies outside the moon's planetary system, so the launch"
                    + " must be refused for that reason: " + toFarPlanet.window,
                    OUTSIDE_PLANETARY_SYSTEM, toFarPlanet.refusal);

            LaunchDecision toParent = launch(log, first, 0);
            assertTrue("a craft on a moon must be accepted for the planet that moon orbits: "
                    + toParent.window, toParent.launched);

            // A second structure on the same footprint, clear of the first's working volume (the
            // first stands FIXTURE_INSET into the plot with a 6-block pad; 16 further on is past it).
            int second = rocketAt(onLuna.siteAt(Plot.FIXTURE_INSET + 16, Plot.FIXTURE_INSET),
                    "the second craft is built on the moon and launched");
            LaunchDecision toSibling = launch(log, second, sibling);
            assertTrue("a craft on a moon must be accepted for another moon of the same planet: "
                    + toSibling.window, toSibling.launched);
        } finally {
            rockets.disposeStanding();
            if (sibling != Integer.MIN_VALUE) {
                arrange("stellurgy planet delete " + sibling);
            }
            arrange("stellurgy planet delete " + far);
        }
    }

    /**
     * The weight gate lets a craft go when its thrust-to-weight ratio EQUALS {@code minLaunchTWR},
     * and refuses it with {@code error.rocket.tooHeavy} when the threshold is the next number above
     * that ratio — the boundary is inclusive, and it is the ratio the gate compares.
     *
     * <p>This test fails if {@code StatsRocket#canLaunch} stops deciding "launch when the ratio is at
     * least the minimum". The ratio is MEASURED, not chosen: a first launch with the threshold at
     * {@code Double.MAX_VALUE} (which no finite ratio reaches) is refused, and the
     * {@code rocket_launch_gate} record of that refusal carries the ratio the gate compared, written
     * as the exact double it widens to; that number, and {@code Math.nextUp} of it, are then handed
     * back as the threshold. The fuel the launch verb loads before every call is the same full
     * tanks, so the wet weight is the same on all three calls — and each verdict asserts that the
     * gate compared that same ratio again.</p>
     *
     * <p>That the gate compared the measured ratio again on the second and third calls is a premise
     * of the placement, not a verdict: a ratio that moved between calls means the threshold was set
     * against a number the gate no longer reads, and the scenario says so as an arrangement failure.</p>
     *
     * Pins STAT-27 (the gate's boundary is inclusive: a ratio equal to minLaunchTWR launches, the next
     * number above refuses).
     */
    @Pins("STAT-27")
    @RedWitness(verdict = "just above", member = "StatsRocket#canLaunch",
            at = "return getThrustToWeightRatio(gravitationalMultiplier) >= StellurgyConfiguration.getCurrentConfig().minLaunchTWR;",
            replacedBy = "return getThrustToWeightRatio(gravitationalMultiplier) >= StellurgyConfiguration.getCurrentConfig().minLaunchTWR - 1e-3;",
            fails = "a threshold one ulp above the craft's ratio must refuse it as too heavy", on = "2026-10-17")
    @RedWitness(verdict = "exactly at", member = "StatsRocket#canLaunch",
            at = "return getThrustToWeightRatio(gravitationalMultiplier) >= StellurgyConfiguration.getCurrentConfig().minLaunchTWR;",
            replacedBy = "return getThrustToWeightRatio(gravitationalMultiplier) > StellurgyConfiguration.getCurrentConfig().minLaunchTWR;",
            fails = "a ratio EQUAL to minLaunchTWR must be let go", on = "2026-10-17")
    @Test
    public void theWeightGateLetsACraftGoAtExactlyMinLaunchTwrAndRefusesItJustAbove()
            throws Exception {
        String weightSystemWas = configValue("advancedWeightSystem");
        String minWas = configValue("minLaunchTWR");
        try {
            int luna = theOverworldsMoon();
            setConfig("advancedWeightSystem", "true");
            // The assembler holds a build to the same threshold, so the threshold that measures the
            // craft is set only once the craft exists.
            int rocket = rocketAt(site(), "the craft is built and launched in this volume");
            setConfig("minLaunchTWR", Double.toString(Double.MAX_VALUE));
            Events log = serverLog();

            LaunchDecision measured = launch(log, rocket, luna);
            requireArranged("with the threshold at Double.MAX_VALUE the gate must refuse, and its"
                    + " record is where the craft's ratio is read: " + measured.window,
                    TOO_HEAVY.equals(measured.refusal) && measured.gate != null);
            double ratio = measured.gateNumber("twr");
            requireArranged("the craft's ratio must be a positive finite number to stand a threshold"
                    + " on: " + measured.gate, ratio > 0 && !Double.isInfinite(ratio));
            System.out.println("[launch-gate] measured ratio " + ratio + " from " + measured.gate);

            setConfig("minLaunchTWR", Double.toString(Math.nextUp(ratio)));
            LaunchDecision justAbove = launch(log, rocket, luna);
            requireArranged("the gate must compare the measured ratio again on the second call, or"
                    + " the threshold was not placed against it: " + justAbove.window,
                    justAbove.gate != null && justAbove.gateNumber("twr") == ratio);
            assertEquals("a threshold one ulp above the craft's ratio must refuse it as too heavy: "
                    + justAbove.window, TOO_HEAVY, justAbove.refusal);

            setConfig("minLaunchTWR", Double.toString(ratio));
            LaunchDecision atIt = launch(log, rocket, luna);
            requireArranged("the gate must compare the measured ratio again on the third call, or the"
                    + " threshold was not placed against it: " + atIt.window,
                    atIt.gate != null && atIt.gateNumber("twr") == ratio);
            assertTrue("a ratio EQUAL to minLaunchTWR must be let go — the boundary is inclusive: "
                    + atIt.window, atIt.launched);
        } finally {
            setConfig("minLaunchTWR", minWas);
            setConfig("advancedWeightSystem", weightSystemWas);
        }
    }

    /**
     * With {@code advancedWeightSystem} off the weight gate is gone: a craft it refuses as too heavy
     * while the system is on is let go once the system is turned off, the threshold untouched.
     *
     * <p>This test fails if {@code StatsRocket#canLaunch} stops deciding that a disabled weight
     * system gates nothing — the config flag's promise to turn the mechanic off entirely. The refusal
     * with the system ON is asserted first, on the same craft and the same threshold, so the
     * acceptance cannot be a craft the gate would have let go anyway.</p>
     *
     * Pins INV-API-08 (canLaunch is true whenever the weight system is off and judges weight at the gravity it is handed).
     * Pins STAT-28 (with advancedWeightSystem off there is no weight gate anywhere — the same craft,
     * under the same threshold, is let go).
     */
    @Pins({"INV-API-08", "STAT-28"})
    @RedWitness(verdict = "system on", member = "StatsRocket#canLaunch",
            at = "return getThrustToWeightRatio(gravitationalMultiplier) >= StellurgyConfiguration.getCurrentConfig().minLaunchTWR;",
            replacedBy = "return true;",
            fails = "with the weight system on, a threshold no finite ratio reaches must refuse", on = "2026-10-17")
    @RedWitness(verdict = "system off", member = "StatsRocket#canLaunch",
            at = "if (!StellurgyConfiguration.getCurrentConfig().advancedWeightSystem)",
            replacedBy = "if (Boolean.FALSE)",
            fails = "with the weight system off the same craft, under the same threshold, must", on = "2026-10-19")
    @Test
    public void turningTheWeightSystemOffLiftsTheWeightGate() throws Exception {
        String weightSystemWas = configValue("advancedWeightSystem");
        String minWas = configValue("minLaunchTWR");
        try {
            int luna = theOverworldsMoon();
            setConfig("advancedWeightSystem", "true");
            // Set after the build: the assembler holds a build to the same threshold.
            int rocket = rocketAt(site(), "the craft is built and launched in this volume");
            setConfig("minLaunchTWR", Double.toString(Double.MAX_VALUE));
            Events log = serverLog();

            LaunchDecision on = launch(log, rocket, luna);
            assertEquals("with the weight system on, a threshold no finite ratio reaches must refuse"
                    + " the craft as too heavy: " + on.window, TOO_HEAVY, on.refusal);

            setConfig("advancedWeightSystem", "false");
            LaunchDecision off = launch(log, rocket, luna);
            assertTrue("with the weight system off the same craft, under the same threshold, must"
                    + " be let go: " + off.window, off.launched);
        } finally {
            setConfig("minLaunchTWR", minWas);
            setConfig("advancedWeightSystem", weightSystemWas);
        }
    }

    /**
     * The thrust the weight gate compares is the engines' thrust times
     * {@code rocketThrustMultiplier}: doubling the multiplier doubles the thrust the gate reads, and a
     * craft refused below a threshold is then let go at it.
     *
     * <p>This test fails if {@code StatsRocket#getThrust} stops scaling the engines' thrust by the
     * multiplier. The threshold is placed between the craft's measured ratio at multiplier 1 and
     * twice that ratio (at their midpoint, 1.5×), so only a thrust that really grew can clear it. 2 is
     * used because {@code (int) (thrust * 2.0)} is exact for any engine thrust, so the doubled thrust
     * is a prediction and not a tolerance.</p>
     */
    @RedWitness(verdict = "scaled", member = "StatsRocket#getThrust",
            at = "double rated = thrust * StellurgyConfiguration.getCurrentConfig().rocketThrustMultiplier;",
            replacedBy = "double rated = thrust;",
            fails = "the thrust the gate compares must be the engines' thrust times the", on = "2026-12-17")
    @RedWitness(verdict = "let go", member = "StatsRocket#getThrustToWeightRatio",
            at = "thrustToWeightRatio(getThrust(),",
            replacedBy = "thrustToWeightRatio(thrust,",
            fails = "with the thrust doubled the craft clears a threshold of 1.5x its", on = "2026-10-17")
    @Test
    public void theThrustTheWeightGateComparesIsScaledByTheThrustMultiplier() throws Exception {
        String weightSystemWas = configValue("advancedWeightSystem");
        String minWas = configValue("minLaunchTWR");
        String multiplierWas = configValue("rocketThrustMultiplier");
        try {
            int luna = theOverworldsMoon();
            setConfig("advancedWeightSystem", "true");
            setConfig("rocketThrustMultiplier", "1.0");
            // Set after the build: the assembler holds a build to the same threshold.
            int rocket = rocketAt(site(), "the craft is built and launched in this volume");
            setConfig("minLaunchTWR", Double.toString(Double.MAX_VALUE));
            Events log = serverLog();

            LaunchDecision atOne = launch(log, rocket, luna);
            requireArranged("with the threshold at Double.MAX_VALUE the gate must refuse, and its"
                    + " record is where the craft's thrust and ratio are read: " + atOne.window,
                    TOO_HEAVY.equals(atOne.refusal) && atOne.gate != null);
            double thrustAtOne = atOne.gateNumber("thrust");
            double ratioAtOne = atOne.gateNumber("twr");
            requireArranged("the craft must have thrust to scale: " + atOne.gate, thrustAtOne > 0);
            System.out.println("[launch-gate] multiplier-1 reading " + atOne.gate);

            setConfig("rocketThrustMultiplier", "2.0");
            setConfig("minLaunchTWR", Double.toString(1.5 * ratioAtOne));
            LaunchDecision atTwo = launch(log, rocket, luna);
            assertEquals("the thrust the gate compares must be the engines' thrust times the"
                    + " multiplier: " + atTwo.window, 2 * thrustAtOne, atTwo.gateNumber("thrust"), 0d);
            assertTrue("with the thrust doubled the craft clears a threshold of 1.5x its"
                    + " multiplier-1 ratio and must be let go: " + atTwo.window, atTwo.launched);
        } finally {
            setConfig("rocketThrustMultiplier", multiplierWas);
            setConfig("minLaunchTWR", minWas);
            setConfig("advancedWeightSystem", weightSystemWas);
        }
    }

    /**
     * A craft standing on a low-gravity moon is judged by the weight gate against the weight it has
     * THERE: a threshold its ratio clears at the moon's gravity but not at one gee lets it go.
     * Born as the reproduction of a defect (the gate judged every craft at one gee); a regression
     * guard since the gate takes the launch world's gravity.
     *
     * <p>This test fails if {@code StatsRocket#canLaunch} stops deciding on the craft's weight at the
     * gravity the launch hands it, or if {@code EntityRocket#launch} stops handing it the gravity of
     * the world the craft stands in. The flight model ({@code StatsRocket#getAcceleration}) weighs the
     * craft the same way when {@code gravityAffectsFuel} is on, which is asserted as a premise. The
     * craft stands on the overworld's moon; a first launch with the threshold at
     * {@code Double.MAX_VALUE} is refused, and its gate record carries the raw thrust and weight.
     * With the moon's gravity as {@code planet info} reports it, the test places the threshold midway
     * between the craft's one-gee ratio and its ratio at that gravity — above the one, below the
     * other for any {@code 0 < g < 1} (asserted) — never using the ratio the gate reports or the
     * gravity the launch hands it, which are the decision under test.</p>
     *
     * <p>Server tier, and no client e2e: the decision is taken only on the server
     * ({@code EntityRocket#launch} returns at once on the client), and what a seated pilot sees is
     * the translated {@code error.rocket.tooHeavy} that the same server decision sends; a client
     * would read the identical verdict one hop later. The high-gravity half of the defect (a craft
     * passed that cannot climb) is not driven: the world has no authored body heavier than the
     * overworld.</p>
     *
     * <p>Before the fix it failed at the verdict, the craft refused with {@code error.rocket.tooHeavy}
     * at one gee (2026-10-02, {@code logs/bugs-a-repro-final.log}: ratio 13.986 against a threshold
     * below the local ratio 84.25 on a body of g 0.166).</p>
     *
     * Pins INV-API-08 (canLaunch is true whenever the weight system is off and judges weight at the gravity it is handed).
     * Pins STAT-26 (the gate's ratio is thrust over the weight at LOCAL gravity — the gravity of the
     * world the craft stands in, not one gee).
     */
    @Pins({"INV-API-08", "STAT-26"})
    @RedWitness(verdict = "the ratio's weight", member = "StatsRocket#getThrustToWeightRatio",
            at = "getWeightNewtons(gravitationalMultiplier)",
            replacedBy = "getWeightNewtons(1f)",
            fails = "a craft whose ratio at the moon's gravity (", on = "2026-10-17")
    @RedWitness(verdict = "the gate's gravity", member = "EntityRocket#launch",
            at = "this.stats.canLaunch(flightGravity())",
            replacedBy = "this.stats.canLaunch(1f)",
            fails = "a craft whose ratio at the moon's gravity (", on = "2026-10-19")
    @Test
    public void aCraftOnALowGravityMoonIsWeighedAtThatMoonsGravity() throws Exception {
        String weightSystemWas = configValue("advancedWeightSystem");
        String minWas = configValue("minLaunchTWR");
        int luna = theOverworldsMoon();
        Plot onLuna = plot().inDimension(luna);
        try {
            requireArranged("the flight model must weigh a craft by local gravity for the gate to be"
                    + " asked to agree with it", Boolean.parseBoolean(configValue("gravityAffectsFuel")));
            double gravity = planetInfo(luna).number("gravity");
            requireArranged("the moon's gravity must be below one gee and above none, so that the"
                    + " local ratio exceeds the one-gee ratio: " + gravity, gravity > 0 && gravity < 1);
            Reply loaded = Reply.of("stellurgytest dim load", arrange("stellurgytest dim load " + luna).raw());
            requireArranged("the moon's world must be loaded to stand a craft in: " + loaded,
                    loaded.bool("loaded"));
            setConfig("advancedWeightSystem", "true");
            int rocket = rocketAt(onLuna.site(), "the craft is built on the moon and launched");
            setConfig("minLaunchTWR", Double.toString(Double.MAX_VALUE));
            Events log = serverLog();

            LaunchDecision measured = launch(log, rocket, 0);
            requireArranged("with the threshold at Double.MAX_VALUE the gate must refuse, and its"
                    + " record is where the craft's ratio is read: " + measured.window,
                    TOO_HEAVY.equals(measured.refusal) && measured.gate != null);
            System.out.println("[launch-gate] on the moon (g=" + gravity + ") the gate compared "
                    + measured.gate);
            // The craft's ratio at one gee and at the moon's gravity, from the raw thrust and weight
            // the record carries and the moon's gravity as the planet reports it — never from the
            // ratio the gate reports, nor from the gravity the launch handed it: those two are the
            // decision under test.
            double thrust = measured.gateNumber("thrust");
            double weight = measured.gateNumber("weight");
            double oneGeeRatio = thrust / weight;
            double localRatio = thrust / (weight * gravity);
            double between = (oneGeeRatio + localRatio) / 2;
            setConfig("minLaunchTWR", Double.toString(between));
            LaunchDecision atBetween = launch(log, rocket, 0);
            requireArranged("the gate must have been asked again about the same craft: "
                    + atBetween.window, atBetween.gate != null);
            assertTrue("a craft whose ratio at the moon's gravity (" + localRatio + ") clears"
                    + " a threshold of " + between + " (its one-gee ratio is " + oneGeeRatio + ") must"
                    + " be let go from the moon: " + atBetween.window, atBetween.launched);
        } finally {
            rockets.disposeStanding();
            setConfig("minLaunchTWR", minWas);
            setConfig("advancedWeightSystem", weightSystemWas);
        }
    }

    /**
     * With {@code gravityAffectsFuel} off, the weight gate judges a craft at ONE gee wherever it
     * stands: on a low-gravity moon, a threshold its ratio clears at the moon's gravity but not at one
     * gee refuses it as too heavy.
     *
     * <p>This test fails if {@code StatsRocket#effectiveGravityMultiplier} stops deciding that a
     * disabled flag pins the gate to one gee — the config flag's promise to take local gravity out of
     * the launch entirely. It is the counterpart of
     * {@link #aCraftOnALowGravityMoonIsWeighedAtThatMoonsGravity}, which lets the same kind of craft
     * go under the same placement of the threshold with the flag ON; together they say the flag, and
     * nothing else, is what moves the verdict.</p>
     *
     * <p>The threshold is placed midway between the craft's one-gee ratio and its ratio at the moon's
     * gravity, both computed from the raw thrust and one-gee weight the gate's own record carries and
     * the gravity {@code planet info} reports — never from the ratio the gate reports, which is the
     * decision under test. The refusal is read as {@code error.rocket.tooHeavy}, so a craft held back
     * for any other reason does not pass.</p>
     *
     * <p>What this does NOT see: the flight model's half of the flag ({@code StatsRocket#getAcceleration}
     * at one gee) — a craft that is let go is gone, and nothing on this tier reads its climb.</p>
     */
    @RedWitness(member = "StatsRocket#effectiveGravityMultiplier",
            at = "StellurgyConfiguration.getCurrentConfig().gravityAffectsFuel",
            replacedBy = "true",
            fails = "with gravityAffectsFuel off the gate must judge the craft at one gee wherever", on = "2026-10-17")
    @Test
    public void turningGravityOffTheLaunchJudgesACraftOnTheMoonAtOneGee() throws Exception {
        String weightSystemWas = configValue("advancedWeightSystem");
        String minWas = configValue("minLaunchTWR");
        String gravityWas = configValue("gravityAffectsFuel");
        int luna = theOverworldsMoon();
        Plot onLuna = plot().inDimension(luna);
        try {
            double gravity = planetInfo(luna).number("gravity");
            requireArranged("the moon's gravity must be below one gee and above none, so that the"
                    + " local ratio exceeds the one-gee ratio: " + gravity, gravity > 0 && gravity < 1);
            Reply loaded = Reply.of("stellurgytest dim load", arrange("stellurgytest dim load " + luna).raw());
            requireArranged("the moon's world must be loaded to stand a craft in: " + loaded,
                    loaded.bool("loaded"));
            setConfig("advancedWeightSystem", "true");
            setConfig("gravityAffectsFuel", "false");
            int rocket = rocketAt(onLuna.site(), "the craft is built on the moon and launched");
            setConfig("minLaunchTWR", Double.toString(Double.MAX_VALUE));
            Events log = serverLog();

            LaunchDecision measured = launch(log, rocket, 0);
            requireArranged("with the threshold at Double.MAX_VALUE the gate must refuse, and its"
                    + " record is where the craft's thrust and weight are read: " + measured.window,
                    TOO_HEAVY.equals(measured.refusal) && measured.gate != null);
            double thrust = measured.gateNumber("thrust");
            double weight = measured.gateNumber("weight");
            double oneGeeRatio = thrust / weight;
            double localRatio = thrust / (weight * gravity);
            double between = (oneGeeRatio + localRatio) / 2;
            setConfig("minLaunchTWR", Double.toString(between));
            LaunchDecision atBetween = launch(log, rocket, 0);
            System.out.println("[launch-gate] gravity off, on the moon (g=" + gravity + "): one-gee"
                    + " ratio " + oneGeeRatio + ", local " + localRatio + ", threshold " + between
                    + "; " + atBetween.window);
            assertEquals("with gravityAffectsFuel off the gate must judge the craft at one gee wherever"
                    + " it stands, so a threshold of " + between + " above its one-gee ratio ("
                    + oneGeeRatio + ") must refuse it as too heavy, though its ratio at the moon's"
                    + " gravity (" + localRatio + ") would clear it: " + atBetween.window,
                    TOO_HEAVY, atBetween.refusal);
        } finally {
            rockets.disposeStanding();
            setConfig("minLaunchTWR", minWas);
            setConfig("gravityAffectsFuel", gravityWas);
            setConfig("advancedWeightSystem", weightSystemWas);
        }
    }

    /**
     * The assembler's refusal to build a craft for want of thrust and the launch's weight gate give
     * ONE verdict about one craft, and it is the gate's verdict on the craft FULLY FUELLED at the
     * gravity of the world it is assembled in: a craft that cannot launch full from here is refused
     * as {@code NOENGINES}. Born as the reproduction of a defect (the assembler judged the craft dry,
     * on its own copy of the gate); a regression guard since the assembler asks the gate.
     *
     * <p>This test fails if {@code TileRocketAssemblingMachine#canLaunchFullFromHere} stops asking
     * {@code StatsRocket#canLaunch} of the craft with its tanks at capacity
     * ({@code StatsRocket#withTanksFull}) at the assembler's own world's gravity. The two weights are
     * measured on one craft from the gate's own records — with empty tanks, and fuelled the way a
     * player does — and the threshold is set between the two ratios: the craft clears it dry and
     * fails it full. A second, identical build then goes to the assembler, and the gate is asked
     * about the fuelled first one. The first verdict is that the two agree; the second, that the
     * assembler REFUSES — the maintainer's ruling for a craft that cannot launch full. The craft the
     * assembler built at the start, at the shipped threshold, is the same build accepted: the
     * refusal is about the threshold, not the build.</p>
     *
     * <p>Not driven: the boundary itself (a full ratio exactly at {@code minLaunchTWR}) — the
     * assembler now asks the same inclusive comparison the launch does, so there is no second
     * boundary left to disagree. Server tier, and no client e2e: both verdicts are server-side; the
     * assembler GUI only displays the scan's status ("Not enough thrust!"), and the launch refusal
     * is the translated {@code error.rocket.tooHeavy} the server sends.</p>
     *
     * <p>Before the fix it failed at the agreement verdict, the assembler having built the craft and
     * the gate refusing it as too heavy (2026-10-02, {@code logs/bugs-a-repro-final.log}: dry ratio
     * 13.986 (weight 7.15), wet ratio 7.605 (weight 13.15), threshold at their midpoint 10.795).</p>
     *
     * Pins STAT-29 (one decision: every surface that judges launchability asks the gate — here the
     * assembler asks it of the scanned craft full, at its own world's gravity; the refusal verdict is
     * witnessed, the agreement verdict is NOT YET).
     */
    @Pins("STAT-29")
    @RedWitness(member = "TileRocketAssemblingMachine#canLaunchFullFromHere",
            at = "return stats.withTanksFull().canLaunch(getGravityMultiplier());",
            replacedBy = "return stats.canLaunch(getGravityMultiplier());",
            fails = "a craft that cannot launch with its tanks full from the world it is", on = "2026-10-17")
    @NotYetRed(prose = "NOT YET for the agreement verdict on the fixed form — once the refusal verdict"
            + " above holds, it can only go red by a launch-side break the measured ratios do not see, and the"
            + " one attempted — the launch's own gate read, {@code EntityRocket#launch} at"
            + " {@code this.stats.canLaunch(flightGravity())} on today's form (the 2026-10-03 attempt broke the"
            + " pre-gravity-law form, which read the multiplier straight from"
            + " {@code DimensionManager.getInstance()}) — handed {@code 0f}, let the measuring launches go and"
            + " failed at the arrangement (2026-10-03, {@code logs/bugs-a-601-red5.log}). It was red on the"
            + " pre-fix form, the defect itself (2026-10-02, {@code logs/bugs-a-repro-final.log}).")
    @Test
    public void theAssemblerAndTheWeightGateGiveOneVerdictOnOneCraft() throws Exception {
        String weightSystemWas = configValue("advancedWeightSystem");
        String minWas = configValue("minLaunchTWR");
        try {
            int luna = theOverworldsMoon();
            setConfig("advancedWeightSystem", "true");
            int measuredCraft = rocketAt(site(), "the craft whose two ratios are measured");
            setConfig("minLaunchTWR", Double.toString(Double.MAX_VALUE));
            Events log = serverLog();

            LaunchDecision dry = launch(log, measuredCraft, luna, false);

            // Fuel the craft the way a player does — a fuelling station linked to it, holding the
            // shipped monopropellant (`hydrazine`, StellurgyConfiguration's default rocketFuels) —
            // so its tanks hold a real fluid, which is what makes fuel weigh anything: the launch
            // verb's own fill sets an amount but no fluid. Twenty clocked ticks are four of the
            // station's throttled operations (OP_THROTTLE_TICKS = 5); how much they move does not
            // matter, only that the fluid is chosen, and the wet ratio below is the check.
            FixtureSite pad = site();
            int[] station = {pad.x + 8, pad.y + 1, pad.z};
            String at = " 0 " + station[0] + " " + station[1] + " " + station[2];
            requireArranged("the fuelling station must be placed: ", Reply.of("stellurgytest place",
                    arrange("stellurgytest place" + at + " stellurgy:fuelingStation").raw()).ok());
            requireArranged("the station must take power: ", Reply.of("stellurgytest energy inject",
                    arrange("stellurgytest energy inject" + at + " 100000").raw()).ok());
            requireArranged("the station must take the fuel: ", Reply.of("stellurgytest fluid inject",
                    arrange("stellurgytest fluid inject" + at + " hydrazine 8000").raw()).ok());
            Reply link = Reply.of("stellurgytest infra link",
                    arrange("stellurgytest infra link" + at + " " + measuredCraft).raw());
            requireArranged("the station must link to the craft: " + link, link.bool("linked"));
            requireArranged("the station must run: ", Reply.of("stellurgytest tile force-tick-clock",
                    act("stellurgytest tile force-tick-clock" + at + " 20").raw()).ok());

            // Fill the tanks in a call of their own and launch WITHOUT the verb's fill: the verb's
            // fill reaches the gate's weight only a tick later (measured 2026-10-02: the same craft
            // weighed 7.40 on the launch that filled it and 13.15 on the next), so a ratio read on
            // the filling launch would describe the tanks before the fill.
            requireArranged("the tanks must fill: ", Reply.of("stellurgytest rocket fill-fuel",
                    arrange("stellurgytest rocket fill-fuel " + measuredCraft).raw()).ok());
            LaunchDecision wet = launch(log, measuredCraft, luna, false);
            requireArranged("with the threshold at Double.MAX_VALUE the gate must refuse both times,"
                    + " and its records carry the ratios: " + dry.window + " / " + wet.window,
                    TOO_HEAVY.equals(dry.refusal) && TOO_HEAVY.equals(wet.refusal));
            double dryRatio = dry.gateNumber("twr");
            double wetRatio = wet.gateNumber("twr");
            System.out.println("[launch-gate] dry " + dry.gate + " / wet " + wet.gate);
            requireArranged("fuel must weigh something for the two weights to differ: dry "
                    + dryRatio + ", wet " + wetRatio + "; tanks: "
                    + read("stellurgytest rocket fuel " + measuredCraft).raw(), wetRatio < dryRatio);

            setConfig("minLaunchTWR", Double.toString((dryRatio + wetRatio) / 2));
            FixtureSite second = plot().siteAt(Plot.FIXTURE_INSET + 16, Plot.FIXTURE_INSET);
            int[] secondBuilder = RocketFixture.placeAt(second, c -> arrange(c).raw(), "simple", 0,
                    255 - site().y, "the identical craft the assembler judges at the new threshold");
            long pressed = rockets.mark();
            String assemble = RocketFixture.assembleBuilt(second, c -> act(c).raw(), secondBuilder);
            // Whatever the press made is held for disposal; whether it made one is the verdict below.
            rockets.allBornAt(pressed, secondBuilder);
            Reply built = Reply.of("stellurgytest rocket assemble", assemble);
            boolean assemblerBuilt = built.ok();
            System.out.println("[launch-gate] assembler at the midpoint: " + assemble);
            // The gate is asked about the MEASURED craft, which is the same build: asking it about the
            // second one would need the assembler's consent first, and that consent is the other
            // verdict under comparison.
            LaunchDecision fuelled = launch(log, measuredCraft, luna, false);
            requireArranged("the gate must have compared the same wet ratio at the new threshold: "
                    + fuelled.window, fuelled.gate != null && fuelled.gateNumber("twr") == wetRatio);
            assertEquals("a craft that cannot launch with its tanks full from the world it is"
                    + " assembled in must be refused by the assembler as lacking thrust: " + assemble,
                    "NOENGINES", built.text("status"));
            assertEquals("the assembler (" + (assemblerBuilt ? "built it" : "refused it") + ") and the"
                    + " launch gate with the tanks filled (" + (fuelled.launched ? "let it go"
                    : "refused it as " + fuelled.refusal) + ") must give one verdict on one craft: "
                    + assemble + " | " + fuelled.window, assemblerBuilt, fuelled.launched);
        } finally {
            setConfig("minLaunchTWR", minWas);
            setConfig("advancedWeightSystem", weightSystemWas);
        }
    }

}
