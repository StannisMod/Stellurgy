package dev.stannismod.stellurgy.test.trace;

import java.lang.ref.WeakReference;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.client.CPacketVehicleMove;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** A real server result write after a packet exists and before that packet is replayed. */
public final class VehicleForeignResultWindow implements TraceWindow {
    private final WeakReference<Entity> body;
    private final WeakReference<World> world;
    private final int requiredAcceptedMoves;
    private final int requiredResumedMoves;
    private final boolean worldMovement;
    private final double offsetBlocksX;
    private int acceptedMoves;
    private CPacketVehicleMove stagedPacket;
    private String shipId;
    private Vec3d claimedPoint;
    private double[] beforePoint, writtenPoint;
    private boolean inputApplied, accepted, reported, sameShip;
    private boolean stateAbsentAtWrite, episodeAbsentAtWrite;
    private final java.util.Set<CPacketVehicleMove> acceptedPackets = java.util.Collections.newSetFromMap(
            new java.util.IdentityHashMap<CPacketVehicleMove, Boolean>());
    private int resumedMoves;
    private double maxLateralError;
    private boolean resumedReported;

    private VehicleForeignResultWindow(Entity body, int acceptedMoves, double offsetBlocksX, int resumedMoves, boolean worldMovement) {
        this.body = new WeakReference<Entity>(body);
        this.world = new WeakReference<World>(body.world);
        this.requiredAcceptedMoves = acceptedMoves;
        this.requiredResumedMoves = resumedMoves;
        this.worldMovement = worldMovement;
        this.offsetBlocksX = offsetBlocksX;
    }

    public static int openAfterAcceptedMoves(int dimension, int entityId, int acceptedMoves, String offsetBlocksX, int resumedMoves) {
        double offset = Double.parseDouble(offsetBlocksX);
        if (acceptedMoves <= 0 || resumedMoves <= 0 || !Double.isFinite(offset) || offset == 0) {
            throw new IllegalArgumentException("a warm movement baseline and a finite nonzero result displacement are required");
        }
        net.minecraft.world.WorldServer world = net.minecraftforge.fml.common.FMLCommonHandler.instance()
                .getMinecraftServerInstance().getWorld(dimension);
        Entity body = world == null ? null : world.getEntityByID(entityId);
        if (body == null) throw new IllegalArgumentException("no body " + entityId + " in dimension " + dimension);
        return SideTrace.of(world).open(new VehicleForeignResultWindow(body, acceptedMoves, offset, resumedMoves, false));
    }

    public static int openBeforeFirstWorldMove(int dimension, int entityId, String offsetBlocksX, int resumedMoves) {
        double offset = Double.parseDouble(offsetBlocksX);
        if (resumedMoves <= 0 || !Double.isFinite(offset) || offset == 0) throw new IllegalArgumentException("finite displacement and positive resumed movement count required");
        World world = net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance().getWorld(dimension);
        Entity body = world == null ? null : world.getEntityByID(entityId);
        if (body == null) throw new IllegalArgumentException("no body " + entityId);
        return SideTrace.of(world).open(new VehicleForeignResultWindow(body, 0, offset, resumedMoves, true));
    }

    private double[] pointOf(Entity entity) {
        return worldMovement ? new double[]{entity.posX, entity.posY, entity.posZ}
                : VSIntegration.toShipFrameFor(entity.world, shipId, entity.posX, entity.posY, entity.posZ);
    }

    public static int closeServer(int handle) {
        return SideTrace.here().close(handle, VehicleForeignResultWindow.class).acceptedMoves;
    }

    private boolean matches(Entity candidate) {
        return body.get() == candidate && world.get() == candidate.world;
    }

    /** OBSERVATION: only the actual vanilla accepted branch warms the input window. */
    public static void accepted(Entity candidate, CPacketVehicleMove packet) {
        DeckVehicleMovement claim = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        for (VehicleForeignResultWindow window : SideTrace.of(candidate.world).windows(VehicleForeignResultWindow.class)) {
            if (!window.matches(candidate)) continue;
            if (window.stagedPacket != null) window.acceptedPackets.add(packet);
            if (window.stagedPacket == packet) {
                window.accepted = true;
            } else if (window.stagedPacket == null && window.worldMovement == (claim.shipId() == null) && claim.matchesVehicle(candidate)) {
                window.acceptedMoves++;
            }
        }
    }

