package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.event.PlanetEventHandler.class, remap = false)
public abstract class MixinSkyWorldLoadEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "worldLoadEvent", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$begin(net.minecraftforge.event.world.WorldEvent.Load event,
                                    org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.SkyOwnerWindow.begin(event.getWorld());
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "worldLoadEvent", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$loaded(net.minecraftforge.event.world.WorldEvent.Load event,
                                     org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.SkyOwnerWindow.loaded(event.getWorld());
    }
}
