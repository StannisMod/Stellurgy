package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.affs.world.shield.ShieldCondition;
import dev.stannismod.stellurgy.affs.world.shield.ShieldNetworkManager;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemCable;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemSink;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemSource;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The shields subsystem's laws that a fast test can enter: what a shield block's condition is allowed
 * to do to it (INV-SHD-22), and what the shield network's solve moves in its default configuration
 * (INV-SHD-13, at the bottom). It does not see a world's blocks, a tick loop or a boot; the network
 * solve runs on a manager and a world the test owns.
 *
 * <p>What a shield block's condition is allowed to do to it:</p>
 *
 * <p>Two laws, and neither of them is a magnitude. <b>A damaged node delivers less, monotonically</b>
 * — a shell that ate more fire never buys back capability. And <b>an emitter under fire covers less
 * ground</b>, visibly: the shrink is not allowed to vanish into rounding, and it is not allowed to
 * take the field away entirely while the block is still standing.</p>
 *
 * <p>Where the coefficients sit is balance and is deliberately not pinned here; the tests pass their
 * own so a tuning pass never reddens them.</p>
 */
public class ShieldConditionTest {

    private static final double PENALTY = 0.5D;
    private static final int MIN_RADIUS = 1;

    /**
     * Pins INV-SHD-27: one pure per-tick tier law rates emitter recharge, generator conversion and
     * cable transport - {@code max(1, round(base * (1 + tierStep * tier)))} - with tier 0 unchanged,
     * the step taken from the argument rather than fixed inside, and monotonic growth in tier.
     */
    @Pins("INV-SHD-27")
    @RedWitness(member = "ShieldCondition#scaledByTier",
            at = "double scaled = base * (1.0D + tierStep * tier);",
            replacedBy = "double scaled = base;",
            fails = "rated per-tick throughput must scale by base * (1 + tierStep * tier)", on = "2026-12-22")
    @Test
    public void perTickThroughputScalesByTierStep() {
        String head = "rated per-tick throughput must scale by base * (1 + tierStep * tier)";
        int[] defaultLadder = {4_000, 6_000, 8_000, 10_000};
        for (int tier = 0; tier < defaultLadder.length; tier++) {
            int got = ShieldCondition.scaledByTier(4_000, tier, 0.5D);
            assertEquals(head + " (base=4000, tier=" + tier + ", step=0.5)", defaultLadder[tier], got);
        }

        int[] bases = {1, 3, 1_001, 4_000, 20_000};
        double[] steps = {0.0D, 0.25D, 0.5D, 1.0D};
        for (int base : bases) {
            for (double step : steps) {
                int previous = -1;
                for (int tier = 0; tier <= 7; tier++) {
                    int expected = (int) Math.max(1L, Math.round(base * (1.0D + step * tier)));
                    int got = ShieldCondition.scaledByTier(base, tier, step);
                    assertEquals(head + " (base=" + base + ", tier=" + tier + ", step=" + step + ")",
                            expected, got);
                    assertTrue("tier 0 must leave a positive base unchanged: base=" + base + " gave " + got,
                            tier != 0 || got == base);
                    assertTrue("rated per-tick throughput must stay positive (base=" + base + ", tier="
                            + tier + ", step=" + step + " gave " + got + ")", got >= 1);
                    assertTrue("rated per-tick throughput must never fall as tier rises (base=" + base
                            + ", step=" + step + ", tier " + (tier - 1) + " gave " + previous + ", tier "
                            + tier + " gave " + got + ")", got >= previous);
                    previous = got;
                }
            }
        }
    }

    /** A node's delivery only ever walks downward, and it stops at nothing rather than at less. */
    @Test
    public void deliveryFallsWithConditionAndNeverBelowNothing() {
        assertEquals("a pristine node must deliver everything it is rated for", 1.0D,
                ShieldCondition.scale(0.0D, PENALTY), 1.0E-9D);

        double previous = Double.MAX_VALUE;
        for (double fraction = 0.0D; fraction <= 1.0D; fraction += 0.05D) {
            double factor = ShieldCondition.scale(fraction, PENALTY);
            assertTrue("a shield node must never deliver MORE as it is damaged further: " + factor
                    + " after " + previous + " at " + fraction, factor <= previous + 1.0E-9D);
            assertTrue("a wrecked node delivers nothing; it must never deliver a negative amount and"
                    + " start consuming: " + factor + " at " + fraction, factor >= 0.0D);
            previous = factor;
        }

        assertTrue("with the whole rating on the line, a node one step from destruction must deliver"
                + " strictly less than a pristine one",
                ShieldCondition.scale(1.0D, 1.0D) < ShieldCondition.scale(0.0D, 1.0D));
    }

