package dev.stannismod.stellurgy.hyperdrive;

import java.util.ArrayList;
import java.util.List;

/**
 * The jump window's geometry with the world left out: a union of axis-aligned integer envelopes,
 * and how much of a hull box it encloses, measured block by block.
 *
 * <p>The envelopes are kept in whatever block frame the hull is measured in — they only ever get
 * compared with each other, so no world type is needed to answer either question. The shell that
 * stands in front of this ({@code JumpWindow}) is the piece that speaks BlockPos; everything it
 * delegates here is plain integer arithmetic.</p>
 */
final class EnvelopeUnion {

    /** An axis-aligned integer box, its bounds normalised at construction. */
    static final class Box {
        final int minX, minY, minZ, maxX, maxY, maxZ;

        Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.minX = Math.min(minX, maxX);
            this.minY = Math.min(minY, maxY);
            this.minZ = Math.min(minZ, maxZ);
            this.maxX = Math.max(minX, maxX);
            this.maxY = Math.max(minY, maxY);
            this.maxZ = Math.max(minZ, maxZ);
        }

        boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        /** Block count, i.e. the box's volume. */
        long volume() {
            return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        }

        @Override
        public String toString() {
            return "[" + minX + "," + minY + "," + minZ + ".." + maxX + "," + maxY + "," + maxZ + "]";
        }
    }

    /** How much of a hull box the union failed to enclose. */
    static final class Tally {
        final long hullVolume;
        final long uncovered;

        Tally(long hullVolume, long uncovered) {
            this.hullVolume = hullVolume;
            this.uncovered = uncovered;
        }

        boolean complete() {
            return uncovered == 0L;
        }

        /** 0.0 when nothing is enclosed, 1.0 when the whole hull is. */
        double fraction() {
            return hullVolume <= 0L ? 1.0D : (hullVolume - uncovered) / (double) hullVolume;
        }
    }

    private final List<Box> boxes = new ArrayList<>();

    void add(Box box) {
        boxes.add(box);
    }

    int size() {
        return boxes.size();
    }

    Box get(int index) {
        return boxes.get(index);
    }

    boolean contains(int x, int y, int z) {
        for (int i = 0; i < boxes.size(); i++) {
            if (boxes.get(i).contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /**
     * How much of {@code hull} this union encloses. Measured block by block because the window is a
     * union of boxes and a union of boxes is not a box: an enclosing-box test would call a hull
     * covered that pokes straight through the gap between two emitters.
     */
    Tally cover(Box hull) {
        long uncovered = 0L;
        for (int y = hull.minY; y <= hull.maxY; y++) {
            for (int z = hull.minZ; z <= hull.maxZ; z++) {
                for (int x = hull.minX; x <= hull.maxX; x++) {
                    if (!contains(x, y, z)) {
                        uncovered++;
                    }
                }
            }
        }
        return new Tally(hull.volume(), uncovered);
    }
}
