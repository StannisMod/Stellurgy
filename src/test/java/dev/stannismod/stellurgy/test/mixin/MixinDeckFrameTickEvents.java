package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.test.trace.DeckGateWindow;
import dev.stannismod.stellurgy.test.trace.EntityTrace;
import dev.stannismod.stellurgy.test.trace.SideTrace;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.test.trace.TravelPassMemory;

/**
 * The deck frame's episode edges and per-tick hold: {@code deck_entered} and {@code deck_released} on
 * {@code deck_capture_events}, marked {@code "by":"deckFrame"}.
 *
 * <p>"The deck took this body" and "the deck let it go" are what a scenario asks. An edge is a change
 * of HOLDER: a different craft, or none, is an edge and carries {@code from}.</p>
 *
 * <p>{@code deck_capture_events} is also declared where the deck frame DECIDES whether to take a body
 * it does not hold ({@code admissionFor}), every tick that body is updated: a scenario whose subject
 * is a body no deck ever takes — a bystander, a flyer, a body on the outer hull — needs the
 * observation point that precedes every capture edge to have executed before an empty edge list
 * means "not taken" rather than "nobody was looking".</p>
 */
@Mixin(value = DeckFrameTick.class, remap = false)
public abstract class MixinDeckFrameTickEvents {

    @Inject(method = "update", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$pendingVehicleBodyUpdate(Entity body, CallbackInfoReturnable<Boolean> cir) {
        if (body.world != null && body.world.isRemote) {
            dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.bodyUpdated(body);
        }
        if (body.world != null && !body.world.isRemote) {
            dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow.afterUpdate(body);
        }
    }

    /** A client edge cannot confirm a server movement receipt; the host need not change. */
    @Inject(method = "acceptClientOwner", at = @At("RETURN"))
    private static void stellurgyTest$ownerReceipt(EntityPlayerMP player, String requestedShip, CallbackInfo ci) {
        TestTrace.instrument(player, "deck_owner_receipt_events");
        DeckHeld ownership = (DeckHeld) player;
        String accepted = ownership.stellurgy$clientDeckOwnerShipId();
        String aboard = DeckFrameTick.heldShipId(player);
        TestTrace.record(player, "deck_owner_receipt", "\"e\":" + player.getEntityId()
                + ",\"requestedShip\":" + (requestedShip == null ? "null" : "\"" + TestTrace.json(requestedShip) + "\"")
                + ",\"acceptedShip\":" + (accepted == null ? "null" : "\"" + TestTrace.json(accepted) + "\"")
                + ",\"ownerKnown\":" + ownership.stellurgy$hasClientDeckOwner()
                + ",\"aboard\":" + (aboard == null ? "null" : "\"" + TestTrace.json(aboard) + "\""));
    }

    private static final String INSTRUMENT = "deck_capture_events";
    private static final String INSTRUMENT_MODE = "deck_mode_events";

    /**
     * The admission decision for a body no deck holds: the craft whose deck takes it now, or
     * {@code null}. Declares the capture instrument (see the class note) and hands the decision to any
     * {@link DeckGateWindow} armed for this body.
     */
    @Inject(method = "admissionFor", at = @At("RETURN"))
    private static void stellurgyTest$admission(Entity entity, CallbackInfoReturnable<String> cir) {
        TestTrace.instrument(entity, INSTRUMENT);
        TestTrace.instrument(entity, "deck_gate_window_events");
        DeckGateWindow.sample(entity, cir.getReturnValue());
        if (entity != null) {
            // The landing edge's memory follows the body while no deck holds it too: a body that falls
            // onto a deck is airborne on the ticks before it is taken, and the first held tick that
            // finds it grounded is the landing. Left at whatever an earlier hold wrote, a body that last
            // stood on a deck reads as "already grounded" and its landing writes no `deck_contact`.
            EntityTrace.memory(entity, EntityTrace.DeckGate.class, EntityTrace.DeckGate::new)
                    .groundedAtLastTravel = entity.onGround;
        }
    }

    @Inject(method = "noteEntered", at = @At("HEAD"))
    private static void stellurgyTest$entered(Entity entity, String shipId, String from, CallbackInfo ci) {
        TestTrace.instrument(entity, INSTRUMENT);
        TestTrace.instrument(entity, INSTRUMENT_MODE);
        if (entity == null || entity.world == null) {
            return;
        }
        // The deck frame holds a body in one mode only - on the deck - so every opening commits that
        // mode.
        TestTrace.record(entity, "deck_mode_committed", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\",\"ship\":\""
                + TestTrace.json(shipId) + "\",\"mode\":\"aboard\",\"by\":\"deckFrame\"");
        if (shipId != null && shipId.equals(from)) {
            return;
        }
        TestTrace.record(entity, "deck_entered", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\",\"ship\":\""
                + TestTrace.json(shipId)
                + "\",\"from\":" + (from == null ? "null" : "\"" + TestTrace.json(from) + "\"")
                + ",\"worldY\":" + TestTrace.fmt(entity.posY) + ",\"by\":\"deckFrame\"");
    }

    /**
     * Every tick the deck frame holds a body: {@code deck_carry} on every held tick, with the deck's
     * own velocity at the body's point; {@code deck_contact} on the EDGE only - grounded now, not at
     * the previous held tick.
     */
    @Inject(method = "noteHeldTick", at = @At("HEAD"))
    private static void stellurgyTest$heldTick(Entity entity, String shipId, double localX, double localY,
                                               double localZ, double carryX, double carryY, double carryZ,
                                               boolean grounded, CallbackInfo ci) {
        TestTrace.instrument(entity, "deck_carry_events");
        TestTrace.instrument(entity, "deck_contact_events");
        if (entity == null || entity.world == null) {
            return;
        }
        TestTrace.record(entity, "deck_carry", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\",\"ship\":\""
                + TestTrace.json(shipId)
                + "\",\"carry\":\"" + TestTrace.fmt(carryX) + "," + TestTrace.fmt(carryY) + ","
                + TestTrace.fmt(carryZ)
                + "\",\"local\":\"" + TestTrace.fmt(localX) + "," + TestTrace.fmt(localY) + ","
                + TestTrace.fmt(localZ) + "\",\"by\":\"deckFrame\"");
        dev.stannismod.stellurgy.test.trace.EntityTrace.DeckGate memory = dev.stannismod.stellurgy.test.trace
                .EntityTrace.memory(entity, dev.stannismod.stellurgy.test.trace.EntityTrace.DeckGate.class,
                        dev.stannismod.stellurgy.test.trace.EntityTrace.DeckGate::new);
        Boolean before = memory.groundedAtLastTravel;
        memory.groundedAtLastTravel = grounded;
        if (!grounded || (before != null && before)) {
            return;
        }
        TestTrace.record(entity, "deck_contact", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\",\"ship\":\""
                + TestTrace.json(shipId) + "\",\"y\":" + TestTrace.fmt(entity.posY) + ",\"by\":\"deckFrame\"");
    }

    /** Where the body was in the world when the deck frame took up its update — read back below as
     *  the point it was FOUND at. */
    @Inject(method = "runInDeckFrame", at = @At("HEAD"))
    private static void stellurgyTest$updateStart(Entity entity, Runnable ownUpdate,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (entity == null) {
            return;
        }
        EntityTrace.DeckFrameUpdate start =
                EntityTrace.memory(entity, EntityTrace.DeckFrameUpdate.class, EntityTrace.DeckFrameUpdate::new);
        start.startX = entity.posX;
        start.startY = entity.posY;
        start.startZ = entity.posZ;
        start.poseShipAtStart = null;
        start.bodyLocalAtStart = null;
        start.heldLocalAtStart = null;
    }

    /** Own movement may legitimately change the held point; pose placement is judged before it runs. */
    @Inject(method = "runInDeckFrame", require = 1, at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/integration/vs/DeckFrameTick;returnToWorld(Lnet/minecraft/world/World;)V",
            shift = At.Shift.AFTER))
    private static void stellurgyTest$poseBeforeOwnUpdate(Entity entity, Runnable ownUpdate,
                                                         CallbackInfoReturnable<Boolean> cir) {
        if (!(entity instanceof EntityPlayer) || entity.world == null || !entity.world.isRemote) {
            return;
        }
        TestTrace.instrument(entity, "deck_pose_start_events");
        String ship = DeckFrameTick.heldShipId(entity);
        double[] held = DeckFrameTick.heldDeckPoint(entity);
        if (ship == null || held == null) {
            return;
        }
        double[] found = VSIntegration.toShipFrameFor(entity.world, ship, entity.posX, entity.posY, entity.posZ);
        if (found == null) {
            return;
        }
        EntityTrace.DeckFrameUpdate start =
                EntityTrace.memory(entity, EntityTrace.DeckFrameUpdate.class, EntityTrace.DeckFrameUpdate::new);
        start.poseShipAtStart = ship;
        start.bodyLocalAtStart = found;
        start.heldLocalAtStart = held;
    }

