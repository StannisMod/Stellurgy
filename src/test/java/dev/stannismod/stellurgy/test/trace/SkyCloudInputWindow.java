package dev.stannismod.stellurgy.test.trace;

/** Owns a real ServerView fed by the real codec, isolated from the connection's periodic broadcasts. */
public final class SkyCloudInputWindow implements TraceWindow {
    private final int dimension;
    private final dev.stannismod.stellurgy.client.ServerView view;

    private SkyCloudInputWindow(int dimension) {
        this.dimension = dimension;
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.world == null || mc.world.provider.getDimension() != dimension || mc.getConnection() == null)
            throw new IllegalStateException("The sky fixture needs its actual connected client world");
        view = dev.stannismod.stellurgy.test.mixin.MixinSkyViewFactory.stellurgyTest$newView(mc.getConnection().getNetworkManager());
        accept(false);
    }

    public static int open(int dimension) {
        return SideTrace.client().open(new SkyCloudInputWindow(dimension));
    }

    public static int empty(int handle) {
        SideTrace.client().window(handle, SkyCloudInputWindow.class).accept(true);
        return 1;
    }

    public static int populated(int handle) {
        SideTrace.client().window(handle, SkyCloudInputWindow.class).accept(false);
        return 1;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, SkyCloudInputWindow.class);
        return 1;
    }

    private void accept(boolean empty) {
        java.util.Map<Integer, java.util.List<dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody>> bodies =
                new java.util.LinkedHashMap<>();
        bodies.put(dimension, java.util.Collections.emptyList());
        java.util.List<dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula> clouds = new java.util.ArrayList<>();
        if (!empty) for (dev.stannismod.stellurgy.universe.Nebula.Appearance appearance
                : dev.stannismod.stellurgy.universe.Nebula.Appearance.values()) {
            int axis = appearance.ordinal() % 3;
            clouds.add(new dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula(
                    axis == 0 ? 1F : 0F, axis == 1 ? 1F : 0F, axis == 2 ? 1F : 0F,
                    (float) (Math.PI / 12D), appearance.ordinal(), 0.5F));
        }
        java.util.Map<Integer, java.util.List<dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula>> skies =
                new java.util.LinkedHashMap<>();
        skies.put(dimension, clouds);
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        try {
            dev.stannismod.stellurgy.network.PacketSystemBodiesSync.forDims(bodies, skies).write(bytes);
            dev.stannismod.stellurgy.network.PacketSystemBodiesSync decoded = new dev.stannismod.stellurgy.network.PacketSystemBodiesSync();
            decoded.readClient(bytes);
            if (bytes.isReadable()) throw new IllegalStateException("The sky fixture codec left unread bytes");
            view.acceptSky(decoded.payload(), decoded.nebulaPayload());
        } finally { bytes.release(); }
    }

    /** The unarmed path is the ordinary live connection; an armed window owns only this renderer's input. */
    public static dev.stannismod.stellurgy.client.ServerView inputOrLive() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        SkyCloudInputWindow selected = null;
        for (SkyCloudInputWindow window : SideTrace.client().windows(SkyCloudInputWindow.class)) {
            if (mc.world != null && window.dimension == mc.world.provider.getDimension()) {
                if (selected != null) throw new IllegalStateException("Two sky input fixtures own the same world");
                selected = window;
            }
        }
        return selected == null ? dev.stannismod.stellurgy.client.ServerView.current() : selected.view;
    }
}
