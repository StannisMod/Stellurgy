package dev.stannismod.stellurgy.test.trace;

import java.lang.ref.WeakReference;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Arms an excessive claim and a legacy world-target discrepancy, sampling real corrected control. */
public final class VehicleWildClaimWindow implements TraceWindow {
    private final int entityId;
    private final int firstForgedStep;
    private final int offsetBlocksX;
    private final int correctionWorldOffsetBlocksY;
    private final int handoffWorldOffsetBlocksY;
    private WeakReference<Entity> body;
    private WeakReference<World> world;
    private int controlSteps;
    private boolean forged;
    private int correctedAt = -1;
    private boolean sampled;
    private boolean correctionSkewed;
    private net.minecraft.network.play.server.SPacketMoveVehicle correctionForReplay;
    private boolean replayAfterMountChange;
    private boolean replayOnCurrentMount;
    private dev.stannismod.stellurgy.network.DeckMountHandoff shiftedHandoff;
    private boolean handoffPoseResultObserved;
    private int replayPlacementOffsetBlocksY;

    private VehicleWildClaimWindow(int entityId, int firstForgedStep, int offsetBlocksX, int correctionWorldOffsetBlocksY,
                                  int handoffWorldOffsetBlocksY) {
        this.entityId = entityId;
        this.firstForgedStep = firstForgedStep;
        this.offsetBlocksX = offsetBlocksX;
        this.correctionWorldOffsetBlocksY = correctionWorldOffsetBlocksY;
        this.handoffWorldOffsetBlocksY = handoffWorldOffsetBlocksY;
    }

    public static int openAfterControlledSteps(int entityId, int firstForgedStep, int offsetBlocksX, int correctionWorldOffsetBlocksY,
                                             int handoffWorldOffsetBlocksY) {
        if (firstForgedStep <= 0) throw new IllegalArgumentException("first controlled step must be positive");
        return SideTrace.client().open(new VehicleWildClaimWindow(entityId, firstForgedStep, offsetBlocksX,
                correctionWorldOffsetBlocksY, handoffWorldOffsetBlocksY));
    }

    /** Controlled pose input only; the real canonical handoff and its application are untouched. */
    public static void handoffPoseInput(Entity candidate, dev.stannismod.stellurgy.network.DeckMountHandoff handoff) {
        dev.stannismod.stellurgy.test.mixin.MountHandoffReading point =
                (dev.stannismod.stellurgy.test.mixin.MountHandoffReading) (Object) handoff;
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getMinecraft();
        if (client.player == null || !point.stellurgyTest$body().equals(candidate.getUniqueID())
                || !point.stellurgyTest$controller().equals(client.player.getUniqueID())
                || !candidate.canPassengerSteer()
                || point.stellurgyTest$intent() <= ((dev.stannismod.stellurgy.integration.vs.DeckHeld) candidate).stellurgy$latestClientPlacementIntent()) return;
        for (VehicleWildClaimWindow window : SideTrace.client().windows(VehicleWildClaimWindow.class)) {
            if (window.entityId != candidate.getEntityId() || window.shiftedHandoff != null) continue;
            if (window.body == null) {
                window.body = new WeakReference<Entity>(candidate);
                window.world = new WeakReference<World>(candidate.world);
            }
            if (!window.matches(candidate)) continue;
            window.shiftedHandoff = handoff;
            candidate.setPositionAndRotation(candidate.posX, candidate.posY + window.handoffWorldOffsetBlocksY,
                    candidate.posZ, candidate.rotationYaw, candidate.rotationPitch);
            double[] raw = dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(candidate.world,
                    point.stellurgyTest$ship(), candidate.posX, candidate.posY, candidate.posZ);
            boolean fieldKnown = dev.stannismod.stellurgy.gravity.GravityResolution.craftFieldCoverage(candidate.world,
                    point.stellurgyTest$ship(), new Vec3d(point.stellurgyTest$x(), point.stellurgyTest$y(), point.stellurgyTest$z()),
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipGravityByDefault).isPresent();
            TestTrace.instrument(candidate.world, "mount_handoff_pose_input_events");
            TestTrace.record(candidate, "mount_handoff_pose_input", "\"e\":" + candidate.getEntityId()
                    + ",\"intent\":" + point.stellurgyTest$intent() + ",\"mapped\":" + (raw != null)
                    + ",\"fieldKnown\":" + fieldKnown + ",\"claimX\":" + point.stellurgyTest$x()
                    + ",\"claimY\":" + point.stellurgyTest$y() + ",\"claimZ\":" + point.stellurgyTest$z()
                    + (raw == null ? "" : ",\"rawX\":" + raw[0] + ",\"rawY\":" + raw[1] + ",\"rawZ\":" + raw[2]));
        }
    }

