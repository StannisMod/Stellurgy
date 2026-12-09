package dev.stannismod.stellurgy.test.trace;

import java.lang.ref.WeakReference;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.client.CPacketVehicleMove;
import net.minecraft.world.World;

/** Observes temporary substrate positions separately from accepted WORLD steering. */
public final class VehiclePositionCalculationWindow implements TraceWindow {
    private final WeakReference<Entity> body;
    private final WeakReference<World> world;
    private final int requiredSamples;
    private boolean calculating, reported;
    private boolean allWorld = true, allRestored = true;
    private int calculations, publications, acceptedMoves;
    private double x, y, z, beginningZ;

    private VehiclePositionCalculationWindow(Entity body, int requiredSamples) {
        this.body = new WeakReference<Entity>(body);
        this.world = new WeakReference<World>(body.world);
        this.requiredSamples = requiredSamples;
    }

    public static int openServer(int dimension, int entityId, int requiredSamples) {
        World world = net.minecraftforge.fml.common.FMLCommonHandler.instance()
                .getMinecraftServerInstance().getWorld(dimension);
        Entity body = world == null ? null : world.getEntityByID(entityId);
        if (body == null || requiredSamples <= 0) throw new IllegalArgumentException("an actual body and positive sample count are required");
        return SideTrace.of(world).open(new VehiclePositionCalculationWindow(body, requiredSamples));
    }

    public static int closeServer(int handle) {
        return SideTrace.here().close(handle, VehiclePositionCalculationWindow.class).calculations;
    }

    private boolean matches(Entity entity) {
        return entity == body.get() && entity.world == world.get();
    }

    public static void begin(Entity entity) {
        if (entity.world.isRemote || entity.getControllingPassenger() == null) return;
        for (VehiclePositionCalculationWindow window : SideTrace.of(entity.world).windows(VehiclePositionCalculationWindow.class)) {
            if (!window.matches(entity) || window.reported) continue;
            window.calculating = true;
            window.x = entity.posX;
            window.y = entity.posY;
            window.z = entity.posZ;
            if (window.calculations == 0) window.beginningZ = entity.posZ;
            window.allWorld &= DeckFrameTick.heldShipId(entity) == null;
        }
    }

    public static void correctionCreated(Entity entity) {
        for (VehiclePositionCalculationWindow window : SideTrace.of(entity.world).windows(VehiclePositionCalculationWindow.class)) {
            if (window.matches(entity) && window.calculating) window.publications++;
        }
    }

    public static void restored(Entity entity) {
        if (entity.world.isRemote) return;
        for (VehiclePositionCalculationWindow window : SideTrace.of(entity.world).windows(VehiclePositionCalculationWindow.class)) {
            if (!window.matches(entity) || !window.calculating) continue;
            window.calculating = false;
            window.calculations++;
            double error = 8 * Math.ulp(Math.max(Math.abs(window.x), Math.max(Math.abs(window.y), Math.abs(window.z))));
            window.allRestored &= Math.abs(entity.posX - window.x) <= error
                    && Math.abs(entity.posY - window.y) <= error && Math.abs(entity.posZ - window.z) <= error;
            window.report(entity);
        }
    }

    public static void accepted(Entity entity, CPacketVehicleMove packet) {
        if (((DeckVehicleMovementPacket) packet).stellurgy$deckVehicleMovement().shipId() != null) return;
        for (VehiclePositionCalculationWindow window : SideTrace.of(entity.world).windows(VehiclePositionCalculationWindow.class)) {
            if (!window.matches(entity) || window.reported) continue;
            window.acceptedMoves++;
            window.report(entity);
        }
    }

    private void report(Entity entity) {
        if (reported || calculating || calculations < requiredSamples || acceptedMoves < requiredSamples) return;
        reported = true;
        TestTrace.instrument(entity, "vehicle_position_calculation_events");
        TestTrace.record(entity, "vehicle_position_calculation_window", "\"e\":" + entity.getEntityId()
                + ",\"calculations\":" + calculations + ",\"publications\":" + publications
                + ",\"acceptedMoves\":" + acceptedMoves + ",\"allWorld\":" + allWorld
                + ",\"allRestored\":" + allRestored + ",\"beginningZ\":" + beginningZ + ",\"afterZ\":" + entity.posZ);
    }
}
