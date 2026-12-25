package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.TextureCoordinate;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderBeacon;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererSolarArray;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerProducer;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only census of the loaded WavefrontObject at the end of each renderer call, plus tile flags
 * as the renderer saw them. Publishes on every call (including early returns) so an absent draw is
 * distinguishable from an unwoven observer. Pure reads; writes no field and cancels nothing.
 */
@Mixin(value = {RendererSolarArray.class, RenderBeacon.class}, remap = false)
public abstract class M2PowerBeaconModelCensusEvents {

    @Shadow(remap = false)
    private WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$m2ModelCensus(TileEntity tile, double x, double y, double z, float partial,
                                             int damage, float alpha, CallbackInfo ci) {
        JsonObject payload = new JsonObject();
        payload.addProperty("x", tile.getPos().getX());
        payload.addProperty("y", tile.getPos().getY());
        payload.addProperty("z", tile.getPos().getZ());
        payload.addProperty("renderer", ((Object) this) instanceof RenderBeacon ? "beacon" : "solar");
        boolean canRender = tile instanceof TileMultiBlock && ((TileMultiBlock) tile).canRender();
        boolean complete = tile instanceof TileMultiBlock && ((TileMultiBlock) tile).isComplete();
        boolean enabled = false;
        if (tile instanceof TileMultiPowerConsumer) {
            enabled = ((TileMultiPowerConsumer) tile).getMachineEnabled();
        } else if (tile instanceof TileMultiPowerProducer) {
            enabled = ((TileMultiPowerProducer) tile).getMachineEnabled();
        }
        payload.addProperty("canRender", canRender);
        payload.addProperty("complete", complete);
        payload.addProperty("enabled", enabled);
        payload.addProperty("modelNull", model == null);

        JsonArray groups = new JsonArray();
        int untexturedGroups = 0;
        int untexturedFaces = 0;
        int nonDrawableGroups = 0;
        if (model != null) {
            for (GroupObject group : model.groupObjects) {
                JsonObject g = new JsonObject();
                g.addProperty("name", group.name);
                g.addProperty("faces", group.faces.size());
                boolean textured = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
                g.addProperty("textured", textured);
                g.addProperty("glMode", group.glDrawingMode);
                if (!textured) {
                    untexturedGroups++;
                }
                if (group.faces.size() <= 0 || group.glDrawingMode == -1 || group.drawMode == null) {
                    nonDrawableGroups++;
                }

                float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
                float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE;
                float maxU = -Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
                boolean anyVertex = false;
                boolean anyUv = false;

                for (Face face : group.faces) {
                    if (face.vertices == null || face.textureCoordinates == null
                            || face.textureCoordinates.length != face.vertices.length) {
                        untexturedFaces++;
                    }
                    if (face.vertices != null) {
                        for (Vertex v : face.vertices) {
                            if (v != null) {
                                anyVertex = true;
                                minX = Math.min(minX, v.x);
                                maxX = Math.max(maxX, v.x);
                                minY = Math.min(minY, v.y);
                                maxY = Math.max(maxY, v.y);
                                minZ = Math.min(minZ, v.z);
                                maxZ = Math.max(maxZ, v.z);
                            }
                        }
                    }
                    if (face.textureCoordinates != null) {
                        for (int i = 0; i < face.textureCoordinates.length; i++) {
                            TextureCoordinate tc = face.textureCoordinates[i];
                            if (tc != null) {
                                anyUv = true;
                                minU = Math.min(minU, tc.u);
                                maxU = Math.max(maxU, tc.u);
                                minV = Math.min(minV, tc.v);
                                maxV = Math.max(maxV, tc.v);
                            }
                        }
                    }
                }

                g.addProperty("minX", anyVertex ? minX : 0.0f);
                g.addProperty("maxX", anyVertex ? maxX : 0.0f);
                g.addProperty("minY", anyVertex ? minY : 0.0f);
                g.addProperty("maxY", anyVertex ? maxY : 0.0f);
                g.addProperty("minZ", anyVertex ? minZ : 0.0f);
                g.addProperty("maxZ", anyVertex ? maxZ : 0.0f);
                g.addProperty("minU", anyUv ? minU : 0.0f);
                g.addProperty("maxU", anyUv ? maxU : 0.0f);
                g.addProperty("minV", anyUv ? minV : 0.0f);
                g.addProperty("maxV", anyUv ? maxV : 0.0f);
                groups.add(g);
            }
        }
        payload.addProperty("groupCount", model == null ? 0 : model.groupObjects.size());
        payload.addProperty("untexturedGroups", untexturedGroups);
        payload.addProperty("untexturedFaces", untexturedFaces);
        payload.addProperty("nonDrawableGroups", nonDrawableGroups);
        payload.add("groups", groups);

        String s = payload.toString();
        TestTrace.recordHere("m2_model_draw", s.substring(1, s.length() - 1));
    }
}
