package dev.stannismod.stellurgy.subsystem.network;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.util.WrongSideException;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;

import java.util.*;

/**
 * The shared subsystem-network primitive: sources, sinks and capacity-limited lines, solved once a
 * tick per connected component.
 * <p>
 * Every subsystem that distributes something over built blocks — shields, ventilation, heat,
 * turret control — is one {@link SubsystemNetworkDomain} over this one solver, rather than its own
 * copy of the same graph code. A network is a connected component over block adjacency of that
 * domain's nodes: two touching nodes are one network with no cable between them, so cables are a
 * reach-and-capacity tool rather than a requirement.
 * <p>
 * Delivery is a max flow, not a share-out. That matters: it means a route that cannot carry the
 * commodity does not silently reduce the whole network to its own capacity, and it means the
 * per-tick answer names WHICH constraint bound it ({@link SubsystemNetworkStatus}) instead of only
 * how much arrived. Under a deficit, sink demand is opened in descending priority tiers, so a
 * starved supply fills what the player marked important first, and equal priorities share the rest
 * max-min fairly — evenly, each capped at its own request, within what the cables can carry.
 *
 * <h3>One per running server</h3>
 * <p>An instance holds every network of one server session — which nodes exist and each world's
 * solved topology. It is a field of the server's {@code ServerState}, built when a server is about to
 * start, before the first world loads and its tiles register, and dropped with it when that server has
 * stopped; the next session gets a fresh one. So a node, a console setting or a solved flow can never outlive the server it belonged
 * to, whether or not every world was unloaded cleanly on the way out. {@link SubsystemNetworkEvents}
 * drives it from the world tick and world unload.</p>
 */
public final class SubsystemNetworkManager {

    private static final int INF = 1_000_000_000;

    private final SubsystemNetworkRegistry registry = new SubsystemNetworkRegistry();
    private final dev.stannismod.stellurgy.sensor.TacticalPictures pictures =
            new dev.stannismod.stellurgy.sensor.TacticalPictures();

    public dev.stannismod.stellurgy.sensor.TacticalPictures tacticalPictures() {
        return pictures;
    }

    private final dev.stannismod.stellurgy.ship.driver.DecisionWakes decisionWakes =
            new dev.stannismod.stellurgy.ship.driver.DecisionWakes();

    public dev.stannismod.stellurgy.ship.driver.DecisionWakes decisionWakes() { return decisionWakes; }

    private final Map<SubsystemNetworkDomain, Map<Integer, WorldState>> worldStates = new HashMap<>();

    /**
     * Built by the server's {@code ServerState}, one per server session.
     */
    public SubsystemNetworkManager() {
    }

    /**
     * The networks of the server running this world.
     *
     * @throws IllegalArgumentException for a null world
     * @throws WrongSideException       for a client world: networks are solved on the server, and a
     *                                  client world has none to join or to mark
     * @throws IllegalStateException    when no server session is running, which with a server world in
     *                                  hand means the lifecycle hooks did not run
     */
    public static SubsystemNetworkManager of(World world) {
        if (world == null) {
            throw new IllegalArgumentException("subsystem networks belong to a server world, not to no world");
        }
        requireServerSide(world);
        SubsystemNetworkManager current = Stellurgy.subsystemNetworks();
        if (current == null) {
            throw new IllegalStateException("no subsystem networks: the server holding dim "
                    + world.provider.getDimension() + " has not started or has already stopped");
        }
        return current;
    }

    /**
     * The network the block at this position belongs to, or null if it is in none — and null for a
     * null domain, world or position, and on a server world while no server session is running.
     *
     * <p>SERVER ONLY. A client world throws: on an integrated server the client thread could reach
     * the server's tables by dimension, and the answer would look right while being read across
     * threads. A screen that must show network state is told it by the server, as the weapon
     * console's is.</p>
     *
     * @throws WrongSideException for a client world
     */
    public static SubsystemNetworkState getState(SubsystemNetworkDomain domain, World world, BlockPos pos) {
        if (world != null) {
            requireServerSide(world);
        }
        SubsystemNetworkManager current = Stellurgy.subsystemNetworks();
        return current == null ? null : current.stateAt(domain, world, pos);
    }

