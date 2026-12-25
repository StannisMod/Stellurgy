package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererRailgun;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileRailgun;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only census of the loaded railgun model groups and client recoil timer on real TESR calls.
 * Publishes one record per render call of the railgun TESR; never alters rendering or state.
 */
@Mixin(RendererRailgun.class)
public abstract class M7RailgunModelCensusEvents {

    @Shadow
    private WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$m7RailgunCensus(TileEntity tile, double x, double y, double z,
                                               float partial, int destroyStage, float alpha, CallbackInfo ci) {
        TestTrace.instrumentHere("m7_railgun_census");
        if (!(tile instanceof TileRailgun)) {
            return;
        }
        TileRailgun railgun = (TileRailgun) tile;
        if (model == null) {
            return;
        }
        JsonObject payload = new JsonObject();
        payload.addProperty("x", Integer.valueOf(railgun.getPos().getX()));
        payload.addProperty("y", Integer.valueOf(railgun.getPos().getY()));
        payload.addProperty("z", Integer.valueOf(railgun.getPos().getZ()));
        payload.addProperty("canRender", Boolean.valueOf(railgun.canRender()));
        payload.addProperty("complete", Boolean.valueOf(railgun.isComplete()));
        payload.addProperty("groupCount", Integer.valueOf(model.groupObjects.size()));
        int untextured = 0;
        JsonArray groups = new JsonArray();
        for (GroupObject group : model.groupObjects) {
            boolean textured = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
            if (!textured) {
                untextured++;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("name", group.name);
            entry.addProperty("faces", Integer.valueOf(group.faces.size()));
            entry.addProperty("textured", Boolean.valueOf(textured));
            groups.add(entry);
        }
        payload.addProperty("untextured", Integer.valueOf(untextured));
        payload.add("groups", groups);
        payload.addProperty("worldTime", Long.valueOf(railgun.getWorld().getTotalWorldTime()));
        payload.addProperty("recoil", Long.valueOf(railgun.recoil));
        payload.addProperty("tod", Long.valueOf(railgun.getWorld().getWorldTime()));
        payload.addProperty("ca", Double.valueOf(railgun.getWorld().getCelestialAngle(1.0F)));
        String json = payload.toString();
        TestTrace.recordHere("m7_railgun_census", json.substring(1, json.length() - 1));
    }
}
