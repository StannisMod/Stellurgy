package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.Stellurgy.class, remap = false)
public abstract class MixinIntegratedNetworkLifetimeEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "beginServerLifetime", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$began(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient())
            dev.stannismod.stellurgy.test.trace.IntegratedNetworkSessionWindow.began();
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "endServerLifetime", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$ended(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient())
            dev.stannismod.stellurgy.test.trace.IntegratedNetworkSessionWindow.ended();
    }
}
