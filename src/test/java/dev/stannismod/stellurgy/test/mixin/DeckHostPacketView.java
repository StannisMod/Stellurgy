package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.PacketDeckHost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.UUID;

@Mixin(value = PacketDeckHost.class, remap = false)
public interface DeckHostPacketView {
    @Accessor("bodyEntityId") int stellurgyTest$bodyEntityId();
    @Accessor("bodyUuid") UUID stellurgyTest$bodyUuid();
}
