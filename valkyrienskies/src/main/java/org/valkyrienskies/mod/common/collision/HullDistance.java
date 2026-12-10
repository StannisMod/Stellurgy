package org.valkyrienskies.mod.common.collision;

import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A hull's signed distance, baked once into a grid: how far a point of the hull's own frame lies from the
 * hull, below zero inside it, and which way is out.
 *
 * <p>The hull it measures is the ENVELOPE — the hull's blocks plus every air cell of its box that air from
 * outside cannot reach — so a closed cabin is solid to it while an open bay is not. Distances are exact at the
 * grid's nodes and interpolated between them; nodes stand every {@link #SPACING} blocks, so every block face lies
 * on a plane of nodes and a flat face reads its true distance. Only a band around the surface is resolved:
 * beyond it a point reads the band, which is all a caller asking "is anything near" needs.</p>
 *
     * <p>It also holds the hull's SURFACE POINTS — face quarter points and boundary vertices — which is where the
 * hull is asked whether it touches anything.</p>
 *
 * <p>Coordinates are the hull's block coordinates: the block at {@code (x, y, z)} fills {@code [x, x+1)} on each
 * axis. Immutable once baked, so one physics step may read it from any thread.</p>
 */
public final class HullDistance {

    /** Distance between neighbouring grid nodes, blocks: two nodes per block, so faces, edges and corners are nodes. */
    public static final double SPACING = 0.5D;

    /** Which blocks of the hull's box are its blocks. */
    public interface Cells {
        boolean solid(int x, int y, int z);
    }

    /** Immutable envelope captured on the game thread; no subsequent bake reads a live chunk. */
    public static final class Snapshot implements Cells {
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int sizeX;
        private final int sizeY;
        private final int sizeZ;
        private final boolean[] envelope;

        private Snapshot(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, boolean[] envelope) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.envelope = envelope;
        }

