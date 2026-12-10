package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.junit.AbstractOwnBootClientTest;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * Client backend candidate-read availability, including a genuinely empty initial world.
 * The pristine loaded-craft registry is asserted before assembly, so a shared boot cannot supply
 * this state by ordering or deleting another scenario's craft. A native client is necessary for
 * its actual woven WorldClient ship manager; a fake world would fail at a different boundary.
 * Mechanics only: a probe arranges one real craft, and a declared input faults the backend read.
 */
@OwnBoot(reason = OwnBoot.Reason.PRISTINE_REGISTRY)
public class ClientCraftCandidateReadTest extends AbstractOwnBootClientTest {
    /** A constant: the test-only reader's class name. */
    private static final String WINDOW = "dev.stannismod.stellurgy.test.trace.CraftCandidateReadWindow";

    @Pins("INV-VSI-20")
    @Regions(of = "INV-VSI-20", value = {"known empty", "known nonempty", "unavailable", "partial read", "recovery", "world replacement"})
    @RedWitness(verdict = "unavailable is not known-empty", member = "VSBridge#loadedShipWorldBoundsIfAvailable",
            at = "return java.util.Optional.empty();",
            replacedBy = "return java.util.Optional.of(java.util.Collections.<String, AxisAlignedBB>emptyMap());",
            fails = "an unavailable candidate read must not impersonate a known empty world", on = "2026-12-08")
    @RedWitness(verdict = "degradation is reported", member = "VSBridge#loadedShipWorldBoundsIfAvailable",
            at = "reportSuppressed(world, \"loadedShipWorldBounds\", failure);", replacedBy = "",
            fails = "candidate-read degradation must be reported once per cause and world", on = "2026-12-08")
    @RedWitness(verdict = "repeated degradation is reported once", member = "VSBridge#reportSuppressed",
            at = "return;", replacedBy = "",
            fails = "candidate-read degradation must be reported once per cause and world", on = "2026-12-08")
    @RedWitness(verdict = "healthy reads recover", member = "VSBridge#loadedShipWorldBoundsIfAvailable",
            at = "return java.util.Optional.of(out);",
            replacedBy = "return dev.stannismod.stellurgy.world.WorldRuntime.of(world, SuppressedReports.class, SuppressedReports::new).causes.stream().anyMatch(cause -> cause.startsWith(\"loadedShipWorldBounds|\")) ? java.util.Optional.empty() : java.util.Optional.of(out);",
            fails = "a later healthy candidate read must recover normally", on = "2026-12-08")
    @RedWitness(verdict = "partial enumeration is unavailable", member = "VSBridge#loadedShipWorldBoundsIfAvailable",
            at = "return java.util.Optional.empty();",
            replacedBy = "return out.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(out);",
            fails = "a partial candidate enumeration must stay unavailable", on = "2026-12-08")
    @RedWitness(verdict = "distinct failure sites are reported", member = "VSBridge#reportSuppressed",
            at = "String key = operation + \"|\" + t.getClass().getName() + \"|\" + site;",
            replacedBy = "String key = operation;",
            fails = "distinct candidate-read failure sites must each be reported once", on = "2026-12-08")
    @RedWitness(verdict = "replacement worlds report independently", member = "VSBridge#reportSuppressed",
            at = "dev.stannismod.stellurgy.world.WorldRuntime.of(world, SuppressedReports.class,",
            replacedBy = "dev.stannismod.stellurgy.world.WorldRuntime.of(((java.util.function.Supplier<World>) () -> { try { return (World) Class.forName(\"dev.stannismod.stellurgy.test.trace.CraftCandidateReadWindow\").getMethod(\"worldForScopeCounterfactual\").invoke(null); } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); } }).get(), SuppressedReports.class,",
            fails = "a replacement client world must report its own first candidate-read failure", on = "2026-12-08")
    @Test
    public void aFailedCandidateReadIsUnknownAndReportedWhileEmptyAndRecoveredReadsStayKnown() throws Exception {
        Events.Step clock = GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks);
        EvictionReports evictions = new EvictionReports();
        ServerCommands commands = ServerCommands.through(serverClient());
        Events client = ClientEvents.of(bot(), clock, evictions);
        Events server = new Events(command -> commands.read(command).raw(), clock, evictions);
        // Ten live-world seconds on both clocks is the arrangement's packet-delivery budget.
        int linkTicks = 10 * 20;
        String ship = null;
        ClientWindow window = ClientWindow.open(bot(), WINDOW);
        try {
            Reply empty = snapshot(client, window);
            requireArranged("the actual fresh backend must have no loaded craft: " + empty, empty.bool("backendEmpty"));
            assertTrue("a successful empty candidate read must stay known: " + empty,
                    empty.bool("available") && empty.bool("empty"));
            commands.arrange("gamemode creative @a");
            FixtureSite plot = Plot.forScenario(1, getClass().getSimpleName(), 0, Plot.Lane.DEFAULT).site();
            long serverMark = server.markInstrumented(), clientMark = client.mark();
            ShipAssembly assembly = ShipAssembly.at(plot, command -> commands.arrange(command).raw(), command -> commands.act(command).raw(),
                    server, "with-pilot-deck", 2, 12, "a real craft for the nonempty candidate-read region");
            ship = ShipIdentity.nameFromAssembly(assembly.reply);
            requireArranged("the assembly must make a craft: " + assembly, assembly.madeNoRocket());
            ShipBirth birth = ShipBirth.ofPress(server, serverMark, 0, assembly.builderPos, assembly.reply,
                    linkTicks, "the backend-read subject");
            ship = birth.physicsId;
            birth.awaitUsable(command -> commands.read(command).raw(), server, linkTicks);
            commands.arrange("tp @a " + (plot.x + 0.5) + " " + (plot.y + 6) + " " + (plot.z + 0.5));
            client.awaitRecordWithFields(clientMark, "ship_loaded", "the named craft must load on the client",
                    linkTicks, "vsShip", ship, "remote", "true");
            Reply healthy = snapshot(client, window);
            requireArranged("the backend must really contain a loaded craft: " + healthy, !healthy.bool("backendEmpty"));
            assertTrue("a successful nonempty candidate read must stay known: " + healthy,
                    healthy.bool("available") && !healthy.bool("empty"));
            window.call("failNext");
            Reply first = snapshot(client, window);
            window.call("failNext");
            Reply second = snapshot(client, window);
            Reply recovered = snapshot(client, window);
            requireArranged("both armed provider failures must execute: " + first + " / " + second,
                    first.integer("injected") == 1 && second.integer("injected") == 2);
            assertTrue("a later healthy candidate read must recover normally: " + recovered,
                    recovered.bool("available") && !recovered.bool("empty"));
            assertTrue("an unavailable candidate read must not impersonate a known empty world: " + first + " / " + second,
                    !first.bool("available") && !second.bool("available"));
            assertTrue("candidate-read degradation must be reported once per cause and world: " + first + " / " + second,
                    first.integer("warnings") == 1 && second.integer("warnings") == 1);
            window.call("failDuringIteration");
            Reply partial = snapshot(client, window);
            window.call("failDuringIteration");
            Reply repeatedPartial = snapshot(client, window);
            Reply afterPartial = snapshot(client, window);
            requireArranged("both cursor failures must follow an actual craft bound: " + partial + " / " + repeatedPartial,
                    partial.integer("injected") == 3 && repeatedPartial.integer("injected") == 4
                            && partial.integer("boundsBeforeFailure") == 1 && repeatedPartial.integer("boundsBeforeFailure") == 1);
            assertTrue("a later healthy candidate read must recover after a partial enumeration: " + afterPartial,
                    afterPartial.bool("available") && !afterPartial.bool("empty"));
            assertTrue("a partial candidate enumeration must stay unavailable: " + partial + " / " + repeatedPartial,
                    !partial.bool("available") && !repeatedPartial.bool("available"));
            assertTrue("distinct candidate-read failure sites must each be reported once: " + partial + " / " + repeatedPartial,
                    partial.integer("warnings") == 2 && repeatedPartial.integer("warnings") == 2);
            long reconnectMark = client.mark();
            bot().reconnect();
            bot().waitForWorld();
            client.awaitRecordWithFields(reconnectMark, "ship_loaded", "the same craft must load after the real reconnect",
                    linkTicks, "vsShip", ship, "remote", "true");
            window.call("followReplacementWorld");
            Reply replacement = snapshot(client, window);
            requireArranged("reconnect must create a different actual client world: " + replacement,
                    !replacement.bool("sameWorldAsPrevious") && !replacement.bool("backendEmpty"));
            assertTrue("a replacement client world must provide its own healthy candidate read: " + replacement,
                    replacement.bool("available") && !replacement.bool("empty"));
            window.call("failNext");
            Reply replacementFailure = snapshot(client, window);
            requireArranged("the first provider failure must execute in the replacement world: " + replacementFailure,
                    replacementFailure.integer("injected") == 1);
            assertTrue("a failed candidate read in the replacement world must stay unavailable: " + replacementFailure,
                    !replacementFailure.bool("available"));
            assertTrue("a replacement client world must report its own first candidate-read failure: " + replacementFailure,
                    replacementFailure.integer("warnings") == 1);
        } finally {
            window.close();
            if (ship != null) Disposal.ship(command -> commands.arrange(command).raw(), server, 0, ship);
        }
    }

    private Reply snapshot(Events client, ClientWindow window) throws Exception {
        long mark = client.mark();
        window.call("read");
        Reply reading = Reply.of(Events.lastRecord(client.since(mark, "craft_candidate_read")));
        System.out.println("[candidate-read] " + reading);
        return reading;
    }
}
