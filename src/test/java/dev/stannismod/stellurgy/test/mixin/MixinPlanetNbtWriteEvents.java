package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.network.PacketDimInfo.class, remap = false)
public abstract class MixinPlanetNbtWriteEvents {
    @org.spongepowered.asm.mixin.Shadow private dev.stannismod.stellurgy.dimension.DimensionProperties dimProperties;

    @org.spongepowered.asm.mixin.injection.Inject(method = "write", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$planetWrite(io.netty.buffer.ByteBuf out,
                                          org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.PlanetNbtWireWindow.writing(dimProperties);
    }
}
