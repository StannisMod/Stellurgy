package dev.stannismod.stellurgy.mixin;

import java.util.UUID;

import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.network.DeckMovementPacket;

/** Contact metadata cannot represent an owner that has already left its last touched craft. */
@Mixin(CPacketPlayer.class)
public abstract class MixinPlayerMovementDeckOwner implements DeckMovementPacket {
    @Unique
    private String stellurgy$deckOwnerShipId;

    @Override
    public String stellurgy$deckOwnerShipId() {
        return stellurgy$deckOwnerShipId;
    }

    @Override
    public void stellurgy$setDeckOwnerShipId(String shipId) {
        stellurgy$deckOwnerShipId = shipId;
    }

    @Inject(method = "readPacketData", at = @At("HEAD"), require = 1)
    private void stellurgy$readDeckOwner(PacketBuffer in, CallbackInfo ci) {
        stellurgy$deckOwnerShipId = in.readBoolean() ? in.readUniqueId().toString() : null;
    }

    @Inject(method = "writePacketData", at = @At("HEAD"), require = 1)
    private void stellurgy$writeDeckOwner(PacketBuffer out, CallbackInfo ci) {
        out.writeBoolean(stellurgy$deckOwnerShipId != null);
        if (stellurgy$deckOwnerShipId != null) {
            out.writeUniqueId(UUID.fromString(stellurgy$deckOwnerShipId));
        }
    }
}