    private static void requireServerSide(World world) {
        if (world.isRemote) {
            throw new WrongSideException("a subsystem network of dim " + world.provider.getDimension(),
                    Side.SERVER, Side.CLIENT);
        }
    }

    public void register(ISubsystemNetworkNode node) {
        registry.register(node);
    }

    public void unregister(ISubsystemNetworkNode node) {
        registry.unregister(node);
    }

    /**
     * Every node of this domain on this server, as a copy the caller may iterate freely.
     */
    public Set<ISubsystemNetworkNode> snapshot(SubsystemNetworkDomain domain) {
        return registry.snapshot(domain);
    }

    /**
     * The nodes of this domain loaded in this world that are a {@code type}, as a list the caller
     * owns. A domain that needs "every X that is loaded" asks here rather than keeping its own list
     * beside this one: the registry is written at exactly the moments such a list would be.
     */
    public <T> List<T> nodesIn(SubsystemNetworkDomain domain, World world, Class<T> type) {
        return registry.nodesIn(domain, world, type);
    }

    /**
     * Call when the topology changed — a node placed, broken, or its connectivity altered.
     */
    public void markDirty(SubsystemNetworkDomain domain, World world) {
        if (domain == null || world == null || world.isRemote) {
            return;
        }
        worldState(domain, world).dirty = true;
    }

    private SubsystemNetworkState stateAt(SubsystemNetworkDomain domain, World world, BlockPos pos) {
        if (domain == null || world == null || pos == null) {
            return null;
        }
        Map<Integer, WorldState> byDim = worldStates.get(domain);
        if (byDim == null) {
            return null;
        }
        WorldState state = byDim.get(world.provider.getDimension());
        return state == null ? null : state.stateByPos.get(pos);
    }

    /**
     * Every domain's rebuild-if-dirty plus solve, for this world.
     */
    void tick(World world) {
        for (SubsystemNetworkDomain domain : registry.domains()) {
            tick(domain, world);
        }
        pictures.tick(world);
    }

    /**
     * One domain's rebuild-if-dirty plus solve, for this world. The world tick is one caller, and
     * anything that needs the network advanced without waiting on the natural tick loop is another.
     */
    public void tick(SubsystemNetworkDomain domain, World world) {
        if (domain == null || world == null || world.isRemote) {
            return;
        }
        WorldState state = worldState(domain, world);
        if (state.dirty) {
            // Topology changes are expensive; only rebuild adjacency when the network actually changed.
            state.rebuild(domain, world);
        }
        // Capacities and demands still change every tick, so max-flow is solved against the cached
        // topology each tick.
        state.solve();
    }

    /**
     * Every domain that has registered a node on this server.
     */
    public Set<SubsystemNetworkDomain> domains() {
        return registry.domains();
    }

    /**
     * This world is going away: its solved state and its nodes go with it.
     */
    void releaseWorld(World world) {
        pictures.release(world.provider.getDimension());
        for (SubsystemNetworkDomain domain : registry.domains()) {
            Map<Integer, WorldState> byDim = worldStates.get(domain);
            if (byDim != null) {
                byDim.remove(world.provider.getDimension());
            }
            registry.clearWorld(domain, world);
        }
    }

    private WorldState worldState(SubsystemNetworkDomain domain, World world) {
        Map<Integer, WorldState> byDim = worldStates.computeIfAbsent(domain, key -> new HashMap<>());
        return byDim.computeIfAbsent(world.provider.getDimension(), key -> new WorldState());
    }

    private final class WorldState {
        private boolean dirty = true;
        private final List<ComponentTopology> components = new ArrayList<>();
        private final Map<BlockPos, SubsystemNetworkState> stateByPos = new HashMap<>();

