package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.subsystem.network.*;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.DimensionType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldServer;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;

import static org.junit.Assert.assertArrayEquals;

/**
 * How one network's solve splits a supply among its sinks: priority tiers in order, and within a
 * tier a max-min fair share that respects what the cables can carry.
 *
 * <p>Everything here is the test's own: a {@link SubsystemNetworkManager} it builds, a domain of its
 * own, and nodes that only count what they were given. The world is a bare instance whose one used
 * property is its dimension number, allocated without a constructor by the legacy graph fixture.
 * The component laws below construct the real component directly; their owned ports refuse any
 * World access. Native registered-tile commits and publication are checked by the server group.</p>
 */
public class SubsystemNetworkFairShareTest {

    /**
     * The red witnesses' replacement for a tier's fair share: every tier sink's edge opened to its request
     * and one plain max flow run, the shape the solver shipped with before it shared.
     */
    private static final String PLAIN_MAX_FLOW = "for (int i : tierSinks) { sinkRefs.get(i).setCapacity(requestedBySink[i]); }"
            + " maxFlow += solver.maxFlow(superSource, superSink);";

    /** This test's own domain, so nothing the mod registers can join its networks. */
    private final SubsystemNetworkDomain domain = new SubsystemNetworkDomain("FairShareTest") {
    };

    /** A world whose only answered question is its dimension. */
    private World world;

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Before
    public void bareWorld() throws Exception {
        Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        World bare = (World) ((Unsafe) theUnsafe.get(null)).allocateInstance(WorldServer.class);
        Field provider = World.class.getDeclaredField("provider");
        provider.setAccessible(true);
        provider.set(bare, new WorldProvider() {
            @Override
            public DimensionType getDimensionType() {
                return DimensionType.OVERWORLD;
            }
        });
        world = bare;
    }

