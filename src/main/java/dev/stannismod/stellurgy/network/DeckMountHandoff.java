package dev.stannismod.stellurgy.network;

import java.util.UUID;
import dev.stannismod.stellurgy.integration.vs.DeckBoarding;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.PacketBuffer;

/** A control handoff carries the server's deck point, never a point through its world pose. */
public final class DeckMountHandoff {
    private final UUID body;
    private final UUID controller;
    private final int dimension;
    private final long intent;
    private final String ship;
    private final double x, y, z;

    private DeckMountHandoff(UUID body, UUID controller, int dimension, long intent, String ship,
                             double x, double y, double z) {
        this.body = body;
        this.controller = controller;
        this.dimension = dimension;
        this.intent = intent;
        this.ship = ship;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static DeckMountHandoff captureControlTransfer(Entity vehicle) {
        EntityPlayerMP driver = serverSteeringPlayer(vehicle);
        if (driver == null) {
            return null;
        }
        String ship = DeckFrameTick.heldShipId(vehicle);
        if (ship == null) {
            return null;
        }
        double[] point = DeckFrameTick.heldDeckPoint(vehicle);
        if (point == null) {
            dev.stannismod.stellurgy.Stellurgy.logger.warn(
                    "Cannot publish deck control handoff for {} on {}: no resolved deck point",
                    vehicle.getUniqueID(), ship);
            return null;
        }
        return new DeckMountHandoff(vehicle.getUniqueID(), driver.getUniqueID(), vehicle.dimension,
                DeckFrameTick.mountControlIntent(vehicle, driver.getUniqueID()), ship, point[0], point[1], point[2]);
    }

    /** EntityLiving additionally requires canBeSteered; merely sitting on it does not transfer physics. */
    public static EntityPlayerMP serverSteeringPlayer(Entity vehicle) {
        Entity driver = vehicle.getControllingPassenger();
        return !vehicle.world.isRemote && driver instanceof EntityPlayerMP && ((EntityPlayerMP) driver).connection != null
                && (!(vehicle instanceof EntityLiving) || ((EntityLiving) vehicle).canBeSteered())
                ? (EntityPlayerMP) driver : null;
    }

    public void write(PacketBuffer out) {
        out.writeUniqueId(body);
        out.writeUniqueId(controller);
        out.writeInt(dimension);
        out.writeLong(intent);
        out.writeUniqueId(UUID.fromString(ship));
        out.writeDouble(x);
        out.writeDouble(y);
        out.writeDouble(z);
    }

    public long requestSequence() {
        return intent;
    }

    public static DeckMountHandoff read(PacketBuffer in) {
        UUID body = in.readUniqueId();
        UUID controller = in.readUniqueId();
        int dimension = in.readInt();
        long intent = in.readLong();
        String ship = in.readUniqueId().toString();
        double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
        if (intent <= 0 || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("invalid deck mount handoff");
        }
        return new DeckMountHandoff(body, controller, dimension, intent, ship, x, y, z);
    }

    /** Only the vanilla handoff's actual local driver may consume this declaration. */
    public void applyToLocalController(Entity vehicle) {
        if (vehicle == null || !vehicle.world.isRemote || vehicle.dimension != dimension
                || !body.equals(vehicle.getUniqueID()) || !vehicle.canPassengerSteer()) {
            return;
        }
        Entity driver = vehicle.getControllingPassenger();
        if (driver == null || !controller.equals(driver.getUniqueID())) {
            return;
        }
        DeckBoarding.installPendingSeed(vehicle, intent, ship, x, y, z, true);
    }
}
