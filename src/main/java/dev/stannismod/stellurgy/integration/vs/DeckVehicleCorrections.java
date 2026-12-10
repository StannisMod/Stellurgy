package dev.stannismod.stellurgy.integration.vs;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;
import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.network.DeckVehicleCorrectionPacket;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import net.minecraft.world.World;
import dev.stannismod.stellurgy.world.WorldRuntime;

/** Client-world placement promises. Packet arrival cannot manufacture missing craft data. */
public final class DeckVehicleCorrections {
    /** Independent correction grace, in client ticks; the same streaming window as a restore seed. */
    private static final int DATA_GRACE_CLIENT_TICKS = 40;
    private Pending pending;

    private DeckVehicleCorrections() {}

    private static final class Pending {
        final WeakReference<Entity> body, controller;
        final WeakReference<World> world;
        final SPacketMoveVehicle packet;
        final long sequence;
        final int entityId, teleports;
        int ticksLeft = DATA_GRACE_CLIENT_TICKS;
        boolean waiting, retrying, applying;

        Pending(Entity body, SPacketMoveVehicle packet, long sequence) {
            this.body = new WeakReference<Entity>(body);
            this.controller = new WeakReference<Entity>(body.getControllingPassenger());
            this.world = new WeakReference<World>(body.world);
            this.packet = packet;
            this.sequence = sequence;
            this.entityId = body.getEntityId();
            this.teleports = ((DeckHeld) body).stellurgy$teleports();
        }

        boolean valid(Entity current) {
            Entity driver = controller.get();
            return current != null && body.get() == current && world.get() == current.world
                    && driver != null && driver == current.getControllingPassenger() && current.canPassengerSteer()
                    && !current.isDead && (!(current instanceof EntityLivingBase) || ((EntityLivingBase) current).isEntityAlive())
                    && teleports == ((DeckHeld) current).stellurgy$teleports();
        }
    }

    private static DeckVehicleCorrections of(World world) {
        return WorldRuntime.of(world, DeckVehicleCorrections.class, DeckVehicleCorrections::new);
    }

    /** A retry is the same promise; an equal or older network request never opens another one. */
    public static boolean receive(Entity body, SPacketMoveVehicle packet) {
        DeckVehicleCorrections state = of(body.world);
        Pending current = state.pending;
        if (current != null && current.packet == packet && current.retrying && current.valid(body)) return true;
        long sequence = ((DeckVehicleCorrectionPacket) packet).stellurgy$correctionIntentSequence();
        DeckHeld placement = (DeckHeld) body;
        if (sequence <= placement.stellurgy$latestClientPlacementIntent()) return false;
        placement.stellurgy$setLatestClientPlacementIntent(sequence);
        state.finish("void-replaced-by-correction");
        DeckBoarding.withdrawSeedForCorrection(body);
        state.pending = new Pending(body, packet, sequence);
        if (!state.pending.valid(body)) {
            state.finish("void-presence-changed");
            return false;
        }
        return true;
    }

    public static boolean fieldDataKnown(Entity body, String ship, double[] point) {
        return DeckBoarding.craftFieldCoverage(body, ship, point).isPresent();
    }

    public static void awaitData(Entity body) {
        Pending current = of(body.world).pending;
        if (current != null && current.body.get() == body) current.waiting = true;
    }

    public static void willApply(Entity body) {
        Pending current = of(body.world).pending;
        if (current != null && current.body.get() == body) {
            current.waiting = false;
            current.applying = true;
        }
    }

    /** Called after vanilla's actual position-write, never merely after decoding. */
    public static void applied(Entity body, SPacketMoveVehicle packet) {
        DeckVehicleCorrections state = of(body.world);
        Pending current = state.pending;
        if (current != null && current.body.get() == body && current.packet == packet && current.applying) {
            ((DeckHeld) body).stellurgy$countTeleport();
            state.finish("taken");
        }
    }

    public static void withdraw(Entity body, String reason) {
        DeckVehicleCorrections state = of(body.world);
        if (state.pending != null && state.pending.body.get() == body) state.finish(reason);
    }

    /** A later foreign result replaces the premise, including a write to the same coordinates. */
    static void positionWritten(Entity body) {
        DeckVehicleCorrections state = of(body.world);
        if (state.pending != null && state.pending.body.get() == body && !state.pending.applying) {
            state.finish("void-result-written");
        }
    }

    public static boolean holdMovement(Entity body) {
        Pending current = of(body.world).pending;
        if (current == null || current.body.get() != body || !current.waiting) return false;
        if (!current.valid(body)) {
            of(body.world).finish("void-presence-changed");
            return false;
        }
        return true;
    }

    /** The real client clock drives expiry even if the old vehicle no longer updates. */
    public static void clientTick(World world, Entity currentVehicle, Consumer<SPacketMoveVehicle> deliver) {
        DeckVehicleCorrections state = of(world);
        Pending current = state.pending;
        if (current == null || !current.waiting) return;
        if (!current.valid(currentVehicle)) {
            state.finish("void-presence-changed");
            return;
        }
        if (--current.ticksLeft <= 0) {
            state.finish("expired");
            return;
        }
        current.retrying = true;
        try {
            deliver.accept(current.packet);
        } finally {
            current.retrying = false;
        }
    }

    public static void worldUnloaded(World world) {
        of(world).finish("void-world-unloaded");
    }

    private void finish(String outcome) {
        Pending ended = pending;
        if (ended == null) return;
        pending = null;
        Entity body = ended.body.get();
        if (body != null) ((VehiclePlacementBody) body).stellurgy$resolveClientPlacementIntent(ended.sequence);
        Stellurgy.logger.info("Vehicle correction ended: entity={} intent={} outcome={}", ended.entityId, ended.sequence, outcome);
    }
}
