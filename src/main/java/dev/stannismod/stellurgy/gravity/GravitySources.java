package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.world.WorldRuntime;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The gravity sources standing in one world, each under the block of the emitter that keeps it, in that
 * block's own frame: a world block's coordinates, or a craft's subspace ones.
 *
 * <p>A part of the world's {@link WorldRuntime}, so it lives and dies with the world object, on each side
 * apart. Not persisted: an emitter places its source while it runs and withdraws it when it stops,
 * unloads or is broken. Read and written on the world's own game thread only.</p>
 */
public final class GravitySources {

    private final Map<BlockPos, GravitySource> byEmitter = new HashMap<>();
    /** Diagnostic suppression belongs to this world, never to a JVM-wide registry. */
    private final java.util.Set<String> unavailableCraftsReported = new java.util.HashSet<>();
    private final java.util.Set<String> unavailableFieldFramesReported = new java.util.HashSet<>();

    private GravitySources() {}

    /** The sources of {@code world}. */
    public static GravitySources of(World world) {
        return WorldRuntime.of(world, GravitySources.class, GravitySources::new);
    }

    /** The emitter at {@code emitter} sustains {@code source} now, replacing what it sustained before. */
    public void place(BlockPos emitter, GravitySource source) {
        byEmitter.put(emitter.toImmutable(), source);
    }

    /** The emitter at {@code emitter} sustains nothing. */
    public void withdraw(BlockPos emitter) {
        byEmitter.remove(emitter);
    }

    boolean isEmpty() {
        return byEmitter.isEmpty();
    }

    boolean hasWorldEmitters() {
        for (BlockPos emitter : byEmitter.keySet()) {
            if (!dev.stannismod.stellurgy.integration.vs.VSIntegration.isBlockInShipyard(emitter)) return true;
        }
        return false;
    }

    Collection<Map.Entry<BlockPos, GravitySource>> entries() {
        return Collections.unmodifiableMap(byEmitter).entrySet();
    }

    boolean firstUnavailableCraftReport(String craft) {
        return unavailableCraftsReported.add(craft);
    }

    boolean firstUnavailableFieldFrameReport(BlockPos emitter, java.util.Optional<GravityHost> host) {
        return unavailableFieldFramesReported.add(emitter.toString() + "/" + host);
    }
}
