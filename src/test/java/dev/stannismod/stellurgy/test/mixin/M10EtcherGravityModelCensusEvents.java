package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderAreaGravityController;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererPrecisionLaserEtcher;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read-only census of the loaded model groups and render state on each TESR frame. */
@Mixin({RendererPrecisionLaserEtcher.class, RenderAreaGravityController.class})
public abstract class M10EtcherGravityModelCensusEvents {

    @Shadow(remap = false)
    private WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$publishCensus(TileEntity tile, double x, double y, double z,
                                             float partial, int destroyStage, float alpha, CallbackInfo ci) {
        if (model == null || !(tile instanceof TileMultiPowerConsumer)) {
            return;
        }
        TileMultiPowerConsumer machine = (TileMultiPowerConsumer) tile;
        JsonObject payload = new JsonObject();
        payload.addProperty("x", machine.getPos().getX());
        payload.addProperty("y", machine.getPos().getY());
        payload.addProperty("z", machine.getPos().getZ());
        payload.addProperty("canRender", machine.canRender());
        payload.addProperty("complete", machine.isComplete());
        payload.addProperty("running", machine.isRunning());
        payload.addProperty("enabled", machine.getMachineEnabled());
        payload.addProperty("progress", machine.getProgress(0));
        payload.addProperty("totalProgress", machine.getTotalProgress(0));
        payload.addProperty("gravMult", tile instanceof TileAreaGravityController
                ? ((TileAreaGravityController) tile).getGravityMultiplier() : 0.0D);
        payload.addProperty("groupCount", model.groupObjects.size());
        int untextured = 0;
        JsonArray groups = new JsonArray();
        for (GroupObject group : model.groupObjects) {
            boolean textured = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
            if (!textured) {
                untextured++;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("name", group.name);
            entry.addProperty("faces", group.faces.size());
            entry.addProperty("textured", textured);
            groups.add(entry);
        }
        payload.addProperty("untextured", untextured);
        payload.add("groups", groups);
        String json = payload.toString();
        TestTrace.recordHere("m10_model_census", json.substring(1, json.length() - 1));
    }
}
