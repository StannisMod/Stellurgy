package dev.stannismod.stellurgy.integration.vs;

import java.lang.ref.WeakReference;
import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.network.DeckMountHandoff;
import dev.stannismod.stellurgy.network.DeckVehicleInputPacket;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import net.minecraft.network.play.server.SPacketSetPassengers;
import net.minecraft.world.World;

/** Server half of an exact body's latest authoritative placement, retained across deck release. */
public final class ServerVehiclePlacements {
    private WeakReference<Entity> controller;
    private WeakReference<World> world;
    private Packet<?> packet;
    private long sequence;
    private boolean resolved;
    private long reportedFutureSequence;
    private int inputWriteDepth;
    private int temporaryPositionDepth;

    private ServerVehiclePlacements() {}

    private static ServerVehiclePlacements of(Entity body) {
        VehiclePlacementBody owner = (VehiclePlacementBody) body;
        ServerVehiclePlacements state = owner.stellurgy$serverVehiclePlacements();
        if (state == null) {
            state = new ServerVehiclePlacements();
            owner.stellurgy$setServerVehiclePlacements(state);
        }
        return state;
    }

    private boolean current(Entity body) {
        return packet != null && world.get() == body.world && controller.get() == body.getControllingPassenger();
    }

    public static void remember(Entity body, Packet<?> packet, long sequence) {
        if (body.world.isRemote) return;
        ServerVehiclePlacements state = of(body);
        if (sequence < state.sequence) return;
        boolean sameRequest = state.current(body) && state.sequence == sequence;
        state.packet = packet;
        state.sequence = sequence;
        state.controller = new WeakReference<Entity>(body.getControllingPassenger());
        state.world = new WeakReference<World>(body.world);
        if (!sameRequest) state.resolved = false;
    }

    public static void passengersChanged(Entity body) {
        if (body.world == null || body.world.isRemote) return;
        ServerVehiclePlacements state = ((VehiclePlacementBody) body).stellurgy$serverVehiclePlacements();
        if (state != null && !state.current(body)) state.packet = null;
    }

    /** A repeated stale input re-sends the same promise, rather than issuing a newer one each tick. */
    public static boolean acceptInput(Entity body, DeckVehicleInputPacket input) {
        ServerVehiclePlacements state = ((VehiclePlacementBody) body).stellurgy$serverVehiclePlacements();
        if ((state == null || state.sequence == 0) && DeckFrameTick.heldShipId(body) == null
                && input.stellurgy$observedPlacementSequence() == 0 && input.stellurgy$resolvedPlacementSequence() == 0) return true;
        EntityPlayerMP driver = DeckMountHandoff.serverSteeringPlayer(body);
        if (driver == null) return false;
        if (state == null || !state.current(body)) {
            if (DeckFrameTick.heldShipId(body) != null) driver.connection.sendPacket(new SPacketSetPassengers(body));
            else driver.connection.sendPacket(new SPacketMoveVehicle(body));
            state = ((VehiclePlacementBody) body).stellurgy$serverVehiclePlacements();
        }
        if (state == null || !state.current(body)) return false;
        long observed = input.stellurgy$observedPlacementSequence();
        if (observed < state.sequence) {
            driver.connection.sendPacket(state.packet);
            return false;
        }
        if (observed > state.sequence) {
            if (state.reportedFutureSequence != observed) {
                state.reportedFutureSequence = observed;
                Stellurgy.logger.warn("Rejected vehicle movement for {}: observed unissued placement {}, current {}",
                        body.getUniqueID(), observed, state.sequence);
            }
            return false;
        }
        if (input.stellurgy$resolvedPlacementSequence() != state.sequence) return false;
        state.resolved = true;
        return true;
    }

    public static SPacketMoveVehicle correctionFor(Entity body) {
        ServerVehiclePlacements state = of(body);
        if (state.current(body) && !state.resolved && state.packet instanceof SPacketMoveVehicle) {
            return (SPacketMoveVehicle) state.packet;
        }
        return new SPacketMoveVehicle(body);
    }

    /** Ordinary movement/rollback writes are part of packet replay, not new external placements. */
    public static void writeMovementPosition(Entity body, double x, double y, double z, float yaw, float pitch) {
        ServerVehiclePlacements state = of(body);
        int previous = state.inputWriteDepth++;
        try {
            body.setPositionAndRotation(x, y, z, yaw, pitch);
        } finally {
            state.inputWriteDepth = previous;
        }
    }

    /** The substrate transforms a body to measure displacement, then restores it before moving it. */
    public static void calculateWithoutPublishingPosition(Entity body, Runnable calculation) {
        if (body.world.isRemote) {
            calculation.run();
            return;
        }
        ServerVehiclePlacements state = of(body);
        int previous = state.temporaryPositionDepth++;
        try {
            calculation.run();
        } finally {
            state.temporaryPositionDepth = previous;
        }
    }

    /** Runs after the engine has actually written its result; canonical capture must see that result. */
    public static void resultWritten(Entity body) {
        if (body.world == null || body.world.isRemote) return;
        ServerVehiclePlacements state = ((VehiclePlacementBody) body).stellurgy$serverVehiclePlacements();
        DeckFrameTick.Episode episode = DeckFrameTick.episodeOf(body);
        if (state != null && (state.inputWriteDepth > 0 || state.temporaryPositionDepth > 0)
                || episode != null && episode.writing) return;
        EntityPlayerMP driver = DeckMountHandoff.serverSteeringPlayer(body);
        if (driver != null) driver.connection.sendPacket(new SPacketMoveVehicle(body));
    }
}
