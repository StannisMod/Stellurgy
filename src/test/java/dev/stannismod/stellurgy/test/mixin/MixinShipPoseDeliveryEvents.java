package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.ShipReplicationTaskWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.ships.interpolation.ITransformInterpolator;
import org.valkyrienskies.mod.common.ships.interpolation.DeclaredMotionTransformInterpolator;

/** Counts the real delivery, including calls an interpolator itself rejects by timestamp. */
@Mixin(value = DeclaredMotionTransformInterpolator.class, remap = false)
public abstract class MixinShipPoseDeliveryEvents {
    @Inject(method = "onNewTransformPacket(Lorg/valkyrienskies/mod/common/ships/ship_transform/ShipTransform;Lnet/minecraft/util/math/AxisAlignedBB;DDDDDDJ)V",
            at = @At("HEAD"), require = 1)
    private void stellurgyTest$delivered(CallbackInfo ci) {
        ShipReplicationTaskWindow.poseDelivered((ITransformInterpolator) (Object) this);
    }
}
