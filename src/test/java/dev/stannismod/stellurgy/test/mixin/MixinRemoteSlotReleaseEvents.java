package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.client.ClientProxy.class, remap = false)
public abstract class MixinRemoteSlotReleaseEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "release", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$remoteReleased(dev.stannismod.stellurgy.client.ServerView view,
                                             org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (view.remote()) dev.stannismod.stellurgy.test.trace.IntegratedNetworkSessionWindow.remoteReleased();
    }
}
