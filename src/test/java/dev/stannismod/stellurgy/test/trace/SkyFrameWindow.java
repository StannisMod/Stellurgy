package dev.stannismod.stellurgy.test.trace;

/** One completed native sky frame, including an unchanged frame; never waits for its contents. */
public final class SkyFrameWindow implements TraceWindow {
    private final int dimension;
    private int handle;
    private boolean captured;
    private final com.google.gson.JsonArray classifications = new com.google.gson.JsonArray();
    private final com.google.gson.JsonArray billboards = new com.google.gson.JsonArray();
    private com.google.gson.JsonObject pendingBody;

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
            record.add("billboards", window.billboards);
            String json = record.toString();
            TestTrace.recordHere("sky_frame_sample", json.substring(1, json.length() - 1));
        }
    }

    public static void beginFrame(int dimension) {
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured || window.dimension != dimension) continue;
            while (window.billboards.size() > 0) window.billboards.remove(window.billboards.size() - 1);
            window.pendingBody = null;
        }
    }

    public static void sized(dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody body,
                             double radiusChartBlocks, double distanceChartBlocks, float halfSizeSkyUnits) {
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
            record.addProperty("lawRadiusChartBlocks", radiusChartBlocks);
            record.addProperty("lawDistanceChartBlocks", distanceChartBlocks);
            record.addProperty("lawHalfSizeSkyUnits", halfSizeSkyUnits);
            record.add("vertices", new com.google.gson.JsonArray());
            window.pendingBody = record;
        }
    }

    public static void vertex(double xSkyUnits, double ySkyUnits, double zSkyUnits) {
        int dimension = net.minecraft.client.Minecraft.getMinecraft().world.provider.getDimension();
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured || window.dimension != dimension) continue;
            if (window.pendingBody == null) throw new IllegalStateException("No size observation preceded the body vertex");
            com.google.gson.JsonArray vertex = new com.google.gson.JsonArray();
            vertex.add(xSkyUnits);
            vertex.add(ySkyUnits);
            vertex.add(zSkyUnits);
            window.pendingBody.getAsJsonArray("vertices").add(vertex);
        }
    }

    public static void submitted() {
        int dimension = net.minecraft.client.Minecraft.getMinecraft().world.provider.getDimension();
        for (SkyFrameWindow window : SideTrace.client().windows(SkyFrameWindow.class)) {
            if (window.captured || window.dimension != dimension) continue;
            if (window.pendingBody == null) throw new IllegalStateException("No body input preceded the submitted quad");
            java.nio.FloatBuffer model = org.lwjgl.BufferUtils.createFloatBuffer(16);
            java.nio.FloatBuffer projection = org.lwjgl.BufferUtils.createFloatBuffer(16);
            java.nio.IntBuffer viewport = org.lwjgl.BufferUtils.createIntBuffer(16);
            java.nio.FloatBuffer projected = org.lwjgl.BufferUtils.createFloatBuffer(3);
            org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_MODELVIEW_MATRIX, model);
            org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_PROJECTION_MATRIX, projection);
            org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
            boolean resolved = org.lwjgl.util.glu.GLU.gluProject(0F, 0F, 0F, model, projection, viewport, projected);
            window.pendingBody.addProperty("projectionResolved", resolved);
            if (resolved) {
                window.pendingBody.addProperty("centrePixelX", projected.get(0));
                window.pendingBody.addProperty("centrePixelY", viewport.get(3) - projected.get(1));
            }
            window.billboards.add(window.pendingBody);
            window.pendingBody = null;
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
