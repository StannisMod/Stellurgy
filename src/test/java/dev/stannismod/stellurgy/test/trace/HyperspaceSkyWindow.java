package dev.stannismod.stellurgy.test.trace;

/** A completed native sky pass, including a false hyperspace selection or an unpainted corridor. */
public final class HyperspaceSkyWindow implements TraceWindow {
    private final int dimension;
    private int handle;
    private boolean active;
    private boolean captured;
    private Boolean selection;
    private int rings;
    private int cellBackdrops;

    private HyperspaceSkyWindow(int dimension) { this.dimension = dimension; }

    public static int open(int dimension) {
        HyperspaceSkyWindow window = new HyperspaceSkyWindow(dimension);
        window.handle = SideTrace.client().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, HyperspaceSkyWindow.class);
        return 1;
    }

    public static int sneakKeyCode() {
        return net.minecraft.client.Minecraft.getMinecraft().gameSettings.keyBindSneak.getKeyCode();
    }

    public static void begin(net.minecraft.world.World world) {
        for (HyperspaceSkyWindow window : SideTrace.client().windows(HyperspaceSkyWindow.class)) {
            if (window.captured || window.dimension != world.provider.getDimension()) continue;
            window.active = true;
            window.selection = null;
            window.rings = 0;
            window.cellBackdrops = 0;
        }
    }

    public static void selected(net.minecraft.world.World world, boolean selected) {
        if (world == null || !world.isRemote) return;
        for (HyperspaceSkyWindow window : SideTrace.client().windows(HyperspaceSkyWindow.class)) {
            if (window.active && !window.captured && window.dimension == world.provider.getDimension())
                window.selection = selected;
        }
    }

    public static void ring(net.minecraft.world.World world) {
        for (HyperspaceSkyWindow window : SideTrace.client().windows(HyperspaceSkyWindow.class)) {
            if (window.active && !window.captured && window.dimension == world.provider.getDimension()) window.rings++;
        }
    }

    public static void cellBackdrop() {
        net.minecraft.world.World world = net.minecraft.client.Minecraft.getMinecraft().world;
        for (HyperspaceSkyWindow window : SideTrace.client().windows(HyperspaceSkyWindow.class)) {
            if (window.active && !window.captured && window.dimension == world.provider.getDimension()) window.cellBackdrops++;
        }
    }

    public static void completed(net.minecraft.world.World world) {
        for (HyperspaceSkyWindow window : SideTrace.client().windows(HyperspaceSkyWindow.class)) {
            if (!window.active || window.captured || window.dimension != world.provider.getDimension()) continue;
            window.captured = true;
            window.active = false;
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("handle", window.handle);
            record.addProperty("dim", world.provider.getDimension());
            record.addProperty("advertisedHyperDim", dev.stannismod.stellurgy.Stellurgy.proxy.clientHyperspaceDimId());
            record.addProperty("selection", window.selection);
            record.addProperty("rings", window.rings);
            record.addProperty("cellBackdrops", window.cellBackdrops);
            record.addProperty("sneaking", net.minecraft.client.Minecraft.getMinecraft().player.isSneaking());
            net.minecraft.entity.Entity riding = net.minecraft.client.Minecraft.getMinecraft().player.getRidingEntity();
            record.addProperty("riding", riding != null);
            record.addProperty("ridingType", riding == null ? "none" : riding.getClass().getName());
            String payload = record.toString();
            TestTrace.recordHere("hyperspace_sky_sample", payload.substring(1, payload.length() - 1));
        }
    }
}
