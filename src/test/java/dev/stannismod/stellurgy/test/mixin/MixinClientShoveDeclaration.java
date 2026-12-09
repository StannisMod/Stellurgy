package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.test.trace.ShoveArming;

/** A scenario-armed hostile declaration on the real wire, without changing the server's decision. */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinClientShoveDeclaration {
    @Inject(method = "sendPacket", require = 1, expect = 1, allow = 1,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/NetworkManager;sendPacket(Lnet/minecraft/network/Packet;)V"))
    private void stellurgyTest$declareWorldForShove(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof CPacketPlayer && Minecraft.getMinecraft().player != null) {
            ShoveArming.beforeMovementSend(Minecraft.getMinecraft().player, (CPacketPlayer) packet);
        }
    }
}
