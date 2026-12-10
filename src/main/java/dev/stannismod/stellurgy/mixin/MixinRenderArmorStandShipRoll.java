package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.client.ShipFrameCamera;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderArmorStand;
import net.minecraft.entity.item.EntityArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link MixinRenderLivingBaseShipRoll} for an armor stand. {@code RenderArmorStand.applyRotations} overrides
 * the method that mixin hooks and never calls {@code super}: the compiler's bridge from
 * {@code RenderLivingBase} lands here, past that hook, so without this a stand on a rolled deck is drawn
 * upright whatever holds it. The same two hooks, at the same point: the stand's own
 * {@code rotate(180 - rotationYaw)} follows them, as vanilla's does in the base method.
 */
@Mixin(RenderArmorStand.class)
public abstract class MixinRenderArmorStandShipRoll {

    @Inject(method = "applyRotations(Lnet/minecraft/entity/item/EntityArmorStand;FFF)V", at = @At("HEAD"),
            require = 0)
    private void stellurgy$rollWithShip(EntityArmorStand entity, float ageInTicks, float rotationYaw,
                                        float partialTicks, CallbackInfo ci) {
        double[] rotation = ShipFrameCamera.modelRotationFor(entity, partialTicks);
        if (rotation != null) {
            GlStateManager.rotate((float) rotation[0],
                    (float) rotation[1], (float) rotation[2], (float) rotation[3]);
        }
    }

    /** {@code ordinal = 1} is {@code rotationYaw} among the method's float arguments. */
    @ModifyVariable(method = "applyRotations(Lnet/minecraft/entity/item/EntityArmorStand;FFF)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0)
    private float stellurgy$deckYaw(float value, EntityArmorStand entity, float ageInTicks, float rotationYaw,
                                    float partialTicks) {
        return ShipFrameCamera.deckYawDeg(entity, value, partialTicks);
    }
}
