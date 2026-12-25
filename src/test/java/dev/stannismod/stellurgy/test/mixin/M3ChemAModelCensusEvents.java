package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderCentrifuge;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererElectrolyser;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileCentrifuge;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the renderer's loaded OBJ group census and client tile render state at the
 * return of each electrolyser or centrifuge tile special renderer call. Reads only.
 */
@Mixin({RendererElectrolyser.class, RenderCentrifuge.class})
public abstract class M3ChemAModelCensusEvents {
    @Shadow(remap = false)
    private WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$census(TileEntity tile, double x, double y, double z,
                                      float partial, int destroyStage, float alpha, CallbackInfo ci) {
        TestTrace.instrumentHere("m3_chem_a_model_census");
        if (model == null || !(tile instanceof TileMultiBlock)) {
            return;
        }
        TileMultiBlock multi = (TileMultiBlock) tile;
        boolean consumer = tile instanceof TileMultiPowerConsumer;
        TileMultiPowerConsumer power = consumer ? (TileMultiPowerConsumer) tile : null;

        JsonObject fields = new JsonObject();
        fields.addProperty("x", tile.getPos().getX());
        fields.addProperty("y", tile.getPos().getY());
        fields.addProperty("z", tile.getPos().getZ());
        fields.addProperty("dim", tile.getWorld() == null ? -1 : tile.getWorld().provider.getDimension());
        fields.addProperty("canRender", multi.canRender());
        fields.addProperty("complete", multi.isComplete());
        fields.addProperty("running", power != null && power.isRunning());
        fields.addProperty("hadPower", power != null && power.hadPowerLastTick);
        fields.addProperty("angle", tile instanceof TileCentrifuge
                ? ((TileCentrifuge) tile).renderedCylinderAngle : 0.0f);
        fields.addProperty("worldTime", tile.getWorld() == null ? 0L : tile.getWorld().getTotalWorldTime());
        fields.addProperty("progress", power == null ? -1 : power.getProgress(0));
        fields.addProperty("total", power == null ? -1 : power.getTotalProgress(0));
        fields.addProperty("groupCount", model.groupObjects.size());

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
        fields.addProperty("untextured", untextured);
        fields.add("groups", groups);

        String json = fields.toString();
        TestTrace.recordHere("m3_chem_a_model_census", json.substring(1, json.length() - 1));
    }
}
