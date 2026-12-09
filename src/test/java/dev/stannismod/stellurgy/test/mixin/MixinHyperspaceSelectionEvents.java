package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.space.HyperspaceWorld.class, remap = false)
public abstract class MixinHyperspaceSelectionEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "isHyperspace", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private static void stellurgyTest$selected(net.minecraft.world.World world,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        dev.stannismod.stellurgy.test.trace.HyperspaceSkyWindow.selected(world, cir.getReturnValue());
    }
}
