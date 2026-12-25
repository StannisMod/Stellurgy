package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderAstrobodyDataProcessor;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read-only census of the planet analyser TESR's loaded model groups on each render call. */
@Mixin(RenderAstrobodyDataProcessor.class)
public abstract class M9AstrobodyModelCensusEvents {

    @Shadow
    private WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$census(TileEntity tile, double x, double y, double z, float partial,
                                      int destroyStage, float alpha, CallbackInfo ci) {
        TestTrace.instrumentHere("m9_astrobody_model_census");
        if (model == null || !(tile instanceof TileMultiBlock)) {
            return;
        }
        TileMultiBlock mb = (TileMultiBlock) tile;
        JsonObject payload = new JsonObject();
        payload.addProperty("x", tile.getPos().getX());
        payload.addProperty("y", tile.getPos().getY());
        payload.addProperty("z", tile.getPos().getZ());
        payload.addProperty("canRender", mb.canRender());
        payload.addProperty("complete", mb.isComplete());
        payload.addProperty("groupCount", model.groupObjects.size());
        int untextured = 0;
        int totalFaces = 0;
        JsonArray groups = new JsonArray();
        for (GroupObject group : model.groupObjects) {
            boolean textured = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
            if (!textured) {
                untextured++;
            }
            totalFaces += group.faces.size();
            JsonObject g = new JsonObject();
            g.addProperty("name", group.name);
            g.addProperty("faces", group.faces.size());
            g.addProperty("textured", textured);
            groups.add(g);
        }
        payload.addProperty("untextured", untextured);
        payload.addProperty("facesTotal", totalFaces);
        payload.add("groups", groups);
        String s = payload.toString();
        TestTrace.recordHere("m9_astrobody_model_census", s.substring(1, s.length() - 1));
    }
}