    /** Turn the consequence off and a shield stops caring about damage — the disable path is real. */
    @Test
    public void aZeroPenaltyLeavesEverythingUntouched() {
        assertEquals("with the penalty at zero a wrecked node must still deliver its full rating",
                1.0D, ShieldCondition.scale(1.0D, 0.0D), 1.0E-9D);
        assertEquals("with the penalty at zero a wrecked emitter must still project its whole field",
                12, ShieldCondition.shrinkRadius(12, 1.0D, 0.0D, MIN_RADIUS));
    }

    /**
     * The claim the whole consequence rests on: a damaged emitter covers less than the same emitter
     * pristine — as an ordering, not as a radius.
     */
    @Test
    public void aDamagedEmitterProjectsASmallerFieldThanAPristineOne() {
        int declared = 8;
        int pristine = ShieldCondition.shrinkRadius(declared, 0.0D, PENALTY, MIN_RADIUS);
        int battered = ShieldCondition.shrinkRadius(declared, 0.5D, PENALTY, MIN_RADIUS);

        assertEquals("an undamaged emitter must project exactly the field it was told to hold",
                declared, pristine);
        assertTrue("a damaged emitter must project a SMALLER field than the same emitter pristine ("
                + battered + " vs " + pristine + "): the one consequence a player can see coming is"
                + " the field drawing in", battered < pristine);
    }

    /** Damage that is real must be visible, not absorbed by rounding to the same integer. */
    @Test
    public void theSmallestRealDamageAlreadyShows() {
        int declared = 8;
        int oneStageOfFour = ShieldCondition.shrinkRadius(declared, 0.25D, PENALTY, MIN_RADIUS);
        assertTrue("an emitter with a stage on it still projected its full field (" + oneStageOfFour
                + " of " + declared + "): a consequence that rounds away is one a player cannot read",
                oneStageOfFour < declared);
    }

    /**
     * It shrinks; it does not switch off. Losing the field entirely is what destruction is for.
     * Pins INV-SHD-22 (a standing emitter still projects something and a mended one its whole field).
     */
    @Pins("INV-SHD-22")
    @RedWitness(member = "ShieldCondition#shrinkRadius",
            at = "return Math.max(minRadius, Math.min(declaredRadius, shrunk));",
            replacedBy = "return Math.min(declaredRadius, shrunk);",
            fails = "an emitter that is still standing must still project a field, however small", on = "2026-10-19")
    @Test
    public void aStandingEmitterAlwaysProjectsSomething() {
        for (int declared = 1; declared <= 16; declared++) {
            int shrunk = ShieldCondition.shrinkRadius(declared, 1.0D, 1.0D, MIN_RADIUS);
            assertTrue("an emitter that is still standing must still project a field, however small"
                    + " (declared " + declared + " gave " + shrunk + ")", shrunk >= MIN_RADIUS);
            assertTrue("damage must never GROW the field (declared " + declared + " gave " + shrunk
                    + ")", shrunk <= declared);
        }
    }

    /**
     * Repair is a re-read, so the same declared radius and no damage gives the field back whole.
     * Pins INV-SHD-22 (a standing emitter still projects something and a mended one its whole field).
     */
    @Pins("INV-SHD-22")
    @Test
    public void repairRestoresTheWholeFieldBecauseNothingIsAccumulated() {
        int declared = 10;
        ShieldCondition.shrinkRadius(declared, 0.75D, PENALTY, MIN_RADIUS);
        assertEquals("the field must come back whole once the block is mended — the radius is derived"
                + " from the declared one every time, never chipped away at",
                declared, ShieldCondition.shrinkRadius(declared, 0.0D, PENALTY, MIN_RADIUS));
    }

    // ── the shield network's solve, in its default configuration ─────────────────────────────

