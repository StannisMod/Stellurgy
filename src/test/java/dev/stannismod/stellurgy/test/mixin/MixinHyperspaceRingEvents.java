package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.client.render.planet.HyperspaceTunnel.class)
public abstract class MixinHyperspaceRingEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "render", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V",
            shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER), require = 1)
    private static void stellurgyTest$ring(float partialTicks, net.minecraft.world.World world,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.HyperspaceSkyWindow.ring(world);
    }
}
