package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.class, remap = false)
public abstract class MixinIntegratedNetworkRegistrationEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "register", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$registered(dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode node,
                                         org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient())
            dev.stannismod.stellurgy.test.trace.IntegratedNetworkSessionWindow.registered(
                    (dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager) (Object) this, node);
    }
}