    /** The packet's real caller returns only after all handler callbacks; no priority assumption. */
    public static void passengerPacketCompleted(net.minecraft.network.play.server.SPacketSetPassengers packet) {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getMinecraft();
        if (client.world == null) return;
        Entity candidate = client.world.getEntityByID(packet.getEntityId());
        dev.stannismod.stellurgy.network.DeckMountHandoff handoff =
                ((dev.stannismod.stellurgy.network.DeckMountPacket) packet).stellurgy$deckMountHandoff();
        if (candidate != null) {
            for (VehicleWildClaimWindow window : SideTrace.client().windows(VehicleWildClaimWindow.class)) {
                if (!window.matches(candidate)) continue;
                Entity controller = candidate.getControllingPassenger();
                TestTrace.instrument(candidate.world, "vehicle_passenger_packet_completed_events");
                TestTrace.record(candidate, "vehicle_passenger_packet_completed", "\"e\":" + candidate.getEntityId()
                        + ",\"controllerId\":" + (controller == null ? -1 : controller.getEntityId())
                        + ",\"localControl\":" + candidate.canPassengerSteer());
            }
        }
        if (candidate == null || handoff == null) return;
        for (VehicleWildClaimWindow window : SideTrace.client().windows(VehicleWildClaimWindow.class)) {
            if (!window.matches(candidate) || window.shiftedHandoff != handoff) continue;
            dev.stannismod.stellurgy.test.mixin.MountHandoffReading declared =
                    (dev.stannismod.stellurgy.test.mixin.MountHandoffReading) (Object) handoff;
            Vec3d actualWorld = DeckFrameTick.worldPointBlocksOf(candidate);
            double[] point = actualWorld == null ? null : dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(
                    candidate.world, declared.stellurgyTest$ship(), actualWorld.x, actualWorld.y, actualWorld.z);
            window.handoffPoseResultObserved = true;
            TestTrace.instrument(candidate.world, "mount_handoff_pose_result_events");
            TestTrace.record(candidate, "mount_handoff_pose_result", "\"e\":" + candidate.getEntityId()
                    + ",\"mapped\":" + (point != null)
                    + ",\"localControl\":" + candidate.canPassengerSteer()
                    + ",\"latestIntent\":" + ((dev.stannismod.stellurgy.integration.vs.DeckHeld) candidate).stellurgy$latestClientPlacementIntent()
                    + (point == null ? "" : ",\"subX\":" + point[0] + ",\"subY\":" + point[1] + ",\"subZ\":" + point[2]));
        }
    }

    public static int close(int handle) {
        return SideTrace.client().close(handle, VehicleWildClaimWindow.class).forged ? 1 : 0;
    }

    /** Arms a duplicate delivery of the actual correction, without invoking its handler here. */
    public static int replayAfterMountChange(int handle) {
        VehicleWildClaimWindow window = SideTrace.client().window(handle, VehicleWildClaimWindow.class);
        if (window.correctionForReplay == null || !window.sampled) {
            throw new IllegalStateException("the original correction must have completed its observed control window");
        }
        window.replayAfterMountChange = true;
        window.replayOnCurrentMount = false;
        return 1;
    }

    /** Arms duplicate input to the same original body after the actual first correction completed. */
    public static int replayOnCurrentMount(int handle) {
        VehicleWildClaimWindow window = SideTrace.client().window(handle, VehicleWildClaimWindow.class);
        if (window.correctionForReplay == null || !window.sampled) {
            throw new IllegalStateException("the original correction must have completed its observed control window");
        }
        window.replayAfterMountChange = false;
        window.replayOnCurrentMount = true;
        return 1;
    }

