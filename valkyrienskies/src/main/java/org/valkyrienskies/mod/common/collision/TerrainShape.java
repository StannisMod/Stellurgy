package org.valkyrienskies.mod.common.collision;

import org.joml.Vector3d;

/**
 * The world's solid blocks as a shape a hull can be asked against: their signed distance at a point, computed on
 * the spot from the blocks around it, and the points their convex edges offer.
 *
 * <p>A solid block is a whole cube here, as it is to the engine's terrain octree. World block coordinates
 * throughout: the block at {@code (x, y, z)} fills {@code [x, x+1)} on each axis.</p>
 */
public final class TerrainShape {

    private TerrainShape() {}

    /** Which blocks of the world are solid. */
    public interface Solid {
        boolean solid(int x, int y, int z);
    }

    /** Takes one point a convex edge offers: where it is, and which of its block's 24 edge points it is. */
    public interface EdgePoints {
        void accept(double x, double y, double z, int index);
    }

    /**
     * The signed distance at {@code (x, y, z)} to the union of the solid blocks — below zero inside one — exact as
     * far as {@code reach}; farther, {@code reach} with its sign. Its gradient, the way out, is written into
     * {@code gradient} unless it is null: zero where nothing was found within the reach, or on a surface.
     */
    public static double distance(Solid solid, double x, double y, double z, double reach, Vector3d gradient) {
        int cx = (int) Math.floor(x);
        int cy = (int) Math.floor(y);
        int cz = (int) Math.floor(z);
        // Inside a block, the nearest open block is what is measured; outside, the nearest solid one.
        boolean inside = solid.solid(cx, cy, cz);
        double best = reach * reach;
        double nearX = 0.0D;
        double nearY = 0.0D;
        double nearZ = 0.0D;
        boolean found = false;
        int shells = (int) Math.ceil(reach) + 1;
        for (int r = 1; r <= shells; r++) {
            // Every block of shell r is at least r - 1 away from a point in the centre block.
            double floor = r - 1;
            if (floor * floor >= best) {
                break;
            }
            for (int i = -r; i <= r; i++) {
                for (int j = -r; j <= r; j++) {
                    for (int k = -r; k <= r; k++) {
                        if (Math.max(Math.abs(i), Math.max(Math.abs(j), Math.abs(k))) != r) {
                            continue;
                        }
                        int bx = cx + i;
                        int by = cy + j;
                        int bz = cz + k;
                        if (solid.solid(bx, by, bz) == inside) {
                            continue;
                        }
                        double qx = clamp(x, bx);
                        double qy = clamp(y, by);
                        double qz = clamp(z, bz);
                        double d = (x - qx) * (x - qx) + (y - qy) * (y - qy) + (z - qz) * (z - qz);
                        if (d < best) {
                            best = d;
                            nearX = qx;
                            nearY = qy;
                            nearZ = qz;
                            found = true;
                        }
                    }
                }
            }
        }
        double distance = Math.sqrt(best);
        if (gradient != null) {
            if (found && distance > 0.0D) {
                // Outside, away from the nearest solid point; inside, toward the nearest open one.
                double sign = inside ? -1.0D : 1.0D;
                gradient.set((x - nearX) * sign / distance, (y - nearY) * sign / distance,
                        (z - nearZ) * sign / distance);
            } else {
                gradient.zero();
            }
        }
        return inside ? -distance : distance;
    }

    /**
     * Offers, to {@code into}, the quarter points of every convex edge of the solid block at {@code (x, y, z)}: an
     * edge whose two faces are open and whose block diagonally beyond it is open too. An edge with either face
     * against a block, or with a block across its corner, offers nothing.
     */
    public static void forEachConvexEdgePoint(Solid solid, int x, int y, int z, EdgePoints into) {
        int edge = 0;
        // The twelve edges: for each pair of axes (a, b), the four sign combinations; the edge runs along the third.
        for (int a = 0; a < 3; a++) {
            for (int b = a + 1; b < 3; b++) {
                int along = 3 - a - b;
                for (int signs = 0; signs < 4; signs++, edge++) {
                    int sa = (signs & 1) == 0 ? -1 : 1;
                    int sb = (signs & 2) == 0 ? -1 : 1;
                    int[] da = offset(a, sa);
                    int[] db = offset(b, sb);
                    if (solid.solid(x + da[0], y + da[1], z + da[2])
                            || solid.solid(x + db[0], y + db[1], z + db[2])
                            || solid.solid(x + da[0] + db[0], y + da[1] + db[1], z + da[2] + db[2])) {
                        continue;
                    }
                    for (int quarter = 0; quarter < 2; quarter++) {
                        double[] p = {x, y, z};
                        p[a] += sa > 0 ? 1.0D : 0.0D;
                        p[b] += sb > 0 ? 1.0D : 0.0D;
                        p[along] += quarter == 0 ? 0.25D : 0.75D;
                        into.accept(p[0], p[1], p[2], edge * 2 + quarter);
                    }
                }
            }
        }
    }

    private static int[] offset(int axis, int sign) {
        int[] d = new int[3];
        d[axis] = sign;
        return d;
    }

    /** The coordinate of the block spanning {@code [b, b+1)} nearest {@code p}. */
    private static double clamp(double p, int b) {
        return Math.max(b, Math.min(b + 1, p));
    }
}