    /** BEHAVIOUR: the original packet is untouched; only a distinct engine result is written. */
    public static void beforeMovement(Entity candidate, CPacketVehicleMove packet) {
        DeckVehicleMovement claim = ((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement();
        for (VehicleForeignResultWindow window : SideTrace.of(candidate.world).windows(VehicleForeignResultWindow.class)) {
            if (!window.matches(candidate) || window.stagedPacket != null || window.acceptedMoves < window.requiredAcceptedMoves
                    || window.worldMovement != (claim.shipId() == null) || !claim.matchesVehicle(candidate)) continue;
            window.stagedPacket = packet;
            window.shipId = claim.shipId();
            window.claimedPoint = window.worldMovement ? new Vec3d(packet.getX(), packet.getY(), packet.getZ()) : claim.deckPointBlocks();
            window.sameShip = window.shipId != null && window.shipId.equals(DeckFrameTick.heldShipId(candidate));
            window.stateAbsentAtWrite = ((dev.stannismod.stellurgy.integration.vs.VehiclePlacementBody) candidate).stellurgy$serverVehiclePlacements() == null;
            window.episodeAbsentAtWrite = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) candidate).stellurgy$deckEpisode() == null;
            window.beforePoint = window.pointOf(candidate);
            if (window.beforePoint == null) continue;
            double[] target = window.worldMovement
                    ? new double[]{window.beforePoint[0] + window.offsetBlocksX, window.beforePoint[1], window.beforePoint[2]}
                    : VSIntegration.toWorldFrameFor(candidate.world, window.shipId,
                            window.beforePoint[0] + window.offsetBlocksX, window.beforePoint[1], window.beforePoint[2]);
            if (target == null || !Double.isFinite(target[0]) || !Double.isFinite(target[1]) || !Double.isFinite(target[2])) continue;
            candidate.setPositionAndRotation(target[0], target[1], target[2], candidate.rotationYaw, candidate.rotationPitch);
            window.writtenPoint = window.pointOf(candidate);
            window.inputApplied = true;
        }
    }

    /** OBSERVATION: actual caller completion also runs when a handler cancels the old movement. */
    public static void completed(EntityPlayerMP player, CPacketVehicleMove packet) {
        for (VehicleForeignResultWindow window : SideTrace.of(player.world).windows(VehicleForeignResultWindow.class)) {
            boolean actuallyAccepted = window.acceptedPackets.remove(packet);
            Entity controlled = window.body.get();
            if (window.reported && window.inputApplied && controlled != null && window.matches(controlled)
                    && player.getLowestRidingEntity() == controlled && !window.resumedReported) {
                double[] point = window.pointOf(controlled);
                if (point != null) {
                    window.maxLateralError = Math.max(window.maxLateralError, Math.abs(point[0] - window.writtenPoint[0]));
                    if (actuallyAccepted) window.resumedMoves++;
                    if (window.resumedMoves >= window.requiredResumedMoves) {
                        window.resumedReported = true;
                        TestTrace.record(player.world, "vehicle_server_result_steering_resumed", "\"e\":" + controlled.getEntityId()
                                + ",\"acceptedMoves\":" + window.resumedMoves + ",\"maxLateralError\":" + window.maxLateralError
                                + ",\"writtenZ\":" + window.writtenPoint[2] + ",\"afterZ\":" + point[2]);
                    }
                }
            }
            if (window.stagedPacket != packet || window.reported) continue;
            window.reported = true;
            Entity candidate = window.body.get();
            double[] after = candidate == null ? null : window.pointOf(candidate);
            boolean mapped = window.beforePoint != null && window.writtenPoint != null && after != null;
            TestTrace.instrument(player.world, "vehicle_foreign_server_result_events");
            TestTrace.record(player.world, "vehicle_foreign_server_result_replayed", "\"e\":" + (candidate == null ? -1 : candidate.getEntityId())
                    + ",\"inputApplied\":" + window.inputApplied + ",\"mapped\":" + mapped
                    + ",\"worldMovement\":" + window.worldMovement + ",\"stateAbsentAtWrite\":" + window.stateAbsentAtWrite
                    + ",\"episodeAbsentAtWrite\":" + window.episodeAbsentAtWrite
                    + ",\"sameShip\":" + window.sameShip + ",\"sameBody\":" + (candidate == player.getLowestRidingEntity())
                    + ",\"acceptedBeforeWrite\":" + window.acceptedMoves + ",\"accepted\":" + window.accepted
                    + ",\"offsetBlocksX\":" + window.offsetBlocksX + ",\"claimX\":" + window.claimedPoint.x
                    + (mapped ? ",\"beforeX\":" + window.beforePoint[0] + ",\"writtenX\":" + window.writtenPoint[0]
                            + ",\"afterX\":" + after[0] : ""));
        }
    }
}
