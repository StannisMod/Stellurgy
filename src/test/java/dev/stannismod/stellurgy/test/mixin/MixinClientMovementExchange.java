package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.test.trace.MovementExchangeWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.network.play.client.CPacketVehicleMove;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;

/** Observes the complete outgoing packet, after its metadata has been constructed. */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinClientMovementExchange {
    @Inject(method = "sendPacket", at = @At("RETURN"), require = 1)
    private void stellurgyTest$movementSend(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof CPacketPlayer && Minecraft.getMinecraft().player != null) {
            MovementExchangeWindow.sent(Minecraft.getMinecraft().player, (CPacketPlayer) packet);
        }
        if (packet instanceof CPacketVehicleMove && Minecraft.getMinecraft().player != null) {
            CPacketVehicleMove move = (CPacketVehicleMove) packet;
            TestTrace.instrument(Minecraft.getMinecraft().world, "vehicle_movement_events");
            TestTrace.record(Minecraft.getMinecraft().world, "vehicle_move_sent",
                    "\"e\":" + Minecraft.getMinecraft().player.getLowestRidingEntity().getEntityId()
                            + ",\"x\":" + move.getX() + ",\"y\":" + move.getY() + ",\"z\":" + move.getZ()
                            + ",\"yaw\":" + move.getYaw());
        }
    }

    @Inject(method = "handleMoveVehicle", at = @At("RETURN"), require = 1)
    private void stellurgyTest$vehicleCorrection(SPacketMoveVehicle packet, CallbackInfo ci) {
        TestTrace.instrument(Minecraft.getMinecraft().world, "vehicle_correction_events");
        TestTrace.record(Minecraft.getMinecraft().world, "vehicle_move_corrected",
                "\"x\":" + packet.getX() + ",\"y\":" + packet.getY() + ",\"z\":" + packet.getZ());
    }

    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/PacketThreadUtil;checkThreadAndEnqueue(Lnet/minecraft/network/Packet;"
                    + "Lnet/minecraft/network/INetHandler;Lnet/minecraft/util/IThreadListener;)V",
            shift = At.Shift.AFTER), require = 1, expect = 1, allow = 1)
    private void stellurgyTest$correctionFrameDifference(SPacketMoveVehicle packet, CallbackInfo ci) {
        Minecraft client = Minecraft.getMinecraft();
        TestTrace.instrument(client.world, "vehicle_correction_frame_events");
        DeckVehicleMovement correction = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        if (correction.shipId() == null) return;
        net.minecraft.util.math.Vec3d point = correction.deckPointBlocks();
        double[] raw = VSIntegration.toShipFrameFor(client.world, correction.shipId(), packet.getX(), packet.getY(), packet.getZ());
        TestTrace.record(client.world, "vehicle_correction_frame", "\"e\":" + client.player.getLowestRidingEntity().getEntityId()
                + ",\"mapped\":" + (raw != null)
                + ",\"claimX\":" + point.x + ",\"claimY\":" + point.y + ",\"claimZ\":" + point.z
                + (raw == null ? "" : ",\"rawSubX\":" + raw[0] + ",\"rawSubY\":" + raw[1] + ",\"rawSubZ\":" + raw[2]));
    }

    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;setPositionAndRotation(DDDFF)V", shift = At.Shift.AFTER),
            require = 1, expect = 1, allow = 1)
    private void stellurgyTest$vehicleCorrectionWrite(SPacketMoveVehicle packet, CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.positionWritten(
                Minecraft.getMinecraft().player.getLowestRidingEntity(), packet);
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(Minecraft.getMinecraft().world, "vehicle_correction_write_events");
        dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow.corrected(
                Minecraft.getMinecraft().player.getLowestRidingEntity());
    }
}