    /**
     * The per-tick record ({@code ship_frame_tick}) for the player this client plays, on a tick the
     * DECK FRAME held him — {@code path:"d"}, {@code "by":"deckFrame"}, on a per-side tick counter
     * ({@code resolvedTick}). Its fields: where he was FOUND (his world position at the update's
     * start, through the craft's pose), the deck point the update left him at ({@code held*}), the
     * walk input the update ran on, and whether it ended on something.
     *
     * <p>The client player only: on the server the deck frame holds mobs and items too, and this
     * record is about the player a client steers.</p>
     */
    @Inject(method = "noteHeldTick", at = @At("HEAD"))
    private static void stellurgyTest$heldTickLine(Entity entity, String shipId, double localX, double localY,
                                                   double localZ, double carryX, double carryY, double carryZ,
                                                   boolean grounded, CallbackInfo ci) {
        TestTrace.instrument(entity, "deck_body_step_events");
        if (entity != null && entity.world != null && !entity.world.isRemote) {
            double[] motion = VSIntegration.rotateToShipFrameFor(entity.world, shipId,
                    entity.motionX - carryX, entity.motionY - carryY, entity.motionZ - carryZ);
            TestTrace.record(entity, "deck_body_step",
                    "\"e\":" + entity.getEntityId() + ",\"ship\":\"" + TestTrace.json(shipId)
                            + "\",\"worldTick\":" + entity.world.getTotalWorldTime()
                            + ",\"bodyTick\":" + entity.ticksExisted + ",\"grounded\":" + grounded
                            + ",\"x\":" + localX + ",\"z\":" + localZ
                            + ",\"motionResolved\":" + (motion != null)
                            + (motion == null ? "" : ",\"motionX\":" + motion[0] + ",\"motionZ\":" + motion[2]));
        }
        if (!(entity instanceof EntityPlayer) || entity.world == null || !entity.world.isRemote) {
            return;
        }
        TestTrace.instrument(entity, "ship_frame_tick_events");
        EntityTrace.DeckFrameUpdate start =
                EntityTrace.memory(entity, EntityTrace.DeckFrameUpdate.class, EntityTrace.DeckFrameUpdate::new);
        double[] found = VSIntegration.toShipFrameFor(entity.world, shipId, start.startX, start.startY, start.startZ);
        boolean poseStartResolved = shipId.equals(start.poseShipAtStart)
                && start.bodyLocalAtStart != null && start.heldLocalAtStart != null;
        String poseStart = "";
        if (poseStartResolved) {
            double dx = start.bodyLocalAtStart[0] - start.heldLocalAtStart[0];
            double dy = start.bodyLocalAtStart[1] - start.heldLocalAtStart[1];
            double dz = start.bodyLocalAtStart[2] - start.heldLocalAtStart[2];
            double stepX = localX - start.heldLocalAtStart[0];
            double stepY = localY - start.heldLocalAtStart[1];
            double stepZ = localZ - start.heldLocalAtStart[2];
            poseStart = ",\"poseStartMiss\":" + Math.sqrt(dx * dx + dy * dy + dz * dz)
                    + ",\"heldUpdateStep\":" + Math.sqrt(stepX * stepX + stepY * stepY + stepZ * stepZ)
                    + ",\"bodyBeforeX\":" + start.bodyLocalAtStart[0]
                    + ",\"bodyBeforeY\":" + start.bodyLocalAtStart[1]
                    + ",\"bodyBeforeZ\":" + start.bodyLocalAtStart[2]
                    + ",\"heldBeforeX\":" + start.heldLocalAtStart[0]
                    + ",\"heldBeforeY\":" + start.heldLocalAtStart[1]
                    + ",\"heldBeforeZ\":" + start.heldLocalAtStart[2];
        }
        long ticks = ++TravelPassMemory.of(SideTrace.here()).resolvedTicks;
        EntityLivingBase body = (EntityLivingBase) entity;
        TestTrace.record(entity, "ship_frame_tick",
                "\"e\":" + entity.getEntityId()
                        + ",\"resolvedTick\":" + ticks
                        + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\""
                        + ",\"path\":\"d\""
                        + ",\"onDeck\":" + grounded
                        + (found == null ? ""
                                : ",\"bodyLocalX\":" + found[0] + ",\"bodyLocalY\":" + found[1]
                                        + ",\"bodyLocalZ\":" + found[2])
                        + ",\"heldX\":" + localX + ",\"heldY\":" + localY + ",\"heldZ\":" + localZ
                        + ",\"poseStartResolved\":" + poseStartResolved + poseStart
                        + ",\"carryX\":" + carryX + ",\"carryY\":" + carryY + ",\"carryZ\":" + carryZ
                        + ",\"inStrafe\":" + body.moveStrafing + ",\"inForward\":" + body.moveForward
                        + ",\"by\":\"deckFrame\"");
    }