    /** A constant: the sweep's seed, so a red reproduces bit for bit. */
    private static final long NETWORK_SEED = 0x51D13L;
    /** A constant: how many networks the sweep draws (an experiment's dose; the minimum below is its share). */
    private static final int NETWORKS = 2000;
    /**
     * A constant: the fewest networks each counted region must receive. 1/40 of the sweep: a region the
     * generator reaches less often than that is one it does not really exercise, and the sweep says so.
     */
    private static final int MIN_PER_REGION = NETWORKS / 40;
    /** A constant: the grid the nodes are drawn on, wide enough for chains, small enough for contact. */
    private static final int GRID_X = 4;
    /** A constant: the grid's other side. */
    private static final int GRID_Z = 3;
    /** A constant: the most nodes one network gets — 2^9 cuts is what the brute-force oracle enumerates. */
    private static final int MAX_NODES = 9;
    /** A constant: node kinds, as the oracle and the drawn nodes name them. */
    private static final int SOURCE = 0;
    /** A constant: a node the network delivers to. */
    private static final int SINK = 1;
    /** A constant: a transport node, the only one with a finite link capacity. */
    private static final int CABLE = 2;

    /**
     * Pins INV-SHD-13: with a single priority value — whatever the value — a shield network moves exactly
     * its plain max flow. Delivered as a law over generated networks, not at one example.
     *
     * <p><b>The oracle is independent of the solver.</b> The max flow of each drawn network is the
     * minimum-capacity CUT, found by enumerating every set of nodes (max-flow min-cut), over the graph
     * the network contract states — subsystem-network MECH-NET-01/02: touching nodes are linked without
     * limit, a source gives at most what it has, a sink takes at most what it asks, a cable carries at
     * most its throughput and is the only node that relays. Nothing of the production solve (Dinic, the
     * tier loop, the fair share) enters it.</p>
     *
     * <p><b>The subject</b> is the production manager, solving with the real shield domain, entered the
     * way the world tick enters it ({@code tick(domain, world)}) on a manager and a world this test owns;
     * the nodes are the inputs the network interfaces declare, and what moved is read off the sinks'
     * {@code receive}.</p>
     *
     * <p><b>Regions visited</b>, counted per drawn network and each held to {@link #MIN_PER_REGION}:
     * supply-bound, demand-bound, a cut below both totals (a cable or the layout binds), unequal reach
     * (two or more sinks, one fully servable alone and one not, the tier scarce — where a sink drops out
     * of the even raise while the others keep rising), and a network with both roles present that can move
     * nothing. The single priority is drawn per network, zero or not.</p>
     *
     * <p>THIS DOES NOT SEE: stores (a node that is source and sink at one position, which the network doc
     * reports broken), per-sink fairness inside the total (MECH-NET-04's own law), or the rebuild across
     * ticks — one network, one solve.</p>
     */
    @Pins("INV-SHD-13")
    @RedWitness(member = "SubsystemNetworkManager#shareTier",
            at = "trialFlow(solver, from, to, refs, given, Collections.singletonList(i), requested, 1) > 0",
            replacedBy = "Boolean.FALSE",
            fails = "INV-SHD-13: with one priority the solve must deliver exactly the network's max flow",
            on = "2026-10-21")
    @Test
    public void aSinglePriorityNetworkMovesExactlyItsMaxFlow() {
        MinecraftBootstrap.ensure();
        Random draw = new Random(NETWORK_SEED);
        int supplyBound = 0;
        int demandBound = 0;
        int cutBelowBoth = 0;
        int unequalReach = 0;
        int movesNothing = 0;

        for (int n = 0; n < NETWORKS; n++) {
            List<TestNode> nodes = drawNetwork(draw);
            int[] capacity = new int[nodes.size()];
            for (int i = 0; i < capacity.length; i++) {
                capacity[i] = nodes.get(i).capacity;
            }
            int maxFlow = minCut(nodes, capacity);

            SubsystemNetworkManager manager = new SubsystemNetworkManager();
            World world = ownWorld();
            for (TestNode node : nodes) {
                node.world = world;
                manager.register(node);
            }
            manager.tick(ShieldNetworkManager.DOMAIN, world);

            int delivered = 0;
            for (TestNode node : nodes) {
                delivered += node.received;
            }
            assertEquals("INV-SHD-13: with one priority the solve must deliver exactly the network's max"
                    + " flow; network " + n + " " + nodes, maxFlow, delivered);

            // Arrival: which region this network stood in, from the oracle alone.
            int supply = total(nodes, SOURCE);
            int demand = total(nodes, SINK);
            int sinks = count(nodes, SINK);
            if (count(nodes, SOURCE) > 0 && sinks > 0 && maxFlow == 0) {
                movesNothing++;
            }
            if (maxFlow > 0 && maxFlow == supply && supply < demand) {
                supplyBound++;
            }
            if (maxFlow > 0 && maxFlow == demand && demand < supply) {
                demandBound++;
            }
            if (maxFlow > 0 && maxFlow < Math.min(supply, demand)) {
                cutBelowBoth++;
            }
            if (sinks >= 2 && maxFlow < demand && hasUnequalReach(nodes)) {
                unequalReach++;
            }
        }

        String visits = "supplyBound=" + supplyBound + " demandBound=" + demandBound + " cutBelowBoth="
                + cutBelowBoth + " unequalReach=" + unequalReach + " movesNothing=" + movesNothing;
        System.out.println("INV-SHD-13 sweep over " + NETWORKS + " networks: " + visits);
        requireArranged("the sweep must visit every region at least " + MIN_PER_REGION + " times: "
                + visits, supplyBound >= MIN_PER_REGION && demandBound >= MIN_PER_REGION
                && cutBelowBoth >= MIN_PER_REGION && unequalReach >= MIN_PER_REGION
                && movesNothing >= MIN_PER_REGION);
    }

