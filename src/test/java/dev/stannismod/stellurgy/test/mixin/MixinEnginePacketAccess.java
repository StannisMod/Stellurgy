package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.network.PacketEntity;
import dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The original outgoing envelope, read without re-serializing it. */
@Mixin(PacketEntity.class)
public interface MixinEnginePacketAccess {
    @Accessor("packetId") byte stellurgyTest$packetId();
    @Accessor("entity") INetworkEntity stellurgyTest$entity();
}
