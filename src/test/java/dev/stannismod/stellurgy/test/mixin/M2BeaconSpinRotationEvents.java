package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderBeacon;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.tileentity.TileEntity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Observes the two Y-axis ring rotations inside RenderBeacon.render at their own call sites.
 * Each hook owns one record type so liveness of either rotation is judged from its own hook.
 * Both forward the call unchanged on the untouched arguments; pure reads and one record each.
 */
@Mixin(value = RenderBeacon.class, remap = false)
public abstract class M2BeaconSpinRotationEvents {

    @Redirect(method = "render", require = 1, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glRotated(DDDD)V", ordinal = 0))
    private void stellurgyTest$m2OuterSpinRotation(double angle, double ax, double ay, double az,
                                                  TileEntity tile, double x, double y, double z,
                                                  float partial, int damage, float alpha) {
        JsonObject payload = new JsonObject();
        payload.addProperty("x", tile.getPos().getX());
        payload.addProperty("y", tile.getPos().getY());
        payload.addProperty("z", tile.getPos().getZ());
        payload.addProperty("angle", angle);
        payload.addProperty("axisX", ax);
        payload.addProperty("axisY", ay);
        payload.addProperty("axisZ", az);
        payload.addProperty("canRender", tile instanceof TileMultiBlock && ((TileMultiBlock) tile).canRender());
        String s = payload.toString();
        TestTrace.recordHere("m2_beacon_outer_spin", s.substring(1, s.length() - 1));
        GL11.glRotated(angle, ax, ay, az);
    }

    @Redirect(method = "render", require = 1, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glRotated(DDDD)V", ordinal = 1))
    private void stellurgyTest$m2InnerSpinRotation(double angle, double ax, double ay, double az,
                                                  TileEntity tile, double x, double y, double z,
                                                  float partial, int damage, float alpha) {
        JsonObject payload = new JsonObject();
        payload.addProperty("x", tile.getPos().getX());
        payload.addProperty("y", tile.getPos().getY());
        payload.addProperty("z", tile.getPos().getZ());
        payload.addProperty("angle", angle);
        payload.addProperty("axisX", ax);
        payload.addProperty("axisY", ay);
        payload.addProperty("axisZ", az);
        payload.addProperty("canRender", tile instanceof TileMultiBlock && ((TileMultiBlock) tile).canRender());
        String s = payload.toString();
        TestTrace.recordHere("m2_beacon_inner_spin", s.substring(1, s.length() - 1));
        GL11.glRotated(angle, ax, ay, az);
    }
}