    /**
     * Render-vs-collision pose skew for a body the deck frame holds ({@code render_pose_skew}, mode
     * {@code aboard}): the deck point the held update left it at, and the world position the deck frame
     * has just mapped that point to through the GAME-TICK pose, against the same point through the
     * client's interpolated RENDER pose. Client only: a dedicated server has no render pose.
     */
    @Inject(method = "noteHeldTick", at = @At("HEAD"))
    private static void stellurgyTest$heldPoseSkew(Entity entity, String shipId, double localX, double localY,
                                                   double localZ, double carryX, double carryY, double carryZ,
                                                   boolean grounded, CallbackInfo ci) {
        TestTrace.instrument(entity, "render_pose_skew_events");
        if (entity == null || entity.world == null || !entity.world.isRemote) {
            return;
        }
        double[] drawn = dev.stannismod.stellurgy.integration.vs.VSIntegration.renderToWorldFrameFor(
                entity.world, shipId, localX, localY, localZ);
        String skew = "";
        if (drawn != null) {
            double dx = entity.posX - drawn[0];
            double dy = entity.posY - drawn[1];
            double dz = entity.posZ - drawn[2];
            skew = ",\"skew\":" + Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        TestTrace.record(entity, "render_pose_skew",
                "\"e\":" + entity.getEntityId()
                        + ",\"ship\":\"" + TestTrace.json(shipId) + "\""
                        + ",\"mode\":\"aboard\""
                        + ",\"drawn\":" + (drawn != null)
                        + skew
                        + ",\"subX\":" + localX + ",\"subY\":" + localY + ",\"subZ\":" + localZ
                        + ",\"commitX\":" + entity.posX
                        + ",\"commitY\":" + entity.posY
                        + ",\"commitZ\":" + entity.posZ
                        + ",\"by\":\"deckFrame\"");
    }

    @Inject(method = "noteReleased", at = @At("HEAD"))
    private static void stellurgyTest$released(Entity entity, String reason, CallbackInfo ci) {
        TestTrace.instrument(entity, INSTRUMENT);
        if (entity == null || entity.world == null) {
            return;
        }
        TestTrace.record(entity, "deck_released", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\",\"reason\":\""
                + TestTrace.json(reason) + "\",\"mode\":\"deckFrame\",\"y\":" + TestTrace.fmt(entity.posY)
                + ",\"by\":\"deckFrame\"");
    }

    /**
     * A world position write reached a held body from outside the deck frame — the injection rides
     * the exact branch that sets {@code worldWritten}, which the crush gate reads: a body the world
     * wrote is mapped in, and the carry's crush check is skipped for that tick. The record carries
     * the caller trail, so a writer that sets the flag every tick is NAMED rather than inferred.
     * Production logs this trail to the game logger, which no booted run captures; this record is
     * the same fact, in the stream the tests can read.
     */
    @Inject(method = "noteWrite", require = 1, at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/integration/vs/DeckFrameTick;trace(Lnet/minecraft/entity/Entity;Ljava/lang/String;)V"))
    private static void stellurgyTest$worldWrite(Entity entity, CallbackInfo ci) {
        TestTrace.instrument(entity, INSTRUMENT);
        TestTrace.record(entity, "deck_world_write", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\""
                + ",\"y\":" + TestTrace.fmt(entity.posY)
                + ",\"by\":\"" + TestTrace.json(TestTrace.callerTrail()) + "\"");
    }

    /**
     * The crush gate's own firing: the branch that maps the body's last world place through the new
     * pose and asks {@code DeckWorldCollision#afterCarry} whether the craft's own blocks stop the
     * push. A crush verdict that never comes reads differently against this record — the gate ran
     * and afterCarry declined, or the gate never ran at all (a world write mapped the body in, or
     * it was never mapped out) — and those are different defects.
     */
    @Inject(method = "runInDeckFrame", require = 1, at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/integration/vs/DeckWorldCollision;afterCarry(Lnet/minecraft/entity/Entity;Ljava/lang/String;[D[[D[D[D)[D"))
    private static void stellurgyTest$crushGate(Entity entity, Runnable ownUpdate,
                                                CallbackInfoReturnable<Boolean> cir) {
        TestTrace.instrument(entity, INSTRUMENT);
        TestTrace.record(entity, "deck_crush_gate", "\"e\":" + entity.getEntityId()
                + ",\"who\":\"" + TestTrace.json(entity.getName()) + "\",\"by\":\"deckFrame\"");
    }
}
