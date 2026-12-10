package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.jei.StellurgyJeiPlugin;
import dev.stannismod.stellurgy.test.client.JeiRegistrationReading;
import mezz.jei.api.IModRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(StellurgyJeiPlugin.class)
public abstract class MixinJeiRegistrationReading {
    @Inject(method = "refreshGasGiantRecipes", at = @At("RETURN"), require = 1, remap = false)
    private void stellurgyTest$gasRecipesRefreshed(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci) {
        if (Boolean.TRUE.equals(ci.getReturnValue())) JeiRegistrationReading.gasRecipesRefreshed();
    }
    @Inject(method = "register", at = @At("RETURN"), require = 1, remap = false)
    private void stellurgyTest$registered(IModRegistry registry, CallbackInfo ci) {
        JeiRegistrationReading.capture(registry);
    }
}
