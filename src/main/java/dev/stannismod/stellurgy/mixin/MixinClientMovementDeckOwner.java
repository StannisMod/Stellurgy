package dev.stannismod.stellurgy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.network.DeckMovementPacket;

@Mixin(NetHandlerPlayClient.class)
public abstract class MixinClientMovementDeckOwner {
    @Inject(method = "sendPacket", at = @At("HEAD"), require = 1)
    private void stellurgy$captureDeckOwner(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof CPacketPlayer) {
            String owner = DeckFrameTick.heldShipId(Minecraft.getMinecraft().player);
            ((DeckMovementPacket) packet).stellurgy$setDeckOwnerShipId(
                    owner);
            if (Minecraft.getMinecraft().player != null) {
                ((DeckHeld) Minecraft.getMinecraft().player).stellurgy$setClientDeckOwnerShipId(owner);
            }
        }
    }
}