    /** Arms an old real packet after a distinct engine result; terminality is observed by the caller. */
    public static int replayCapturedAfterPlacement(int handle, int worldOffsetBlocksY) {
        VehicleWildClaimWindow window = SideTrace.client().window(handle, VehicleWildClaimWindow.class);
        if (window.correctionForReplay == null) throw new IllegalStateException("no actual correction captured");
        window.replayAfterMountChange = false;
        window.replayOnCurrentMount = true;
        window.replayPlacementOffsetBlocksY = worldOffsetBlocksY;
        return 1;
    }

    /** BEHAVIOUR: duplicate the real packet on a later client tick, only for another controlled mount. */
    public static void clientTick() {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getMinecraft();
        if (client.player == null || client.world == null || client.getConnection() == null) return;
        Entity recipient = client.player.getLowestRidingEntity();
        for (VehicleWildClaimWindow window : SideTrace.client().windows(VehicleWildClaimWindow.class)) {
            if ((!window.replayAfterMountChange && !window.replayOnCurrentMount)
                    || recipient == client.player || !recipient.canPassengerSteer() || window.world.get() != client.world) continue;
            boolean sameBody = window.body.get() == recipient;
            if (window.replayAfterMountChange && sameBody || window.replayOnCurrentMount && !sameBody) continue;
            window.replayAfterMountChange = false;
            window.replayOnCurrentMount = false;
            if (window.replayPlacementOffsetBlocksY != 0) {
                recipient.setPositionAndRotation(recipient.posX, recipient.posY + window.replayPlacementOffsetBlocksY,
                        recipient.posZ, recipient.rotationYaw, recipient.rotationPitch);
                window.replayPlacementOffsetBlocksY = 0;
            }
            double x = recipient.posX, y = recipient.posY, z = recipient.posZ;
            long latestIntent = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) recipient).stellurgy$latestClientPlacementIntent();
            client.getConnection().handleMoveVehicle(window.correctionForReplay);
            TestTrace.instrument(client.world, "vehicle_stale_correction_events");
            TestTrace.record(recipient, sameBody ? "vehicle_duplicate_correction_delivered" : "vehicle_stale_correction_delivered",
                    "\"e\":" + recipient.getEntityId()
                    + ",\"originalE\":" + window.entityId + ",\"canSteer\":true"
                    + ",\"latestIntentBefore\":" + latestIntent
                    + ",\"packetIntent\":" + ((dev.stannismod.stellurgy.network.DeckVehicleCorrectionPacket) window.correctionForReplay)
                            .stellurgy$correctionIntentSequence()
                    + ",\"targetX\":" + window.correctionForReplay.getX()
                    + ",\"targetY\":" + window.correctionForReplay.getY()
                    + ",\"targetZ\":" + window.correctionForReplay.getZ()
                    + ",\"beforeX\":" + x + ",\"beforeY\":" + y + ",\"beforeZ\":" + z
                    + ",\"afterX\":" + recipient.posX + ",\"afterY\":" + recipient.posY + ",\"afterZ\":" + recipient.posZ);
        }
    }

    private boolean matches(Entity candidate) {
        return candidate.getEntityId() == entityId && body != null && body.get() == candidate
                && world.get() == candidate.world;
    }

    public static void controlledStep(Entity candidate) {
        for (VehicleWildClaimWindow window : SideTrace.of(candidate.world).windows(VehicleWildClaimWindow.class)) {
            if (candidate.getEntityId() != window.entityId) continue;
            if (window.body == null) {
                window.body = new WeakReference<Entity>(candidate);
                window.world = new WeakReference<World>(candidate.world);
            }
            if (!window.matches(candidate)) continue;
            window.controlSteps++;
        }
    }

    /** Position after the actual vanilla controlled travel, rather than entry to its sixth call. */
    public static void controlledResult(Entity candidate) {
        for (VehicleWildClaimWindow window : SideTrace.of(candidate.world).windows(VehicleWildClaimWindow.class)) {
            if (!window.matches(candidate) || window.correctedAt < 0 || window.sampled) continue;
            int completedSteps = window.controlSteps - window.correctedAt;
            if (completedSteps <= 0) continue;
            double[] local = DeckFrameTick.currentDeckPoint(candidate);
            TestTrace.record(candidate, "vehicle_corrected_control_result", "\"e\":" + candidate.getEntityId()
                    + ",\"steps\":" + completedSteps + ",\"mapped\":" + (local != null)
                    + (local == null ? "" : ",\"subX\":" + local[0] + ",\"subY\":" + local[1] + ",\"subZ\":" + local[2]));
            if (completedSteps == 6) {
                window.sampled = true;
                Vec3d point = DeckFrameTick.worldPointBlocksOf(candidate);
                TestTrace.record(candidate, "vehicle_after_correction_step", "\"e\":" + candidate.getEntityId()
                        + ",\"steps\":" + (window.controlSteps - window.correctedAt)
                        + ",\"mapped\":" + (point != null)
                        + (point == null ? "" : ",\"x\":" + point.x + ",\"y\":" + point.y + ",\"z\":" + point.z));
            }
        }
    }

    public static void forge(Entity candidate, DeckVehicleMovement movement) {
        for (VehicleWildClaimWindow window : SideTrace.of(candidate.world).windows(VehicleWildClaimWindow.class)) {
            if (!window.matches(candidate) || window.forged || window.controlSteps < window.firstForgedStep
                    || !window.handoffPoseResultObserved || movement.shipId() == null) continue;
            Vec3d point = movement.deckPointBlocks();
            Vec3d altered = point.addVector(window.offsetBlocksX, 0, 0);
            ((VehicleClaimMutation) (Object) movement).stellurgyTest$replaceDeckPoint(altered);
            window.forged = true;
            TestTrace.record(candidate, "vehicle_wild_claim_created", "\"e\":" + candidate.getEntityId()
                    + ",\"claimX\":" + altered.x + ",\"claimY\":" + altered.y + ",\"claimZ\":" + altered.z);
        }
    }

    /** A legacy world target from a displaced pose; the actual server S declaration stays intact. */
    public static void skewCorrection(net.minecraft.network.play.server.SPacketMoveVehicle packet) {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getMinecraft();
        if (client.player == null || client.world == null) return;
        Entity candidate = client.player.getLowestRidingEntity();
        dev.stannismod.stellurgy.network.DeckVehicleMovementPacket coordinates =
                (dev.stannismod.stellurgy.network.DeckVehicleMovementPacket) packet;
        DeckVehicleMovement correction = coordinates.stellurgy$deckVehicleMovement();
        for (VehicleWildClaimWindow window : SideTrace.of(candidate.world).windows(VehicleWildClaimWindow.class)) {
            if (!window.matches(candidate) || !window.forged || window.correctionSkewed
                    || correction.shipId() == null || !correction.matchesVehicle(candidate)) continue;
            coordinates.stellurgy$setVehicleWorldPosition(packet.getX(),
                    packet.getY() + window.correctionWorldOffsetBlocksY, packet.getZ());
            window.correctionSkewed = true;
            window.correctionForReplay = packet;
            TestTrace.record(candidate, "vehicle_correction_target_skewed", "\"e\":" + candidate.getEntityId()
                    + ",\"worldOffsetBlocksY\":" + window.correctionWorldOffsetBlocksY);
        }
    }

    /** Called only after the actual vanilla correction position-write instruction ran. */
    public static void corrected(Entity candidate) {
        for (VehicleWildClaimWindow window : SideTrace.of(candidate.world).windows(VehicleWildClaimWindow.class)) {
            if (window.matches(candidate) && window.forged && window.correctedAt < 0) {
                window.correctedAt = window.controlSteps;
                double[] point = DeckFrameTick.currentDeckPoint(candidate);
                TestTrace.record(candidate, "vehicle_correction_written", "\"e\":" + candidate.getEntityId()
                        + ",\"controlStep\":" + window.controlSteps + ",\"mapped\":" + (point != null)
                        + (point == null ? "" : ",\"subX\":" + point[0] + ",\"subY\":" + point[1] + ",\"subZ\":" + point[2]));
            }
        }
    }
}
