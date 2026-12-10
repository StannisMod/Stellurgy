package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketVehicleMove;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the actual packet replay result; it never changes acceptance or sends a correction. */
@Mixin(NetHandlerPlayServer.class)
public abstract class MixinVehicleMovementEvents {
    @Shadow
    public EntityPlayerMP player;

    @Inject(method = "processVehicleMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/management/PlayerList;serverUpdateMovingPlayer(Lnet/minecraft/entity/player/EntityPlayerMP;)V",
            shift = At.Shift.AFTER), require = 1, expect = 1, allow = 1)
    private void stellurgyTest$acceptedVehiclePoint(CPacketVehicleMove packet, CallbackInfo ci) {
        Entity vehicle = player.getLowestRidingEntity();
        dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow.accepted(vehicle, packet);
        dev.stannismod.stellurgy.test.trace.VehiclePositionCalculationWindow.accepted(vehicle, packet);
        DeckVehicleMovement claim = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        TestTrace.instrument(vehicle, "vehicle_accepted_point_events");
        if (claim.shipId() == null) return;
        double[] point = VSIntegration.toShipFrameFor(vehicle.world, claim.shipId(), vehicle.posX, vehicle.posY, vehicle.posZ);
        net.minecraft.util.math.Vec3d asked = claim.deckPointBlocks();
        TestTrace.record(vehicle, "vehicle_point_accepted", "\"e\":" + vehicle.getEntityId()
                + ",\"ship\":\"" + TestTrace.json(claim.shipId()) + "\",\"mapped\":" + (point != null)
                + ",\"claimX\":" + asked.x + ",\"claimY\":" + asked.y + ",\"claimZ\":" + asked.z
                + (point == null ? "" : ",\"subX\":" + point[0] + ",\"subY\":" + point[1] + ",\"subZ\":" + point[2]));
    }

    @Inject(method = "processVehicleMove", at = @At("RETURN"), require = 1)
    private void stellurgyTest$vehicleReplay(CPacketVehicleMove packet, CallbackInfo ci) {
        Entity vehicle = player.getLowestRidingEntity();
        String held = DeckFrameTick.heldShipId(vehicle);
        DeckVehicleMovement claim = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        net.minecraft.util.math.Vec3d local = claim.deckPointBlocks();
        TestTrace.instrument(player.world, "vehicle_replay_events");
        TestTrace.record(player.world, "vehicle_move_replayed", "\"e\":" + vehicle.getEntityId()
                + ",\"askedX\":" + packet.getX() + ",\"askedY\":" + packet.getY()
                + ",\"askedZ\":" + packet.getZ() + ",\"x\":" + vehicle.posX
                + ",\"y\":" + vehicle.posY + ",\"z\":" + vehicle.posZ
                + ",\"heldBy\":" + (held == null ? "null" : "\"" + TestTrace.json(held) + "\"")
                + (local == null ? "" : ",\"claimX\":" + local.x + ",\"claimY\":" + local.y + ",\"claimZ\":" + local.z));
    }
}
