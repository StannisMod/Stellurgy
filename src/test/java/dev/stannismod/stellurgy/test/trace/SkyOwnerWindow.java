package dev.stannismod.stellurgy.test.trace;

/** Client-owned observations of the load listener and the renderer used by the native sky pass. */
public final class SkyOwnerWindow implements TraceWindow {
    private final java.util.Map<net.minecraft.world.World, net.minecraftforge.client.IRenderHandler> before = new java.util.IdentityHashMap<>();
    private final java.util.Map<net.minecraft.world.WorldProvider, Integer> writes = new java.util.IdentityHashMap<>();
    private final java.util.Map<net.minecraft.world.World, net.minecraftforge.client.IRenderHandler> selected = new java.util.IdentityHashMap<>();
    private final java.util.Set<net.minecraft.world.World> drawn = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<net.minecraft.world.World, Boolean>());
    private int handle;

    private SkyOwnerWindow() {}

    public static int open() {
        SkyOwnerWindow window = new SkyOwnerWindow();
        window.handle = SideTrace.client().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, SkyOwnerWindow.class);
        return 1;
    }

    public static void begin(net.minecraft.world.World world) {
        if (!world.isRemote) return;
        TestTrace.instrumentHere("sky_owner_load");
        for (SkyOwnerWindow window : SideTrace.client().windows(SkyOwnerWindow.class)) {
            window.before.put(world, raw(world.provider));
            window.writes.put(world.provider, 0);
        }
    }

    public static void assigned(net.minecraft.world.WorldProvider provider) {
        for (SkyOwnerWindow window : SideTrace.client().windows(SkyOwnerWindow.class)) {
            Integer count = window.writes.get(provider);
            if (count != null) window.writes.put(provider, count + 1);
        }
    }

    public static void loaded(net.minecraft.world.World world) {
        if (!world.isRemote) return;
        for (SkyOwnerWindow window : SideTrace.client().windows(SkyOwnerWindow.class)) {
            if (!window.before.containsKey(world)) throw new IllegalStateException("Sky load HEAD was not observed");
            com.google.gson.JsonObject record = window.record(world);
            record.addProperty("configured", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().skyOverride);
            record.addProperty("before", name(window.before.remove(world)));
            record.addProperty("after", name(raw(world.provider)));
            record.addProperty("writes", window.writes.remove(world.provider));
            emit("sky_owner_load", record);
        }
    }

    public static void selected(net.minecraft.world.World world, net.minecraftforge.client.IRenderHandler renderer) {
        for (SkyOwnerWindow window : SideTrace.client().windows(SkyOwnerWindow.class)) window.selected.put(world, renderer);
    }

    public static void drawn(net.minecraft.world.World world, net.minecraftforge.client.IRenderHandler renderer) {
        for (SkyOwnerWindow window : SideTrace.client().windows(SkyOwnerWindow.class)) {
            if (!window.drawn.add(world)) continue;
            if (!window.selected.containsKey(world)) throw new IllegalStateException("Sky selector was not observed");
            com.google.gson.JsonObject record = window.record(world);
            net.minecraftforge.client.IRenderHandler choice = window.selected.get(world);
            record.addProperty("selected", name(choice));
            record.addProperty("invoked", name(renderer));
            record.addProperty("sameInstance", choice == renderer);
            record.addProperty("field", name(raw(world.provider)));
            emit("sky_owner_draw", record);
        }
    }

    private com.google.gson.JsonObject record(net.minecraft.world.World world) {
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("handle", handle);
        record.addProperty("dim", world.provider.getDimension());
        record.addProperty("provider", world.provider.getClass().getSimpleName());
        return record;
    }

    private static net.minecraftforge.client.IRenderHandler raw(net.minecraft.world.WorldProvider provider) {
        return ((dev.stannismod.stellurgy.test.mixin.WorldProviderSkyAccess) provider).stellurgyTest$rawSkyRenderer();
    }

    private static String name(net.minecraftforge.client.IRenderHandler renderer) {
        return renderer == null ? "none" : renderer.getClass().getSimpleName();
    }

    private static void emit(String type, com.google.gson.JsonObject record) {
        String body = record.toString();
        TestTrace.recordHere(type, body.substring(1, body.length() - 1));
    }
}