        public static Snapshot capture(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, Cells cells) {
            if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
                throw new IllegalArgumentException("a hull snapshot needs positive box dimensions");
            }
            return new Snapshot(minX, minY, minZ, sizeX, sizeY, sizeZ,
                    HullDistance.envelope(minX, minY, minZ, sizeX, sizeY, sizeZ, cells));
        }

        public static Snapshot empty() {
            return new Snapshot(0, 0, 0, 0, 0, 0, new boolean[0]);
        }

        public boolean isEmpty() {
            return envelope.length == 0;
        }

        @Override
        public boolean solid(int x, int y, int z) {
            x -= minX;
            y -= minY;
            z -= minZ;
            return x >= 0 && y >= 0 && z >= 0 && x < sizeX && y < sizeY && z < sizeZ
                    && envelope[(x * sizeY + y) * sizeZ + z];
        }

        /** Changed envelope cells, including distant air reclassified by an opened or closed cabin. */
        int[] changedFrom(Snapshot before) {
            if (before == null || before.isEmpty()) {
                return new int[]{minX, minY, minZ, minX + sizeX, minY + sizeY, minZ + sizeZ};
            }
            int[] changed = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE,
                    Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int x = Math.min(minX, before.minX); x < Math.max(minX + sizeX, before.minX + before.sizeX); x++) {
                for (int y = Math.min(minY, before.minY); y < Math.max(minY + sizeY, before.minY + before.sizeY); y++) {
                    for (int z = Math.min(minZ, before.minZ); z < Math.max(minZ + sizeZ, before.minZ + before.sizeZ); z++) {
                        if (solid(x, y, z) != before.solid(x, y, z)) {
                            changed[0] = Math.min(changed[0], x);
                            changed[1] = Math.min(changed[1], y);
                            changed[2] = Math.min(changed[2], z);
                            changed[3] = Math.max(changed[3], x + 1);
                            changed[4] = Math.max(changed[4], y + 1);
                            changed[5] = Math.max(changed[5], z + 1);
                        }
                    }
                }
            }
            return changed[0] == Integer.MAX_VALUE ? null : changed;
        }

        HullDistance bake(double band) {
            return HullDistance.bake(minX, minY, minZ, sizeX, sizeY, sizeZ, this, band);
        }
    }

    /**
     * A point of the hull's surface: an exposed face's quarter point or boundary vertex, in the hull's block
     * coordinates, with the identity it keeps from one bake to the next while its cell and face stay.
     */
    public static final class SurfacePoint {
        private final double x;
        private final double y;
        private final double z;
        private final int cellX;
        private final int cellY;
        private final int cellZ;
        private final int index;

        SurfacePoint(double x, double y, double z, int cellX, int cellY, int cellZ, int index) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.cellX = cellX;
            this.cellY = cellY;
            this.cellZ = cellZ;
            this.index = index;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        public int cellX() {
            return cellX;
        }

        public int cellY() {
            return cellY;
        }

        public int cellZ() {
            return cellZ;
        }

        /** Cell-local identity: 0–23 are face quarter points; 24–31 are vertices, with x/y/z as bits 0/1/2. */
        public int index() {
            return index;
        }
    }

    private final double band;
    private final double originX;
    private final double originY;
    private final double originZ;
    private final int nodesX;
    private final int nodesY;
    private final int nodesZ;
    private final float[] distance;
    /** Unmodifiable, built once at the bake: the physics step walks it every step. */
    private final List<SurfacePoint> surface;
    /** The box the hull was baked over, its first block and one past its last on each axis. */
    private final int[] box;

    private HullDistance(double band, double originX, double originY, double originZ, int nodesX, int nodesY,
                         int nodesZ, float[] distance, List<SurfacePoint> surface, int[] box) {
        this.box = box;
        this.band = band;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.nodesX = nodesX;
        this.nodesY = nodesY;
        this.nodesZ = nodesZ;
        this.distance = distance;
        this.surface = surface;
    }

    /**
     * Bakes the distance of the hull whose blocks are {@code cells} within the box of {@code sizeX × sizeY × sizeZ}
     * blocks starting at {@code (minX, minY, minZ)}, resolved to {@code band} blocks either side of its surface.
     */
    public static HullDistance bake(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, Cells cells,
                                    double band) {
        if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || !(band > 0.0D)) {
            throw new IllegalArgumentException("a hull box of " + sizeX + "×" + sizeY + "×" + sizeZ
                    + " blocks with a band of " + band);
        }
        boolean[] envelope = envelope(minX, minY, minZ, sizeX, sizeY, sizeZ, cells);
        // The grid reaches a whole block past the band, so a point outside it is farther than the band from
        // every envelope cell, and it starts on a block boundary, so block faces fall on node planes.
        int reach = (int) Math.ceil(band) + 1;
        int nodesX = (int) Math.round((sizeX + 2 * reach) / SPACING) + 1;
        int nodesY = (int) Math.round((sizeY + 2 * reach) / SPACING) + 1;
        int nodesZ = (int) Math.round((sizeZ + 2 * reach) / SPACING) + 1;
        Box box = new Box(sizeX, sizeY, sizeZ, envelope, -reach, nodesX, nodesY, nodesZ, band);
        double[] toEnvelope = box.squaredDistance(false);
        double[] toAir = box.squaredDistance(true);
        float[] distance = new float[toEnvelope.length];
        for (int i = 0; i < distance.length; i++) {
            double d = toEnvelope[i] > 0.0D ? Math.sqrt(toEnvelope[i]) : -Math.sqrt(toAir[i]);
            distance[i] = (float) Math.max(-band, Math.min(band, d));
        }
        return new HullDistance(band, minX - reach, minY - reach, minZ - reach, nodesX, nodesY, nodesZ, distance,
                Collections.unmodifiableList(surface(minX, minY, minZ, sizeX, sizeY, sizeZ, envelope)),
                new int[]{minX, minY, minZ, minX + sizeX, minY + sizeY, minZ + sizeZ});
    }

    /** The first block of the box the hull was baked over, on x. */
    public int minX() {
        return box[0];
    }

    public int minY() {
        return box[1];
    }

    public int minZ() {
        return box[2];
    }

    /** One past the last block of the box the hull was baked over, on x. */
    public int maxX() {
        return box[3];
    }

    public int maxY() {
        return box[4];
    }

    public int maxZ() {
        return box[5];
    }

    /** How far from the surface this grid resolves, blocks; a farther point reads this, with its sign. */
    public double band() {
        return band;
    }

    /** Every surface point of the hull, unmodifiable, in no stated order. */
    public List<SurfacePoint> surfacePoints() {
        return surface;
    }

    /** Whether this lattice still contains the entire new hull's resolved band. */
    boolean containsBand(Snapshot next) {
        return next.minX - band >= originX && next.minY - band >= originY && next.minZ - band >= originZ
                && next.minX + next.sizeX + band <= originX + (nodesX - 1) * SPACING
                && next.minY + next.sizeY + band <= originY + (nodesY - 1) * SPACING
                && next.minZ + next.sizeZ + band <= originZ + (nodesZ - 1) * SPACING;
    }

    private int[] changedNodes(int[] changed) {
        double[] origin = {originX, originY, originZ};
        int[] nodes = {nodesX, nodesY, nodesZ};
        int[] region = new int[6];
        for (int axis = 0; axis < 3; axis++) {
            region[axis] = Math.max(0, (int) Math.floor((changed[axis] - band - origin[axis]) / SPACING));
            region[axis + 3] = Math.min(nodes[axis],
                    (int) Math.ceil((changed[axis + 3] + band - origin[axis]) / SPACING) + 1);
        }
        return region;
    }

    /** Local work is bounded by the nodes one changed block can affect at this band and spacing. */
    boolean isLocal(int[] changed) {
        int[] n = changedNodes(changed);
        long side = (long) Math.ceil((1.0D + 2.0D * band) / SPACING) + 1;
        return (long) (n[3] - n[0]) * (n[4] - n[1]) * (n[5] - n[2]) <= side * side * side;
    }

    /** Replaces only nodes close enough to changed envelope cells to have a different clamped distance. */
    HullDistance rebake(Snapshot next, int[] changed) {
        int[] n = changedNodes(changed);
        int nx = n[3] - n[0];
        int ny = n[4] - n[1];
        int nz = n[5] - n[2];
        Box patch = new Box(next.sizeX, next.sizeY, next.sizeZ, next.envelope,
                originX + n[0] * SPACING - next.minX, originY + n[1] * SPACING - next.minY,
                originZ + n[2] * SPACING - next.minZ, nx, ny, nz, band);
        double[] toEnvelope = patch.squaredDistance(false);
        double[] toAir = patch.squaredDistance(true);
        float[] updated = distance.clone();
        for (int x = 0; x < nx; x++) {
            for (int y = 0; y < ny; y++) {
                for (int z = 0; z < nz; z++) {
                    int from = (x * ny + y) * nz + z;
                    double d = toEnvelope[from] > 0.0D ? Math.sqrt(toEnvelope[from]) : -Math.sqrt(toAir[from]);
                    updated[((x + n[0]) * nodesY + y + n[1]) * nodesZ + z + n[2]] =
                            (float) Math.max(-band, Math.min(band, d));
                }
            }
        }
        return new HullDistance(band, originX, originY, originZ, nodesX, nodesY, nodesZ, updated,
                Collections.unmodifiableList(surface(next.minX, next.minY, next.minZ,
                        next.sizeX, next.sizeY, next.sizeZ, next.envelope)),
                new int[]{next.minX, next.minY, next.minZ,
                        next.minX + next.sizeX, next.minY + next.sizeY, next.minZ + next.sizeZ});
    }

    /**
     * The signed distance at {@code (x, y, z)}, blocks, with its gradient — the way out, unit length where the
     * distance is exact — written into {@code gradient} unless it is null. Beyond the grid the gradient is zero.
     */
    public double at(double x, double y, double z, Vector3d gradient) {
        double fx = (x - originX) / SPACING;
        double fy = (y - originY) / SPACING;
        double fz = (z - originZ) / SPACING;
        if (!(fx >= 0.0D && fy >= 0.0D && fz >= 0.0D && fx <= nodesX - 1 && fy <= nodesY - 1 && fz <= nodesZ - 1)) {
            if (gradient != null) {
                gradient.zero();
            }
            return band;
        }
        int i = Math.min((int) fx, nodesX - 2);
        int j = Math.min((int) fy, nodesY - 2);
        int k = Math.min((int) fz, nodesZ - 2);
        double tx = fx - i;
        double ty = fy - j;
        double tz = fz - k;
        int strideX = nodesY * nodesZ;
        int base = (i * nodesY + j) * nodesZ + k;
        double c000 = distance[base];
        double c001 = distance[base + 1];
        double c010 = distance[base + nodesZ];
        double c011 = distance[base + nodesZ + 1];
        double c100 = distance[base + strideX];
        double c101 = distance[base + strideX + 1];
        double c110 = distance[base + strideX + nodesZ];
        double c111 = distance[base + strideX + nodesZ + 1];
        // Along z, then y, then x; the gradient is the interpolant's own, so it is exact where the distance is.
        double c00 = c000 + (c001 - c000) * tz;
        double c01 = c010 + (c011 - c010) * tz;
        double c10 = c100 + (c101 - c100) * tz;
        double c11 = c110 + (c111 - c110) * tz;
        double c0 = c00 + (c01 - c00) * ty;
        double c1 = c10 + (c11 - c10) * ty;
        if (gradient != null) {
            double dz00 = c001 - c000;
            double dz01 = c011 - c010;
            double dz10 = c101 - c100;
            double dz11 = c111 - c110;
            double dz0 = dz00 + (dz01 - dz00) * ty;
            double dz1 = dz10 + (dz11 - dz10) * ty;
            gradient.set((c1 - c0) / SPACING,
                    ((c01 - c00) + ((c11 - c10) - (c01 - c00)) * tx) / SPACING,
                    (dz0 + (dz1 - dz0) * tx) / SPACING);
        }
        return c0 + (c1 - c0) * tx;
    }

    /**
     * Face quarter points spread support over a face; its vertices also reach the extremity when that face tilts.
     * A shared vertex is emitted once so adjacent faces do not multiply its constraint.
     */
    private static List<SurfacePoint> surface(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ,
                                              boolean[] envelope) {
        List<SurfacePoint> points = new ArrayList<>();
        boolean[] vertices = new boolean[(sizeX + 1) * (sizeY + 1) * (sizeZ + 1)];
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    if (!envelope[(x * sizeY + y) * sizeZ + z]) {
                        continue;
                    }
                    for (int face = 0; face < 6; face++) {
                        int axis = face / 2;
                        int step = face % 2 == 1 ? 1 : -1;
                        int nx = x + (axis == 0 ? step : 0);
                        int ny = y + (axis == 1 ? step : 0);
                        int nz = z + (axis == 2 ? step : 0);
                        boolean neighbour = nx >= 0 && ny >= 0 && nz >= 0 && nx < sizeX && ny < sizeY && nz < sizeZ
                                && envelope[(nx * sizeY + ny) * sizeZ + nz];
                        if (neighbour) {
                            continue;
                        }
                        // On the face's plane, at the quarter points of its two other axes.
                        double plane = step > 0 ? 1.0D : 0.0D;
                        for (int quarter = 0; quarter < 4; quarter++) {
                            double u = (quarter & 1) == 0 ? 0.25D : 0.75D;
                            double v = (quarter & 2) == 0 ? 0.25D : 0.75D;
                            double px = minX + x + (axis == 0 ? plane : u);
                            double py = minY + y + (axis == 1 ? plane : axis == 0 ? u : v);
                            double pz = minZ + z + (axis == 2 ? plane : v);
                            points.add(new SurfacePoint(px, py, pz, minX + x, minY + y, minZ + z, face * 4 + quarter));
                        }
                        for (int corner = 0; corner < 4; corner++) {
                            int u = corner & 1;
                            int v = (corner >> 1) & 1;
                            int vx = x + (axis == 0 ? (int) plane : u);
                            int vy = y + (axis == 1 ? (int) plane : axis == 0 ? u : v);
                            int vz = z + (axis == 2 ? (int) plane : v);
                            int vertex = (vx * (sizeY + 1) + vy) * (sizeZ + 1) + vz;
                            if (!vertices[vertex]) {
                                vertices[vertex] = true;
                                int index = 24 + (vx - x) + 2 * (vy - y) + 4 * (vz - z);
                                points.add(new SurfacePoint(minX + vx, minY + vy, minZ + vz,
                                        minX + x, minY + y, minZ + z, index));
                            }
                        }
                    }
                }
            }
        }
        return points;
    }

    /**
     * The envelope over the box, indexed {@code (x · sizeY + y) · sizeZ + z}: a block, or an air cell that air
     * from outside the box cannot reach by stepping face to face.
     */
    private static boolean[] envelope(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, Cells cells) {
        boolean[] solid = new boolean[sizeX * sizeY * sizeZ];
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    solid[(x * sizeY + y) * sizeZ + z] = cells.solid(minX + x, minY + y, minZ + z);
                }
            }
        }
        // Air reachable from outside: a flood over the box grown by one ring of air on every side.
        int ex = sizeX + 2;
        int ey = sizeY + 2;
        int ez = sizeZ + 2;
        boolean[] outside = new boolean[ex * ey * ez];
        int[] queue = new int[ex * ey * ez];
        int head = 0;
        int tail = 0;
        outside[0] = true;
        queue[tail++] = 0;
        while (head < tail) {
            int cell = queue[head++];
            int x = cell / (ey * ez);
            int y = (cell / ez) % ey;
            int z = cell % ez;
            for (int face = 0; face < 6; face++) {
                int nx = x + (face == 0 ? 1 : face == 1 ? -1 : 0);
                int ny = y + (face == 2 ? 1 : face == 3 ? -1 : 0);
                int nz = z + (face == 4 ? 1 : face == 5 ? -1 : 0);
                if (nx < 0 || ny < 0 || nz < 0 || nx >= ex || ny >= ey || nz >= ez) {
                    continue;
                }
                int next = (nx * ey + ny) * ez + nz;
                boolean inBox = nx >= 1 && ny >= 1 && nz >= 1 && nx <= sizeX && ny <= sizeY && nz <= sizeZ;
                if (outside[next] || inBox && solid[((nx - 1) * sizeY + ny - 1) * sizeZ + nz - 1]) {
                    continue;
                }
                outside[next] = true;
                queue[tail++] = next;
            }
        }
        boolean[] envelope = new boolean[solid.length];
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    int c = (x * sizeY + y) * sizeZ + z;
                    envelope[c] = solid[c] || !outside[((x + 1) * ey + y + 1) * ez + z + 1];
                }
            }
        }
        return envelope;
    }

    /**
     * One bake's working state: the envelope and the node lattice laid over it, in box-relative block units
     * (the box's first block at the origin, the first node at {@code offset} on every axis).
     */
    private static final class Box {
        private final int sizeX;
        private final int sizeY;
        private final int sizeZ;
        private final boolean[] envelope;
        private final double offset;
        private final double offsetY;
        private final double offsetZ;
        private final int nodesX;
        private final int nodesY;
        private final int nodesZ;
        /** Cells farther than this along one axis cannot be the nearest of a point within the band. */
        private final int window;
        private final double clamp;

        Box(int sizeX, int sizeY, int sizeZ, boolean[] envelope, double offset, int nodesX, int nodesY, int nodesZ,
            double band) {
            this(sizeX, sizeY, sizeZ, envelope, offset, offset, offset, nodesX, nodesY, nodesZ, band);
        }

        Box(int sizeX, int sizeY, int sizeZ, boolean[] envelope, double offset, double offsetY, double offsetZ,
            int nodesX, int nodesY, int nodesZ, double band) {
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.envelope = envelope;
            this.offset = offset;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
            this.nodesX = nodesX;
            this.nodesY = nodesY;
            this.nodesZ = nodesZ;
            this.window = (int) Math.ceil(band) + 1;
            // Anything at or beyond the band reads the band; a little above it, so the clamp, not rounding, decides.
            this.clamp = (band + SPACING) * (band + SPACING);
        }

        /**
         * The squared distance at every node to the nearest cell of the asked kind — an envelope cell, or an air
         * cell (every cell outside the box is air) — exact up to the band and capped above it.
         *
         * <p>Separable: the squared distance from a point to a block is a sum of one term per axis, so the
         * nearest block is found axis after axis — along x for every row of cells, then y over those, then z.</p>
         */
        double[] squaredDistance(boolean toAir) {
            // The cell domain: the box, and for air one ring around it, which stands for all the air outside.
            int lo = toAir ? -1 : 0;
            int cellsX = sizeX + (toAir ? 2 : 0);
            int cellsY = sizeY + (toAir ? 2 : 0);
            int cellsZ = sizeZ + (toAir ? 2 : 0);
            double[] alongX = new double[nodesX * cellsY * cellsZ];
            for (int cy = 0; cy < cellsY; cy++) {
                for (int cz = 0; cz < cellsZ; cz++) {
                    for (int n = 0; n < nodesX; n++) {
                        double p = offset + n * SPACING;
                        double best = clamp;
                        int from = Math.max(0, (int) Math.floor(p) - window - lo);
                        int to = Math.min(cellsX - 1, (int) Math.floor(p) + window - lo);
                        for (int cx = from; cx <= to; cx++) {
                            if (isKind(cx + lo, cy + lo, cz + lo, toAir)) {
                                best = Math.min(best, axis(p, cx + lo));
                            }
                        }
                        alongX[(n * cellsY + cy) * cellsZ + cz] = best;
                    }
                }
            }
            double[] alongY = new double[nodesX * nodesY * cellsZ];
            for (int nx = 0; nx < nodesX; nx++) {
                for (int n = 0; n < nodesY; n++) {
                    double p = offsetY + n * SPACING;
                    int from = Math.max(0, (int) Math.floor(p) - window - lo);
                    int to = Math.min(cellsY - 1, (int) Math.floor(p) + window - lo);
                    for (int cz = 0; cz < cellsZ; cz++) {
                        double best = clamp;
                        for (int cy = from; cy <= to; cy++) {
                            best = Math.min(best, alongX[(nx * cellsY + cy) * cellsZ + cz] + axis(p, cy + lo));
                        }
                        alongY[(nx * nodesY + n) * cellsZ + cz] = best;
                    }
                }
            }
            double[] all = new double[nodesX * nodesY * nodesZ];
            for (int nx = 0; nx < nodesX; nx++) {
                for (int ny = 0; ny < nodesY; ny++) {
                    int row = (nx * nodesY + ny) * cellsZ;
                    for (int n = 0; n < nodesZ; n++) {
                        double p = offsetZ + n * SPACING;
                        int from = Math.max(0, (int) Math.floor(p) - window - lo);
                        int to = Math.min(cellsZ - 1, (int) Math.floor(p) + window - lo);
                        double best = clamp;
                        for (int cz = from; cz <= to; cz++) {
                            best = Math.min(best, alongY[row + cz] + axis(p, cz + lo));
                        }
                        all[(nx * nodesY + ny) * nodesZ + n] = best;
                    }
                }
            }
            return all;
        }

        /** Whether the cell at box-relative {@code (x, y, z)} is of the asked kind; outside the box is air. */
        private boolean isKind(int x, int y, int z, boolean toAir) {
            boolean inEnvelope = x >= 0 && y >= 0 && z >= 0 && x < sizeX && y < sizeY && z < sizeZ
                    && envelope[(x * sizeY + y) * sizeZ + z];
            return inEnvelope != toAir;
        }

        /** The squared distance along one axis from coordinate {@code p} to the block spanning {@code [c, c+1)}. */
        private static double axis(double p, int c) {
            double t = Math.abs(p - c - 0.5D) - 0.5D;
            return t > 0.0D ? t * t : 0.0D;
        }
    }
}
