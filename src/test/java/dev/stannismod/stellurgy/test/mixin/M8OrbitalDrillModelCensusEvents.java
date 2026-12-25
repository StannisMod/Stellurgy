package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.TextureCoordinate;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderOrbitalLaserDrill;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pure-read census of the orbital laser drill renderer's loaded OBJ at the return of each complete
 * overworld render: group names, face counts, vertex format, per-face swatch UV concentration and
 * the model-local emitter bore geometry relative to the code-drawn laser's exit column. Records
 * only; never cancels, never mutates tile or model state.
 */
@Mixin(RenderOrbitalLaserDrill.class)
public abstract class M8OrbitalDrillModelCensusEvents {

    @Shadow private WavefrontObject model;

    @Inject(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$recordModelCensus(TileEntity tile, double x, double y, double z,
                                                float partial, int destroyStage, float alpha,
                                                CallbackInfo ci) {
        if (model == null || !(tile instanceof TileMultiBlock)) {
            return;
        }
        TileMultiBlock machine = (TileMultiBlock) tile;
        if (!machine.isComplete() || tile.getWorld() == null
                || tile.getWorld().provider.getDimension() != 0) {
            return;
        }

        int untextured = 0;
        int nonTri = 0;
        int untexFaces = 0;
        int coreGroups = 0;
        double maxUvSpan = 0.0D;
        double minVertDist = -1.0D;
        double modelMinY = 0.0D;
        boolean anyVertex = false;
        double coreMinX = 0.0D, coreMaxX = 0.0D, coreMinZ = 0.0D, coreMaxZ = 0.0D;
        boolean coreInit = false;

        JsonArray groups = new JsonArray();
        for (GroupObject group : model.groupObjects) {
            boolean textured = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
            if (!textured) {
                untextured++;
            }
            if (group.glDrawingMode != GL11.GL_TRIANGLES) {
                nonTri++;
            }
            boolean isCore = "EmitterCore".equals(group.name);
            if (isCore) {
                coreGroups++;
            }
            for (Face face : group.faces) {
                if (face.textureCoordinates != null && face.textureCoordinates.length == 3
                        && face.vertices != null && face.vertices.length == 3) {
                    float uMin = face.textureCoordinates[0].u, uMax = uMin;
                    float vMin = face.textureCoordinates[0].v, vMax = vMin;
                    for (int k = 1; k < 3; k++) {
                        TextureCoordinate tc = face.textureCoordinates[k];
                        uMin = Math.min(uMin, tc.u);
                        uMax = Math.max(uMax, tc.u);
                        vMin = Math.min(vMin, tc.v);
                        vMax = Math.max(vMax, tc.v);
                    }
                    maxUvSpan = Math.max(maxUvSpan, Math.max(uMax - uMin, vMax - vMin));
                } else {
                    untexFaces++;
                }
                if (face.vertices != null) {
                    for (Vertex v : face.vertices) {
                        if (v == null) {
                            continue;
                        }
                        double radial = Math.hypot(v.x + 0.5D, v.z + 4.5D);
                        if (minVertDist < 0.0D || radial < minVertDist) {
                            minVertDist = radial;
                        }
                        if (!anyVertex) {
                            modelMinY = v.y;
                            anyVertex = true;
                        } else {
                            modelMinY = Math.min(modelMinY, v.y);
                        }
                        if (isCore) {
                            if (!coreInit) {
                                coreMinX = coreMaxX = v.x;
                                coreMinZ = coreMaxZ = v.z;
                                coreInit = true;
                            } else {
                                coreMinX = Math.min(coreMinX, v.x);
                                coreMaxX = Math.max(coreMaxX, v.x);
                                coreMinZ = Math.min(coreMinZ, v.z);
                                coreMaxZ = Math.max(coreMaxZ, v.z);
                            }
                        }
                    }
                }
            }
            JsonObject g = new JsonObject();
            g.addProperty("name", group.name);
            g.addProperty("faces", group.faces.size());
            g.addProperty("textured", textured);
            groups.add(g);
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("x", tile.getPos().getX());
        payload.addProperty("y", tile.getPos().getY());
        payload.addProperty("z", tile.getPos().getZ());
        payload.addProperty("canRender", machine.canRender());
        payload.addProperty("complete", machine.isComplete());
        payload.addProperty("running", tile instanceof TileOrbitalLaserDrill
                && ((TileOrbitalLaserDrill) tile).isRunning());
        payload.addProperty("groupCount", model.groupObjects.size());
        payload.addProperty("untextured", untextured);
        payload.addProperty("nonTri", nonTri);
        payload.addProperty("untexFaces", untexFaces);
        payload.addProperty("maxUvSpan", maxUvSpan);
        payload.addProperty("minBeamAxisDist", minVertDist);
        payload.addProperty("modelMinY", modelMinY);
        payload.addProperty("coreGroups", coreGroups);
        payload.addProperty("coreCenterX", coreInit ? (coreMinX + coreMaxX) * 0.5D : 0.0D);
        payload.addProperty("coreCenterZ", coreInit ? (coreMinZ + coreMaxZ) * 0.5D : 0.0D);
        payload.add("groups", groups);

        TestTrace.instrumentHere("m8_orbital_drill_model_census_hook");
        String s = payload.toString();
        TestTrace.recordHere("m8_orbital_drill_model_census", s.substring(1, s.length() - 1));
    }
}
