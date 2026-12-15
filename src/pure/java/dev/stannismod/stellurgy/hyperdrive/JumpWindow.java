package dev.stannismod.stellurgy.hyperdrive;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * The hyperspace window a ship's drive can open, and whether the hull fits inside it.
 *
 * <p>A window is not a point effect: the ship rides inside it for the whole flight, so it has to
 * WRAP the hull. The generator holds up a small envelope on its own — enough for a starter craft —
 * and every hull emitter adds an envelope of its own around itself. The window is their union, which
 * is why emitters are an extension for a big hull rather than a prerequisite for any hull.</p>
 *
 * <p>A hull that sticks out of the window is not refused. The pilot is told, and if he goes anyway
 * the part left outside is what the jump costs him.</p>
 *
 * <p>This class is the BlockPos-speaking shell: it places the envelopes in a world's block frame and
 * hands them to {@link EnvelopeUnion}, which holds the geometry and the per-block coverage count.</p>
 */
public final class JumpWindow {

    /** An axis-aligned envelope, in the same block frame as the hull it is compared against. */
    public static final class Envelope {
        final EnvelopeUnion.Box box;

        public Envelope(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this(new EnvelopeUnion.Box(minX, minY, minZ, maxX, maxY, maxZ));
        }

        Envelope(EnvelopeUnion.Box box) {
            this.box = box;
        }

        /** The cube of half-extent {@code radius} centred on {@code centre}. */
        public static Envelope around(BlockPos centre, int radius) {
            int r = Math.max(0, radius);
            return new Envelope(centre.getX() - r, centre.getY() - r, centre.getZ() - r,
                    centre.getX() + r, centre.getY() + r, centre.getZ() + r);
        }

        public boolean contains(int x, int y, int z) {
            return box.contains(x, y, z);
        }

        /** Block count, i.e. the envelope's volume. */
        public long volume() {
            return box.volume();
        }

        @Override
        public String toString() {
            return box.toString();
        }
    }

    /**
     * How much of a hull the window failed to enclose. Zero uncovered blocks is full coverage; the
     * count is what the warning quotes to the pilot, so he can tell "a corner sticks out" from
     * "half the ship is outside".
     */
    public static final class Coverage {
        private final EnvelopeUnion.Tally tally;

        Coverage(EnvelopeUnion.Tally tally) {
            this.tally = tally;
        }

        public boolean complete() {
            return tally.complete();
        }

        public long uncoveredBlocks() {
            return tally.uncovered;
        }

        public long hullVolume() {
            return tally.hullVolume;
        }

        /** 0.0 when nothing is enclosed, 1.0 when the whole hull is. */
        public double fraction() {
            return tally.fraction();
        }

        @Override
        public String toString() {
            return "Coverage[" + (tally.hullVolume - tally.uncovered) + "/" + tally.hullVolume + "]";
        }
    }

    private final EnvelopeUnion union = new EnvelopeUnion();

    /**
     * The window of a generator at {@code generatorPos} with the given hull emitters. Positions are
     * in whatever frame the hull is measured in — they only ever get compared with each other.
     */
    public static JumpWindow of(BlockPos generatorPos, List<BlockPos> emitters) {
        JumpWindow window = new JumpWindow();
        if (generatorPos != null) {
            window.union.add(
                    Envelope.around(generatorPos, DriveTuning.GENERATOR_BASELINE_WINDOW_RADIUS).box);
        }
        if (emitters != null) {
            for (BlockPos emitter : emitters) {
                if (emitter != null) {
                    window.union.add(Envelope.around(emitter, DriveTuning.EMITTER_WINDOW_RADIUS).box);
                }
            }
        }
        return window;
    }

    public List<Envelope> envelopes() {
        List<Envelope> out = new ArrayList<>(union.size());
        for (int i = 0; i < union.size(); i++) {
            out.add(new Envelope(union.get(i)));
        }
        return out;
    }

    public boolean contains(int x, int y, int z) {
        return union.contains(x, y, z);
    }

    /**
     * How much of {@code hull} this window encloses — the union's block-by-block count, so a hull
     * that pokes through the gap between two emitters is measured as outside.
     */
    public Coverage cover(Envelope hull) {
        if (hull == null) {
            return new Coverage(new EnvelopeUnion.Tally(0L, 0L));
        }
        return new Coverage(union.cover(hull.box));
    }
}
