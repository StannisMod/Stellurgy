package dev.stannismod.stellurgy.test.trace;

/** Whole server frames expose missing and duplicate world-tick handoffs, even if no solve returns. */
public final class SubsystemTickWindow implements TraceWindow {
    private final net.minecraft.world.World world;
    private final dev.stannismod.stellurgy.affs.te.TileEntityShieldCable cable;
    private final int serverTicks;
    private final com.google.gson.JsonArray frames = new com.google.gson.JsonArray();
    private com.google.gson.JsonArray samples;
    private int handle, returned;
    private long beforeWorldTime;
    private boolean inTick, completed;

    private SubsystemTickWindow(int dimension, int x, int y, int z, int serverTicks) {
        if (serverTicks <= 0) throw new IllegalArgumentException("A recording needs a positive server tick span");
        world = net.minecraftforge.common.DimensionManager.getWorld(dimension);
        net.minecraft.util.math.BlockPos position = new net.minecraft.util.math.BlockPos(x, y, z);
        if (world == null || !world.isBlockLoaded(position)) throw new IllegalStateException("The selected cable's world/chunk is not loaded");
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(position);
        if (!(tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldCable))
            throw new IllegalStateException("No shield cable at " + position);
        cable = (dev.stannismod.stellurgy.affs.te.TileEntityShieldCable) tile;
        if (!dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.of(world).nodesIn(
                cable.getNetworkDomain(), world, dev.stannismod.stellurgy.subsystem.network.ISubsystemCable.class).contains(cable))
            throw new IllegalStateException("The cable has not registered with its server session");
        this.serverTicks = serverTicks;
    }

    public static int openSpan(int dimension, int x, int y, int z, int serverTicks) {
        SubsystemTickWindow window = new SubsystemTickWindow(dimension, x, y, z, serverTicks);
        window.handle = SideTrace.here().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.here().close(handle, SubsystemTickWindow.class);
        return 1;
    }

    public static void beginServerTick(net.minecraft.server.MinecraftServer server) {
        TestTrace.instrumentServer("subsystem_tick_frame_entry");
        for (SubsystemTickWindow window : SideTrace.server(server).windows(SubsystemTickWindow.class)) {
            if (window.completed) continue;
            window.inTick = true;
            window.beforeWorldTime = window.world.getTotalWorldTime();
            window.returned = 0;
            window.samples = new com.google.gson.JsonArray();
        }
    }

    public static void componentReturned(dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState state,
            java.util.List<dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode> members) {
        TestTrace.instrumentHere("subsystem_tick_component_return");
        for (SubsystemTickWindow window : SideTrace.here().windows(SubsystemTickWindow.class)) {
            if (!window.inTick || window.completed) continue;
            for (dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode node : members) {
                if (node != window.cable) continue;
                window.returned++;
                com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
                sample.addProperty("connected", state.isConnected());
                sample.addProperty("delivered", state.getDeliveredFlow());
                sample.addProperty("sources", state.getSourceCount());
                sample.addProperty("sinks", state.getSinkCount());
                window.samples.add(sample);
            }
        }
    }

    public static void endServerTick(net.minecraft.server.MinecraftServer server) {
        TestTrace.instrumentServer("subsystem_tick_frame_return");
        for (SubsystemTickWindow window : SideTrace.server(server).windows(SubsystemTickWindow.class)) {
            if (!window.inTick || window.completed) continue;
            window.inTick = false;
            com.google.gson.JsonObject frame = new com.google.gson.JsonObject();
            frame.addProperty("worldBefore", window.beforeWorldTime);
            frame.addProperty("worldAfter", window.world.getTotalWorldTime());
            frame.addProperty("completedSolves", window.returned);
            frame.add("samples", window.samples);
            window.frames.add(frame);
            if (window.frames.size() != window.serverTicks) continue;
            window.completed = true;
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("handle", window.handle);
            record.addProperty("dimension", window.world.provider.getDimension());
            record.addProperty("cable", window.cable.getPos().toLong());
            record.add("frames", window.frames);
            String body = record.toString();
            TestTrace.record(window.world, "subsystem_tick_span_returned", body.substring(1, body.length() - 1));
        }
    }
}
