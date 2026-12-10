package dev.stannismod.stellurgy.test.trace;

/** Keeps object identities across local servers; ownership is the client's lifetime. */
public final class IntegratedNetworkSessionWindow implements TraceWindow {
    private final net.minecraft.util.math.BlockPos position;
    private final java.util.Set<Integer> remoteSlots = new java.util.HashSet<>();
    private dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager previous, active;
    private net.minecraft.server.MinecraftServer previousServer, activeServer;
    private int handle, session;

    private IntegratedNetworkSessionWindow(int x, int y, int z) {
        position = new net.minecraft.util.math.BlockPos(x, y, z);
        for (int dimension : net.minecraftforge.common.DimensionManager.getStaticDimensionIDs()) {
            if (net.minecraftforge.common.DimensionManager.getProviderType(dimension)
                    == dev.stannismod.stellurgy.space.SpaceSlotPool.slotType) remoteSlots.add(dimension);
        }
        if (remoteSlots.isEmpty()) throw new IllegalStateException("The remote server has supplied no slot dimensions");
    }

    public static int openAt(int x, int y, int z) {
        IntegratedNetworkSessionWindow window = new IntegratedNetworkSessionWindow(x, y, z);
        window.handle = SideTrace.client().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, IntegratedNetworkSessionWindow.class);
        return 1;
    }

    public static void began() {
        com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap.noteInstrumentEntered(
                "integrated_network_session_began");
        for (IntegratedNetworkSessionWindow window : SideTrace.client().windows(IntegratedNetworkSessionWindow.class)) {
            synchronized (window) {
                window.session++;
                window.active = dev.stannismod.stellurgy.Stellurgy.subsystemNetworks();
                window.publish("began", window.active != null && window.active != window.previous);
            }
        }
    }

    public static void remoteReleased() {
        com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap.noteInstrumentEntered(
                "integrated_network_session_remoteReleased");
        for (IntegratedNetworkSessionWindow window : SideTrace.client().windows(IntegratedNetworkSessionWindow.class)) {
            synchronized (window) {
                boolean released = true;
                for (int dimension : window.remoteSlots) {
                    if (net.minecraftforge.common.DimensionManager.isDimensionRegistered(dimension)) released = false;
                }
                window.publish("remoteReleased", released);
            }
        }
    }

    public static void registered(dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager receiver,
                                  dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode node) {
        com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap.noteInstrumentEntered(
                "integrated_network_session_registered");
        if (node.getNodeWorld().isRemote || node.getNodeWorld().provider.getDimension() != 0) return;
        for (IntegratedNetworkSessionWindow window : SideTrace.client().windows(IntegratedNetworkSessionWindow.class)) {
            if (!window.position.equals(node.getNodePos())) continue;
            synchronized (window) {
                net.minecraft.server.MinecraftServer server = node.getNodeWorld().getMinecraftServer();
                window.publish("registered", receiver == window.active
                        && receiver == dev.stannismod.stellurgy.Stellurgy.subsystemNetworks()
                        && receiver != window.previous && server != null && server != window.previousServer);
                window.activeServer = server;
            }
        }
    }

    public static void ended() {
        com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap.noteInstrumentEntered(
                "integrated_network_session_ended");
        for (IntegratedNetworkSessionWindow window : SideTrace.client().windows(IntegratedNetworkSessionWindow.class)) {
            synchronized (window) {
                window.publish("ended", dev.stannismod.stellurgy.Stellurgy.subsystemNetworks() == null);
                window.previous = window.active;
                window.previousServer = window.activeServer;
                window.active = null;
                window.activeServer = null;
            }
        }
    }

    private void publish(String phase, boolean valid) {
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("handle", handle);
        record.addProperty("session", session);
        record.addProperty("phase", phase);
        record.addProperty("valid", valid);
        record.addProperty("position", position.toLong());
        String body = record.toString();
        com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap.recordEvent(
                "integrated_network_session", body.substring(1, body.length() - 1));
    }
}