        private void rebuild(SubsystemNetworkDomain domain, World world) {
            components.clear();
            Map<BlockPos, SubsystemNetworkState> previousStateByPos = new HashMap<>(stateByPos);
            Set<SubsystemNetworkState> consumedStates = new HashSet<>();
            stateByPos.clear();

            Set<ISubsystemNetworkNode> nodes = registry.snapshot(domain);
            Map<BlockPos, ISubsystemCable> cables = new HashMap<>();
            Map<BlockPos, ISubsystemSource> sources = new HashMap<>();
            Map<BlockPos, ISubsystemSink> sinks = new HashMap<>();
            Map<BlockPos, ISubsystemNetworkController> controllers = new HashMap<>();
            // A reachability domain's components span every registered node; a flow domain's span
            // only its roles, so a registered block with no role stays beside the graph there.
            boolean spanRegistered = domain.componentsSpanRegisteredNodes();
            Map<BlockPos, ISubsystemNetworkNode> nodesByPos = new HashMap<>();
            int skippedNull = 0;
            int skippedWorld = 0;

            for (ISubsystemNetworkNode node : nodes) {
                if (node == null) {
                    skippedNull++;
                    continue;
                }
                World nodeWorld = node.getNodeWorld();
                if (nodeWorld == null || nodeWorld.provider.getDimension() != world.provider.getDimension()) {
                    skippedWorld++;
                    continue;
                }
                // Roles are not exclusive: a store is both a source and a sink, so it must land in
                // both maps. A block that is a cable is only a cable (transport, not a store).
                BlockPos nodePos = node.getNodePos();
                if (spanRegistered) {
                    nodesByPos.put(nodePos, node);
                }
                if (node instanceof ISubsystemCable) {
                    cables.put(nodePos, (ISubsystemCable) node);
                }
                if (node instanceof ISubsystemSource) {
                    sources.put(nodePos, (ISubsystemSource) node);
                }
                if (node instanceof ISubsystemSink) {
                    sinks.put(nodePos, (ISubsystemSink) node);
                }
                if (node instanceof ISubsystemNetworkController) {
                    controllers.put(nodePos, (ISubsystemNetworkController) node);
                }
            }

            if (domain.getLogger() != null) {
                domain.getLogger().info(
                        "[{}Network] rebuild dim={} snapshot={} skippedNull={} skippedWorld={} cables={} sources={} sinks={} controllers={}",
                        domain.getName(),
                        world.provider.getDimension(),
                        nodes.size(),
                        skippedNull,
                        skippedWorld,
                        cables.size(),
                        sources.size(),
                        sinks.size(),
                        controllers.size()
                );
            }

            Set<BlockPos> allPositions = new HashSet<>();
            allPositions.addAll(cables.keySet());
            allPositions.addAll(sources.keySet());
            allPositions.addAll(sinks.keySet());
            allPositions.addAll(controllers.keySet());
            allPositions.addAll(nodesByPos.keySet());

            Set<BlockPos> visited = new HashSet<>();
            for (BlockPos startPos : allPositions) {
                if (!visited.add(startPos)) {
                    continue;
                }

                Set<BlockPos> component = new HashSet<>();
                ArrayDeque<BlockPos> queue = new ArrayDeque<>();
                queue.add(startPos);

                while (!queue.isEmpty()) {
                    BlockPos current = queue.removeFirst();
                    component.add(current);
                    for (EnumFacing facing : EnumFacing.VALUES) {
                        BlockPos next = current.offset(facing);
                        if (allPositions.contains(next) && visited.add(next)) {
                            queue.add(next);
                        }
                    }
                }

                List<CableNode> componentCables = new ArrayList<>();
                List<SourceNode> componentSources = new ArrayList<>();
                List<SinkNode> componentSinks = new ArrayList<>();
                List<ISubsystemNetworkController> componentControllers = new ArrayList<>();
                // Every node once, whatever roles it plays: a domain reasoning about the component
                // as one physical object needs the membership, and a node in two role maps is still
                // one block.
                Set<ISubsystemNetworkNode> componentMembers = new LinkedHashSet<>();
                for (BlockPos pos : component) {
                    ISubsystemNetworkNode spanMember = nodesByPos.get(pos);
                    if (spanMember != null) {
                        componentMembers.add(spanMember);
                    }
                    ISubsystemCable cable = cables.get(pos);
                    if (cable != null) {
                        componentCables.add(new CableNode(pos, cable));
                        componentMembers.add(cable);
                    }
                    ISubsystemSource source = sources.get(pos);
                    if (source != null) {
                        componentSources.add(new SourceNode(pos, source));
                        componentMembers.add(source);
                    }
                    ISubsystemSink sink = sinks.get(pos);
                    if (sink != null) {
                        componentSinks.add(new SinkNode(pos, sink));
                        componentMembers.add(sink);
                    }
                    ISubsystemNetworkController controller = controllers.get(pos);
                    if (controller != null) {
                        componentControllers.add(controller);
                        componentMembers.add(controller);
                    }
                }

                List<BlockPos> componentMemberPositions = new ArrayList<>(component);
                BlockPos anchor = componentCables.isEmpty() ? startPos : componentCables.get(0).pos;

                SubsystemNetworkState state =
                        findExistingState(componentMemberPositions, previousStateByPos, consumedStates);
                if (state == null) {
                    state = domain.newState();
                }
                List<ISubsystemNetworkNode> memberList = new ArrayList<>(componentMembers);
                domain.onComponentRebuilt(state, componentControllers, memberList);
                state.clearMembers();
                state.setRoot(anchor);
                for (BlockPos pos : componentMemberPositions) {
                    state.addMember(pos);
                    stateByPos.put(pos, state);
                }

                components.add(new ComponentTopology(domain, state, componentCables, componentSources,
                        componentSinks, componentControllers, memberList));
                if (domain.getLogger() != null) {
                    domain.getLogger().info(
                            "[{}Network] component anchor={} cables={} sources={} sinks={} controllers={}",
                            domain.getName(),
                            anchor,
                            componentCables.size(),
                            componentSources.size(),
                            componentSinks.size(),
                            componentControllers.size()
                    );
                }
            }

            dirty = false;
        }

