package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.gravity.GravityFieldSample;
import dev.stannismod.stellurgy.gravity.GravityResolution;
import dev.stannismod.stellurgy.test.trace.GravitySampleWindow;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GravityResolution.class, remap = false)
public abstract class MixinGravitySampleInput {
    @Inject(method = "sampleOnBody", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$begin(Entity body, CallbackInfoReturnable<GravityFieldSample> cir) {
        GravitySampleWindow.begin(body);
    }

    @Inject(method = "sampleOnBody", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$sample(Entity body, CallbackInfoReturnable<GravityFieldSample> cir) {
        GravitySampleWindow.sampled(body, cir.getReturnValue());
    }
}
