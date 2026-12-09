package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.gravity.GravityResolution;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.SPacketMoveVehicle;

/** Controlled client chunk absence at one actual correction; does not alter its declared target. */
public final class VehicleCorrectionChunkGap implements TraceWindow {
    private final int entityId, chunkX, chunkZ, lastChunkZ;
    private final boolean missingPose;
    private SPacketMoveVehicle packet;
    private java.lang.ref.WeakReference<net.minecraft.world.World> sourceWorld;
    private boolean activeAtWorldUnload;

    public static void worldUnloadStarted(net.minecraft.world.World world) {
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (gap.sourceWorld != null && gap.sourceWorld.get() == world && gap.delivered) {
                gap.activeAtWorldUnload = !gap.ended;
            }
        }
    }

    public static void worldUnloadCompleted(net.minecraft.world.World world) {
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (gap.sourceWorld == null || gap.sourceWorld.get() != world || !gap.delivered) continue;
            TestTrace.recordHere("vehicle_correction_world_unload_return", "\"e\":" + gap.entityId
                    + ",\"requestSequence\":" + ((dev.stannismod.stellurgy.network.DeckVehicleCorrectionPacket) gap.packet).stellurgy$correctionIntentSequence()
                    + ",\"activeBefore\":" + gap.activeAtWorldUnload + ",\"endedAfter\":" + gap.ended
                    + ",\"terminalOutcomes\":" + gap.terminalOutcomes
                    + ",\"outgoingStillCurrent\":" + (Minecraft.getMinecraft().world == world));
        }
    }
    private final java.util.List<SPacketMoveVehicle> bufferedPackets = new java.util.ArrayList<SPacketMoveVehicle>();
    private boolean captured, delivering, delivered;
    private int writes;
    private int bodyUpdates;
    private double[] pointAtDelivery;
    private double maxDisplacementBlocks;
    private boolean allWaitingPointsMapped;
    private boolean allWaitingFieldsUnknown = true;
    private int clientTicksSinceDelivery;
    private boolean ended;
    private boolean cycleController;
    private boolean zeroHealth, zeroHealthApplied, zeroHealthChecked;
    private int zeroHealthDecisions, terminalOutcomes;

    public static int zeroHealth(int handle) {
        VehicleCorrectionChunkGap gap = SideTrace.client().window(handle, VehicleCorrectionChunkGap.class);
        if (!gap.delivered || gap.ended) throw new IllegalStateException("an active delivered correction is required");
        gap.zeroHealth = true;
        return 1;
    }

    public static void correctionTickCompleted(net.minecraft.world.World world, Entity vehicle) {
        if (!world.isRemote) return;
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (!gap.zeroHealthApplied || gap.zeroHealthDecisions >= 6) continue;
            if (++gap.zeroHealthDecisions == 6) {
                TestTrace.recordHere("vehicle_zero_health_sixth_decision", "\"e\":" + gap.entityId
                        + ",\"decisions\":" + gap.zeroHealthDecisions + ",\"terminalOutcomes\":" + gap.terminalOutcomes);
            }
            if (gap.zeroHealthChecked) continue;
            gap.zeroHealthChecked = true;
            Entity body = world.getEntityByID(gap.entityId);
            TestTrace.recordHere("vehicle_zero_health_checked", "\"e\":" + gap.entityId
                    + ",\"sameBody\":" + (body != null && body == vehicle) + ",\"ended\":" + gap.ended
                    + ",\"deadFlag\":" + (body == null || body.isDead)
                    + ",\"health\":" + (body instanceof net.minecraft.entity.EntityLivingBase
                            ? ((net.minecraft.entity.EntityLivingBase) body).getHealth() : -1));
        }
    }
    private boolean unloadQueued, restorePoseRequested, restorePoseQueued;
    private boolean allWaitingPosesUnknown = true;

    public static int restorePoseAfterFloorData(int handle) {
        VehicleCorrectionChunkGap gap = SideTrace.client().window(handle, VehicleCorrectionChunkGap.class);
        if (!gap.missingPose || !gap.delivered) throw new IllegalStateException("a delivered missing-pose correction is required");
        gap.restorePoseRequested = true;
        return 1;
    }

    /** Arms two passenger inputs in one client call, leaving the same driver on the same body. */
    public static int cycleController(int handle) {
        VehicleCorrectionChunkGap gap = SideTrace.client().window(handle, VehicleCorrectionChunkGap.class);
        if (!gap.delivered || gap.ended) throw new IllegalStateException("an active correction is required");
        gap.cycleController = true;
        return 1;
    }

    public static void clientCorrectionTick(net.minecraft.world.World world, Entity currentVehicle) {
        if (!world.isRemote) return;
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (gap.delivered && !gap.ended) gap.clientTicksSinceDelivery++;
        }
    }

    /** Actual terminal publication plus independent client-clock/data readings for the retained input. */
    public static void correctionEnded(int entityId, long sequence, String outcome) {
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (gap.packet == null || gap.entityId != entityId
                    || ((dev.stannismod.stellurgy.network.DeckVehicleCorrectionPacket) gap.packet).stellurgy$correctionIntentSequence() != sequence) continue;
            gap.terminalOutcomes++;
            gap.ended = true;
            Minecraft client = Minecraft.getMinecraft();
            DeckVehicleMovement correction = ((DeckVehicleMovementPacket) gap.packet).stellurgy$deckVehicleMovement();
            boolean known = GravityResolution.craftFieldCoverage(client.world, correction.shipId(), correction.deckPointBlocks(),
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipGravityByDefault).isPresent();
            TestTrace.recordHere("vehicle_chunk_gap_ended", "\"e\":" + entityId + ",\"requestSequence\":" + sequence
                    + ",\"outcome\":\"" + TestTrace.json(outcome) + "\",\"clientTicks\":" + gap.clientTicksSinceDelivery
                    + ",\"fieldKnown\":" + known);
        }
    }

    private VehicleCorrectionChunkGap(int entityId, int chunkX, int chunkZ, int lastChunkZ, boolean missingPose) {
        this.entityId = entityId;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.lastChunkZ = lastChunkZ;
        this.missingPose = missingPose;
    }

    public static int open(int entityId, int chunkX, int chunkZ, int lastChunkZ) {
        if (lastChunkZ < chunkZ) throw new IllegalArgumentException("chunk range is reversed");
        return SideTrace.client().open(new VehicleCorrectionChunkGap(entityId, chunkX, chunkZ, lastChunkZ, false));
    }

    public static int openWithMissingPose(int entityId, int chunkX, int chunkZ, int lastChunkZ) {
        if (lastChunkZ < chunkZ) throw new IllegalArgumentException("chunk range is reversed");
        return SideTrace.client().open(new VehicleCorrectionChunkGap(entityId, chunkX, chunkZ, lastChunkZ, true));
    }

    public static int close(int handle) {
        VehicleCorrectionChunkGap gap = SideTrace.client().close(handle, VehicleCorrectionChunkGap.class);
        if (gap.missingPose && gap.unloadQueued) {
            Minecraft client = Minecraft.getMinecraft();
            org.valkyrienskies.mod.common.util.ValkyrienUtils.getPhysObjWorld(client.world).queueShipLoad(
                    java.util.UUID.fromString(((DeckVehicleMovementPacket) gap.packet).stellurgy$deckVehicleMovement().shipId()));
        }
        return gap.writes;
    }

    public static boolean defer(SPacketMoveVehicle packet) {
        Minecraft client = Minecraft.getMinecraft();
        if (client.player == null) return false;
        Entity body = client.player.getLowestRidingEntity();
        DeckVehicleMovement correction = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (body.getEntityId() != gap.entityId || !correction.matchesVehicle(body)) continue;
            if (gap.captured && !gap.delivered) {
                gap.bufferedPackets.add(packet);
                return true;
            }
            if (!gap.captured && correction.shipId() != null) {
                gap.sourceWorld = new java.lang.ref.WeakReference<net.minecraft.world.World>(body.world);
                gap.packet = packet;
                gap.captured = true;
                return true;
            }
        }
        return false;
    }

    /** BEHAVIOUR: unload real provider data and deliver the retained real packet on the client thread. */
    public static void clientTick() {
        Minecraft client = Minecraft.getMinecraft();
        if (client.player == null || client.world == null || client.getConnection() == null) return;
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (gap.zeroHealth) {
                gap.zeroHealth = false;
                Entity body = client.world.getEntityByID(gap.entityId);
                if (!(body instanceof net.minecraft.entity.EntityLivingBase)) throw new IllegalStateException("living correction recipient required");
                Entity driver = body.getControllingPassenger();
                ((net.minecraft.entity.EntityLivingBase) body).setHealth(0);
                gap.zeroHealthApplied = true;
                TestTrace.recordHere("vehicle_zero_health_input", "\"e\":" + gap.entityId
                        + ",\"sameDriver\":" + (driver == client.player && body.getControllingPassenger() == driver)
                        + ",\"canSteer\":" + body.canPassengerSteer() + ",\"deadFlag\":" + body.isDead
                        + ",\"health\":" + ((net.minecraft.entity.EntityLivingBase) body).getHealth());
            }
            if (gap.restorePoseRequested && !gap.restorePoseQueued
                    && client.world.getChunkProvider().getLoadedChunk(gap.chunkX, gap.chunkZ) != null
                    && client.world.getChunkProvider().getLoadedChunk(gap.chunkX, gap.lastChunkZ) != null) {
                org.valkyrienskies.mod.common.util.ValkyrienUtils.getPhysObjWorld(client.world).queueShipLoad(
                        java.util.UUID.fromString(((DeckVehicleMovementPacket) gap.packet).stellurgy$deckVehicleMovement().shipId()));
                gap.restorePoseQueued = true;
            }
            if (gap.cycleController) {
                gap.cycleController = false;
                Entity body = client.world.getEntityByID(gap.entityId);
                Entity before = body.getControllingPassenger();
                int ticksBefore = gap.clientTicksSinceDelivery;
                PassengerPacketInput.withoutDeckHandoff(gap.entityId, new int[]{client.player.getEntityId()}).processPacket(client.getConnection());
                boolean refreshPreservedController = before == body.getControllingPassenger();
                boolean refreshEnded = gap.ended;
                PassengerPacketInput.withoutDeckHandoff(gap.entityId, new int[0]).processPacket(client.getConnection());
                boolean lost = body.getControllingPassenger() == null;
                boolean endedBeforeReturn = gap.ended;
                PassengerPacketInput.withoutDeckHandoff(gap.entityId, new int[]{client.player.getEntityId()}).processPacket(client.getConnection());
                TestTrace.instrument(client.world, "vehicle_controller_cycle_events");
                TestTrace.record(body, "vehicle_controller_cycle", "\"e\":" + gap.entityId
                        + ",\"refreshPreservedController\":" + refreshPreservedController + ",\"refreshEnded\":" + refreshEnded
                        + ",\"lost\":" + lost + ",\"sameController\":" + (before == body.getControllingPassenger())
                        + ",\"localControl\":" + body.canPassengerSteer() + ",\"ended\":" + gap.ended
                        + ",\"endedBeforeReturn\":" + endedBeforeReturn
                        + ",\"ticksBefore\":" + ticksBefore + ",\"ticksAfter\":" + gap.clientTicksSinceDelivery);
            }
            if (gap.packet == null || gap.delivered) continue;
            Entity body = client.player.getLowestRidingEntity();
            if (body.getEntityId() != gap.entityId) throw new IllegalStateException("correction recipient changed during chunk-gap staging");
            DeckVehicleMovement correction = ((DeckVehicleMovementPacket) gap.packet).stellurgy$deckVehicleMovement();
            if (gap.missingPose) {
                org.valkyrienskies.mod.common.ships.ship_world.IPhysObjectWorld manager =
                        org.valkyrienskies.mod.common.util.ValkyrienUtils.getPhysObjWorld(client.world);
                java.util.UUID ship = java.util.UUID.fromString(correction.shipId());
                if (!gap.unloadQueued) {
                    manager.queueShipUnload(ship);
                    gap.unloadQueued = true;
                    continue;
                }
                if (manager.getPhysObjectFromUUID(ship) != null) continue;
            }
            for (int z = gap.chunkZ; z <= gap.lastChunkZ; z++) {
                client.world.getChunkProvider().unloadChunk(gap.chunkX, z);
            }
            boolean chunkLoaded = client.world.getChunkProvider().getLoadedChunk(gap.chunkX, gap.chunkZ) != null;
            java.util.Optional<Boolean> field = GravityResolution.craftFieldCoverage(client.world,
                    correction.shipId(), correction.deckPointBlocks(),
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipGravityByDefault);
            gap.delivered = true;
            gap.delivering = true;
            double[] mappedPoint = dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(
                    body.world, correction.shipId(), body.posX, body.posY, body.posZ);
            gap.pointAtDelivery = gap.missingPose ? new double[]{body.posX, body.posY, body.posZ} : mappedPoint;
            gap.allWaitingPointsMapped = mappedPoint != null;
            try {
                client.getConnection().handleMoveVehicle(gap.packet);
            } finally {
                gap.delivering = false;
            }
            int bufferedCount = gap.bufferedPackets.size();
            for (SPacketMoveVehicle buffered : gap.bufferedPackets) {
                client.getConnection().handleMoveVehicle(buffered);
            }
            gap.bufferedPackets.clear();
            TestTrace.instrument(client.world, "vehicle_chunk_gap_delivery_events");
            TestTrace.record(body, "vehicle_chunk_gap_delivered", "\"e\":" + gap.entityId
                    + ",\"requestSequence\":" + ((dev.stannismod.stellurgy.network.DeckVehicleCorrectionPacket) gap.packet).stellurgy$correctionIntentSequence()
                    + ",\"bufferedPackets\":" + bufferedCount
                    + ",\"cx\":" + gap.chunkX + ",\"cz\":" + gap.chunkZ
                    + ",\"chunkLoaded\":" + chunkLoaded + ",\"fieldKnown\":" + field.isPresent()
                    + ",\"lastChunkLoaded\":" + (client.world.getChunkProvider().getLoadedChunk(gap.chunkX, gap.lastChunkZ) != null)
                    + ",\"poseKnown\":" + (mappedPoint != null) + ",\"worldMeasured\":" + gap.missingPose
                    + ",\"immediateWrites\":" + gap.writes);
        }
    }

    /** Counts actual body-update opportunities, including a production decision to withhold one. */
    public static void bodyUpdated(Entity body) {
        if (body.world == null || !body.world.isRemote) return;
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (!gap.delivered || body.getEntityId() != gap.entityId || gap.bodyUpdates >= 6) continue;
            TestTrace.instrument(body.world, "vehicle_pending_body_update_events");
            gap.bodyUpdates++;
            DeckVehicleMovement correction = ((DeckVehicleMovementPacket) gap.packet).stellurgy$deckVehicleMovement();
            double[] mappedPoint = dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(
                    body.world, correction.shipId(), body.posX, body.posY, body.posZ);
            double[] point = gap.missingPose ? new double[]{body.posX, body.posY, body.posZ} : mappedPoint;
            boolean fieldKnown = GravityResolution.craftFieldCoverage(body.world,
                    correction.shipId(), correction.deckPointBlocks(),
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipGravityByDefault).isPresent();
            gap.allWaitingFieldsUnknown &= !fieldKnown;
            gap.allWaitingPointsMapped &= mappedPoint != null;
            gap.allWaitingPosesUnknown &= mappedPoint == null;
            if (point != null && gap.pointAtDelivery != null) {
                gap.maxDisplacementBlocks = Math.max(gap.maxDisplacementBlocks,
                        Math.max(Math.abs(point[0] - gap.pointAtDelivery[0]),
                                Math.max(Math.abs(point[1] - gap.pointAtDelivery[1]), Math.abs(point[2] - gap.pointAtDelivery[2]))));
            }
            if (gap.bodyUpdates != 6) continue;
            TestTrace.record(body, "vehicle_chunk_gap_sixth_body_update", "\"e\":" + gap.entityId
                    + ",\"updates\":" + gap.bodyUpdates + ",\"mapped\":" + gap.allWaitingPointsMapped
                    + ",\"worldMeasured\":" + gap.missingPose + ",\"allPosesUnknown\":" + gap.allWaitingPosesUnknown
                    + ",\"fieldKnown\":" + fieldKnown
                    + ",\"allFieldsUnknown\":" + gap.allWaitingFieldsUnknown + ",\"maxDisplacementBlocks\":" + gap.maxDisplacementBlocks
                    + (point == null || gap.pointAtDelivery == null ? "" : ",\"beforeX\":" + gap.pointAtDelivery[0]
                    + ",\"beforeY\":" + gap.pointAtDelivery[1] + ",\"beforeZ\":" + gap.pointAtDelivery[2]
                    + ",\"afterX\":" + point[0] + ",\"afterY\":" + point[1] + ",\"afterZ\":" + point[2]));
        }
    }

    /** OBSERVATION: counted only at the actual vanilla correction position-write instruction. */
    public static void positionWritten(Entity body, SPacketMoveVehicle packet) {
        for (VehicleCorrectionChunkGap gap : SideTrace.client().windows(VehicleCorrectionChunkGap.class)) {
            if (gap.delivering && body.getEntityId() == gap.entityId) gap.writes++;
            if (body.getEntityId() == gap.entityId) {
                DeckVehicleMovement correction = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
                if (correction.shipId() == null) continue;
                java.util.Optional<Boolean> field = GravityResolution.craftFieldCoverage(body.world,
                        correction.shipId(), correction.deckPointBlocks(),
                        dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipGravityByDefault);
                TestTrace.instrument(body.world, "vehicle_correction_field_at_write_events");
                TestTrace.record(body, "vehicle_correction_field_at_write", "\"e\":" + body.getEntityId()
                        + ",\"fieldKnown\":" + field.isPresent()
                        + ",\"fieldCovered\":" + (field.isPresent() ? field.get().toString() : "null"));
            }
        }
    }
}