    /** One network on the grid: two to {@link #MAX_NODES} nodes at distinct cells, one shared priority. */
    private static List<TestNode> drawNetwork(Random draw) {
        int size = 2 + draw.nextInt(MAX_NODES - 1);
        int priority = draw.nextBoolean() ? 0 : draw.nextInt(13) - 3;
        List<Integer> cells = new ArrayList<>();
        for (int c = 0; c < GRID_X * GRID_Z; c++) {
            cells.add(c);
        }
        Collections.shuffle(cells, draw);
        List<TestNode> nodes = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            int cell = cells.get(i);
            int kind = draw.nextInt(3);
            // Capacities: zero included, so a node that is present but gives, asks or carries nothing is
            // part of the domain; cables run smaller so they bind often enough to be a region.
            int value = kind == CABLE ? draw.nextInt(13) : draw.nextInt(25);
            nodes.add(ofKind(kind, new BlockPos(cell % GRID_X, 64, cell / GRID_X), value, priority));
        }
        return nodes;
    }

    /**
     * The max flow of the network as MECH-NET-01/02 state it, by max-flow min-cut: the cheapest set of
     * nodes whose removal leaves no source-to-sink path, where a path runs source, then any number of
     * cables, then a sink, each step between touching nodes. {@code capacity} is per node.
     */
    private static int minCut(List<TestNode> nodes, int[] capacity) {
        int best = Integer.MAX_VALUE;
        for (int removed = 0; removed < (1 << nodes.size()); removed++) {
            int cost = 0;
            for (int i = 0; i < nodes.size(); i++) {
                if ((removed & (1 << i)) != 0) {
                    cost += capacity[i];
                }
            }
            if (cost < best && !sourceReachesSink(nodes, capacity, removed)) {
                best = cost;
            }
        }
        return best;
    }

    /** Whether some kept source reaches some kept sink through kept cables; a zero-capacity node is kept. */
    private static boolean sourceReachesSink(List<TestNode> nodes, int[] capacity, int removed) {
        boolean[] seen = new boolean[nodes.size()];
        ArrayDeque<Integer> frontier = new ArrayDeque<>();
        for (int i = 0; i < nodes.size(); i++) {
            if ((removed & (1 << i)) == 0 && nodes.get(i).kind == SOURCE) {
                seen[i] = true;
                frontier.add(i);
            }
        }
        while (!frontier.isEmpty()) {
            int from = frontier.removeFirst();
            for (int to = 0; to < nodes.size(); to++) {
                if (seen[to] || (removed & (1 << to)) != 0 || nodes.get(to).kind == SOURCE
                        || !touching(nodes.get(from).pos, nodes.get(to).pos)) {
                    continue;
                }
                if (nodes.get(to).kind == SINK) {
                    return true;
                }
                seen[to] = true;
                frontier.add(to);
            }
        }
        return false;
    }

    /**
     * Two or more sinks, at least one of which the network could serve in full on its own and at least
     * one it could not: computed by the oracle with every other sink's demand set to zero.
     */
    private static boolean hasUnequalReach(List<TestNode> nodes) {
        boolean someFull = false;
        boolean someShort = false;
        for (int k = 0; k < nodes.size(); k++) {
            TestNode sink = nodes.get(k);
            if (sink.kind != SINK || sink.capacity == 0) {
                continue;
            }
            int[] alone = new int[nodes.size()];
            for (int i = 0; i < alone.length; i++) {
                alone[i] = nodes.get(i).kind == SINK && i != k ? 0 : nodes.get(i).capacity;
            }
            if (minCut(nodes, alone) >= sink.capacity) {
                someFull = true;
            } else {
                someShort = true;
            }
        }
        return someFull && someShort;
    }

    private static boolean touching(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY()) + Math.abs(a.getZ() - b.getZ()) == 1;
    }

    private static int total(List<TestNode> nodes, int kind) {
        int sum = 0;
        for (TestNode node : nodes) {
            sum += node.kind == kind ? node.capacity : 0;
        }
        return sum;
    }

    private static int count(List<TestNode> nodes, int kind) {
        int sum = 0;
        for (TestNode node : nodes) {
            sum += node.kind == kind ? 1 : 0;
        }
        return sum;
    }

    /**
     * A server-side world of this test's own, dimension 0: all the solve asks of a world is that it is
     * not remote and which dimension it is. No chunk is ever loaded.
     */
    private static World ownWorld() {
        return new World(null, null, new WorldProviderSurface(), new Profiler(), false) {
            @Override
            protected IChunkProvider createChunkProvider() {
                return null;
            }

            @Override
            protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
                return false;
            }
        };
    }

    /** A node of one kind; {@link #ofKind} gives it exactly that kind's single network role. */
    private static TestNode ofKind(int kind, BlockPos pos, int capacity, int priority) {
        switch (kind) {
            case SOURCE:
                return new TestSource(pos, capacity);
            case SINK:
                return new TestSink(pos, capacity, priority);
            default:
                return new TestCable(pos, capacity);
        }
    }

    /**
     * One shield-domain node, as the network interfaces declare it: {@code capacity} is what a source has
     * available, what a sink asks for, or what a cable carries at most. A sink records what it was given.
     * Each subclass implements ONE role, because the solve sorts nodes by the roles they implement.
     */
    private abstract static class TestNode implements ISubsystemNetworkNode {
        final int kind;
        final BlockPos pos;
        final int capacity;
        World world;
        int received;

        TestNode(int kind, BlockPos pos, int capacity) {
            this.kind = kind;
            this.pos = pos;
            this.capacity = capacity;
        }

        @Override
        public SubsystemNetworkDomain getNetworkDomain() {
            return ShieldNetworkManager.DOMAIN;
        }

        @Override
        public World getNodeWorld() {
            return world;
        }

        @Override
        public BlockPos getNodePos() {
            return pos;
        }

        @Override
        public String toString() {
            return (kind == SOURCE ? "source" : kind == SINK ? "sink" : "cable") + "(" + pos.getX() + ","
                    + pos.getZ() + ")=" + capacity + (kind == SINK ? " got " + received : "");
        }
    }

    private static final class TestSource extends TestNode implements ISubsystemSource {
        TestSource(BlockPos pos, int capacity) {
            super(SOURCE, pos, capacity);
        }

        @Override
        public int getAvailable() {
            return capacity;
        }

        @Override
        public int extract(int amount) {
            return amount;
        }
    }

    private static final class TestSink extends TestNode implements ISubsystemSink {
        private final int priority;

        TestSink(BlockPos pos, int capacity, int priority) {
            super(SINK, pos, capacity);
            this.priority = priority;
        }

        @Override
        public int getRequested() {
            return capacity;
        }

        @Override
        public int getFreeCapacity() {
            return capacity;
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

    private static final class TestCable extends TestNode implements ISubsystemCable {
        TestCable(BlockPos pos, int capacity) {
            super(CABLE, pos, capacity);
        }

        @Override
        public int getThroughputPerTick() {
            return capacity;
        }

        @Override
        public void addTransferred(int amount) {
        }
    }
}