        /**
         * A rebuilt component inherits the state of whichever old network its members came from, so
         * console settings survive re-laying a line. A component that split takes a copy, because
         * two networks may not share one settings object.
         */
        private SubsystemNetworkState findExistingState(List<BlockPos> memberPositions,
                                                        Map<BlockPos, SubsystemNetworkState> previousStateByPos,
                                                        Set<SubsystemNetworkState> consumedStates) {
            SubsystemNetworkState best = null;
            for (BlockPos pos : memberPositions) {
                SubsystemNetworkState candidate = previousStateByPos.get(pos);
                if (candidate != null) {
                    best = candidate;
                    break;
                }
            }
            if (best == null) {
                return null;
            }
            if (consumedStates.add(best)) {
                return best;
            }
            return best.copy();
        }

        private void solve() {
            for (ComponentTopology component : components) {
                component.solve();
            }
        }
    }

    private static final class ComponentTopology {
        private final SubsystemNetworkDomain domain;
        private final SubsystemNetworkState state;
        private final List<CableNode> cables;
        private final List<SourceNode> sources;
        private final List<SinkNode> sinks;
        private final List<ISubsystemNetworkController> controllers;
        private final List<ISubsystemNetworkNode> members;

        private ComponentTopology(SubsystemNetworkDomain domain, SubsystemNetworkState state, List<CableNode> cables,
                                  List<SourceNode> sources, List<SinkNode> sinks,
                                  List<ISubsystemNetworkController> controllers, List<ISubsystemNetworkNode> members) {
            this.domain = domain;
            this.state = state;
            this.cables = cables;
            this.sources = sources;
            this.sinks = sinks;
            this.controllers = controllers;
            this.members = members;
        }

