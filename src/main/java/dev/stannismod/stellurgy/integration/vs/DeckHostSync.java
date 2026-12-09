package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.network.PacketDeckHost;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** Publishes the existing movement host; observers do not reconstruct acquisition history. */
public final class DeckHostSync {
    public static void changed(Entity body, String shipId) {
        if (!body.world.isRemote && body instanceof EntityLivingBase) {
            PacketHandler.sendToPlayersTrackingEntity(new PacketDeckHost(body, shipId), body);
        }
    }

    @SubscribeEvent
    public void onStartTracking(PlayerEvent.StartTracking event) {
        Entity body = event.getTarget();
        if (event.getEntityPlayer() instanceof EntityPlayerMP && body instanceof EntityLivingBase) {
            PacketHandler.sendToPlayer(new PacketDeckHost(body, DeckFrameTick.heldShipId(body)), event.getEntityPlayer());
        }
    }
}
