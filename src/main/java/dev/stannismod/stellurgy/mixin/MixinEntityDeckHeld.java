package dev.stannismod.stellurgy.mixin;

import net.minecraft.entity.Entity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.integration.vs.VehiclePlacementBody;
import dev.stannismod.stellurgy.integration.vs.ServerVehiclePlacements;

/**
 * Connects a body's vanilla lifecycle to deck state owned by that same body.
 */
@Mixin(Entity.class)
public abstract class MixinEntityDeckHeld implements DeckHeld, VehiclePlacementBody,
        dev.stannismod.stellurgy.gravity.FieldFramedBody {

    @Unique private dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.State stellurgy$fieldFrame;
    @Unique private dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.Read stellurgy$worldFieldRead;
    @Unique private dev.stannismod.stellurgy.gravity.BodyFrameMove.Scope stellurgy$bodyMoveScope;

    @Override
    public dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.State stellurgy$fieldFrame() { return stellurgy$fieldFrame; }

    @Override
    public void stellurgy$setFieldFrame(dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.State state) { stellurgy$fieldFrame = state; }

    @Override
    public dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.Read stellurgy$worldFieldRead() { return stellurgy$worldFieldRead; }

    @Override
    public void stellurgy$setWorldFieldRead(dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.Read read) { stellurgy$worldFieldRead = read; }

    @Override
    public dev.stannismod.stellurgy.gravity.BodyFrameMove.Scope stellurgy$bodyMoveScope() { return stellurgy$bodyMoveScope; }

    @Override
    public void stellurgy$setBodyMoveScope(dev.stannismod.stellurgy.gravity.BodyFrameMove.Scope scope) { stellurgy$bodyMoveScope = scope; }

    @Unique private ServerVehiclePlacements stellurgy$serverVehiclePlacements;
    @Unique private long stellurgy$resolvedClientPlacementIntent;

    @Override
    public ServerVehiclePlacements stellurgy$serverVehiclePlacements() { return stellurgy$serverVehiclePlacements; }

    @Override
    public void stellurgy$setServerVehiclePlacements(ServerVehiclePlacements state) { stellurgy$serverVehiclePlacements = state; }

    @Override
    public long stellurgy$resolvedClientPlacementIntent() { return stellurgy$resolvedClientPlacementIntent; }

    @Override
    public void stellurgy$resolveClientPlacementIntent(long sequence) {
        stellurgy$resolvedClientPlacementIntent = Math.max(stellurgy$resolvedClientPlacementIntent, sequence);
    }

    @Unique
    private DeckFrameTick.Episode stellurgy$deckEpisode;

    @Unique private String stellurgy$publishedDeckHostShipId;

    @Override
    public String stellurgy$publishedDeckHostShipId() { return stellurgy$publishedDeckHostShipId; }

    @Override
    public void stellurgy$setPublishedDeckHostShipId(String shipId) { stellurgy$publishedDeckHostShipId = shipId; }

    @Override
    public DeckFrameTick.Episode stellurgy$deckEpisode() {
        return stellurgy$deckEpisode;
    }

    @Override
    public void stellurgy$setDeckEpisode(DeckFrameTick.Episode episode) {
        stellurgy$deckEpisode = episode;
    }

    @Unique
    private long stellurgy$holdStamp;

    @Override
    public long stellurgy$holdStamp() {
        return stellurgy$holdStamp;
    }

    @Override
    public void stellurgy$setHoldStamp(long stamp) {
        stellurgy$holdStamp = stamp;
    }

    @Unique
    private int stellurgy$teleports;

    @Override
    public int stellurgy$teleports() {
        return stellurgy$teleports;
    }

    @Override
    public void stellurgy$countTeleport() {
        stellurgy$teleports++;
    }

    @Unique
    private long stellurgy$placementRequestSequence;
    @Unique
    private long stellurgy$latestClientPlacementIntent;

    @Override
    public long stellurgy$latestClientPlacementIntent() {
        return stellurgy$latestClientPlacementIntent;
    }

    @Override
    public void stellurgy$setLatestClientPlacementIntent(long sequence) {
        stellurgy$latestClientPlacementIntent = sequence;
    }

    @Unique
    private boolean stellurgy$hasClientDeckOwner;

    @Unique
    private String stellurgy$clientDeckOwnerShipId;
    @Unique
    private java.lang.ref.WeakReference<Entity> stellurgy$vehicleMovementController;
    @Unique
    private java.lang.ref.WeakReference<net.minecraft.world.World> stellurgy$vehicleMovementWorld;

    @Override
    public Entity stellurgy$vehicleMovementController() {
        return stellurgy$vehicleMovementController == null || stellurgy$vehicleMovementWorld == null
                || stellurgy$vehicleMovementWorld.get() != ((Entity) (Object) this).world
                ? null : stellurgy$vehicleMovementController.get();
    }

    @Override
    public void stellurgy$setVehicleMovementController(Entity controller) {
        if (stellurgy$vehicleMovementController() == controller) {
            return;
        }
        stellurgy$vehicleMovementController = controller == null ? null : new java.lang.ref.WeakReference<Entity>(controller);
        stellurgy$vehicleMovementWorld = controller == null ? null
                : new java.lang.ref.WeakReference<net.minecraft.world.World>(((Entity) (Object) this).world);
    }

    @Override
    public boolean stellurgy$hasClientDeckOwner() {
        return stellurgy$hasClientDeckOwner;
    }

    @Override
    public String stellurgy$clientDeckOwnerShipId() {
        return stellurgy$clientDeckOwnerShipId;
    }

    @Override
    public void stellurgy$setClientDeckOwnerShipId(String shipId) {
        stellurgy$hasClientDeckOwner = true;
        stellurgy$clientDeckOwnerShipId = shipId;
    }

    @Override
    public long stellurgy$nextCaptureIntent() {
        return stellurgy$nextPlacementRequestSequence();
    }

    @Override
    public long stellurgy$nextPlacementRequestSequence() {
        stellurgy$placementRequestSequence = Math.incrementExact(stellurgy$placementRequestSequence);
        return stellurgy$placementRequestSequence;
    }

    @Inject(method = "setPosition", at = @At("HEAD"))
    private void stellurgy$notePositionWrite(double x, double y, double z, CallbackInfo ci) {
        stellurgy$worldFieldRead = null;
        if (stellurgy$deckEpisode != null || stellurgy$latestClientPlacementIntent > 0) {
            DeckFrameTick.noteWrite((Entity) (Object) this);
        }
    }

    @Inject(method = "setPosition", at = @At("RETURN"))
    private void stellurgy$publishPositionResult(double x, double y, double z, CallbackInfo ci) {
        if (!dev.stannismod.stellurgy.gravity.BodyFrameMove.colliding((Entity) (Object) this)) {
            dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.restoreHostBounds((Entity) (Object) this);
        }
        ServerVehiclePlacements.resultWritten((Entity) (Object) this);
    }

    @Inject(method = {"addPassenger", "removePassenger"}, at = @At("RETURN"), require = 1)
    private void stellurgy$notePassengerChange(Entity passenger, CallbackInfo ci) {
        DeckFrameTick.endMountControlIfPassengerChanged((Entity) (Object) this);
    }

    @Inject(method = "startRiding(Lnet/minecraft/entity/Entity;Z)Z", at = @At("RETURN"))
    private void stellurgy$mountOwnsFieldFrame(Entity mount, boolean force, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.release((Entity) (Object) this);
    }
}
