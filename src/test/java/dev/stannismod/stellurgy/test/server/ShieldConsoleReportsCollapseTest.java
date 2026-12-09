package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * Network reports and ownership through native world ticks and Forge unload callbacks.
 * The console pulls its state each tick; the cable's independent cached report exposes the solver's
 * publication handoff. Placement input and client rendering are outside this group's scope.
 */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class ShieldConsoleReportsCollapseTest extends AbstractSharedServerTest {

    /** `SubsystemNetworkStatus.DISCONNECTED` — no source, or no sink, so nothing can flow. */
    private static final int DISCONNECTED = 1;

    private static final int DIM = 0;
    /** The row the network stands on, one above this scenario's own site. */
    private int y;

    /** INV-NET-03's scheduling joint: world time advances while every component completes once. */
    @Pins("INV-NET-03")
    @RedWitness(member = "SubsystemNetworkEvents#onWorldTick",
            at = "SubsystemNetworkManager.of(world).tick(world);", replacedBy = "",
            fails = "actual world ticks are handed to the component exactly once", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkEvents#onWorldTick",
            at = "SubsystemNetworkManager.of(world).tick(world);",
            replacedBy = "SubsystemNetworkManager.of(world).tick(world); SubsystemNetworkManager.of(world).tick(world);",
            fails = "actual world ticks are handed to the component exactly once", on = "2026-12-08")
    @Test public void dEveryWorldTickHandsTheComponentExactlyOneSolve() throws Exception {
        FixtureSite site = clearedSite(5, 2, "a real component observed over complete server frames");
        y = site.y + 1;
        place("libvulpes:creativePowerBattery", site.x, site.z);
        place("affs:shield_generator", site.x + 1, site.z);
        place("affs:shield_cable", site.x + 2, site.z);
        place("affs:field_generator", site.x + 3, site.z);
        dev.stannismod.stellurgy.test.Events events = networkEvents();
        long mark = events.mark();
        // One frame feeds/converts the battery's energy; the second must include productive work.
        int handle = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.SubsystemTickWindow openSpan "
                + DIM + " " + (site.x + 2) + " " + y + " " + site.z + " 2").requireOk().integer("returned");
        try {
            String record = events.awaitRecordWithField(mark, "subsystem_tick_span_returned", "handle", handle,
                    "complete server frames, including a dropped component handoff", 20);
            com.google.gson.JsonObject sample = new com.google.gson.JsonParser().parse(record).getAsJsonObject();
            System.out.println("NETWORK tick span " + sample);
            java.util.List<Long> worldTicks = new java.util.ArrayList<>(), solves = new java.util.ArrayList<>();
            boolean observedWorld = true, productive = false;
            for (com.google.gson.JsonElement element : sample.getAsJsonArray("frames")) {
                com.google.gson.JsonObject frame = element.getAsJsonObject();
                long elapsed = frame.get("worldAfter").getAsLong() - frame.get("worldBefore").getAsLong();
                observedWorld &= elapsed > 0;
                worldTicks.add(elapsed); solves.add(frame.get("completedSolves").getAsLong());
                for (com.google.gson.JsonElement completion : frame.getAsJsonArray("samples"))
                    productive |= completion.getAsJsonObject().get("delivered").getAsInt() > 0;
            }
            requireArranged("the native world advanced in each recorded frame: " + sample, observedWorld);
            assertEquals("actual world ticks are handed to the component exactly once: " + sample, worldTicks, solves);
            requireArranged("the same component must perform productive work in the recorded span: " + sample, productive);
        } finally {
            read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.SubsystemTickWindow close " + handle).requireOk();
        }
    }

    /**
     * Pins INV-NET-04 (a component with no source reports DISCONNECTED to controllers).
     */
    @Pins("INV-NET-04")
    @RedWitness(verdict = "stop reporting it as live", member = "TileEntityShieldConsole#applyNetworkState",
            at = "networkConnected = shieldState.isConnected();",
            replacedBy = "networkConnected = networkConnected || shieldState.isConnected();",
            fails = "a console whose network lost its last source must stop reporting it as live", on = "2026-10-18")
    @RedWitness(verdict = "the disconnected status", member = "TileEntityShieldConsole#applyNetworkState",
            at = "networkStatus = shieldState.getStatus();",
            replacedBy = "if (shieldState.isConnected()) { networkStatus = shieldState.getStatus(); }",
            fails = "and must report the disconnected status rather than the previous one", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), 2);",
            why = "two server ticks are the dose, not a wait: one for the battery to feed the generator and the"
                    + " generator to convert, one more for a solve to see it on offer. The network solves at"
                    + " the END of a server tick, after every tile, so these are real ticks, not forced solves.")
    public void aConsoleStopsReportingANetworkThatLostItsLastSource() throws Exception {
        FixtureSite site = clearedSite(2, 2, "a shield source, sink and console in a row");
        y = site.y + 1;
        int z = site.z;
        int source = site.x;
        int sink = source + 1;
        int console = source + 2;

        place("affs:shield_generator", source, z);
        place("affs:field_generator", sink, z);
        place("affs:shield_console", console, z);
        // A generator FED EVERY TICK, by a creative battery beside it (off the row, touching only the
        // generator). A one-off energy inject is not a working network for long: the generator takes
        // at most one tick's conversion per call, and the sink drains that in the same tick, so every
        // solve after it offers nothing and reports the DISCONNECTED status — the very status asserted
        // at the end, which is how a console that kept its previous status used to pass here.
        // Measured: `sourceAvailable:0, networkStatus:1` two ticks after such an inject.
        place("libvulpes:creativePowerBattery", source, z + 1);

        GameTicks.advance(client(), GameTicks.server(), 2);
        Reply working = consoleInfo(console, z);
        assertTrue("premise: with a source and a sink the console must report a live network: "
                + working, working.bool("networkConnected"));
        int previousStatus = working.integer("networkStatus");
        requireArranged("premise: the working network must report a status OTHER than disconnected,"
                + " or a console that kept it would pass the last verdict: " + working,
                previousStatus != DISCONNECTED);

        // Take the source away. The network can no longer move anything, and the console must say so.
        arrange("stellurgytest fill " + DIM + " " + source + " " + y + " " + z + " "
                + source + " " + y + " " + z + " minecraft:air").requireOk();
        act("stellurgytest shield tick " + DIM).requireOk();

        Reply collapsed = consoleInfo(console, z);
        assertFalse("a console whose network lost its last source must stop reporting it as live: "
                + collapsed, collapsed.bool("networkConnected"));
        assertEquals("and must report the disconnected status rather than the previous one ("
                + previousStatus + "): " + collapsed, DISCONNECTED, collapsed.integer("networkStatus"));
    }

    /**
     * The solver's energy interval and its handoff to a cable, driven by ordinary world ticks.
     * Does not exercise placement input or client rendering of the cable's report.
     */
    @Pins("INV-SHD-01")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#publishDisconnected",
            at = "state.setStatistics(false, SubsystemNetworkStatus.DISCONNECTED, anchor,",
            replacedBy = "state.setStatistics(true, SubsystemNetworkStatus.DISCONNECTED, anchor,",
            fails = "an endpoint-free solve is disconnected and moves no energy", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#publishDisconnected",
            at = "publish();", replacedBy = "",
            fails = "the cable receives this disconnected solve rather than retaining its live report", on = "2026-12-08")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int missing = 0; missing < 3; missing++)",
            why = "three fixed topology changes, each followed by a completed-solve link; no result controls the loop")
    @Test public void bMissingEndpointsStopFlowAndPublishTheCompletedSolve() throws Exception {
        FixtureSite site = clearedSite(5, 3, "a shield line with independently removable endpoints");
        y = site.y + 1;
        int z = site.z, source = site.x + 1, cable = site.x + 2, sink = site.x + 3;
        place("libvulpes:creativePowerBattery", site.x, z);
        place("affs:shield_generator", source, z);
        place("affs:shield_cable", cable, z);
        place("affs:field_generator", sink, z);
        for (int missing = 0; missing < 3; missing++) {
            supplyTwoNativeTicks();
            com.google.gson.JsonObject live = completedSolve(cable, z);
            System.out.println("NETWORK live " + live);
            com.google.gson.JsonObject liveBefore = live.getAsJsonObject("before"), liveAfter = live.getAsJsonObject("after");
            requireArranged("the same instrument must see actual source-to-sink energy delivery: " + live,
                    live.get("connected").getAsBoolean() && live.get("delivered").getAsInt() > 0
                            && liveBefore.get("sourceEnergy").getAsInt() > liveAfter.get("sourceEnergy").getAsInt()
                            && liveBefore.get("sinkEnergy").getAsInt() < liveAfter.get("sinkEnergy").getAsInt());
            if (missing != 1) place("minecraft:air", source, z);
            if (missing != 0) place("minecraft:air", sink, z);
            com.google.gson.JsonObject stopped = completedSolve(cable, z);
            System.out.println("NETWORK stopped " + stopped);
            com.google.gson.JsonObject before = stopped.getAsJsonObject("before"), after = stopped.getAsJsonObject("after");
            requireArranged("the next completed solve must contain the requested endpoint absence: " + stopped,
                    before.get("sources").getAsInt() == (missing == 1 ? 1 : 0)
                            && before.get("sinks").getAsInt() == (missing == 0 ? 1 : 0)
                            && before.get("unknownEndpoints").getAsInt() == 0
                            && (missing != 0 || before.get("sinkEnergy").getAsInt() > 0)
                            && (missing != 1 || before.get("sourceEnergy").getAsInt() > 0));
            assertTrue("an endpoint-free solve is disconnected and moves no energy: " + stopped,
                    !stopped.get("connected").getAsBoolean() && stopped.get("status").getAsInt() == DISCONNECTED
                            && stopped.get("delivered").getAsInt() == 0
                            && before.get("sourceEnergy").equals(after.get("sourceEnergy"))
                            && before.get("sinkEnergy").equals(after.get("sinkEnergy")));
            com.google.gson.JsonObject received = after.getAsJsonArray("cables").get(0).getAsJsonObject();
            assertTrue("the cable receives this disconnected solve rather than retaining its live report: " + stopped,
                    received.get("status").getAsString().equals("disconnected")
                            && received.get("delivered").equals(stopped.get("delivered"))
                            && received.get("sources").equals(after.get("sources"))
                            && received.get("sinks").equals(after.get("sinks")));
            if (missing != 1) place("affs:shield_generator", source, z);
            if (missing != 0) place("affs:field_generator", sink, z);
        }
    }

    /** Real Forge unload event to manager joint; the fast tier pins the domain-by-domain release law. */
    @Pins("INV-NET-06")
    @RedWitness(member = "SubsystemNetworkEvents#onWorldUnload",
            at = "SubsystemNetworkManager.of(world).releaseWorld(world);", replacedBy = "",
            fails = "the Forge unload dimension is the dimension removed from the live network tables", on = "2026-12-08")
    @Test public void cForgeUnloadReleasesTheSameWorldFromTheLiveManager() throws Exception {
        FixtureSite site = clearedSite(2, 2, "one cable in each of two real world instances");
        y = site.y + 1;
        int cable = site.x;
        place("affs:shield_cable", cable, site.z);
        completedSolve(cable, site.z);
        requireArranged("the unload target is a loaded world", arrange("stellurgytest dim load -1").bool("loaded"));
        String chunk = "-1 " + (cable >> 4) + " " + (site.z >> 4);
        arrange("stellurgytest chunk forceload " + chunk).requireOk();
        arrange("stellurgytest place -1 " + cable + " " + y + " " + site.z + " affs:shield_cable").requireOk();
        completedSolve(-1, cable, site.z);
        dev.stannismod.stellurgy.test.Events events = networkEvents();
        long mark = events.mark();
        int handle = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.NetworkWorldUnloadWindow open -1")
                .requireOk().integer("returned");
        try {
            arrange("stellurgytest chunk release " + chunk).requireOk();
            Reply queued = arrange("stellurgytest dim unload -1").requireOk();
            String record = events.awaitRecordWithField(mark, "subsystem_world_unload_returned", "handle", handle,
                    "the actual Forge unload callback returning, regardless of cleanup result", queued.integer("queueDelayTicks") + 20);
            com.google.gson.JsonObject sample = new com.google.gson.JsonParser().parse(record).getAsJsonObject();
            System.out.println("NETWORK unload " + sample);
            com.google.gson.JsonObject before = sample.getAsJsonObject("before"), after = sample.getAsJsonObject("after");
            int dimension = sample.get("eventDimension").getAsInt();
            boolean hadBoth = false, removedEventWorld = true, preservedOthers = true;
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> entry : before.entrySet()) {
                com.google.gson.JsonObject prior = entry.getValue().getAsJsonObject(), current = after.getAsJsonObject(entry.getKey());
                com.google.gson.JsonArray priorDims = prior.getAsJsonArray("dimensions"), currentDims = current.getAsJsonArray("dimensions");
                hadBoth |= priorDims.contains(new com.google.gson.JsonPrimitive(dimension))
                        && priorDims.contains(new com.google.gson.JsonPrimitive(DIM)) && prior.get("targetNodes").getAsInt() > 0;
                removedEventWorld &= !currentDims.contains(new com.google.gson.JsonPrimitive(dimension))
                        && current.get("targetNodes").getAsInt() == 0;
                for (com.google.gson.JsonElement priorDim : priorDims)
                    if (priorDim.getAsInt() != dimension) preservedOthers &= currentDims.contains(priorDim);
            }
            requireArranged("both real worlds must own solved state before the event: " + sample, hadBoth);
            assertTrue("the Forge unload dimension is the dimension removed from the live network tables: " + sample,
                    removedEventWorld && preservedOthers);
        } finally {
            arrange("stellurgytest chunk release " + chunk).requireOk();
            read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.NetworkWorldUnloadWindow close " + handle).requireOk();
        }
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), 2);",
            why = "two tick dose: the battery feeds FE and the generator converts it before a completed network solve; the live sample must show real transfer")
    private void supplyTwoNativeTicks() throws Exception {
        GameTicks.advance(client(), GameTicks.server(), 2);
    }

    private dev.stannismod.stellurgy.test.Events networkEvents() {
        return new dev.stannismod.stellurgy.test.Events(command -> read(command).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
    }

    private com.google.gson.JsonObject completedSolve(int x, int z) throws Exception { return completedSolve(DIM, x, z); }

    private com.google.gson.JsonObject completedSolve(int dimension, int x, int z) throws Exception {
        dev.stannismod.stellurgy.test.Events events = networkEvents();
        long mark = events.mark();
        int handle = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.SubsystemSolveWindow open "
                + dimension + " " + x + " " + y + " " + z).requireOk().integer("returned");
        try {
            String record = events.awaitRecordWithField(mark, "subsystem_solve_returned", "handle", handle,
                    "the selected component's next solve returning, regardless of connected status", 20);
            return new com.google.gson.JsonParser().parse(record).getAsJsonObject();
        } finally {
            read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.SubsystemSolveWindow close " + handle).requireOk();
        }
    }

    private void place(String block, int x, int z) throws Exception {
        Reply resp = arrange("stellurgytest place " + DIM + " " + x + " " + y + " " + z + " " + block).requireOk();
        assertTrue(block + " place failed: " + resp, resp.bool("placed"));
    }

    private Reply consoleInfo(int x, int z) throws Exception {
        return read("stellurgytest shield console-info " + DIM + " " + x + " " + y + " " + z);
    }
}
