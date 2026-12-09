package dev.stannismod.stellurgy.network;

import java.util.UUID;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.Vec3d;

/** The vehicle's identity and actual owner; a deck point is in S-frame blocks, never world blocks. */
public final class DeckVehicleMovement {
    private final UUID body;
    private final int entityId;
    private final int dimension;
    private final String ship;
    private final Vec3d point;

    private DeckVehicleMovement(UUID body, int entityId, int dimension, String ship, Vec3d point) {
        this.body = body;
        this.entityId = entityId;
        this.dimension = dimension;
        this.ship = ship;
        this.point = point;
    }

    public static DeckVehicleMovement captureEntityPosition(Entity vehicle) {
        String ship = DeckFrameTick.heldShipId(vehicle);
        double[] local = ship == null ? null : DeckFrameTick.currentDeckPoint(vehicle);
        if (ship != null && local == null) {
            throw new IllegalStateException("a vehicle movement needs its resolved deck point");
        }
        return new DeckVehicleMovement(vehicle.getUniqueID(), vehicle.getEntityId(), vehicle.dimension, ship,
                local == null ? null : new Vec3d(local[0], local[1], local[2]));
    }

    public String shipId() {
        return ship;
    }

    public Vec3d deckPointBlocks() {
        return point;
    }

    public boolean matchesVehicle(Entity vehicle) {
        return vehicle != null && entityId == vehicle.getEntityId()
                && dimension == vehicle.dimension && body.equals(vehicle.getUniqueID());
    }

    public void write(PacketBuffer out) {
        out.writeUniqueId(body);
        out.writeInt(entityId);
        out.writeInt(dimension);
        out.writeBoolean(ship != null);
        if (ship != null) {
            out.writeUniqueId(UUID.fromString(ship));
            out.writeDouble(point.x);
            out.writeDouble(point.y);
            out.writeDouble(point.z);
        }
    }

    public static DeckVehicleMovement read(PacketBuffer in) {
        UUID body = in.readUniqueId();
        int entityId = in.readInt();
        int dimension = in.readInt();
        if (!in.readBoolean()) {
            return new DeckVehicleMovement(body, entityId, dimension, null, null);
        }
        String ship = in.readUniqueId().toString();
        double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("nonfinite vehicle deck point");
        }
        return new DeckVehicleMovement(body, entityId, dimension, ship, new Vec3d(x, y, z));
    }
}