        private void solve() {
            if (sources.isEmpty() || sinks.isEmpty()) {
                publishDisconnected();
                return;
            }

            MaxFlowSolver solver = new MaxFlowSolver();
            int superSource = solver.addNode();
            int superSink = solver.addNode();

            // Unified port model: every node exposes a supply port (the commodity leaves here) and/or
            // a demand port (it enters here). A cable owns both, joined internally by its throughput
            // edge; a source owns only supply; a sink only demand; a store owns both. Adjacent nodes
            // are linked supplyOut(A) -> demandIn(B) at INF, so a source touching a sink connects
            // with no cable, while a cable's finite in->out edge is the only throttled link.
            Map<BlockPos, Integer> supplyOut = new HashMap<>();
            Map<BlockPos, Integer> demandIn = new HashMap<>();
            Map<BlockPos, MaxFlowSolver.EdgeRef> cableThroughputRefs = new HashMap<>();
            int totalCableCapacity = 0;

            for (CableNode cable : cables) {
                int in = solver.addNode();
                int out = solver.addNode();
                demandIn.put(cable.pos, in);
                supplyOut.put(cable.pos, out);
                int throughput = Math.max(0, cable.cable.getThroughputPerTick());
                totalCableCapacity += throughput;
                cableThroughputRefs.put(cable.pos, solver.addEdge(in, out, throughput, cable.cable));
            }

            List<MaxFlowSolver.EdgeRef> sourceRefs = new ArrayList<>();
            int totalSourceAvailable = 0;
            int totalGenerationPerTick = 0;
            for (SourceNode source : sources) {
                int sourceNode = solver.addNode();
                supplyOut.put(source.pos, sourceNode);
                int available = Math.max(0, source.source.getAvailable());
                totalSourceAvailable += available;
                totalGenerationPerTick += Math.max(0, source.source.getGenerationPerTick());
                sourceRefs.add(solver.addEdge(superSource, sourceNode, available, source.source));
            }

            List<MaxFlowSolver.EdgeRef> sinkRefs = new ArrayList<>();
            List<int[]> sinkDemand = new ArrayList<>(); // parallel to sinkRefs: [requested, priority]
            int totalSinkRequested = 0;
            int totalConsumptionPerTick = 0;
            for (SinkNode sink : sinks) {
                int sinkNode = solver.addNode();
                demandIn.put(sink.pos, sinkNode);
                int requested = Math.max(0, sink.sink.getRequested());
                totalSinkRequested += requested;
                totalConsumptionPerTick += Math.max(0, sink.sink.getConsumptionPerTick());
                // Open the demand edge at capacity 0; priority tiers below raise it to `requested`.
                sinkRefs.add(solver.addEdge(sinkNode, superSink, 0, sink.sink));
                sinkDemand.add(new int[]{requested, sink.sink.getPriority()});
            }

            // Link each supply port to the demand port of every adjacent node (INF): transport across
            // touching blocks, including the direct source->sink edge that makes cables optional.
            for (Map.Entry<BlockPos, Integer> entry : supplyOut.entrySet()) {
                int from = entry.getValue();
                for (EnumFacing facing : EnumFacing.VALUES) {
                    Integer to = demandIn.get(entry.getKey().offset(facing));
                    if (to != null) {
                        solver.addEdge(from, to, INF, null);
                    }
                }
            }

            // Priority-tiered redistribution: the tiers are served in descending priority order, each
            // on top of the flow the tiers above it already hold, so a scarce supply fills the
            // highest-priority consumers first. Within a tier the share is max-min fair (shareTier).
            TreeSet<Integer> priorityTiers = new TreeSet<>(Collections.reverseOrder());
            for (int[] demand : sinkDemand) {
                priorityTiers.add(demand[1]);
            }
            int[] requestedBySink = new int[sinkDemand.size()];
            for (int i = 0; i < requestedBySink.length; i++) {
                requestedBySink[i] = sinkDemand.get(i)[0];
            }
            int maxFlow = 0;
            for (int tier : priorityTiers) {
                List<Integer> tierSinks = new ArrayList<>();
                for (int i = 0; i < sinkRefs.size(); i++) {
                    if (sinkDemand.get(i)[1] == tier && requestedBySink[i] > 0) {
                        tierSinks.add(i);
                    }
                }
                // Position order, so the one thing order decides — who gets an indivisible remainder
                // unit — never depends on how a hash set happened to iterate.
                tierSinks.sort((a, b) -> comparePositions(sinks.get(a).pos, sinks.get(b).pos));
                maxFlow += shareTier(solver, superSource, superSink, sinkRefs, requestedBySink, tierSinks);
            }

            boolean hasCables = !cables.isEmpty();
            int saturatedCables = 0;
            BlockPos bottleneckCable = state.getRoot();
            int bottleneckUtilizationPermille = 0;

            for (MaxFlowSolver.EdgeRef ref : sourceRefs) {
                int used = ref.edge.flow;
                if (used > 0) {
                    ((ISubsystemSource) ref.owner).extract(used);
                }
            }

            for (MaxFlowSolver.EdgeRef ref : sinkRefs) {
                int used = ref.edge.flow;
                if (used > 0) {
                    ((ISubsystemSink) ref.owner).receive(used);
                }
            }

            for (Map.Entry<BlockPos, MaxFlowSolver.EdgeRef> entry : cableThroughputRefs.entrySet()) {
                int used = Math.max(0, entry.getValue().edge.flow);
                if (used > 0) {
                    ((ISubsystemCable) entry.getValue().owner).addTransferred(used);
                }
                int capacity = Math.max(0, entry.getValue().edge.capacity);
                int permille = capacity <= 0 ? 0 : (int) Math.round((used * 1000.0D) / capacity);
                if (permille >= bottleneckUtilizationPermille) {
                    bottleneckUtilizationPermille = permille;
                    bottleneckCable = entry.getKey();
                }
                if (used >= capacity && capacity > 0) {
                    saturatedCables++;
                }
            }

            state.setStatistics(
                    true,
                    statusFor(totalSourceAvailable, totalSinkRequested, maxFlow, totalCableCapacity, hasCables),
                    state.getRoot(),
                    cables.size(),
                    sources.size(),
                    sinks.size(),
                    totalSourceAvailable,
                    totalSinkRequested,
                    totalCableCapacity,
                    maxFlow,
                    saturatedCables,
                    bottleneckCable,
                    bottleneckUtilizationPermille,
                    totalGenerationPerTick,
                    totalConsumptionPerTick
            );

            publish();
        }