    /**
     * Two sinks of one priority asking 100 each from a source of 100 get 50 each — not 100 and 0 in
     * whatever order a path search reached them.
     */
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "maxFlow += shareTier(solver, superSource, superSink, sinkRefs, requestedBySink, tierSinks);",
            replacedBy = PLAIN_MAX_FLOW,
            fails = "two equal sinks must split a scarce supply evenly (west, east): arrays first differed at element [0]",
            on = "2026-10-19")
    @Test
    public void equalSinksSplitAScarceSupplyEvenly() throws Exception {
        SubsystemNetworkManager manager = new SubsystemNetworkManager();
        manager.register(new Supply(at(0), 100));
        Demand west = new Demand(at(-1), 100, 0);
        Demand east = new Demand(at(1), 100, 0);
        manager.register(west);
        manager.register(east);

        manager.tick(domain, world);

        assertArrayEquals("two equal sinks must split a scarce supply evenly (west, east)",
                new int[]{50, 50}, new int[]{west.received, east.received});
    }

    /**
     * A sink asking less than an even share gets what it asked, and the surplus goes to the other:
     * 30 and 100 from 100 is 30 and 70.
     *
     * <p>Plain max flow also answers 30/70 here — nothing but the request caps the small sink — so
     * this pins the share's cap, not the fairness the other cases pin.</p>
     */
    @RedWitness(member = "SubsystemNetworkManager#shareTier", at = "given[i] += Math.min(low, requested[i] - given[i]);",
            replacedBy = "given[i] += low;", fails = "the small request is met in full and the surplus goes to the other",
            on = "2026-10-17")
    @Test
    public void aSmallRequestIsMetAndItsSurplusGoesToTheOthers() throws Exception {
        SubsystemNetworkManager manager = new SubsystemNetworkManager();
        manager.register(new Supply(at(0), 100));
        Demand small = new Demand(at(-1), 30, 0);
        Demand large = new Demand(at(1), 100, 0);
        manager.register(small);
        manager.register(large);

        manager.tick(domain, world);

        assertArrayEquals("the small request is met in full and the surplus goes to the other (small, large)",
                new int[]{30, 70}, new int[]{small.received, large.received});
    }

    /**
     * The share is computed through the cables: a sink behind a cable carrying 10 gets 10, and the
     * other sink gets everything else — the tier still receives its whole max flow.
     */
    @RedWitness(verdict = "the cable-limited sink is served", member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "maxFlow += shareTier(solver, superSource, superSink, sinkRefs, requestedBySink, tierSinks);",
            replacedBy = PLAIN_MAX_FLOW,
            fails = "the sink behind a 10-a-tick cable gets what the cable carries and the open one the rest"
                    + " (behind the cable, open): arrays first differed at element [0]",
            on = "2026-10-19")
    @RedWitness(verdict = "a bottleneck retires only its own sink", member = "SubsystemNetworkManager#shareTier",
            at = "trialFlow(solver, from, to, refs, given, Collections.singletonList(i), requested, 1) > 0",
            replacedBy = "false", fails = "(behind the cable, open): arrays first differed at element [1]", on = "2026-10-17")
    @Test
    public void aCableLimitedSinkLeavesTheRestToTheOthers() throws Exception {
        SubsystemNetworkManager manager = new SubsystemNetworkManager();
        manager.register(new Supply(at(0), 100));
        manager.register(new Line(at(-1), 10));
        Demand behindTheCable = new Demand(at(-2), 100, 0);
        Demand open = new Demand(at(1), 100, 0);
        manager.register(behindTheCable);
        manager.register(open);

        manager.tick(domain, world);

        assertArrayEquals("the sink behind a 10-a-tick cable gets what the cable carries and the open one the"
                        + " rest (behind the cable, open)",
                new int[]{10, 90}, new int[]{behindTheCable.received, open.received});
    }

    /**
     * Tiers still go in priority order, and the fair share is within a tier: a priority-1 sink is
     * filled first, and the two priority-0 sinks split what is left.
     */
    @RedWitness(verdict = "the higher tier first", member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "TreeSet<Integer> priorityTiers = new TreeSet<>(Collections.reverseOrder());",
            replacedBy = "TreeSet<Integer> priorityTiers = new TreeSet<>();",
            fails = "the high-priority sink is filled first and the lower tier splits what is left"
                    + " (high, west, east): arrays first differed at element [0]",
            on = "2026-10-19")
    @RedWitness(verdict = "the lower tier shares", member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "maxFlow += shareTier(solver, superSource, superSink, sinkRefs, requestedBySink, tierSinks);",
            replacedBy = PLAIN_MAX_FLOW,
            fails = "the high-priority sink is filled first and the lower tier splits what is left"
                    + " (high, west, east): arrays first differed at element [1]",
            on = "2026-10-19")
    @Test
    public void aHigherTierIsFilledBeforeTheLowerTierShares() throws Exception {
        SubsystemNetworkManager manager = new SubsystemNetworkManager();
        manager.register(new Supply(at(0), 150));
        Demand high = new Demand(new BlockPos(0, 1, 0), 100, 1);
        Demand west = new Demand(at(-1), 100, 0);
        Demand east = new Demand(at(1), 100, 0);
        manager.register(high);
        manager.register(west);
        manager.register(east);

        manager.tick(domain, world);

        assertArrayEquals("the high-priority sink is filled first and the lower tier splits what is left"
                        + " (high, west, east)",
                new int[]{100, 25, 25}, new int[]{high.received, west.received, east.received});
    }

    // ---- the test's own network

    private static BlockPos at(int x) {
        return new BlockPos(x, 0, 0);
    }

    /** INV-NET-03: a shared cable is a closed-form cut; commits are final, non-speculative and singular. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-NET-03")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "int available = Math.max(0, source.source.getAvailable());",
            replacedBy = "int available = Math.max(0, source.source.getAvailable()); source.source.extract(available);",
            fails = "component inputs are fixed before any commodity commit", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "((ISubsystemSource) ref.owner).extract(used);",
            replacedBy = "((ISubsystemSource) ref.owner).extract(used + 1);",
            fails = "each source commits only its final solved flow, at most once", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "((ISubsystemSource) ref.owner).extract(used);",
            replacedBy = "((ISubsystemSource) ref.owner).extract(used); ((ISubsystemSource) ref.owner).extract(used);",
            fails = "each source commits only its final solved flow, at most once", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "((ISubsystemSink) ref.owner).receive(used);",
            replacedBy = "((ISubsystemSink) ref.owner).receive(used + 1);",
            fails = "each sink receives only its final solved flow, at most once", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "((ISubsystemSink) ref.owner).receive(used);",
            replacedBy = "((ISubsystemSink) ref.owner).receive(used); ((ISubsystemSink) ref.owner).receive(used);",
            fails = "each sink receives only its final solved flow, at most once", on = "2026-12-08")
    @Test public void componentCommitsOnlyFinalFlowsAfterItsInputsHaveBeenRead() throws Exception {
        int cases = 0, solves = 0, productive = 0, zeroFlow = 0;
        for (int sources : new int[]{1, 2}) for (int sinks : new int[]{1, 2})
            for (int available : new int[]{0, 1, 23}) for (int requested : new int[]{0, 1, 31})
                for (int cut : new int[]{0, 1, 7, 37}) {
                    KernelFixture fixture = new KernelFixture(sources == 1 ? new int[]{available} : new int[]{available, 2 * available},
                            sinks == 1 ? new int[]{requested} : new int[]{requested, 2 * requested}, cut);
                    fixture.setSinkPriorities(sinks == 1 ? new int[]{0} : new int[]{0, 1});
                    cases++;
                    // Each productive integer solve consumes at least one unit. This bound includes
                    // the exhaustion transition and one zero-flow call on the SAME cached component.
                    int bound = 1 + Math.min(fixture.sources.stream().mapToInt(source -> source.stored).sum(),
                            fixture.sinks.stream().mapToInt(KernelSink::getFreeCapacity).sum());
                    for (int tick = 0; tick < bound; tick++) {
                        int[] sourceAllowances = fixture.sources.stream().mapToInt(source -> Math.min(source.offer, source.stored)).toArray();
                        int[] sinkAllowances = fixture.sinks.stream().mapToInt(sink -> Math.min(sink.request, sink.getFreeCapacity())).toArray();
                        int expected = Math.min(cut, Math.min(java.util.Arrays.stream(sourceAllowances).sum(), java.util.Arrays.stream(sinkAllowances).sum()));
                        fixture.solve(sources, sinks);
                        solves++;
                        if (expected > 0) productive++; else zeroFlow++;
                        org.junit.Assert.assertTrue("component inputs are fixed before any commodity commit: " + fixture,
                                fixture.commitsAfterInputs);
                        int extracted = 0, received = 0;
                        boolean sourceCalls = true, sinkCalls = true;
                        for (int i = 0; i < fixture.sources.size(); i++) {
                            KernelSource source = fixture.sources.get(i);
                            sourceCalls &= source.calls.size() <= 1;
                            for (int amount : source.calls) { extracted += amount; sourceCalls &= amount >= 0 && amount <= sourceAllowances[i]; }
                        }
                        for (int i = 0; i < fixture.sinks.size(); i++) {
                            KernelSink sink = fixture.sinks.get(i);
                            sinkCalls &= sink.calls.size() <= 1;
                            for (int amount : sink.calls) { received += amount; sinkCalls &= amount >= 0 && amount <= sinkAllowances[i]; }
                        }
                        org.junit.Assert.assertTrue("each source commits only its final solved flow, at most once: " + fixture,
                                sourceCalls && extracted == expected);
                        org.junit.Assert.assertTrue("each sink receives only its final solved flow, at most once: " + fixture,
                                sinkCalls && received == expected);
                    }
                }
        System.out.println("COMPONENT cases=" + cases + " solves=" + solves + " productive=" + productive + " zero=" + zeroFlow);
    }

    /** INV-NET-04's law; separate cable/controller snapshots expose a dropped publication. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-NET-04")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#publishDisconnected",
            at = "state.setStatistics(false, SubsystemNetworkStatus.DISCONNECTED, anchor,",
            replacedBy = "state.setStatistics(true, SubsystemNetworkStatus.DISCONNECTED, anchor,",
            fails = "absent endpoints disconnect the solved component", on = "2026-12-08")
    @RedWitness(member = "SubsystemNetworkManager.ComponentTopology#publishDisconnected",
            at = "publish();", replacedBy = "",
            fails = "controllers and cables receive every disconnected component", on = "2026-12-08")
    @Test public void missingEndpointsPublishDisconnectedToEveryDisplay() throws Exception {
        for (int missing = 0; missing < 3; missing++) {
            KernelFixture fixture = new KernelFixture(new int[]{23, 46}, new int[]{31, 62}, 7);
            fixture.setSinkPriorities(0, 1);
            fixture.solve(2, 2);
            if (!fixture.cable.connected || !fixture.controller.connected || fixture.state.getDeliveredFlow() != 7)
                throw new IllegalStateException("The publication fixture did not establish a live component");
            fixture.solve(missing == 0 || missing == 2 ? 0 : 2, missing == 1 || missing == 2 ? 0 : 2);
            org.junit.Assert.assertTrue("absent endpoints disconnect the solved component: " + missing,
                    !fixture.state.isConnected() && fixture.state.getStatus() == SubsystemNetworkStatus.DISCONNECTED
                            && fixture.state.getDeliveredFlow() == 0);
            org.junit.Assert.assertTrue("controllers and cables receive every disconnected component: " + missing,
                    !fixture.cable.connected && !fixture.controller.connected
                            && fixture.cable.delivered == 0 && fixture.controller.delivered == 0
                            && fixture.cable.status == SubsystemNetworkStatus.DISCONNECTED
                            && fixture.controller.status == SubsystemNetworkStatus.DISCONNECTED);
        }
    }

    /** The early endpoint refusal, the zero-flow guard and the solved quantity independently protect buffers. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-NET-04")
    @RedWitness(together = {
            @RedWitness.Site(member = "SubsystemNetworkManager.ComponentTopology#solve",
                    at = "if (sources.isEmpty() || sinks.isEmpty())", replacedBy = "if (Boolean.FALSE)"),
            @RedWitness.Site(member = "SubsystemNetworkManager.ComponentTopology#solve",
                    at = "for (MaxFlowSolver.EdgeRef ref : sourceRefs) { int used = ref.edge.flow; if (used > 0)",
                    replacedBy = "for (MaxFlowSolver.EdgeRef ref : sourceRefs) { int used = ref.edge.flow; if (Boolean.TRUE)"),
            @RedWitness.Site(member = "SubsystemNetworkManager.ComponentTopology#solve",
                    at = "((ISubsystemSource) ref.owner).extract(used);",
                    replacedBy = "((ISubsystemSource) ref.owner).extract(Math.max(1, used));")},
            fails = "missing endpoints never debit a source", on = "2026-12-08")
    @RedWitness(together = {
            @RedWitness.Site(member = "SubsystemNetworkManager.ComponentTopology#solve",
                    at = "if (sources.isEmpty() || sinks.isEmpty())", replacedBy = "if (Boolean.FALSE)"),
            @RedWitness.Site(member = "SubsystemNetworkManager.ComponentTopology#solve",
                    at = "for (MaxFlowSolver.EdgeRef ref : sinkRefs) { int used = ref.edge.flow; if (used > 0)",
                    replacedBy = "for (MaxFlowSolver.EdgeRef ref : sinkRefs) { int used = ref.edge.flow; if (Boolean.TRUE)"),
            @RedWitness.Site(member = "SubsystemNetworkManager.ComponentTopology#solve",
                    at = "((ISubsystemSink) ref.owner).receive(used);",
                    replacedBy = "((ISubsystemSink) ref.owner).receive(Math.max(1, used));")},
            fails = "missing endpoints never credit a sink", on = "2026-12-08")
    @Test public void absentEndpointsLeaveEveryBufferUntouched() throws Exception {
        for (int missing = 0; missing < 3; missing++) {
            KernelFixture fixture = new KernelFixture(new int[]{23, 46}, new int[]{31, 62}, 7);
            fixture.setSinkPriorities(0, 1);
            fixture.solve(2, 2);
            if (fixture.state.getDeliveredFlow() != 7) throw new IllegalStateException("The fixture must first transfer commodity");
            int[] beforeSources = fixture.sources.stream().mapToInt(source -> source.stored).toArray();
            int[] beforeSinks = fixture.sinks.stream().mapToInt(sink -> sink.stored).toArray();
            fixture.solve(missing == 0 || missing == 2 ? 0 : 2, missing == 1 || missing == 2 ? 0 : 2);
            org.junit.Assert.assertArrayEquals("missing endpoints never debit a source", beforeSources,
                    fixture.sources.stream().mapToInt(source -> source.stored).toArray());
            org.junit.Assert.assertArrayEquals("missing endpoints never credit a sink", beforeSinks,
                    fixture.sinks.stream().mapToInt(sink -> sink.stored).toArray());
        }
    }

    /** A real component and its port values; no registration, topology rebuild or World is supplied. */
    private static final class KernelFixture {
        private final SubsystemNetworkDomain commodity = new SubsystemNetworkDomain("owned-component") { };
        private final SubsystemNetworkState state = new SubsystemNetworkState();
        private final java.util.List<KernelSource> sources = new java.util.ArrayList<>();
        private final java.util.List<KernelSink> sinks = new java.util.ArrayList<>();
        private final KernelCable cable;
        private final KernelController controller;
        private int sourceCount, sinkCount;
        private boolean commitsAfterInputs;
        private Object component;
        private java.lang.reflect.Method solveMethod;
        private int componentSources = -1, componentSinks = -1;

        private KernelFixture(int[] offers, int[] requests, int cut) {
            BlockPos[] sourcePositions = {new BlockPos(-1, 0, 0), new BlockPos(0, 0, -1)};
            BlockPos[] sinkPositions = {new BlockPos(1, 0, 0), new BlockPos(0, 0, 1)};
            if (offers.length > sourcePositions.length || requests.length > sinkPositions.length)
                throw new IllegalArgumentException("This cut fixture has two source faces and two sink faces");
            for (int i = 0; i < offers.length; i++) sources.add(new KernelSource(this, sourcePositions[i], offers[i]));
            for (int i = 0; i < requests.length; i++) sinks.add(new KernelSink(this, sinkPositions[i], requests[i]));
            cable = new KernelCable(this, BlockPos.ORIGIN, cut);
            controller = new KernelController(this, new BlockPos(0, 1, 0));
        }

        private void solve(int sourceCount, int sinkCount) throws Exception {
            this.sourceCount = sourceCount; this.sinkCount = sinkCount;
            commitsAfterInputs = true; cable.read = false;
            for (KernelSource source : sources) { source.read = false; source.calls.clear(); }
            for (KernelSink sink : sinks) { sink.read = false; sink.priorityRead = false; sink.calls.clear(); }
            if (component != null && componentSources == sourceCount && componentSinks == sinkCount) {
                solveMethod.invoke(component);
                return;
            }
            java.util.List<Object> sourcePorts = new java.util.ArrayList<>(), sinkPorts = new java.util.ArrayList<>();
            java.util.List<ISubsystemNetworkNode> members = new java.util.ArrayList<>();
            for (int i = 0; i < sourceCount; i++) { sourcePorts.add(port("SourceNode", ISubsystemSource.class, sources.get(i))); members.add(sources.get(i)); }
            for (int i = 0; i < sinkCount; i++) { sinkPorts.add(port("SinkNode", ISubsystemSink.class, sinks.get(i))); members.add(sinks.get(i)); }
            members.add(cable); members.add(controller);
            Class<?> type = Class.forName("dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager$ComponentTopology");
            java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor(SubsystemNetworkDomain.class, SubsystemNetworkState.class,
                    java.util.List.class, java.util.List.class, java.util.List.class, java.util.List.class, java.util.List.class);
            constructor.setAccessible(true);
            component = constructor.newInstance(commodity, state,
                    java.util.Collections.singletonList(port("CableNode", ISubsystemCable.class, cable)), sourcePorts, sinkPorts,
                    java.util.Collections.singletonList(controller), members);
            solveMethod = type.getDeclaredMethod("solve"); solveMethod.setAccessible(true);
            componentSources = sourceCount; componentSinks = sinkCount;
            solveMethod.invoke(component);
        }

        private void setSinkPriorities(int... priorities) {
            if (priorities.length != sinks.size()) throw new IllegalArgumentException("Every sink needs an explicit priority");
            for (int i = 0; i < priorities.length; i++) sinks.get(i).priority = priorities[i];
        }

        private Object port(String nestedType, Class<?> role, KernelNode node) throws Exception {
            Class<?> type = Class.forName("dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager$" + nestedType);
            java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor(BlockPos.class, role);
            constructor.setAccessible(true);
            return constructor.newInstance(node.position, node);
        }

        private void committing() {
            boolean read = cable.read;
            for (int i = 0; i < sourceCount; i++) read &= sources.get(i).read;
            for (int i = 0; i < sinkCount; i++) read &= sinks.get(i).read && sinks.get(i).priorityRead;
            commitsAfterInputs &= read;
        }

        @Override public String toString() {
            return "sources=" + sources + ", sinks=" + sinks + ", cut=" + cable.capacity;
        }
    }

    private abstract static class KernelNode implements ISubsystemNetworkNode {
        protected final KernelFixture fixture;
        private final BlockPos position;
        private KernelNode(KernelFixture fixture, BlockPos position) { this.fixture = fixture; this.position = position; }
        @Override public SubsystemNetworkDomain getNetworkDomain() { return fixture.commodity; }
        @Override public BlockPos getNodePos() { return position; }
        @Override public World getNodeWorld() { throw new UnsupportedOperationException("The component law has no world"); }
    }

    private static final class KernelSource extends KernelNode implements ISubsystemSource {
        private final int offer;
        private int stored;
        private boolean read;
        private final java.util.List<Integer> calls = new java.util.ArrayList<>();
        // Two full-rate calls exercise cache reuse; the extra unit makes exhaustion fractional.
        private KernelSource(KernelFixture fixture, BlockPos position, int offer) { super(fixture, position); this.offer = offer; stored = 2 * offer + 1; }
        @Override public int getAvailable() { read = true; return Math.min(offer, stored); }
        @Override public int getGenerationPerTick() { return 0; }
        @Override public int extract(int amount) { fixture.committing(); calls.add(amount); stored -= amount; return amount; }
        @Override public String toString() { return offer + ":" + calls; }
    }

    private static final class KernelSink extends KernelNode implements ISubsystemSink {
        private final int request;
        private int stored;
        private boolean read, priorityRead;
        private Integer priority;
        private final java.util.List<Integer> calls = new java.util.ArrayList<>();
        private KernelSink(KernelFixture fixture, BlockPos position, int request) { super(fixture, position); this.request = request; }
        @Override public int getRequested() { read = true; return Math.min(request, getFreeCapacity()); }
        @Override public int getFreeCapacity() { return 2 * request + 1 - stored; }
        @Override public int getPriority() {
            if (priority == null) throw new IllegalStateException("No priority was supplied for this port");
            priorityRead = true;
            return priority;
        }
        @Override public int getConsumptionPerTick() { return 0; }
        @Override public int receive(int amount) { fixture.committing(); calls.add(amount); stored += amount; return amount; }
        @Override public String toString() { return request + ":" + calls; }
    }

    private static final class KernelCable extends KernelNode implements ISubsystemCable {
        private final int capacity;
        private boolean read, connected;
        private int delivered, status;
        private KernelCable(KernelFixture fixture, BlockPos position, int capacity) { super(fixture, position); this.capacity = capacity; }
        @Override public int getThroughputPerTick() { read = true; return capacity; }
        @Override public void addTransferred(int amount) { }
        @Override public void onNetworkStats(SubsystemNetworkState state) { connected = state.isConnected(); delivered = state.getDeliveredFlow(); status = state.getStatus(); }
    }

    private static final class KernelController extends KernelNode implements ISubsystemNetworkController {
        private boolean connected;
        private int delivered, status;
        private KernelController(KernelFixture fixture, BlockPos position) { super(fixture, position); }
        @Override public void applyNetworkState(SubsystemNetworkState state) { connected = state.isConnected(); delivered = state.getDeliveredFlow(); status = state.getStatus(); }
    }

    private abstract class Node {
        private final BlockPos pos;

        Node(BlockPos pos) {
            this.pos = pos;
        }

        public SubsystemNetworkDomain getNetworkDomain() {
            return domain;
        }

        public World getNodeWorld() {
            return world;
        }

        public BlockPos getNodePos() {
            return pos;
        }
    }

    private final class Supply extends Node implements ISubsystemSource {
        private final int available;

        Supply(BlockPos pos, int available) {
            super(pos);
            this.available = available;
        }

        @Override
        public int getAvailable() {
            return available;
        }

        @Override
        public int extract(int amount) {
            return amount;
        }
    }

    private final class Demand extends Node implements ISubsystemSink {
        private final int requested;
        private final int priority;
        private int received;

        Demand(BlockPos pos, int requested, int priority) {
            super(pos);
            this.requested = requested;
            this.priority = priority;
        }

        @Override
        public int getRequested() {
            return requested;
        }

        @Override
        public int getFreeCapacity() {
            return requested;
        }

        @Override
        public int receive(int amount) {
            received += amount;
            return amount;
        }

        @Override
        public int getPriority() {
            return priority;
        }
    }

    private final class Line extends Node implements ISubsystemCable {
        private final int throughput;

        Line(BlockPos pos, int throughput) {
            super(pos);
            this.throughput = throughput;
        }

        @Override
        public int getThroughputPerTick() {
            return throughput;
        }

        @Override
        public void addTransferred(int amount) {
        }
    }
}
