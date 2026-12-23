package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderBlackHoleGenerator;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererPrecisionAssembler;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.energy.TileBlackHoleGenerator;
import dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only model census at the return seam of the two focal model renderers: what group list the live
 * {@code WavefrontObject} holds, each group's face/UV/drawability state and vertex AABB, and the tile's
 * live render/running/producing/progress fields on that rendered frame. Publishes one client record per
 * render call and changes nothing.
 */
@Mixin(value = {RendererPrecisionAssembler.class, RenderBlackHoleGenerator.class}, remap = false)
public abstract class M5FocalModelCensusEvents {

    @Shadow(remap = false)
    private WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1, remap = false)
    private void stellurgyTest$m5CensusAtReturn(TileEntity tile, double x, double y, double z,
                                                float partial, int damage, float alpha, CallbackInfo ci) {
        if (model != null && tile != null) {
            stellurgyTest$publishCensus(model, tile);
        }
    }

    private static void stellurgyTest$publishCensus(WavefrontObject obj, TileEntity tile) {
        boolean isPa = tile instanceof TilePrecisionAssembler;
        BlockPos pos = tile.getPos();
        boolean canRender = ((TileMultiBlock) tile).canRender();
        boolean complete = ((TileMultiBlock) tile).isComplete();
        boolean running = false;
        boolean producing = false;
        int progress = -1;
        int total = -1;
        if (isPa) {
            TilePrecisionAssembler pa = (TilePrecisionAssembler) tile;
            running = pa.isRunning();
            progress = pa.getProgress(0);
            total = pa.getTotalProgress(0);
        } else if (tile instanceof TileBlackHoleGenerator) {
            producing = ((TileBlackHoleGenerator) tile).isProducingPower();
        }
        int band = total > 0 ? Math.round(progress * 100.0F / total) : -1;

        int count = obj.groupObjects.size();
        int untextured = 0;
        StringBuilder groups = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            GroupObject g = obj.groupObjects.get(i);
            boolean textured = g.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
            if (!textured) {
                untextured++;
            }
            int faces = g.faces.size();
            int uvFaces = 0;
            double minX = 1.0e30D, minY = 1.0e30D, minZ = 1.0e30D;
            double maxX = -1.0e30D, maxY = -1.0e30D, maxZ = -1.0e30D;
            for (int j = 0; j < faces; j++) {
                Face f = g.faces.get(j);
                if (f != null && f.vertices != null) {
                    if (f.textureCoordinates != null && f.textureCoordinates.length > 0) {
                        uvFaces++;
                    }
                    for (int k = 0; k < f.vertices.length; k++) {
                        Vertex v = f.vertices[k];
                        if (v != null) {
                            if (v.x < minX) minX = v.x;
                            if (v.y < minY) minY = v.y;
                            if (v.z < minZ) minZ = v.z;
                            if (v.x > maxX) maxX = v.x;
                            if (v.y > maxY) maxY = v.y;
                            if (v.z > maxZ) maxZ = v.z;
                        }
                    }
                }
            }
            if (faces == 0) {
                minX = 0.0D;
                minY = 0.0D;
                minZ = 0.0D;
                maxX = 0.0D;
                maxY = 0.0D;
                maxZ = 0.0D;
            }
            boolean drawable = faces > 0 && g.glDrawingMode != -1 && g.drawMode != null;
            if (i > 0) {
                groups.append(',');
            }
            groups.append("{\"name\":\"").append(g.name)
                    .append("\",\"faces\":").append(faces)
                    .append(",\"uvFaces\":").append(uvFaces)
                    .append(",\"textured\":").append(textured)
                    .append(",\"drawable\":").append(drawable)
                    .append(",\"minX\":").append(Math.round(minX * 10000.0D) / 10000.0D)
                    .append(",\"minY\":").append(Math.round(minY * 10000.0D) / 10000.0D)
                    .append(",\"minZ\":").append(Math.round(minZ * 10000.0D) / 10000.0D)
                    .append(",\"maxX\":").append(Math.round(maxX * 10000.0D) / 10000.0D)
                    .append(",\"maxY\":").append(Math.round(maxY * 10000.0D) / 10000.0D)
                    .append(",\"maxZ\":").append(Math.round(maxZ * 10000.0D) / 10000.0D)
                    .append('}');
        }
        groups.append(']');

        StringBuilder sb = new StringBuilder();
        sb.append("\"model\":\"").append(isPa ? "pa" : "bhg")
                .append("\",\"x\":").append(pos.getX())
                .append(",\"y\":").append(pos.getY())
                .append(",\"z\":").append(pos.getZ())
                .append(",\"canRender\":").append(canRender)
                .append(",\"complete\":").append(complete)
                .append(",\"running\":").append(running)
                .append(",\"producing\":").append(producing)
                .append(",\"progress\":").append(progress)
                .append(",\"totalProgress\":").append(total)
                .append(",\"progressBand\":").append(band)
                .append(",\"groupCount\":").append(count)
                .append(",\"untextured\":").append(untextured)
                .append(",\"groups\":").append(groups);
        TestTrace.recordHere("m5_focal_model_census", sb.toString());
    }
}
