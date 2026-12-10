package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.client.ShipFrameCamera;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderSquid;
import net.minecraft.entity.passive.EntitySquid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link MixinRenderLivingBaseShipRoll} for a squid — a body a pool aboard holds. {@code RenderSquid}
 * overrides {@code applyRotations} without calling {@code super}, as {@link MixinRenderArmorStandShipRoll}
 * explains for the stand, and its own {@code rotate(180 - rotationYaw)} follows these two hooks.
 */
@Mixin(RenderSquid.class)
public abstract class MixinRenderSquidShipRoll {

    @Inject(method = "applyRotations(Lnet/minecraft/entity/passive/EntitySquid;FFF)V", at = @At("HEAD"),
            require = 0)
    private void stellurgy$rollWithShip(EntitySquid entity, float ageInTicks, float rotationYaw,
                                        float partialTicks, CallbackInfo ci) {
        double[] rotation = ShipFrameCamera.modelRotationFor(entity, partialTicks);
        if (rotation != null) {
            GlStateManager.rotate((float) rotation[0],
                    (float) rotation[1], (float) rotation[2], (float) rotation[3]);
        }
    }

    /** {@code ordinal = 1} is {@code rotationYaw} among the method's float arguments. */
    @ModifyVariable(method = "applyRotations(Lnet/minecraft/entity/passive/EntitySquid;FFF)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0)
    private float stellurgy$deckYaw(float value, EntitySquid entity, float ageInTicks, float rotationYaw,
                                    float partialTicks) {
        return ShipFrameCamera.deckYawDeg(entity, value, partialTicks);
    }
}
