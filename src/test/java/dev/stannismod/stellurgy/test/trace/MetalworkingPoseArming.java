package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;

import java.util.ArrayList;
import java.util.List;

/**
 * Work-progress snapshot applied around EVERY matching render of one already formed cutting or
 * rolling multiblock while the window is open, and restored at that render's return.
 *
 * <p>A window stays armed for its whole open lifetime rather than for one frame: the screenshot
 * bridge captures the end of a frame after this call, so every frame drawn between {@link #open}
 * and {@link #close} draws with the snapshot and restores the tile's original progress fields before
 * the renderer returns. Each such render records one {@code metalworking_pose} carrying the progress
 * seen by the renderer, the spin angles forwarded through its X/Z {@code glRotatef} calls, a census
 * of the renderer's live {@code WavefrontObject}, and the restored field values.</p>
 */
public final class MetalworkingPoseArming implements TraceWindow {

    /** Compile-time constants naming the two machine kinds. */
    public static final int KIND_CUTTING = 1;
    public static final int KIND_ROLLING = 2;

    private final int dimension, x, y, z, kind, elapsedWorkTicks, totalWorkTicks;
    private int handle;
    private int oldElapsed, oldTotal;
    private final List<Float> spinAngles = new ArrayList<>();
    private JsonObject modelCensus;

    private MetalworkingPoseArming(int dimension, int x, int y, int z, int kind,
                                   int elapsedWorkTicks, int totalWorkTicks) {
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.kind = kind;
        this.elapsedWorkTicks = elapsedWorkTicks;
        this.totalWorkTicks = totalWorkTicks;
    }

    public static int open(int dimension, int x, int y, int z, int kind,
                           int elapsedWorkTicks, int totalWorkTicks) {
        if (kind != KIND_CUTTING && kind != KIND_ROLLING) {
            throw new IllegalArgumentException("metalworking pose kind must be KIND_CUTTING or KIND_ROLLING");
        }
        if (totalWorkTicks <= 0 || elapsedWorkTicks < 0) {
            throw new IllegalArgumentException("a running pose snapshot needs a positive duration and non-negative progress");
        }
        MetalworkingPoseArming request = new MetalworkingPoseArming(
                dimension, x, y, z, kind, elapsedWorkTicks, totalWorkTicks);
        request.handle = SideTrace.client().open(request);
        return request.handle;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, MetalworkingPoseArming.class);
        return 0;
    }

    /** Applies only at the renderer's entry, before the subject reads progress or draws a part. */
    public static MetalworkingPoseArming take(TileMultiblockMachine tile, WavefrontObject model, int kind) {
        for (MetalworkingPoseArming request : SideTrace.client().windows(MetalworkingPoseArming.class)) {
            if (request.kind == kind
                    && tile.getWorld().provider.getDimension() == request.dimension
                    && tile.getPos().getX() == request.x
                    && tile.getPos().getY() == request.y
                    && tile.getPos().getZ() == request.z) {
                request.oldElapsed = tile.getProgress(0);
                request.oldTotal = tile.getTotalProgress(0);
                request.modelCensus = censusOf(model);
                request.spinAngles.clear();
                tile.setTotalProgress(0, request.totalWorkTicks);
                tile.setProgress(0, request.elapsedWorkTicks);
                return request;
            }
        }
        return null;
    }

    /** Fed by the renderer's own glRotatef redirect, which forwards every call to GL unchanged. */
    public void rotation(float degrees, float x, float y, float z) {
        if (kind == KIND_CUTTING && x == 1F && y == 0F && z == 0F) {
            spinAngles.add(degrees);
        } else if (kind == KIND_ROLLING && x == 0F && y == 0F && z == 1F) {
            spinAngles.add(degrees);
        }
    }

    public void finish(TileMultiblockMachine tile) {
        try {
            int renderedElapsed = tile.getProgress(0);
            int renderedTotal = tile.getTotalProgress(0);
            boolean running = tile.isRunning();
            boolean complete = tile.isComplete();
            boolean canRender = tile.canRender();
            tile.setProgress(0, oldElapsed);
            tile.setTotalProgress(0, oldTotal);

            JsonArray angles = new JsonArray();
            for (Float angle : spinAngles) {
                angles.add(angle);
            }
            JsonObject payload = new JsonObject();
            payload.addProperty("handle", handle);
            payload.addProperty("kind", kind);
            payload.addProperty("elapsed", renderedElapsed);
            payload.addProperty("total", renderedTotal);
            payload.addProperty("running", running);
            payload.addProperty("complete", complete);
            payload.addProperty("canRender", canRender);
            payload.addProperty("originalElapsed", oldElapsed);
            payload.addProperty("originalTotal", oldTotal);
            payload.addProperty("restoredElapsed", tile.getProgress(0));
            payload.addProperty("restoredTotal", tile.getTotalProgress(0));
            payload.add("angles", angles);
            payload.add("model", modelCensus != null ? modelCensus : new JsonObject());
            String full = payload.toString();
            TestTrace.recordHere("metalworking_pose", full.substring(1, full.length() - 1));
        } finally {
            tile.setProgress(0, oldElapsed);
            tile.setTotalProgress(0, oldTotal);
        }
    }

    private static JsonObject censusOf(WavefrontObject model) {
        JsonObject out = new JsonObject();
        if (model == null) {
            out.addProperty("nullModel", true);
            return out;
        }
        JsonArray groups = new JsonArray();
        JsonObject facesByGroup = new JsonObject();
        JsonObject boundsByGroup = new JsonObject();
        int untextured = 0;
        int totalFaces = 0;
        for (GroupObject group : model.groupObjects) {
            groups.add(group.name);
            int faceCount = group.faces.size();
            facesByGroup.addProperty(group.name, faceCount);
            totalFaces += faceCount;
            if (group.drawMode != DefaultVertexFormats.POSITION_TEX_NORMAL) {
                untextured++;
            }
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            boolean any = false;
            for (Face face : group.faces) {
                if (face.vertices == null) {
                    continue;
                }
                for (Vertex v : face.vertices) {
                    if (v == null) {
                        continue;
                    }
                    any = true;
                    minX = Math.min(minX, v.x);
                    minY = Math.min(minY, v.y);
                    minZ = Math.min(minZ, v.z);
                    maxX = Math.max(maxX, v.x);
                    maxY = Math.max(maxY, v.y);
                    maxZ = Math.max(maxZ, v.z);
                }
            }
            if (any) {
                JsonArray box = new JsonArray();
                box.add(minX);
                box.add(minY);
                box.add(minZ);
                box.add(maxX);
                box.add(maxY);
                box.add(maxZ);
                boundsByGroup.add(group.name, box);
            }
        }
        out.addProperty("nullModel", false);
        out.addProperty("groupCount", model.groupObjects.size());
        out.add("groups", groups);
        out.addProperty("untexturedGroupCount", untextured);
        out.addProperty("totalFaces", totalFaces);
        out.add("facesByGroup", facesByGroup);
        out.add("boundsByGroup", boundsByGroup);
        return out;
    }
}
