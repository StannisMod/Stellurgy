package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererObservatory;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileObservatory;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Publishes one census record at every return of the observatory TESR on the client render thread:
 * the controller position, client render/complete flags, live open progress, and every loaded OBJ
 * group's face count, draw format and local vertex/UV bounds. Reads only; changes nothing the game decides.
 */
@Mixin(RendererObservatory.class)
public abstract class M1ObservatoryCensusEvents {

    @Shadow private WavefrontObject model;

    @Inject(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$m1ObservatoryCensus(TileEntity tile, double x, double y, double z, float partial,
                                                  int destroyStage, float alpha, CallbackInfo ci) {
        TestTrace.instrumentHere("m1_observatory_census_hook");
        TileObservatory obs = (TileObservatory) tile;
        BlockPos pos = tile.getPos();
        StringBuilder groups = new StringBuilder("[");
        int untextured = 0;
        int totalFaces = 0;
        for (int i = 0; i < model.groupObjects.size(); i++) {
            GroupObject g = model.groupObjects.get(i);
            float[] st = stellurgyTest$groupStats(g);
            boolean textured = g.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
            if (!textured) {
                untextured++;
            }
            totalFaces += g.faces.size();
            if (i > 0) {
                groups.append(',');
            }
            groups.append("{\"name\":\"").append(g.name).append("\"")
                    .append(",\"faces\":").append(g.faces.size())
                    .append(",\"textured\":").append(textured)
                    .append(",\"min\":[").append(Float.toString(st[0])).append(',')
                    .append(Float.toString(st[1])).append(',').append(Float.toString(st[2])).append(']')
                    .append(",\"max\":[").append(Float.toString(st[3])).append(',')
                    .append(Float.toString(st[4])).append(',').append(Float.toString(st[5])).append(']')
                    .append(",\"uv\":[").append(Float.toString(st[6])).append(',')
                    .append(Float.toString(st[7])).append(',').append(Float.toString(st[8])).append(',')
                    .append(Float.toString(st[9])).append(']')
                    .append('}');
        }
        groups.append(']');
        TestTrace.recordHere("m1_observatory_census",
                "\"x\":" + pos.getX() + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ()
                        + ",\"dim\":" + tile.getWorld().provider.getDimension()
                        + ",\"canRender\":" + obs.canRender() + ",\"complete\":" + obs.isComplete()
                        + ",\"openProgress\":" + Float.toString(obs.getOpenProgress())
                        + ",\"groupCount\":" + model.groupObjects.size()
                        + ",\"untextured\":" + untextured
                        + ",\"totalFaces\":" + totalFaces
                        + ",\"groups\":" + groups.toString());
    }

    private float[] stellurgyTest$groupStats(GroupObject g) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE;
        float maxU = -Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
        for (int i = 0; i < g.faces.size(); i++) {
            Face f = g.faces.get(i);
            if (f.vertices != null) {
                for (int k = 0; k < f.vertices.length; k++) {
                    Vertex v = f.vertices[k];
                    if (v.x < minX) minX = v.x;
                    if (v.y < minY) minY = v.y;
                    if (v.z < minZ) minZ = v.z;
                    if (v.x > maxX) maxX = v.x;
                    if (v.y > maxY) maxY = v.y;
                    if (v.z > maxZ) maxZ = v.z;
                }
            }
            if (f.textureCoordinates != null) {
                for (int k = 0; k < f.textureCoordinates.length; k++) {
                    float u = f.textureCoordinates[k].u;
                    float v = f.textureCoordinates[k].v;
                    if (u < minU) minU = u;
                    if (u > maxU) maxU = u;
                    if (v < minV) minV = v;
                    if (v > maxV) maxV = v;
                }
            }
        }
        if (minU == Float.MAX_VALUE) {
            minU = -1f;
            maxU = -1f;
            minV = -1f;
            maxV = -1f;
        }
        return new float[]{minX, minY, minZ, maxX, maxY, maxZ, minU, maxU, minV, maxV};
    }
}
