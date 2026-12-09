package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** BEHAVIOUR: an explicitly armed server passenger cycle before the next real body update. */
@Mixin(value = DeckFrameTick.class, remap = false)
public abstract class MixinServerMountControlCycleInput {
    @Inject(method = "update", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$serverControlInput(Entity body, CallbackInfoReturnable<Boolean> ci) {
        MountControlIntervalWindow.beforeUpdate(body);
    }
}
