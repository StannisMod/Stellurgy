package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.integration.vs.DeckVehicleCorrections;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayClient.class)
public abstract class MixinClientVehicleDeckCorrection {
    @Unique private String stellurgy$unresolvedCorrectionShip;

    /** Runs inside vanilla's actual locally-controlled vehicle branch, after thread handoff. */
    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/play/server/SPacketMoveVehicle;getX()D"),
            cancellable = true, require = 1, expect = 1, allow = 1)
    private void stellurgy$decodeVehicleCorrection(SPacketMoveVehicle packet, CallbackInfo ci) {
        Minecraft client = Minecraft.getMinecraft();
        Entity vehicle = client.player.getLowestRidingEntity();
        DeckVehicleMovementPacket coordinates = (DeckVehicleMovementPacket) packet;
        DeckVehicleMovement correction = coordinates.stellurgy$deckVehicleMovement();
        if (!correction.matchesVehicle(vehicle)) {
            ci.cancel();
            return;
        }
        if (!DeckVehicleCorrections.receive(vehicle, packet)) {
            ci.cancel();
            return;
        }
        if (correction.shipId() == null) {
            stellurgy$unresolvedCorrectionShip = null;
            DeckVehicleCorrections.willApply(vehicle);
            return;
        }
        Vec3d point = correction.deckPointBlocks();
        double[] world = VSIntegration.toWorldFrameFor(client.world, correction.shipId(), point.x, point.y, point.z);
        if (world == null) {
            DeckVehicleCorrections.awaitData(vehicle);
            ci.cancel();
            return;
        }
        if (!Double.isFinite(world[0]) || !Double.isFinite(world[1]) || !Double.isFinite(world[2])) {
            if (!correction.shipId().equals(stellurgy$unresolvedCorrectionShip)) {
                dev.stannismod.stellurgy.Stellurgy.logger.warn("Refused vehicle correction for {}: ship {} has no representable world point",
                        vehicle.getUniqueID(), correction.shipId());
                stellurgy$unresolvedCorrectionShip = correction.shipId();
            }
            DeckVehicleCorrections.withdraw(vehicle, "refused-unrepresentable-point");
            ci.cancel();
            return;
        }
        if (!DeckVehicleCorrections.fieldDataKnown(vehicle, correction.shipId(),
                new double[]{point.x, point.y, point.z})) {
            DeckVehicleCorrections.awaitData(vehicle);
            ci.cancel();
            return;
        }
        stellurgy$unresolvedCorrectionShip = null;
        DeckVehicleCorrections.willApply(vehicle);
        coordinates.stellurgy$setVehicleWorldPosition(world[0], world[1], world[2]);
    }

    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;setPositionAndRotation(DDDFF)V", shift = At.Shift.AFTER),
            require = 1, expect = 1, allow = 1)
    private void stellurgy$correctionApplied(SPacketMoveVehicle packet, CallbackInfo ci) {
        DeckVehicleCorrections.applied(Minecraft.getMinecraft().player.getLowestRidingEntity(), packet);
    }
}
