package dev.stannismod.stellurgy.test.mixin;

/** SPacketUpdateTileEntity's vanilla getters are client-only; its payload exists on both sides. */
@org.spongepowered.asm.mixin.Mixin(net.minecraft.network.play.server.SPacketUpdateTileEntity.class)
public interface MixinTileUpdatePacketData {
    @org.spongepowered.asm.mixin.gen.Accessor("nbt")
    net.minecraft.nbt.NBTTagCompound stellurgyTest$payload();
}
