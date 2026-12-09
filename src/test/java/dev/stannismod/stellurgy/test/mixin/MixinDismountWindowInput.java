package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.entity.EntityDummy;
import dev.stannismod.stellurgy.test.trace.DismountWindowInput;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** BEHAVIOUR: applies an armed foreign engine input at a real, still-active window's step. */
@Mixin(value = EntityDummy.class, remap = false)
public abstract class MixinDismountWindowInput {
    @Shadow private Entity dismountedPilot;
    @Shadow private long dismountCaptureIntentSequence;

    @Inject(method = "keepDismountedPilotOnDeck", at = @At("HEAD"), require = 1)
    private void stellurgyTest$applyStateInput(CallbackInfo ci) {
        if (dismountedPilot != null) {
            DismountWindowInput.beforeWindowStep((EntityDummy) (Object) this,
                    dismountedPilot, dismountCaptureIntentSequence);
        }
    }

    @Inject(method = "keepDismountedPilotOnDeck", at = @At("TAIL"), require = 1)
    private void stellurgyTest$applyWindowInput(CallbackInfo ci) {
        if (dismountedPilot != null) {
            DismountWindowInput.afterWindowStep((EntityDummy) (Object) this,
                    dismountedPilot, dismountCaptureIntentSequence);
        }
    }
}
