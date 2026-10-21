package dev.stannismod.stellurgy.test.unit;

import com.google.common.collect.ImmutableList;
import dev.stannismod.stellurgy.space.HyperspaceTiles;
import dev.stannismod.stellurgy.space.HyperspaceWorld;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * C18's laws that need no world: JUMP-14.
 *
 * <p>What this does NOT see: a registered craft standing at a lane — a lane here is the position the
 * allocator answers, and "held" is what this class has been handed and not yet given back. Whether
 * production then parks one craft at the position it was handed is the server tier's.</p>
 */
public class LivingThroughAJumpTest {

    /** The sweep's seed, fixed so a red reproduces step for step. */
    private static final long SEED = 0x4A554D50L;

    /** Steps in the sweep: enough for lanes to be handed out, given back and handed out again many times over. */
    private static final int STEPS = 2000;

    /**
     * Lanes a boot restores before the first departure: a save may hold any indices with gaps between
     * them, and one restored BELOW an earlier one is the case where restoring must take a lane out of
     * the free set rather than extend past it.
     *
     * <p>A constant: an immutable list of lane indices.</p>
     */
    private static final List<Integer> RESTORED = ImmutableList.of(4, 2, 9);

    /**
     * Minimum allocations of each kind the sweep must have made for its verdict to cover that kind.
     * Half of {@link #STEPS} steps allocate, so each kind arises hundreds of times; this is a floor
     * below which the kind was not visited in any useful sense, not an expected count.
     */
    private static final int MIN_PER_KIND = 20;

    /**
     * JUMP-14: a lane holds at most one craft — no position is handed out while it is still held,
     * whoever asks. Every draw asks the hyperspace WORLD for its allocator afresh, as each transit
     * manager over that world does, so a world that answered each asker with an allocator of its own
     * is seen; draws are interleaved with lanes given back, lanes retired (held for good), and a
     * boot's restored lanes. Checked at every allocation, against every lane still held.
     *
     * <p>Visits, each counted at the call: a lane taken from fresh extension, and a lane taken back
     * from the given-back set.</p>
     */
    @Test
    @Pins("JUMP-14")
    @RedWitness(member = "HyperspaceWorld#lanes()",
            at = "return lanes;",
            replacedBy = "return new HyperspaceTiles();",
            fails = "JUMP-14: lane",
            on = "2026-10-21")
    @RedWitness(member = "HyperspaceTiles#allocate",
            at = "free.pollFirst()",
            replacedBy = "free.first()",
            fails = "JUMP-14: lane",
            on = "2026-10-21")
    @RedWitness(member = "HyperspaceTiles#reserve",
            at = "free.remove(index);",
            replacedBy = "",
            fails = "JUMP-14: lane",
            on = "2026-10-21")
    public void aLaneIsNeverHandedOutWhileItIsHeld() {
        HyperspaceWorld world = new HyperspaceWorld();
        List<HyperspaceTiles.Tile> held = new ArrayList<>();
        List<HyperspaceTiles.Tile> releasable = new ArrayList<>();

        int highestSeen = -1;
        for (int index : RESTORED) {
            world.lanes().reserve(index);
            HyperspaceTiles.Tile restored = HyperspaceTiles.tile(index);
            held.add(restored);
            releasable.add(restored);
            highestSeen = Math.max(highestSeen, index);
        }

        Random random = new Random(SEED);
        int fresh = 0;
        int reused = 0;
        for (int step = 0; step < STEPS; step++) {
            double roll = random.nextDouble();
            if (roll < 0.5 || releasable.isEmpty()) {
                HyperspaceTiles.Tile tile = world.lanes().allocate();
                assertNoHeldLaneAt(tile, held, step);
                held.add(tile);
                releasable.add(tile);
                if (tile.index > highestSeen) {
                    fresh++;
                    highestSeen = tile.index;
                } else {
                    reused++;
                }
            } else if (roll < 0.95) {
                HyperspaceTiles.Tile tile = releasable.remove(random.nextInt(releasable.size()));
                held.remove(tile);
                world.lanes().free(tile);
            } else {
                HyperspaceTiles.Tile tile = releasable.remove(random.nextInt(releasable.size()));
                world.lanes().retire(tile);
            }
        }

        requireArranged("lanes from fresh extension: " + fresh, fresh >= MIN_PER_KIND);
        requireArranged("lanes taken back from the given-back set: " + reused, reused >= MIN_PER_KIND);
    }

    /** The law: the lane just handed out is at no position a held lane stands at. */
    private static void assertNoHeldLaneAt(HyperspaceTiles.Tile handedOut, List<HyperspaceTiles.Tile> held, int step) {
        for (HyperspaceTiles.Tile tile : held) {
            assertFalse("JUMP-14: lane " + handedOut.index + " at " + handedOut.pos + " was handed out at step "
                            + step + " while lane " + tile.index + " still holds that position",
                    tile.pos.equals(handedOut.pos));
        }
    }
}
