package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererSpaceElevator;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileSpaceElevator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read-only census of the space elevator's loaded OBJ groups and the client tile's render state. */
@Mixin(RendererSpaceElevator.class)
public abstract class M6SpaceElevatorModelCensusEvents {

    @Shadow
    WavefrontObject model;

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$m6ElevatorModelCensus(TileEntity tile, double x, double y, double z,
                                                     float partial, int damage, float alpha, CallbackInfo ci) {
        TileSpaceElevator elevator = (TileSpaceElevator) tile;
        JsonObject payload = new JsonObject();
        payload.addProperty("x", elevator.getPos().getX());
        payload.addProperty("y", elevator.getPos().getY());
        payload.addProperty("z", elevator.getPos().getZ());
        payload.addProperty("canRender", elevator.canRender());
        payload.addProperty("tetherConnected", elevator.isTetherConnected());
        payload.addProperty("onSpaceStation", elevator.isAnchorOnSpaceStation());
        int groupCount = model == null ? -1 : model.groupObjects.size();
        payload.addProperty("groupCount", groupCount);
        int untextured = 0;
        JsonArray groups = new JsonArray();
        if (model != null) {
            for (int i = 0; i < model.groupObjects.size(); i++) {
                GroupObject group = model.groupObjects.get(i);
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
        }
        payload.addProperty("untextured", untextured);
        payload.add("groups", groups);
        String json = payload.toString();
        TestTrace.recordHere("m6_elevator_tesr_census", json.substring(1, json.length() - 1));
    }
}
