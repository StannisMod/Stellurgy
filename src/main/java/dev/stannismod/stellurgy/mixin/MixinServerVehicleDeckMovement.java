package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import dev.stannismod.stellurgy.network.DeckVehicleInputPacket;
import dev.stannismod.stellurgy.integration.vs.ServerVehiclePlacements;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketVehicleMove;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayServer.class)
public abstract class MixinServerVehicleDeckMovement {
    @Shadow public EntityPlayerMP player;
    @Unique private String stellurgy$unresolvedVehicleShip;
    /** Chunk-watch callbacks can replace or unmount the body between validation and commitment. */
    @Unique private java.lang.ref.WeakReference<Entity> stellurgy$validatedVehicle;

    /** This getter runs after vanilla has checked the thread, raw finiteness and actual controller. */
    @Inject(method = "processVehicleMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/play/client/CPacketVehicleMove;getX()D"),
            cancellable = true, require = 1, expect = 1, allow = 1)
    private void stellurgy$decodeVehiclePoint(CPacketVehicleMove packet, CallbackInfo ci) {
        Entity vehicle = player.getLowestRidingEntity();
        stellurgy$validatedVehicle = null;
        DeckVehicleMovementPacket coordinates = (DeckVehicleMovementPacket) packet;
        DeckVehicleMovement claim = coordinates.stellurgy$deckVehicleMovement();
        if (!claim.matchesVehicle(vehicle)) {
            ci.cancel();
            return;
        }
        if (!ServerVehiclePlacements.acceptInput(vehicle, (DeckVehicleInputPacket) packet)) {
            ci.cancel();
            return;
        }
        stellurgy$validatedVehicle = new java.lang.ref.WeakReference<Entity>(vehicle);
        if (claim.shipId() == null) {
            stellurgy$unresolvedVehicleShip = null;
            return;
        }
        Vec3d point = claim.deckPointBlocks();
        double[] world = VSIntegration.toWorldFrameFor(player.world, claim.shipId(), point.x, point.y, point.z);
        if (world == null || !Double.isFinite(world[0]) || !Double.isFinite(world[1]) || !Double.isFinite(world[2])) {
            if (!claim.shipId().equals(stellurgy$unresolvedVehicleShip)) {
                dev.stannismod.stellurgy.Stellurgy.logger.warn("Rejected vehicle deck claim for {}: ship {} has no representable world point",
                        vehicle.getUniqueID(), claim.shipId());
                stellurgy$unresolvedVehicleShip = claim.shipId();
            }
            player.connection.sendPacket(ServerVehiclePlacements.correctionFor(vehicle));
            ci.cancel();
            return;
        }
        stellurgy$unresolvedVehicleShip = null;
        coordinates.stellurgy$setVehicleWorldPosition(world[0], world[1], world[2]);
    }

    @Redirect(method = "processVehicleMove", at = @At(value = "NEW",
            target = "net/minecraft/network/play/server/SPacketMoveVehicle"), require = 2, expect = 2, allow = 2)
    private SPacketMoveVehicle stellurgy$stableVehicleCorrection(Entity vehicle) {
        return ServerVehiclePlacements.correctionFor(vehicle);
    }

    @Redirect(method = "processVehicleMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;setPositionAndRotation(DDDFF)V"), require = 2, expect = 2, allow = 2)
    private void stellurgy$vehicleMovementWrite(Entity vehicle, double x, double y, double z, float yaw, float pitch) {
        ServerVehiclePlacements.writeMovementPosition(vehicle, x, y, z, yaw, pitch);
    }

    @Inject(method = "processVehicleMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/management/PlayerList;serverUpdateMovingPlayer(Lnet/minecraft/entity/player/EntityPlayerMP;)V",
            shift = At.Shift.AFTER), require = 1, expect = 1, allow = 1)
    private void stellurgy$acceptVehicleOwner(CPacketVehicleMove packet, CallbackInfo ci) {
        DeckVehicleMovement claim = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        Entity vehicle = player.getLowestRidingEntity();
        Entity validated = stellurgy$validatedVehicle == null ? null : stellurgy$validatedVehicle.get();
        stellurgy$validatedVehicle = null;
        if (vehicle != validated || !claim.matchesVehicle(vehicle) || vehicle.getControllingPassenger() != player) {
            return;
        }
        DeckFrameTick.acceptVehicleOwner(vehicle, player, claim.shipId(), claim.deckPointBlocks());
    }
}
