package dev.stannismod.stellurgy.mixin;

import java.util.Set;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketPlayerPosLook;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.network.PacketTeleportOrigin;

/**
 * Counts a new teleport request on the body it is for, even when it names the body's current point.
 *
 * <p>{@code setPlayerLocation} is the one method every server-side teleport of a player ends in — a
 * command, a dimension transfer, a dismount, a movement correction — and the only one that sends the
 * position-look his client must apply. An intent to put him on a deck compares the count it began at
 * with the count now, so a placement made after it began is seen whoever made it.</p>
 *
 * <p>Vanilla's automatic retry and movement corrections are identified at their four calls in
 * {@code NetHandlerPlayServer.processPlayer}. Coordinates cannot identify their origin: a deliberate
 * teleport to oneself names the same point too, but replaces the premise of an older intent.</p>
 */
@Mixin(NetHandlerPlayServer.class)
public abstract class MixinNetHandlerServerTeleportCount {

    @Shadow
    public EntityPlayerMP player;

    @Unique
    private int stellurgy$automaticTeleportDepth;

    @Inject(method = "sendPacket", at = @At("HEAD"), require = 1)
    private void stellurgy$sendTeleportOrigin(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof SPacketPlayerPosLook) {
            PacketHandler.sendToPlayer(new PacketTeleportOrigin(player,
                    ((MixinPlayerPosLookTeleportId) packet).stellurgy$teleportId(),
                    stellurgy$automaticTeleportDepth != 0), player);
        }
    }

    @Redirect(method = "processPlayer", require = 4, expect = 4, allow = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/NetHandlerPlayServer;setPlayerLocation(DDDFF)V"))
    private void stellurgy$automaticPlayerLocation(NetHandlerPlayServer handler,
                                                  double x, double y, double z, float yaw, float pitch) {
        stellurgy$automaticTeleportDepth++;
        try {
            handler.setPlayerLocation(x, y, z, yaw, pitch);
        } finally {
            stellurgy$automaticTeleportDepth--;
        }
    }

    @Inject(method = "setPlayerLocation(DDDFFLjava/util/Set;)V", at = @At("HEAD"), require = 1)
    private void stellurgy$countTeleport(double x, double y, double z, float yaw, float pitch,
                                         Set<SPacketPlayerPosLook.EnumFlags> relativeSet,
                                         CallbackInfo ci) {
        if (player != null && stellurgy$automaticTeleportDepth == 0) {
            ((DeckHeld) player).stellurgy$countTeleport();
        }
    }
}
