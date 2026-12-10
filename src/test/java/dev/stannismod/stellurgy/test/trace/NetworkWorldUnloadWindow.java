package dev.stannismod.stellurgy.test.trace;

/** Holds the real world identity across its Forge unload callback, without loading or solving it. */
public final class NetworkWorldUnloadWindow implements TraceWindow {
    private final net.minecraft.world.World world;
    private final dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager manager;
    private final com.google.gson.JsonObject before;
    private int handle;
    private boolean completed;

    private NetworkWorldUnloadWindow(int dimension) {
        world = net.minecraftforge.common.DimensionManager.getWorld(dimension);
        manager = dev.stannismod.stellurgy.Stellurgy.subsystemNetworks();
        if (world == null || manager == null) throw new IllegalStateException("No live world/session for " + dimension);
        before = snapshot();
    }

    public static int open(int dimension) {
        NetworkWorldUnloadWindow window = new NetworkWorldUnloadWindow(dimension);
        window.handle = SideTrace.here().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.here().close(handle, NetworkWorldUnloadWindow.class);
        return 1;
    }

    public static void unloaded(net.minecraft.world.World world) {
        if (world == null || world.isRemote) return;
        for (NetworkWorldUnloadWindow window : SideTrace.of(world).windows(NetworkWorldUnloadWindow.class)) {
            if (window.world != world || window.completed) continue;
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("handle", window.handle);
            record.addProperty("eventDimension", world.provider.getDimension());
            record.add("before", window.before);
            record.add("after", window.snapshot());
            window.completed = true;
            String body = record.toString();
            TestTrace.record(world, "subsystem_world_unload_returned", body.substring(1, body.length() - 1));
        }
    }

    private com.google.gson.JsonObject snapshot() {
        com.google.gson.JsonObject result = new com.google.gson.JsonObject();
        for (java.util.Map.Entry<dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain, ? extends java.util.Map<Integer, ?>>
                entry : ((NetworkWorldStateAccess) (Object) manager).stellurgyTest$worldStates().entrySet()) {
            com.google.gson.JsonObject domain = new com.google.gson.JsonObject();
            com.google.gson.JsonArray dimensions = new com.google.gson.JsonArray();
            for (Integer dimension : new java.util.TreeSet<>(entry.getValue().keySet())) dimensions.add(dimension);
            domain.add("dimensions", dimensions);
            domain.addProperty("targetNodes", manager.nodesIn(entry.getKey(), world,
                    dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode.class).size());
            result.add(entry.getKey().getName(), domain);
        }
        return result;
    }
}