        private void publishDisconnected() {
            BlockPos anchor = state.getRoot();
            state.setStatistics(false, SubsystemNetworkStatus.DISCONNECTED, anchor,
                    cables.size(), sources.size(), sinks.size(), 0, 0, 0, 0, 0, anchor, 0, 0, 0);
            publish();
        }

        /**
         * One report, to everything that displays it — controllers AND cables, on every path.
         * <p>
         * The disconnected path used to skip controllers, so a console whose network had just lost
         * its last source went on showing the readout from the tick before it died. A display that
         * stops following its subject and keeps looking authoritative is the same defect twice over
         * here, because the console is also where the domain's settings are persisted.
         * <p>
         * The domain's own per-tick step runs FIRST, for the same reason and on the same one path:
         * whatever it writes into the state is part of this tick's report, and a fourth exit added
         * later cannot skip it.
         */
        private void publish() {
            domain.onComponentTicked(state, members);
            for (ISubsystemNetworkController controller : controllers) {
                controller.applyNetworkState(state);
            }
            for (CableNode cable : cables) {
                cable.cable.onNetworkStats(state);
            }
        }

        private int statusFor(int sourceAvailable, int sinkRequested, int maxFlow, int cableCapacity, boolean hasCables) {
            if (sourceAvailable <= 0 || sinkRequested <= 0) {
                return SubsystemNetworkStatus.DISCONNECTED;
            }
            int limiting = Math.min(sourceAvailable, sinkRequested);
            if (hasCables && maxFlow < limiting && maxFlow < cableCapacity) {
                return SubsystemNetworkStatus.CABLE_LIMITED;
            }
            if (sourceAvailable <= sinkRequested && maxFlow >= sourceAvailable) {
                return SubsystemNetworkStatus.SOURCE_LIMITED;
            }
            if (sinkRequested < sourceAvailable && maxFlow >= sinkRequested) {
                return SubsystemNetworkStatus.SINK_LIMITED;
            }
            return SubsystemNetworkStatus.BALANCED;
        }
    }

