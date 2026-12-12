package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.world.WorldRuntime;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * How each craft of one world is accelerating: the change of the velocity it declares, across one game
 * tick, in blocks per tick², world frame — linear only, its rotation left out (C8 CREW-C5).
 *
 * <p>Nothing else keeps a craft's previous velocity, so a craft is sampled the first time it is asked
 * about in a tick, and the acceleration exists only when the sample before it was taken on the tick
 * before. A craft first asked about, or asked again after a tick in which nobody asked, has NO
 * acceleration that tick: {@link #linear} answers null, and the caller leaves the term out rather than
 * reading a zero that was never measured.</p>
 *
 * <p>A part of the world's {@link WorldRuntime}, each side apart: each side's bodies are weighed against
 * the motion that side's craft declares. Read and written on the world's own game thread only.</p>
 */
final class CraftAcceleration {

    private static final class Sample {
        long tick;
        double vx, vy, vz;
        /** The acceleration ending at {@link #tick}, or null when the sample before it was not the tick before. */
        double[] accel;
    }

    private final Map<String, Sample> byCraft = new HashMap<>();
    private long prunedAt = Long.MIN_VALUE;

    private CraftAcceleration() {}

    /** The accelerations of {@code world}'s crafts. */
    static CraftAcceleration of(World world) {
        return WorldRuntime.of(world, CraftAcceleration.class, CraftAcceleration::new);
    }

    /**
     * The linear acceleration of {@code craft} over the tick that ends now, in blocks per tick², world
     * frame; null when it was not sampled on the tick before, or the craft is not loaded on this side.
     */
    double[] linear(World world, String craft) {
        long now = world.getTotalWorldTime();
        if (now != prunedAt) {
            prune(now);
        }
        Sample sample = byCraft.get(craft);
        if (sample != null && sample.tick == now) {
            return sample.accel;
        }
        // The craft's transform position by uuid — the point the velocity read samples AT, where its
        // rotational term is zero — read off the registry record, not the probe family's loaded-only
        // state read. A craft registered but not loaded answers a position and no velocity, which
        // leaves this sample unset.
        double[] position = null;
        try {
            position = VSIntegration.registeredShipPosition(world, java.util.UUID.fromString(craft));
        } catch (IllegalArgumentException notACraftId) {
            // The durable name is the substrate uuid as a string; one that is not a uuid names no craft.
        }
        double[] v = position == null ? null
                : VSIntegration.declaredShipVelocityAtPointFor(world, craft, position[0], position[1], position[2]);
        if (v == null) {
            byCraft.remove(craft);
            return null;
        }
        if (sample == null) {
            sample = new Sample();
            byCraft.put(craft, sample);
        }
        sample.accel = sample.tick == now - 1
                ? new double[]{v[0] - sample.vx, v[1] - sample.vy, v[2] - sample.vz}
                : null;
        sample.tick = now;
        sample.vx = v[0];
        sample.vy = v[1];
        sample.vz = v[2];
        return sample.accel;
    }

    /** A craft not sampled on this tick or the one before can no longer give an acceleration: dropped. */
    private void prune(long now) {
        prunedAt = now;
        for (Iterator<Sample> it = byCraft.values().iterator(); it.hasNext(); ) {
            if (it.next().tick < now - 1) {
                it.remove();
            }
        }
    }
}
