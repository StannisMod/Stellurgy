package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.network.PacketDimInfo.class, remap = false)
public abstract class MixinPlanetNbtReadEvents {
    @org.spongepowered.asm.mixin.Shadow private dev.stannismod.stellurgy.dimension.DimensionProperties dimProperties;

    @org.spongepowered.asm.mixin.injection.Redirect(method = "executeClient", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/dimension/DimensionProperties;readFromNBT(Lnet/minecraft/nbt/NBTTagCompound;)V"), require = 1)
    private void stellurgyTest$missionRead(dev.stannismod.stellurgy.dimension.DimensionProperties target, net.minecraft.nbt.NBTTagCompound incoming) {
        try {
            target.readFromNBT(incoming);
        } catch (RuntimeException e) {
            dev.stannismod.stellurgy.test.trace.MissionPacketReading.reused(incoming, target, e);
            throw e;
        }
        dev.stannismod.stellurgy.test.trace.MissionPacketReading.reused(incoming, target, null);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "executeClient", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$planetRead(net.minecraft.entity.player.EntityPlayer player,
                                         org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.PlanetNbtWireWindow.read(dimProperties);
    }
}