    /**
     * Serve one priority tier on top of whatever flow the solver already holds, and answer how much
     * it received.
     *
     * <p><b>Max-min fair, through the cables.</b> Every sink of the tier is raised by the same amount
     * at once, capped at its own request, for as long as the network can carry the raise to all of
     * them together; a sink whose request is met drops out, and so does a sink that cannot take one
     * unit more with the others where they are (a cable to it is full). The rest keep rising with
     * what is left. So a scarce supply is split evenly, a sink asking for less than its share gets
     * what it asked and leaves the surplus to the others, and nothing is ever promised that the
     * cables cannot carry, because every raise is tested as a max flow before it is kept.</p>
     *
     * <p>The tier still receives exactly its max flow: a sink left below its request could not be
     * given one unit more by ANY routing, so no augmenting path to the super sink remains. Plain max
     * flow decided the same total and split it by search order instead.</p>
     *
     * <p>Flow is an integer, so where the tier's last units cannot be split evenly (two sinks behind
     * one cable with one unit left) they go one at a time in {@code tierSinks}' order, which the
     * caller makes position order.</p>
     *
     * <p>Cost: a tier that can be served in full is one max flow. A scarce tier takes, per round, a
     * binary search over the raise (about log2 of the largest request, each step a trial max flow)
     * and one trial per still-rising sink; every round retires at least one sink, so a tier of n
     * sinks costs O(n * (n + log R)) max flows on the component's graph.</p>
     */
    private static int shareTier(MaxFlowSolver solver, int from, int to, List<MaxFlowSolver.EdgeRef> refs,
                                 int[] requested, List<Integer> tierSinks) {
        int[] given = new int[refs.size()];
        int received = 0;

        int whole = 0;
        for (int i : tierSinks) {
            whole += requested[i];
        }
        if (trialFlow(solver, from, to, refs, given, tierSinks, requested, Integer.MAX_VALUE) == whole) {
            for (int i : tierSinks) {
                given[i] = requested[i];
                refs.get(i).setCapacity(given[i]);
            }
            return solver.maxFlow(from, to);
        }

        List<Integer> rising = new ArrayList<>(tierSinks);
        while (!rising.isEmpty()) {
            int leastLeft = Integer.MAX_VALUE;
            int mostLeft = 0;
            for (int i : rising) {
                leastLeft = Math.min(leastLeft, requested[i] - given[i]);
                mostLeft = Math.max(mostLeft, requested[i] - given[i]);
            }
            // The largest equal raise every rising sink can take together.
            int low = 0;
            int high = mostLeft;
            while (low < high) {
                int mid = low + (high - low + 1) / 2;
                int wanted = 0;
                for (int i : rising) {
                    wanted += Math.min(mid, requested[i] - given[i]);
                }
                if (trialFlow(solver, from, to, refs, given, rising, requested, mid) == wanted) {
                    low = mid;
                } else {
                    high = mid - 1;
                }
            }
            if (low > 0) {
                for (int i : rising) {
                    given[i] += Math.min(low, requested[i] - given[i]);
                    refs.get(i).setCapacity(given[i]);
                }
                received += solver.maxFlow(from, to);
            }

            List<Integer> stillRising = new ArrayList<>();
            for (int i : rising) {
                if (given[i] >= requested[i]) {
                    continue;
                }
                if (low >= leastLeft) {
                    // The raise stopped because a request was met, not because the network ran out.
                    stillRising.add(i);
                } else if (trialFlow(solver, from, to, refs, given, Collections.singletonList(i), requested, 1) > 0) {
                    stillRising.add(i);
                }
            }
            if (low == 0 && stillRising.size() == rising.size()) {
                // Each could take one more alone but not all together: the indivisible remainder,
                // one unit at a time in the caller's order. The first always succeeds, so this
                // round makes progress.
                for (int i : stillRising) {
                    refs.get(i).setCapacity(given[i] + 1);
                    int got = solver.maxFlow(from, to);
                    if (got > 0) {
                        given[i] += got;
                        received += got;
                    } else {
                        refs.get(i).setCapacity(given[i]);
                    }
                }
            }
            rising = stillRising;
        }
        return received;
    }

    /**
     * The flow the solver could add if each sink in {@code raised} had {@code raise} more capacity
     * (at most up to its request) — computed and then undone, flows and capacities both.
     */
    private static int trialFlow(MaxFlowSolver solver, int from, int to, List<MaxFlowSolver.EdgeRef> refs,
                                 int[] given, List<Integer> raised, int[] requested, int raise) {
        int[] saved = solver.flows();
        for (int i : raised) {
            refs.get(i).setCapacity(given[i] + Math.min(raise, requested[i] - given[i]));
        }
        int flow = solver.maxFlow(from, to);
        for (int i : raised) {
            refs.get(i).setCapacity(given[i]);
        }
        solver.restoreFlows(saved);
        return flow;
    }

    private static int comparePositions(BlockPos a, BlockPos b) {
        if (a.getX() != b.getX()) {
            return Integer.compare(a.getX(), b.getX());
        }
        if (a.getY() != b.getY()) {
            return Integer.compare(a.getY(), b.getY());
        }
        return Integer.compare(a.getZ(), b.getZ());
    }

    private static final class CableNode {
        private final BlockPos pos;
        private final ISubsystemCable cable;

