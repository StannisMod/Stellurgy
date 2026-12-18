package dev.stannismod.stellurgy.test.trace;

/** One completed native sky frame, including an unchanged frame; never waits for its contents. */
public final class SkyFrameWindow implements TraceWindow {
    private final int dimension;
    private int handle;
    private boolean captured;
    private final com.google.gson.JsonArray classifications = new com.google.gson.JsonArray();
    private final com.google.gson.JsonArray drawnBodies = new com.google.gson.JsonArray();

    private SkyFrameWindow(int dimension) {
        this.dimension = dimension;
    }

    public static int open(int dimension) {
        SkyFrameWindow window = new SkyFrameWindow(dimension);
        window.handle = SideTrace.client().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, SkyFrameWindow.class);
        return 1;
    }

    public static void completed(int dimension, int bodies, int clouds, int labels,
                                  com.google.gson.JsonObject details) {
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured || window.dimension != dimension) continue;
            window.captured = true;
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("handle", window.handle);
            record.addProperty("dim", dimension);
            record.addProperty("bodies", bodies);
            record.addProperty("nebulae", clouds);
            record.addProperty("labels", labels);
            record.add("details", details);
            record.add("classifications", window.classifications);
            record.add("drawnBodies", window.drawnBodies);
            String json = record.toString();
            TestTrace.recordHere("sky_frame_sample", json.substring(1, json.length() - 1));
        }
    }

    public static void beginFrame(int dimension) {
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured || window.dimension != dimension) continue;
            while (window.drawnBodies.size() > 0) window.drawnBodies.remove(window.drawnBodies.size() - 1);
        }
    }

    /**
     * One body the native sky attempted for the frame being drawn — the identity production drew it
     * under and the observer→body vector it was drawn from. Every {@code drawBody} attempt is
     * recorded, matching the frame record's own {@code bodies} count, which counts attempts: a body
     * whose bearing degenerates is counted by both while emitting nothing.
     */
    public static void drawn(dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody body) {
        int dimension = net.minecraft.client.Minecraft.getMinecraft().world.provider.getDimension();
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured || window.dimension != dimension) continue;
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("dimId", body.dimId);
            record.addProperty("kindOrdinal", body.kindOrdinal);
            record.addProperty("sourceRadiusChartBlocks", body.radiusBlocks);
            record.addProperty("sourceXChartBlocks", body.localX);
            record.addProperty("sourceYChartBlocks", body.localY);
            record.addProperty("sourceZChartBlocks", body.localZ);
            window.drawnBodies.add(record);
        }
    }

    public static void classified(int appearance, boolean dark) {
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured) continue;
            com.google.gson.JsonObject result = new com.google.gson.JsonObject();
            result.addProperty("appearance", appearance);
            result.addProperty("dark", dark);
            window.classifications.add(result);
        }
    }
}
