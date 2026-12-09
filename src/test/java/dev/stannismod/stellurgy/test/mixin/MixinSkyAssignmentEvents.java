package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(net.minecraft.world.WorldProvider.class)
public abstract class MixinSkyAssignmentEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "setSkyRenderer", remap = false,
            at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$assigned(net.minecraftforge.client.IRenderHandler renderer,
                                       org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getEffectiveSide().isClient())
            dev.stannismod.stellurgy.test.trace.SkyOwnerWindow.assigned((net.minecraft.world.WorldProvider) (Object) this);
    }
}