        private CableNode(BlockPos pos, ISubsystemCable cable) {
            this.pos = pos;
            this.cable = cable;
        }
    }

    private static final class SourceNode {
        private final BlockPos pos;
        private final ISubsystemSource source;

        private SourceNode(BlockPos pos, ISubsystemSource source) {
            this.pos = pos;
            this.source = source;
        }
    }

    private static final class SinkNode {
        private final BlockPos pos;
        private final ISubsystemSink sink;

        private SinkNode(BlockPos pos, ISubsystemSink sink) {
            this.pos = pos;
            this.sink = sink;
        }
    }

    /**
     * Dinic's algorithm. Small graphs (one network's blocks), rebuilt per solve.
     */
    private static final class MaxFlowSolver {
        private final List<List<Edge>> graph = new ArrayList<>();

        private int addNode() {
            graph.add(new ArrayList<>());
            return graph.size() - 1;
        }

        private EdgeRef addEdge(int from, int to, int capacity, Object owner) {
            Edge forward = new Edge(to, capacity);
            Edge backward = new Edge(from, 0);
            forward.rev = graph.get(to).size();
            backward.rev = graph.get(from).size();
            graph.get(from).add(forward);
            graph.get(to).add(backward);
            return new EdgeRef(forward, owner);
        }

        private int maxFlow(int source, int sink) {
            int flow = 0;
            int[] level = new int[graph.size()];
            while (bfs(source, sink, level)) {
                int[] next = new int[graph.size()];
                int pushed;
                while ((pushed = dfs(source, sink, INF, level, next)) > 0) {
                    flow += pushed;
                }
            }
            return flow;
        }

        /**
         * Every edge's flow, in graph order — what {@link #restoreFlows} puts back after a trial.
         */
        private int[] flows() {
            int count = 0;
            for (List<Edge> edges : graph) {
                count += edges.size();
            }
            int[] flows = new int[count];
            int k = 0;
            for (List<Edge> edges : graph) {
                for (Edge edge : edges) {
                    flows[k++] = edge.flow;
                }
            }
            return flows;
        }

        private void restoreFlows(int[] flows) {
            int k = 0;
            for (List<Edge> edges : graph) {
                for (Edge edge : edges) {
                    edge.flow = flows[k++];
                }
            }
        }

        private boolean bfs(int source, int sink, int[] level) {
            for (int i = 0; i < level.length; i++) {
                level[i] = -1;
            }
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            level[source] = 0;
            queue.add(source);
            while (!queue.isEmpty()) {
                int v = queue.removeFirst();
                for (Edge edge : graph.get(v)) {
                    if (edge.remaining() > 0 && level[edge.to] < 0) {
                        level[edge.to] = level[v] + 1;
                        queue.add(edge.to);
                    }
                }
            }
            return level[sink] >= 0;
        }

        private int dfs(int v, int sink, int pushed, int[] level, int[] next) {
            if (v == sink) {
                return pushed;
            }
            List<Edge> edges = graph.get(v);
            for (; next[v] < edges.size(); next[v]++) {
                Edge edge = edges.get(next[v]);
                if (edge.remaining() <= 0 || level[edge.to] != level[v] + 1) {
                    continue;
                }
                int tr = dfs(edge.to, sink, Math.min(pushed, edge.remaining()), level, next);
                if (tr <= 0) {
                    continue;
                }
                edge.flow += tr;
                graph.get(edge.to).get(edge.rev).flow -= tr;
                return tr;
            }
            return 0;
        }

        private static final class Edge {
            private final int to;
            // Not final: a sink's demand edge is opened tier-by-tier for priority redistribution, so
            // its capacity is raised from 0 to the requested amount between max-flow augmentations.
            private int capacity;
            private int flow;
            private int rev;

            private Edge(int to, int capacity) {
                this.to = to;
                this.capacity = capacity;
            }

            private int remaining() {
                return capacity - flow;
            }
        }

        private static final class EdgeRef {
            private final Edge edge;
            private final Object owner;

            private EdgeRef(Edge edge, Object owner) {
                this.edge = edge;
                this.owner = owner;
            }

            private void setCapacity(int capacity) {
                edge.capacity = capacity;
            }
        }
    }
}
