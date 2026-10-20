package dev.stannismod.stellurgy.test.trace;

import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.WorldServer;

import java.util.List;

/**
 * One armed access to a ship's chunks in the instant after the ship let them go — see
 * {@code MixinPhysicsObjectReleasedTouch} for where that instant is.
 *
 * <p>An unloading ship QUEUES its claim; the provider sweeps the queue at the head of a later tick, and
 * any access to a queued chunk in between withdraws that chunk's unload ({@code getLoadedChunk} clears
 * its mark). Under load that access is the ship's own ticking tiles reaching a chunk the sweep's hundred
 * did not; this window makes it happen on purpose, once, to every chunk of the claim, so a scenario can
 * ask whether the claim still leaves.</p>
 *
 * <p>Addressed by a chunk the ship's claim holds, in its dimension: the first unload of a ship whose
 * claim holds that chunk spends it, so a ship some other scenario lets go finds nothing armed. Spent and
 * read on the server thread. Written as {@code released_claim_touch} on close: {@code touched} is how
 * many claim chunks were in memory and were accessed, {@code 0} when no such unload came.</p>
 *
 * <p>Test source set: absent from a released jar.</p>
 */
public final class ReleasedClaimTouchArming implements TraceWindow {

    private final int dim;
    private final long chunk;
    private boolean armed = true;
    private int touched;

    private ReleasedClaimTouchArming(int dim, int cx, int cz) {
        this.dim = dim;
        this.chunk = ChunkPos.asLong(cx, cz);
    }

    /** Arm one access to the claim of the next ship to unload holding chunk {@code cx, cz} of {@code dim}. */
    public static int open(int dim, int cx, int cz) {
        return SideTrace.here().open(new ReleasedClaimTouchArming(dim, cx, cz));
    }

    /** End the window and write its record. */
    public static int close(int handle) {
        ReleasedClaimTouchArming closed = SideTrace.here().close(handle, ReleasedClaimTouchArming.class);
        TestTrace.recordServer("released_claim_touch", "\"handle\":" + handle + ",\"dim\":" + closed.dim
                + ",\"cx\":" + chunkX(closed.chunk) + ",\"cz\":" + chunkZ(closed.chunk)
                + ",\"spent\":" + !closed.armed + ",\"touched\":" + closed.touched);
        return handle;
    }

    /**
     * Spend the first armed window this released claim answers, accessing every chunk of the claim still
     * in memory the way a block read does; called by the mixin as the ship finishes queueing its claim.
     */
    public static void touchIfArmed(WorldServer world, Iterable<Long> claim) {
        List<ReleasedClaimTouchArming> open = SideTrace.of(world).windows(ReleasedClaimTouchArming.class);
        for (ReleasedClaimTouchArming window : open) {
            if (!window.armed || window.dim != world.provider.getDimension() || !contains(claim, window.chunk)) {
                continue;
            }
            window.armed = false;
            for (long key : claim) {
                if (world.getChunkProvider().getLoadedChunk(chunkX(key), chunkZ(key)) != null) {
                    window.touched++;
                }
            }
            return;
        }
    }

    /** The x of a {@link ChunkPos#asLong} key: its low half. */
    private static int chunkX(long key) {
        return (int) key;
    }

    /** The z of a {@link ChunkPos#asLong} key: its high half. */
    private static int chunkZ(long key) {
        return (int) (key >> 32);
    }

    private static boolean contains(Iterable<Long> claim, long chunk) {
        for (long key : claim) {
            if (key == chunk) {
                return true;
            }
        }
        return false;
    }
}
