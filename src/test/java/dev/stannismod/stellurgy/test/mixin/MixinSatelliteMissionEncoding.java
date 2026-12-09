package dev.stannismod.stellurgy.test.mixin;

/** Retains the writer's actual compound; a later malformed-input fixture never calls that writer. */
@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.network.PacketSatellite.class, remap = false)
public abstract class MixinSatelliteMissionEncoding {
    @org.spongepowered.asm.mixin.Shadow dev.stannismod.stellurgy.api.satellite.SatelliteBase machine;
    @org.spongepowered.asm.mixin.Unique private dev.stannismod.stellurgy.test.trace.SideTrace stellurgyTest$origin;

    @org.spongepowered.asm.mixin.injection.Inject(method = "<init>(Ldev/stannismod/stellurgy/api/satellite/SatelliteBase;)V",
            at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$origin(dev.stannismod.stellurgy.api.satellite.SatelliteBase satellite,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (satellite instanceof dev.stannismod.stellurgy.mission.MissionGasCollection)
            stellurgyTest$origin = dev.stannismod.stellurgy.test.trace.SideTrace.here();
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "write", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lnet/minecraft/network/PacketBuffer;writeCompoundTag(Lnet/minecraft/nbt/NBTTagCompound;)Lnet/minecraft/network/PacketBuffer;"), require = 1)
    private net.minecraft.network.PacketBuffer stellurgyTest$encoded(net.minecraft.network.PacketBuffer buffer, net.minecraft.nbt.NBTTagCompound nbt) {
        net.minecraft.network.PacketBuffer answer = buffer.writeCompoundTag(nbt);
        if (stellurgyTest$origin != null) dev.stannismod.stellurgy.test.trace.GasHarvestWindow.packetEncoded(stellurgyTest$origin, machine, nbt);
        return answer;
    }
}
