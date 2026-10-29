package dev.stannismod.stellurgy.test.mixin;

import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.ships.interpolation.DeclaredMotionTransformInterpolator;

import dev.stannismod.stellurgy.test.trace.ShownVelocitySkew;

/**
 * The armed skew ({@link ShownVelocitySkew}), added to the shown velocity where the interpolator
 * answers it: the one place every client consumer of a craft's shown motion asks, so a carry and a
 * guard see the same error, as they do while a real mispredicted pose is retired. The declared
 * velocity is left as it is. Test source set: absent from a released jar.
 */
@Mixin(value = DeclaredMotionTransformInterpolator.class, remap = false)
public abstract class MixinShownVelocitySkew {

    @Inject(method = "getShownVelocity", at = @At("RETURN"))
    private void stellurgyTest$skew(Vector3d outLinear, Vector3d outAngular, CallbackInfo ci) {
        double perTick = ShownVelocitySkew.blocksPerTickY();
        if (perTick != 0.0) {
            outLinear.y += perTick * 20.0;
        }
    }
}
