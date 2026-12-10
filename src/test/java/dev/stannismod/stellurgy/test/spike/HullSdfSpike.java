package dev.stannismod.stellurgy.test.spike;

import dev.stannismod.stellurgy.test.spike.ShipPairCollisionSpike.Body;
import dev.stannismod.stellurgy.test.spike.ShipPairCollisionSpike.Contact;
import dev.stannismod.stellurgy.test.spike.ShipPairCollisionSpike.Hull;
import dev.stannismod.stellurgy.test.spike.ShipPairCollisionSpike.Key;
import dev.stannismod.stellurgy.test.spike.ShipPairCollisionSpike.Narrowphase;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.collision.ContactSolve;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * SPIKE, not a test: prices collision by a HULL SIGNED-DISTANCE FUNCTION against the engine's block
 * collider, for ship against ship and ship against terrain. Asserts nothing; no test task runs it. A
 * {@code main} that writes {@code logs/spike-hull-sdf-<sections>.txt}. It reuses the hulls, bodies, the
 * block narrowphase and the two-body contact type of {@link ShipPairCollisionSpike} (same package).
 *
 * <p>Compile and run (corretto 8), from the repo root:
 * {@code javac -d <out> -cp build/classes/java/main;libs/vs-deps/joml-1.9.25.jar
 * src/test/java/dev/stannismod/stellurgy/test/spike/*.java} then
 * {@code java -cp <out>;build/classes/java/main;libs/vs-deps/joml-1.9.25.jar
 * dev.stannismod.stellurgy.test.spike.HullSdfSpike [section...]}.</p>
 *
 * <p>Representations of a hull, all in its own subspace and all built from its block grid with
 * enclosed air FILLED (the envelope: a closed hull's inside counts as hull):</p>
 * <ul>
 *   <li>{@code GRID} — a baked signed-distance grid, exact distance to the union of the filled cells at
 *       every node (separable min-plus transform), queried by trilinear interpolation, normal = the
 *       interpolant's gradient. Contacts: sample points on one hull's surface (4 per exposed face, at
 *       0.25 / 0.75) whose distance in the other's grid is below zero. {@code GRID1}: A's points in B
 *       only; {@code GRID2}: both ways.</li>
 *   <li>{@code A1/A2/A3} — a union of spheres. A1: one sphere per surface cell, radius sqrt(3)/2
 *       (circumscribes the cell). A2: the same at radius 1/2 (inscribed). A3: merged cover — filled cells
 *       taken largest-inscribed-first, radius = inscribed + (sqrt(3)/2 - 1/2), kept while it covers a
 *       surface sample point no earlier sphere covers. Contacts: sphere pairs that overlap.</li>
 * </ul>
 * <p>Terrain is a voxel world (no bake): its distance at a point is computed on the spot, exactly, from
 * the blocks within a few cells.</p>
 */
public final class HullSdfSpike {

    private static final double DT = 1.0D / 60.0D;
    private static final double GRAVITY = 32.0D;
    private static final double RESTITUTION = 0.52D;
    private static final double KINETIC_FRICTION = 0.15D;
    private static final double SEAT_MASS = 176_250D;
    private static final double CIRCUMSCRIBED = 0.8660254037844386D;
    /** How far a circumscribing cell sphere stands proud of the face it sits on. */
    private static final double BULGE = CIRCUMSCRIBED - 0.5D;
    private static final double INF = 1e30D;

    enum Rep {
        BLOCK, GRID1, GRID2, GRID2H1, A1, A2, A3;

        boolean spheres() {
            return this == A1 || this == A2 || this == A3;
        }

        /** How far this representation holds a flat face off a flat support. */
        double standOff() {
            return this == A1 || this == A3 ? BULGE : 0.0D;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Envelope
    // ------------------------------------------------------------------------------------------------

    /** The hull's cells plus every air cell not reachable from outside its box (6-connected). */
    static boolean[] fillEnvelope(Hull h) {
        int ex = h.nx + 2, ey = h.ny + 2, ez = h.nz + 2;
        boolean[] outside = new boolean[ex * ey * ez];
        int[] queue = new int[ex * ey * ez];
        int head = 0, tail = 0;
        queue[tail++] = 0;
        outside[0] = true;
        while (head < tail) {
            int i = queue[head++];
            int x = i / (ey * ez), y = (i / ez) % ey, z = i % ez;
            for (int d = 0; d < 6; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0);
                int ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                int nz = z + (d == 4 ? 1 : d == 5 ? -1 : 0);
                if (nx < 0 || ny < 0 || nz < 0 || nx >= ex || ny >= ey || nz >= ez) {
                    continue;
                }
                int j = (nx * ey + ny) * ez + nz;
                if (outside[j] || h.solid(nx - 1, ny - 1, nz - 1)) {
                    continue;
                }
                outside[j] = true;
                queue[tail++] = j;
            }
        }
        boolean[] filled = new boolean[h.nx * h.ny * h.nz];
        for (int x = 0; x < h.nx; x++) {
            for (int y = 0; y < h.ny; y++) {
                for (int z = 0; z < h.nz; z++) {
                    filled[(x * h.ny + y) * h.nz + z] = h.solid(x, y, z) || !outside[((x + 1) * ey + y + 1) * ez + z + 1];
                }
            }
        }
        return filled;
    }

    // ------------------------------------------------------------------------------------------------
    // (B) baked signed-distance grid
    // ------------------------------------------------------------------------------------------------

    static final class GridSdf {
        final double h;
        final double ox;
        final double oy;
        final double oz;
        final int nx;
        final int ny;
        final int nz;
        final double margin;
        final float[] d;

        GridSdf(double h, double ox, double oy, double oz, int nx, int ny, int nz, double margin) {
            this.h = h;
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.margin = margin;
            this.d = new float[nx * ny * nz];
        }

        long bytes() {
            return 4L * d.length;
        }

        private static double gsq(double p, int c) {
            double t = Math.abs(p - c - 0.5D) - 0.5D;
            return t > 0 ? t * t : 0.0D;
        }

        /**
         * Exact signed distance to the union of the filled cells at every node: squared distance to the
         * nearest filled cell outside, to the nearest air cell inside, each by a separable min-plus pass
         * along x, then y, then z (the squared box distance is a sum of per-axis terms).
         */
        static GridSdf bake(boolean[] filled, int cx, int cy, int cz, double h, double margin, boolean centred) {
            double off = centred ? 0.5D * h : 0.0D;
            double o = -margin + off;
            int nX = (int) Math.floor((cx + margin - o) / h + 1e-9) + 1;
            int nY = (int) Math.floor((cy + margin - o) / h + 1e-9) + 1;
            int nZ = (int) Math.floor((cz + margin - o) / h + 1e-9) + 1;
            GridSdf g = new GridSdf(h, o, o, o, nX, nY, nZ, margin);
            double[] out = pass(filled, cx, cy, cz, g, false);
            double[] in = pass(filled, cx, cy, cz, g, true);
            for (int i = 0; i < g.d.length; i++) {
                g.d[i] = (float) (out[i] > 0 ? Math.sqrt(out[i]) : -Math.sqrt(in[i]));
            }
            return g;
        }

        /** Squared distance at every node to the nearest cell of the asked kind (filled, or air). */
        private static double[] pass(boolean[] filled, int cx, int cy, int cz, GridSdf g, boolean toAir) {
            // cell domain: the hull box, or for air the box grown by one ring (everything outside is air)
            int lo = toAir ? -1 : 0;
            int sx = cx + (toAir ? 2 : 0), sy = cy + (toAir ? 2 : 0), sz = cz + (toAir ? 2 : 0);
            double[] f1 = new double[g.nx * sy * sz];
            int[] row = new int[sx];
            for (int j = 0; j < sy; j++) {
                for (int k = 0; k < sz; k++) {
                    int n = 0;
                    for (int i = 0; i < sx; i++) {
                        int x = i + lo, y = j + lo, z = k + lo;
                        boolean f = x >= 0 && y >= 0 && z >= 0 && x < cx && y < cy && z < cz
                                && filled[(x * cy + y) * cz + z];
                        if (f != toAir) {
                            row[n++] = x;
                        }
                    }
                    for (int ni = 0; ni < g.nx; ni++) {
                        double p = g.ox + ni * g.h, best = INF;
                        for (int r = 0; r < n; r++) {
                            double v = gsq(p, row[r]);
                            if (v < best) {
                                best = v;
                            }
                        }
                        f1[(ni * sy + j) * sz + k] = best;
                    }
                }
            }
            double[] f2 = new double[g.nx * g.ny * sz];
            for (int ni = 0; ni < g.nx; ni++) {
                for (int nj = 0; nj < g.ny; nj++) {
                    double p = g.oy + nj * g.h;
                    for (int k = 0; k < sz; k++) {
                        double best = INF;
                        for (int j = 0; j < sy; j++) {
                            double v = f1[(ni * sy + j) * sz + k];
                            if (v < INF) {
                                v += gsq(p, j + lo);
                                if (v < best) {
                                    best = v;
                                }
                            }
                        }
                        f2[(ni * g.ny + nj) * sz + k] = best;
                    }
                }
            }
            double[] f3 = new double[g.nx * g.ny * g.nz];
            for (int ni = 0; ni < g.nx; ni++) {
                for (int nj = 0; nj < g.ny; nj++) {
                    int base = (ni * g.ny + nj) * sz;
                    for (int nk = 0; nk < g.nz; nk++) {
                        double p = g.oz + nk * g.h, best = INF;
                        for (int k = 0; k < sz; k++) {
                            double v = f2[base + k];
                            if (v < INF) {
                                v += gsq(p, k + lo);
                                if (v < best) {
                                    best = v;
                                }
                            }
                        }
                        f3[(ni * g.ny + nj) * g.nz + nk] = best;
                    }
                }
            }
            return f3;
        }

        /**
         * Trilinear distance at a subspace point, and its gradient into {@code grad} when given. Outside
         * the grid: a lower bound (at least the margin) and a zero gradient.
         */
        double sample(double x, double y, double z, double[] grad) {
            double fx = (x - ox) / h, fy = (y - oy) / h, fz = (z - oz) / h;
            if (fx < 0 || fy < 0 || fz < 0 || fx > nx - 1 || fy > ny - 1 || fz > nz - 1) {
                if (grad != null) {
                    grad[0] = grad[1] = grad[2] = 0;
                }
                double ddx = Math.max(Math.max(-fx, fx - (nx - 1)), 0) * h;
                double ddy = Math.max(Math.max(-fy, fy - (ny - 1)), 0) * h;
                double ddz = Math.max(Math.max(-fz, fz - (nz - 1)), 0) * h;
                return Math.max(margin, Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz));
            }
            int i = Math.min((int) fx, nx - 2), j = Math.min((int) fy, ny - 2), k = Math.min((int) fz, nz - 2);
            double tx = fx - i, ty = fy - j, tz = fz - k;
            int b = (i * ny + j) * nz + k;
            int sy = nz, sx = ny * nz;
            double c000 = d[b], c001 = d[b + 1], c010 = d[b + sy], c011 = d[b + sy + 1];
            double c100 = d[b + sx], c101 = d[b + sx + 1], c110 = d[b + sx + sy], c111 = d[b + sx + sy + 1];
            double c00 = c000 + (c001 - c000) * tz, c01 = c010 + (c011 - c010) * tz;
            double c10 = c100 + (c101 - c100) * tz, c11 = c110 + (c111 - c110) * tz;
            double c0 = c00 + (c01 - c00) * ty, c1 = c10 + (c11 - c10) * ty;
            if (grad != null) {
                grad[0] = (c1 - c0) / h;
                double e0 = c00 + (c10 - c00) * tx, e1 = c01 + (c11 - c01) * tx;
                grad[1] = (e1 - e0) / h;
                double z0 = (c000 + (c100 - c000) * tx) + ((c010 + (c110 - c010) * tx) - (c000 + (c100 - c000) * tx)) * ty;
                double z1 = (c001 + (c101 - c001) * tx) + ((c011 + (c111 - c011) * tx) - (c001 + (c101 - c001) * tx)) * ty;
                grad[2] = (z1 - z0) / h;
            }
            return c0 + (c1 - c0) * tx;
        }
    }

    /** Exact signed distance to the union of filled cells, by brute force (the control for the grid). */
    static double bruteSdf(boolean[] filled, int cx, int cy, int cz, double x, double y, double z) {
        double out = INF, in = INF;
        for (int i = -1; i <= cx; i++) {
            for (int j = -1; j <= cy; j++) {
                for (int k = -1; k <= cz; k++) {
                    boolean f = i >= 0 && j >= 0 && k >= 0 && i < cx && j < cy && k < cz && filled[(i * cy + j) * cz + k];
                    double dx = Math.max(0, Math.abs(x - i - 0.5) - 0.5), dy = Math.max(0, Math.abs(y - j - 0.5) - 0.5),
                            dz = Math.max(0, Math.abs(z - k - 0.5) - 0.5);
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (f) {
                        out = Math.min(out, d2);
                    } else {
                        in = Math.min(in, d2);
                    }
                }
            }
        }
        return out > 0 ? Math.sqrt(out) : -Math.sqrt(in);
    }

    // ------------------------------------------------------------------------------------------------
    // (A) union of spheres
    // ------------------------------------------------------------------------------------------------

    static final class SphereSet {
        final String name;
        final int n;
        final double[] cx;
        final double[] cy;
        final double[] cz;
        final double[] r;
        final double rMax;
        /** Spheres are stored brick by brick: brick b holds [brickStart[b], brickStart[b+1]). */
        int[] brickStart;
        double[] brickC;
        double[] brickR;
        // bucket grid over the subspace
        private static final double BUCKET = 2.0D;
        private final double bo;
        private final int bnx;
        private final int bny;
        private final int bnz;
        private final int[][] buckets;
        private final int[] stamp;
        private int stampNow;

        SphereSet(String name, List<double[]> spheres, Hull hull) {
            this.name = name;
            // order by brick
            Map<Long, List<double[]>> byBrick = new HashMap<>();
            List<Long> order = new ArrayList<>();
            for (double[] s : spheres) {
                long key = brickKey((int) Math.floor(s[0]) >> 2, (int) Math.floor(s[1]) >> 2, (int) Math.floor(s[2]) >> 2);
                List<double[]> l = byBrick.get(key);
                if (l == null) {
                    l = new ArrayList<>();
                    byBrick.put(key, l);
                    order.add(key);
                }
                l.add(s);
            }
            n = spheres.size();
            cx = new double[n];
            cy = new double[n];
            cz = new double[n];
            r = new double[n];
            brickStart = new int[order.size() + 1];
            brickC = new double[order.size() * 3];
            brickR = new double[order.size()];
            int at = 0;
            double rm = 0;
            for (int b = 0; b < order.size(); b++) {
                brickStart[b] = at;
                List<double[]> l = byBrick.get(order.get(b));
                double mx = 0, my = 0, mz = 0;
                for (double[] s : l) {
                    mx += s[0];
                    my += s[1];
                    mz += s[2];
                }
                mx /= l.size();
                my /= l.size();
                mz /= l.size();
                double br = 0;
                for (double[] s : l) {
                    cx[at] = s[0];
                    cy[at] = s[1];
                    cz[at] = s[2];
                    r[at] = s[3];
                    rm = Math.max(rm, s[3]);
                    br = Math.max(br, Math.sqrt((s[0] - mx) * (s[0] - mx) + (s[1] - my) * (s[1] - my) + (s[2] - mz) * (s[2] - mz)) + s[3]);
                    at++;
                }
                brickC[b * 3] = mx;
                brickC[b * 3 + 1] = my;
                brickC[b * 3 + 2] = mz;
                brickR[b] = br;
            }
            brickStart[order.size()] = at;
            rMax = rm;
            bo = -rMax - BUCKET;
            bnx = (int) Math.ceil((hull.nx + 2 * (rMax + BUCKET)) / BUCKET) + 1;
            bny = (int) Math.ceil((hull.ny + 2 * (rMax + BUCKET)) / BUCKET) + 1;
            bnz = (int) Math.ceil((hull.nz + 2 * (rMax + BUCKET)) / BUCKET) + 1;
            List<List<Integer>> tmp = new ArrayList<>();
            for (int i = 0; i < bnx * bny * bnz; i++) {
                tmp.add(null);
            }
            for (int s = 0; s < n; s++) {
                int x0 = bucket(cx[s] - r[s]), x1 = bucket(cx[s] + r[s]);
                int y0 = bucket(cy[s] - r[s]), y1 = bucket(cy[s] + r[s]);
                int z0 = bucket(cz[s] - r[s]), z1 = bucket(cz[s] + r[s]);
                for (int x = x0; x <= x1; x++) {
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            int i = (clampB(x, bnx) * bny + clampB(y, bny)) * bnz + clampB(z, bnz);
                            List<Integer> l = tmp.get(i);
                            if (l == null) {
                                l = new ArrayList<>();
                                tmp.set(i, l);
                            }
                            l.add(s);
                        }
                    }
                }
            }
            buckets = new int[tmp.size()][];
            for (int i = 0; i < tmp.size(); i++) {
                List<Integer> l = tmp.get(i);
                if (l != null) {
                    buckets[i] = new int[l.size()];
                    for (int k = 0; k < l.size(); k++) {
                        buckets[i][k] = l.get(k);
                    }
                }
            }
            stamp = new int[n];
        }

        private int bucket(double v) {
            return (int) Math.floor((v - bo) / BUCKET);
        }

        private static int clampB(int v, int n) {
            return v < 0 ? 0 : v >= n ? n - 1 : v;
        }

        /**
         * Every sphere whose surface lies within {@code reach} of the point (|p - c| - r < reach) into
         * {@code out}; returns how many.
         */
        int query(double x, double y, double z, double reach, int[] out) {
            stampNow++;
            int found = 0;
            int x0 = Math.max(0, bucket(x - reach)), x1 = Math.min(bnx - 1, bucket(x + reach));
            int y0 = Math.max(0, bucket(y - reach)), y1 = Math.min(bny - 1, bucket(y + reach));
            int z0 = Math.max(0, bucket(z - reach)), z1 = Math.min(bnz - 1, bucket(z + reach));
            for (int bx = x0; bx <= x1; bx++) {
                for (int by = y0; by <= y1; by++) {
                    for (int bz = z0; bz <= z1; bz++) {
                        int[] l = buckets[(bx * bny + by) * bnz + bz];
                        if (l == null) {
                            continue;
                        }
                        for (int s : l) {
                            if (stamp[s] == stampNow) {
                                continue;
                            }
                            stamp[s] = stampNow;
                            double dx = x - cx[s], dy = y - cy[s], dz = z - cz[s];
                            double lim = reach + r[s];
                            if (dx * dx + dy * dy + dz * dz < lim * lim) {
                                if (found < out.length) {
                                    out[found] = s;
                                }
                                found++;
                            }
                        }
                    }
                }
            }
            return Math.min(found, out.length);
        }

        /** The union's distance at a point (hard min), capped at {@code cap}. */
        double distance(double x, double y, double z, double cap, int[] scratch) {
            int k = query(x, y, z, cap, scratch);
            double best = cap;
            for (int i = 0; i < k; i++) {
                int s = scratch[i];
                double d = Math.sqrt((x - cx[s]) * (x - cx[s]) + (y - cy[s]) * (y - cy[s]) + (z - cz[s]) * (z - cz[s])) - r[s];
                best = Math.min(best, d);
            }
            return best;
        }

        /** The union by FieldSurfaceMath's smooth minimum (k = 0.75), folded in query order. */
        double smoothDistance(double x, double y, double z, double cap, int[] scratch) {
            int k = query(x, y, z, cap, scratch);
            if (k == 0) {
                return cap;
            }
            double acc = Double.NaN;
            for (int i = 0; i < k; i++) {
                int s = scratch[i];
                double d = Math.sqrt((x - cx[s]) * (x - cx[s]) + (y - cy[s]) * (y - cy[s]) + (z - cz[s]) * (z - cz[s])) - r[s];
                acc = i == 0 ? d : smoothMin(acc, d, 0.75D);
            }
            return acc;
        }
    }

    private static double smoothMin(double a, double b, double k) {
        double h = Math.max(0, Math.min(1, 0.5D + 0.5D * (b - a) / k));
        return b * (1 - h) + a * h - k * h * (1.0D - h);
    }

    static long brickKey(int x, int y, int z) {
        return (((long) (x + 4096)) << 42) | (((long) (y + 4096)) << 21) | (long) (z + 4096);
    }

    // ------------------------------------------------------------------------------------------------
    // A hull's shapes
    // ------------------------------------------------------------------------------------------------

    static final class HullShape {
        final Hull hull;
        final boolean[] filled;
        /** Surface sample points, subspace, xyz triplets, brick by brick. */
        final double[] pts;
        final int[] brickStart;
        final double[] brickC;
        final double[] brickR;
        final GridSdf grid;
        final GridSdf grid1;
        final SphereSet a1;
        final SphereSet a2;
        final SphereSet a3;
        final double radius;

        HullShape(Hull hull, double margin) {
            this.hull = hull;
            this.filled = fillEnvelope(hull);
            this.grid = GridSdf.bake(filled, hull.nx, hull.ny, hull.nz, 0.5D, margin, false);
            this.grid1 = GridSdf.bake(filled, hull.nx, hull.ny, hull.nz, 1.0D, margin, true);
            // surface points: 4 per exposed face of the envelope, grouped in 4x4x4-cell bricks
            Map<Long, List<double[]>> byBrick = new HashMap<>();
            List<Long> order = new ArrayList<>();
            for (int x = 0; x < hull.nx; x++) {
                for (int y = 0; y < hull.ny; y++) {
                    for (int z = 0; z < hull.nz; z++) {
                        if (!filled(x, y, z)) {
                            continue;
                        }
                        for (int f = 0; f < 6; f++) {
                            int ax = f >> 1;
                            int s = (f & 1) == 1 ? 1 : -1;
                            if (filled(x + (ax == 0 ? s : 0), y + (ax == 1 ? s : 0), z + (ax == 2 ? s : 0))) {
                                continue;
                            }
                            long key = brickKey(x >> 2, y >> 2, z >> 2);
                            List<double[]> l = byBrick.get(key);
                            if (l == null) {
                                l = new ArrayList<>();
                                byBrick.put(key, l);
                                order.add(key);
                            }
                            for (int q = 0; q < 4; q++) {
                                double u = (q & 1) == 0 ? 0.25D : 0.75D, v = (q & 2) == 0 ? 0.25D : 0.75D;
                                double plane = s > 0 ? 1.0D : 0.0D;
                                double[] p = new double[3];
                                p[ax] = (ax == 0 ? x : ax == 1 ? y : z) + plane;
                                int a1 = (ax + 1) % 3, a2 = (ax + 2) % 3;
                                p[a1] = (a1 == 0 ? x : a1 == 1 ? y : z) + u;
                                p[a2] = (a2 == 0 ? x : a2 == 1 ? y : z) + v;
                                l.add(p);
                            }
                        }
                    }
                }
            }
            int total = 0;
            for (List<double[]> l : byBrick.values()) {
                total += l.size();
            }
            pts = new double[total * 3];
            brickStart = new int[order.size() + 1];
            brickC = new double[order.size() * 3];
            brickR = new double[order.size()];
            int at = 0;
            for (int b = 0; b < order.size(); b++) {
                brickStart[b] = at;
                List<double[]> l = byBrick.get(order.get(b));
                double mx = 0, my = 0, mz = 0;
                for (double[] p : l) {
                    mx += p[0];
                    my += p[1];
                    mz += p[2];
                }
                mx /= l.size();
                my /= l.size();
                mz /= l.size();
                double br = 0;
                for (double[] p : l) {
                    pts[at * 3] = p[0];
                    pts[at * 3 + 1] = p[1];
                    pts[at * 3 + 2] = p[2];
                    br = Math.max(br, Math.sqrt((p[0] - mx) * (p[0] - mx) + (p[1] - my) * (p[1] - my) + (p[2] - mz) * (p[2] - mz)));
                    at++;
                }
                brickC[b * 3] = mx;
                brickC[b * 3 + 1] = my;
                brickC[b * 3 + 2] = mz;
                brickR[b] = br;
            }
            brickStart[order.size()] = at;
            a1 = cellSpheres("A1 cell r=sqrt3/2", CIRCUMSCRIBED);
            a2 = cellSpheres("A2 cell r=1/2", 0.5D);
            a3 = coverSpheres();
            radius = 0.5D * Math.sqrt(hull.nx * hull.nx + hull.ny * hull.ny + hull.nz * hull.nz);
        }

        boolean filled(int x, int y, int z) {
            if (x < 0 || y < 0 || z < 0 || x >= hull.nx || y >= hull.ny || z >= hull.nz) {
                return false;
            }
            return filled[(x * hull.ny + y) * hull.nz + z];
        }

        boolean surfaceCell(int x, int y, int z) {
            return filled(x, y, z) && !(filled(x + 1, y, z) && filled(x - 1, y, z) && filled(x, y + 1, z)
                    && filled(x, y - 1, z) && filled(x, y, z + 1) && filled(x, y, z - 1));
        }

        int pointCount() {
            return pts.length / 3;
        }

        private SphereSet cellSpheres(String name, double r) {
            List<double[]> s = new ArrayList<>();
            for (int x = 0; x < hull.nx; x++) {
                for (int y = 0; y < hull.ny; y++) {
                    for (int z = 0; z < hull.nz; z++) {
                        if (surfaceCell(x, y, z)) {
                            s.add(new double[] {x + 0.5D, y + 0.5D, z + 0.5D, r});
                        }
                    }
                }
            }
            return new SphereSet(name, s, hull);
        }

        /** A3: largest inscribed first, each grown by the circumscribing bulge, kept while it covers anything new. */
        private SphereSet coverSpheres() {
            int np = pointCount();
            boolean[] covered = new boolean[np];
            // bucket the points, cell 2
            Map<Long, List<Integer>> pb = new HashMap<>();
            for (int i = 0; i < np; i++) {
                long k = brickKey((int) Math.floor(pts[i * 3] / 2), (int) Math.floor(pts[i * 3 + 1] / 2), (int) Math.floor(pts[i * 3 + 2] / 2));
                List<Integer> l = pb.get(k);
                if (l == null) {
                    l = new ArrayList<>();
                    pb.put(k, l);
                }
                l.add(i);
            }
            List<double[]> cand = new ArrayList<>();
            for (int x = 0; x < hull.nx; x++) {
                for (int y = 0; y < hull.ny; y++) {
                    for (int z = 0; z < hull.nz; z++) {
                        if (filled(x, y, z)) {
                            double rho = -grid.sample(x + 0.5D, y + 0.5D, z + 0.5D, null);
                            cand.add(new double[] {x + 0.5D, y + 0.5D, z + 0.5D, rho + BULGE});
                        }
                    }
                }
            }
            Collections.sort(cand, (p, q) -> Double.compare(q[3], p[3]));
            List<double[]> kept = new ArrayList<>();
            int left = np;
            for (double[] c : cand) {
                if (left == 0) {
                    break;
                }
                double r = c[3];
                int x0 = (int) Math.floor((c[0] - r) / 2), x1 = (int) Math.floor((c[0] + r) / 2);
                int y0 = (int) Math.floor((c[1] - r) / 2), y1 = (int) Math.floor((c[1] + r) / 2);
                int z0 = (int) Math.floor((c[2] - r) / 2), z1 = (int) Math.floor((c[2] + r) / 2);
                List<Integer> fresh = new ArrayList<>();
                for (int x = x0; x <= x1; x++) {
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            List<Integer> l = pb.get(brickKey(x, y, z));
                            if (l == null) {
                                continue;
                            }
                            for (int i : l) {
                                if (covered[i]) {
                                    continue;
                                }
                                double dx = pts[i * 3] - c[0], dy = pts[i * 3 + 1] - c[1], dz = pts[i * 3 + 2] - c[2];
                                if (dx * dx + dy * dy + dz * dz <= r * r) {
                                    fresh.add(i);
                                }
                            }
                        }
                    }
                }
                if (!fresh.isEmpty()) {
                    kept.add(c);
                    for (int i : fresh) {
                        covered[i] = true;
                    }
                    left -= fresh.size();
                }
            }
            return new SphereSet("A3 merged cover", kept, hull);
        }

        SphereSet spheres(Rep rep) {
            return rep == Rep.A1 ? a1 : rep == Rep.A2 ? a2 : a3;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Terrain: a voxel world, distance computed on the spot
    // ------------------------------------------------------------------------------------------------

    static final class TerrainShape {
        final Hull hull;
        /** Per column: the top of the highest solid cell (y + 1), or 0. */
        final int[] colTop;
        /** The same, maxed over the 3x3 columns around. */
        final int[] colTop3;
        int misses;

        TerrainShape(Hull hull) {
            this.hull = hull;
            colTop = new int[hull.nx * hull.nz];
            colTop3 = new int[hull.nx * hull.nz];
            for (int x = 0; x < hull.nx; x++) {
                for (int z = 0; z < hull.nz; z++) {
                    for (int y = hull.ny - 1; y >= 0; y--) {
                        if (hull.solid(x, y, z)) {
                            colTop[x * hull.nz + z] = y + 1;
                            break;
                        }
                    }
                }
            }
            for (int x = 0; x < hull.nx; x++) {
                for (int z = 0; z < hull.nz; z++) {
                    int m = 0;
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int a = x + dx, b = z + dz;
                            if (a >= 0 && b >= 0 && a < hull.nx && b < hull.nz) {
                                m = Math.max(m, colTop[a * hull.nz + b]);
                            }
                        }
                    }
                    colTop3[x * hull.nz + z] = m;
                }
            }
        }

        /** Solid, with bedrock below the grid. */
        boolean solid(int x, int y, int z) {
            if (x < 0 || z < 0 || x >= hull.nx || z >= hull.nz) {
                return false;
            }
            if (y < 0) {
                return true;
            }
            return hull.solid(x, y, z);
        }

        /** Highest terrain top near (x, z), or -1 off the terrain. */
        int top3(double x, double z) {
            int a = (int) Math.floor(x), b = (int) Math.floor(z);
            if (a < 0 || b < 0 || a >= hull.nx || b >= hull.nz) {
                return -1;
            }
            return colTop3[a * hull.nz + b];
        }

        int topOver(double x0, double z0, double x1, double z1) {
            int a0 = Math.max(0, (int) Math.floor(x0) - 1), a1 = Math.min(hull.nx - 1, (int) Math.floor(x1) + 1);
            int b0 = Math.max(0, (int) Math.floor(z0) - 1), b1 = Math.min(hull.nz - 1, (int) Math.floor(z1) + 1);
            int m = -1;
            for (int a = a0; a <= a1; a++) {
                for (int b = b0; b <= b1; b++) {
                    m = Math.max(m, colTop[a * hull.nz + b]);
                }
            }
            return m;
        }

        /**
         * Exact signed distance to the union of solid cells, searched ring by ring out to {@code maxR}
         * cells; the outward normal into {@code n}. A point with nothing of the other kind within reach is
         * counted in {@link #misses} and answered as maxR deep / away.
         */
        double sdf(double x, double y, double z, double[] n, int maxR) {
            int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
            boolean inside = solid(cx, cy, cz);
            double best = INF, qx = 0, qy = 0, qz = 0;
            for (int k = 1; k <= maxR; k++) {
                for (int dx = -k; dx <= k; dx++) {
                    for (int dy = -k; dy <= k; dy++) {
                        for (int dz = -k; dz <= k; dz++) {
                            if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != k) {
                                continue;
                            }
                            int x1 = cx + dx, y1 = cy + dy, z1 = cz + dz;
                            if (solid(x1, y1, z1) == inside) {
                                continue;
                            }
                            double px = Math.max(x1, Math.min(x1 + 1, x)), py = Math.max(y1, Math.min(y1 + 1, y)),
                                    pz = Math.max(z1, Math.min(z1 + 1, z));
                            double d2 = (px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z);
                            if (d2 < best) {
                                best = d2;
                                qx = px;
                                qy = py;
                                qz = pz;
                            }
                        }
                    }
                }
                if (best <= (double) k * k) {
                    break;
                }
            }
            if (best >= INF) {
                misses++;
                n[0] = 0;
                n[1] = 1;
                n[2] = 0;
                return inside ? -maxR : maxR;
            }
            double dist = Math.sqrt(best);
            if (dist < 1e-12) {
                n[0] = 0;
                n[1] = 1;
                n[2] = 0;
                return 0;
            }
            double s = inside ? 1.0D / dist : -1.0D / dist;
            n[0] = (qx - x) * s;
            n[1] = (qy - y) * s;
            n[2] = (qz - z) * s;
            return inside ? -dist : dist;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Contact generation
    // ------------------------------------------------------------------------------------------------

    /** Subspace of S to subspace of T: p_T = M p_S + o. */
    static final class Rel {
        final Matrix3d m = new Matrix3d();
        final Vector3d o = new Vector3d();
        private final Vector3d t = new Vector3d();

        void set(Body s, Body tgt) {
            m.set(tgt.rotT).mul(s.rot);
            tgt.rotT.transform(t.set(s.pos).sub(tgt.pos), o);
            o.add(tgt.hull.com);
            m.transform(t.set(s.hull.com));
            o.sub(t);
        }

        void apply(double x, double y, double z, double[] out) {
            out[0] = m.m00 * x + m.m10 * y + m.m20 * z + o.x;
            out[1] = m.m01 * x + m.m11 * y + m.m21 * z + o.y;
            out[2] = m.m02 * x + m.m12 * y + m.m22 * z + o.z;
        }
    }

    static final class Gen {
        final Rel rel = new Rel();
        final double[] q = new double[3];
        final double[] g = new double[3];
        final Vector3d w = new Vector3d();
        final Vector3d ax = new Vector3d();
        final Narrowphase np = new Narrowphase();
        final List<Contact> scratch = new ArrayList<>();
        final Map<Key, Contact> none = new HashMap<>();
        final Map<Key, Contact> dedup = new HashMap<>();
        int[] idx = new int[4096];
        int queries;

        private static void emit(Key key, Body a, Body b, Vector3dc p, Vector3dc axis, double depth, List<Contact> out,
                                 Map<Key, Contact> prev) {
            Contact c = new Contact(key, a, b, new Vector3d(p).sub(a.pos), new Vector3d(p).sub(b.pos), axis, depth);
            Contact pc = prev.get(key);
            if (pc != null) {
                c.carryOver(pc);
            }
            out.add(c);
        }

        /** The block collider, then #829's merge: one contact per (A block, sample point, face), deepest kept. */
        void block(int pairId, Body a, Body b, List<Contact> out, Map<Key, Contact> prev) {
            scratch.clear();
            np.collide(pairId, a, b, scratch, none);
            dedup.clear();
            List<Key> order = new ArrayList<>();
            for (Contact c : scratch) {
                b.rotT.transform(ax.set(c.axis));
                int face = Math.abs(ax.x) > 0.5 ? (ax.x > 0 ? 1 : 0) : Math.abs(ax.y) > 0.5 ? (ax.y > 0 ? 3 : 2) : (ax.z > 0 ? 5 : 4);
                Key k = new Key(pairId, face, c.key.a, c.key.corner);
                Contact held = dedup.get(k);
                if (held == null) {
                    order.add(k);
                }
                if (held == null || c.depth > held.depth) {
                    dedup.put(k, new Contact(k, a, b, c.rA, c.rB, c.axis, c.depth));
                }
            }
            for (Key k : order) {
                Contact c = dedup.get(k);
                Contact pc = prev.get(k);
                if (pc != null) {
                    c.carryOver(pc);
                }
                out.add(c);
            }
        }

        /**
         * Sample points of S's surface inside T's grid. {@code sIsA}: S is the pair's A (axis = -n_T),
         * else S is B and T is A (axis = n_A).
         */
        int pointsVsGrid(int pairId, int side, Body s, HullShape ss, Body t, GridSdf tg, Body a, Body b, double skin,
                         List<Contact> out, Map<Key, Contact> prev) {
            rel.set(s, t);
            int made = 0;
            boolean sIsA = s == a;
            for (int br = 0; br < ss.brickR.length; br++) {
                rel.apply(ss.brickC[br * 3], ss.brickC[br * 3 + 1], ss.brickC[br * 3 + 2], q);
                queries++;
                if (tg.sample(q[0], q[1], q[2], null) > ss.brickR[br] + skin + tg.h) {
                    continue;
                }
                for (int i = ss.brickStart[br]; i < ss.brickStart[br + 1]; i++) {
                    rel.apply(ss.pts[i * 3], ss.pts[i * 3 + 1], ss.pts[i * 3 + 2], q);
                    queries++;
                    double d = tg.sample(q[0], q[1], q[2], g);
                    if (d >= skin) {
                        continue;
                    }
                    double gl = Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]);
                    if (gl < 1e-9) {
                        continue;
                    }
                    t.rot.transform(ax.set(g[0] / gl, g[1] / gl, g[2] / gl));
                    if (sIsA) {
                        ax.negate();
                    }
                    s.toWorld(ss.pts[i * 3], ss.pts[i * 3 + 1], ss.pts[i * 3 + 2], w);
                    emit(new Key(pairId, 0, i, side), a, b, w, ax, -d, out, prev);
                    made++;
                }
            }
            return made;
        }

        void spheresVsSpheres(int pairId, Body a, SphereSet sa, Body b, SphereSet sb, Hull hb, double skin,
                              List<Contact> out, Map<Key, Contact> prev) {
            rel.set(a, b);
            double grow = sb.rMax + skin;
            for (int br = 0; br < sa.brickR.length; br++) {
                rel.apply(sa.brickC[br * 3], sa.brickC[br * 3 + 1], sa.brickC[br * 3 + 2], q);
                if (boxDistance(q, hb) > sa.brickR[br] + grow) {
                    continue;
                }
                for (int i = sa.brickStart[br]; i < sa.brickStart[br + 1]; i++) {
                    rel.apply(sa.cx[i], sa.cy[i], sa.cz[i], q);
                    double qx = q[0], qy = q[1], qz = q[2];
                    queries++;
                    int k = sb.query(qx, qy, qz, sa.r[i] + skin, idx);
                    for (int m = 0; m < k; m++) {
                        int j = idx[m];
                        double dx = sb.cx[j] - qx, dy = sb.cy[j] - qy, dz = sb.cz[j] - qz;
                        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (dist < 1e-9) {
                            continue;
                        }
                        double depth = sa.r[i] + sb.r[j] - dist;
                        if (depth <= -skin) {
                            continue;
                        }
                        dx /= dist;
                        dy /= dist;
                        dz /= dist;
                        double reach = sa.r[i] - depth / 2;
                        b.toWorld(qx + dx * reach, qy + dy * reach, qz + dz * reach, w);
                        b.rot.transform(ax.set(dx, dy, dz));
                        emit(new Key(pairId, j, i, 2), a, b, w, ax, depth, out, prev);
                    }
                }
            }
        }

        private static double boxDistance(double[] p, Hull h) {
            double dx = Math.max(0, Math.max(-p[0], p[0] - h.nx));
            double dy = Math.max(0, Math.max(-p[1], p[1] - h.ny));
            double dz = Math.max(0, Math.max(-p[2], p[2] - h.nz));
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        void spheresVsTerrain(int pairId, Body a, SphereSet sa, Body t, TerrainShape ts, double skin, List<Contact> out,
                              Map<Key, Contact> prev) {
            rel.set(a, t);
            for (int br = 0; br < sa.brickR.length; br++) {
                rel.apply(sa.brickC[br * 3], sa.brickC[br * 3 + 1], sa.brickC[br * 3 + 2], q);
                double rr = sa.brickR[br];
                if (q[1] - rr - skin > ts.topOver(q[0] - rr, q[2] - rr, q[0] + rr, q[2] + rr)) {
                    continue;
                }
                for (int i = sa.brickStart[br]; i < sa.brickStart[br + 1]; i++) {
                    rel.apply(sa.cx[i], sa.cy[i], sa.cz[i], q);
                    double r = sa.r[i];
                    int top = ts.top3(q[0], q[2]);
                    if (top < 0 || q[1] - r - skin > top) {
                        continue;
                    }
                    queries++;
                    double d = ts.sdf(q[0], q[1], q[2], g, (int) Math.ceil(r + skin) + 1);
                    if (d - r >= skin) {
                        continue;
                    }
                    t.toWorld(q[0] - g[0] * r, q[1] - g[1] * r, q[2] - g[2] * r, w);
                    t.rot.transform(ax.set(-g[0], -g[1], -g[2]));
                    emit(new Key(pairId, 0, i, 3), a, t, w, ax, r - d, out, prev);
                }
            }
        }

        void pointsVsTerrain(int pairId, Body a, HullShape sa, Body t, TerrainShape ts, double skin, List<Contact> out,
                             Map<Key, Contact> prev) {
            rel.set(a, t);
            int reach = Math.max(2, (int) Math.ceil(skin) + 1);
            for (int br = 0; br < sa.brickR.length; br++) {
                rel.apply(sa.brickC[br * 3], sa.brickC[br * 3 + 1], sa.brickC[br * 3 + 2], q);
                double rr = sa.brickR[br];
                if (q[1] - rr - skin > ts.topOver(q[0] - rr, q[2] - rr, q[0] + rr, q[2] + rr)) {
                    continue;
                }
                for (int i = sa.brickStart[br]; i < sa.brickStart[br + 1]; i++) {
                    rel.apply(sa.pts[i * 3], sa.pts[i * 3 + 1], sa.pts[i * 3 + 2], q);
                    int top = ts.top3(q[0], q[2]);
                    if (top < 0 || q[1] - skin > top) {
                        continue;
                    }
                    queries++;
                    double d = ts.sdf(q[0], q[1], q[2], g, reach);
                    if (d >= skin) {
                        continue;
                    }
                    a.toWorld(sa.pts[i * 3], sa.pts[i * 3 + 1], sa.pts[i * 3 + 2], w);
                    t.rot.transform(ax.set(-g[0], -g[1], -g[2]));
                    emit(new Key(pairId, 0, i, 0), a, t, w, ax, -d, out, prev);
                }
            }
        }

        /** Terrain's exposed faces near the hull, 4 points each, against the hull's grid (axis = n_hull). */
        void terrainVsGrid(int pairId, Body a, HullShape sa, GridSdf ag, Body t, TerrainShape ts, double skin,
                           List<Contact> out, Map<Key, Contact> prev) {
            // the hull's box in terrain subspace
            double lx = INF, ly = INF, lz = INF, hx = -INF, hy = -INF, hz = -INF;
            rel.set(a, t);
            for (int c = 0; c < 8; c++) {
                rel.apply((c & 1) == 0 ? 0 : sa.hull.nx, (c & 2) == 0 ? 0 : sa.hull.ny, (c & 4) == 0 ? 0 : sa.hull.nz, q);
                lx = Math.min(lx, q[0]);
                ly = Math.min(ly, q[1]);
                lz = Math.min(lz, q[2]);
                hx = Math.max(hx, q[0]);
                hy = Math.max(hy, q[1]);
                hz = Math.max(hz, q[2]);
            }
            rel.set(t, a);
            int x0 = Math.max(0, (int) Math.floor(lx - skin)), x1 = Math.min(ts.hull.nx - 1, (int) Math.floor(hx + skin));
            int z0 = Math.max(0, (int) Math.floor(lz - skin)), z1 = Math.min(ts.hull.nz - 1, (int) Math.floor(hz + skin));
            int y0 = Math.max(0, (int) Math.floor(ly - skin) - 1), y1top = (int) Math.floor(hy + skin);
            double[] p = new double[3];
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    int y1 = Math.min(y1top, ts.colTop[x * ts.hull.nz + z] - 1);
                    for (int y = y0; y <= y1; y++) {
                        if (!ts.solid(x, y, z)) {
                            continue;
                        }
                        for (int f = 0; f < 6; f++) {
                            int axn = f >> 1;
                            int s = (f & 1) == 1 ? 1 : -1;
                            if (ts.solid(x + (axn == 0 ? s : 0), y + (axn == 1 ? s : 0), z + (axn == 2 ? s : 0))) {
                                continue;
                            }
                            for (int k = 0; k < 4; k++) {
                                double u = (k & 1) == 0 ? 0.25D : 0.75D, v = (k & 2) == 0 ? 0.25D : 0.75D;
                                int a1 = (axn + 1) % 3, a2 = (axn + 2) % 3;
                                p[axn] = (axn == 0 ? x : axn == 1 ? y : z) + (s > 0 ? 1.0D : 0.0D);
                                p[a1] = (a1 == 0 ? x : a1 == 1 ? y : z) + u;
                                p[a2] = (a2 == 0 ? x : a2 == 1 ? y : z) + v;
                                rel.apply(p[0], p[1], p[2], q);
                                queries++;
                                double d = ag.sample(q[0], q[1], q[2], g);
                                if (d >= skin) {
                                    continue;
                                }
                                double gl = Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]);
                                if (gl < 1e-9) {
                                    continue;
                                }
                                a.rot.transform(ax.set(g[0] / gl, g[1] / gl, g[2] / gl));
                                t.toWorld(p[0], p[1], p[2], w);
                                emit(new Key(pairId, Narrowphase.cellKey(x, y, z), f * 4 + k, 1), a, t, w, ax, -d, out, prev);
                            }
                        }
                    }
                }
            }
        }

        /** Every contact of A against B (a hull) for one representation. */
        void pair(Rep rep, int pairId, Body a, HullShape sa, Body b, HullShape sb, double skin, List<Contact> out,
                  Map<Key, Contact> prev) {
            switch (rep) {
                case BLOCK:
                    block(pairId, a, b, out, prev);
                    break;
                case GRID1:
                    pointsVsGrid(pairId, 0, a, sa, b, sb.grid, a, b, skin, out, prev);
                    break;
                case GRID2:
                    pointsVsGrid(pairId, 0, a, sa, b, sb.grid, a, b, skin, out, prev);
                    pointsVsGrid(pairId, 1, b, sb, a, sa.grid, a, b, skin, out, prev);
                    break;
                case GRID2H1:
                    pointsVsGrid(pairId, 0, a, sa, b, sb.grid1, a, b, skin, out, prev);
                    pointsVsGrid(pairId, 1, b, sb, a, sa.grid1, a, b, skin, out, prev);
                    break;
                default:
                    spheresVsSpheres(pairId, a, sa.spheres(rep), b, sb.spheres(rep), sb.hull, skin, out, prev);
                    break;
            }
        }

        void terrain(Rep rep, int pairId, Body a, HullShape sa, Body t, TerrainShape ts, double skin, List<Contact> out,
                     Map<Key, Contact> prev) {
            switch (rep) {
                case BLOCK:
                    block(pairId, a, t, out, prev);
                    break;
                case GRID1:
                    pointsVsTerrain(pairId, a, sa, t, ts, skin, out, prev);
                    break;
                case GRID2:
                    pointsVsTerrain(pairId, a, sa, t, ts, skin, out, prev);
                    terrainVsGrid(pairId, a, sa, sa.grid, t, ts, skin, out, prev);
                    break;
                case GRID2H1:
                    pointsVsTerrain(pairId, a, sa, t, ts, skin, out, prev);
                    terrainVsGrid(pairId, a, sa, sa.grid1, t, ts, skin, out, prev);
                    break;
                default:
                    spheresVsTerrain(pairId, a, sa.spheres(rep), t, ts, skin, out, prev);
                    break;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Solve: ShipPairCollisionSpike's two-body copy of ContactSolve, plus a speculative row for a gap
    // ------------------------------------------------------------------------------------------------

    /**
     * {@link ShipPairCollisionSpike#solve} with one addition: a contact whose depth is NEGATIVE is a gap
     * the two points have not yet closed (speculative contact) — it asks only that they close no faster
     * than the gap in one step ({@code target = gap / dt}), with no restitution and no position
     * correction. With every depth at or above zero this is that solve, line for line (checked in 0).
     */
    static void solve(List<Contact> contacts, double restitutionThreshold, double restitution, double kineticFriction,
                      int passes) {
        Vector3d tmp = new Vector3d();
        Vector3d rel = new Vector3d();
        Vector3d impulse = new Vector3d();
        for (Contact c : contacts) {
            c.takesPart = c.axis.dot(c.rA) > 0.0D && (c.b.invMass == 0.0D || -c.axis.dot(c.rB) > 0.0D);
            if (!c.takesPart) {
                c.pushed = 0.0D;
                c.friction.zero();
                continue;
            }
            c.normalInvMass = pairInvMass(c, c.axis, tmp);
            if (c.depth < 0.0D) {
                c.target = -c.depth / DT;
                continue;
            }
            double closing = relativeVelocity(c, rel).dot(c.axis) + ContactSolve.POSITION_CORRECTION * c.depth;
            double bounce = closing > restitutionThreshold ? restitution : 0.0D;
            c.target = -ContactSolve.POSITION_CORRECTION * c.depth - bounce * closing;
        }
        for (Contact c : contacts) {
            if (c.takesPart) {
                c.axis.mul(-c.pushed, impulse).add(c.friction);
                applyPair(c, impulse, tmp);
            }
        }
        Vector3d slip = new Vector3d();
        Vector3d friction = new Vector3d();
        for (int pass = 0; pass < passes; pass++) {
            for (Contact c : contacts) {
                if (!c.takesPart) {
                    continue;
                }
                double normal = relativeVelocity(c, rel).dot(c.axis);
                double pushed = Math.max(0.0D, c.pushed + (normal - c.target) / c.normalInvMass);
                c.axis.mul(-(pushed - c.pushed), impulse);
                c.pushed = pushed;
                applyPair(c, impulse, tmp);

                relativeVelocity(c, rel);
                c.axis.mul(-rel.dot(c.axis), slip).add(rel);
                double speed = slip.length();
                friction.set(c.friction);
                if (speed > 0.0D) {
                    slip.div(speed);
                    friction.fma(-speed / pairInvMass(c, slip, tmp), slip);
                }
                double magnitude = friction.length();
                if (magnitude > ContactSolve.STATIC_FRICTION_COEFFICIENT * c.pushed) {
                    friction.mul(kineticFriction * c.pushed / magnitude);
                }
                friction.sub(c.friction, impulse);
                c.friction.set(friction);
                applyPair(c, impulse, tmp);
            }
        }
    }

    private static double bodyInvMass(Vector3dc r, Vector3dc d, double invMass, Matrix3d invInertia, Vector3d tmp) {
        r.cross(d, tmp);
        invInertia.transform(tmp);
        return invMass + tmp.cross(r).dot(d);
    }

    private static double pairInvMass(Contact c, Vector3dc d, Vector3d tmp) {
        return bodyInvMass(c.rA, d, c.a.invMass, c.a.invInertiaWorld, tmp)
                + bodyInvMass(c.rB, d, c.b.invMass, c.b.invInertiaWorld, tmp);
    }

    private static Vector3d relativeVelocity(Contact c, Vector3d dest) {
        double bx = c.b.w.y * c.rB.z - c.b.w.z * c.rB.y + c.b.v.x;
        double by = c.b.w.z * c.rB.x - c.b.w.x * c.rB.z + c.b.v.y;
        double bz = c.b.w.x * c.rB.y - c.b.w.y * c.rB.x + c.b.v.z;
        return c.a.w.cross(c.rA, dest).add(c.a.v).sub(bx, by, bz);
    }

    private static void applyPair(Contact c, Vector3dc impulseOnA, Vector3d tmp) {
        c.a.v.fma(c.a.invMass, impulseOnA);
        c.rA.cross(impulseOnA, tmp);
        c.a.invInertiaWorld.transform(tmp);
        c.a.w.add(tmp);
        if (c.b.invMass != 0.0D) {
            c.b.v.fma(-c.b.invMass, impulseOnA);
            c.rB.cross(impulseOnA, tmp);
            c.b.invInertiaWorld.transform(tmp);
            c.b.w.sub(tmp);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // A world of bodies, one representation
    // ------------------------------------------------------------------------------------------------

    static final class Sim {
        final Rep rep;
        final int passes;
        final Vector3d gravity;
        final double threshold;
        boolean speculative;
        final List<Body> bodies = new ArrayList<>();
        final Map<Body, HullShape> hulls = new IdentityHashMap<>();
        final Map<Body, TerrainShape> terrains = new IdentityHashMap<>();
        final Gen gen = new Gen();
        final Random random = new Random(600L);
        Map<Key, Contact> previous = new HashMap<>();
        List<Contact> lastContacts = new ArrayList<>();
        long lastStepNs;

        Sim(Rep rep, int passes, Vector3d gravity) {
            this.rep = rep;
            this.passes = passes;
            this.gravity = gravity;
            this.threshold = ContactSolve.restitutionThreshold(gravity.length(), DT);
        }

        Body ship(HullShape s) {
            Body b = new Body(s.hull, false);
            bodies.add(b);
            hulls.put(b, s);
            return b;
        }

        Body ground(TerrainShape t) {
            Body b = new Body(t.hull, true);
            bodies.add(b);
            terrains.put(b, t);
            return b;
        }

        private double skin(Body a, Body b) {
            if (!speculative) {
                return 0.0D;
            }
            double ra = hulls.get(a).radius;
            double rb = hulls.containsKey(b) ? hulls.get(b).radius : 0.0D;
            double speed = new Vector3d(a.v).sub(b.v).length() + a.w.length() * ra + b.w.length() * rb;
            return speed * DT + 0.05D;
        }

        void step() {
            for (Body b : bodies) {
                if (b.invMass != 0.0D) {
                    b.v.fma(DT, gravity);
                }
            }
            long s0 = System.nanoTime();
            List<Contact> contacts = new ArrayList<>();
            for (int i = 0; i < bodies.size(); i++) {
                for (int j = 0; j < bodies.size(); j++) {
                    Body a = bodies.get(i), b = bodies.get(j);
                    if (i == j || a.invMass == 0.0D || (b.invMass != 0.0D && j >= i)) {
                        continue;
                    }
                    int pairId = i * 16 + j;
                    TerrainShape ts = terrains.get(b);
                    if (ts != null) {
                        gen.terrain(rep, pairId, a, hulls.get(a), b, ts, skin(a, b), contacts, previous);
                    } else {
                        gen.pair(rep, pairId, a, hulls.get(a), b, hulls.get(b), skin(a, b), contacts, previous);
                    }
                }
            }
            Collections.shuffle(contacts, random);
            solve(contacts, threshold, RESTITUTION, KINETIC_FRICTION, passes);
            lastStepNs = System.nanoTime() - s0;
            previous = new HashMap<>();
            for (Contact c : contacts) {
                previous.put(c.key, c);
            }
            lastContacts = contacts;
            for (Body b : bodies) {
                if (b.invMass != 0.0D) {
                    b.integrate(DT);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------------------------------------

    static Hull flatTerrain() {
        return ShipPairCollisionSpike.slab("terrain 96x3x96", 96, 3, 96, 1.0D);
    }

    /** Low floor top at subspace y=3 everywhere, a one-block step (top y=4) for x >= 48. */
    static Hull stepTerrain() {
        Hull h = new Hull("step terrain 96x4x96", 96, 4, 96);
        for (int x = 0; x < 96; x++) {
            for (int z = 0; z < 96; z++) {
                for (int y = 0; y < 3; y++) {
                    h.set(x, y, z);
                }
                if (x >= 48) {
                    h.set(x, 3, z);
                }
            }
        }
        return h.finish(1.0D);
    }

    /** Puts a terrain body so world y=0 is the low floor's top and world x=0 the step's face, centred at z=0. */
    static void placeTerrain(Body t, boolean step) {
        t.placeSubAt(new Vector3d(48, 3, 48), new Vector3d(0, 0, 0));
    }

    // ------------------------------------------------------------------------------------------------
    // The spike
    // ------------------------------------------------------------------------------------------------

    private final StringBuilder report = new StringBuilder();

    private void line(String format, Object... args) {
        String s = String.format(Locale.ROOT, format, args);
        report.append(s).append('\n');
        System.out.println(s);
        System.out.flush();
    }

    public static void main(String[] args) throws IOException {
        HullSdfSpike spike = new HullSdfSpike();
        List<String> sections = Arrays.asList(args.length == 0 ? new String[] {"0", "1", "2", "3", "4", "5"} : args);
        spike.line("# Hull SDF spike, %s", new java.util.Date());
        spike.line("JVM %s %s, %d processors, os %s", System.getProperty("java.vendor"), System.getProperty("java.version"),
                Runtime.getRuntime().availableProcessors(), System.getProperty("os.name"));
        Path out = Paths.get(System.getProperty("user.dir"), "logs", "spike-hull-sdf-" + String.join("_", sections) + ".txt");
        Files.createDirectories(out.getParent());
        try {
            if (sections.contains("0")) {
                spike.controls();
            }
            if (sections.contains("4")) {
                spike.bakeAndCoverage();
            }
            if (sections.contains("1")) {
                spike.shipShipCost();
            }
            if (sections.contains("2")) {
                spike.shipTerrainCost();
            }
            if (sections.contains("3")) {
                spike.accuracy();
            }
            if (sections.contains("3s")) {
                spike.stack();
            }
            if (sections.contains("5")) {
                spike.tunnelling();
            }
        } finally {
            Files.write(out, spike.report.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    // --- timing -----------------------------------------------------------------------------------------

    interface Work {
        int run();
    }

    /** {median us, p99 us, last result}, JIT warmed 0.3 s, then up to ~0.6 s of samples. */
    private static double[] time(Work w) {
        long sink = 0;
        long t0 = System.nanoTime();
        int warm = 0;
        while (System.nanoTime() - t0 < 300_000_000L || warm < 20) {
            sink += w.run();
            warm++;
        }
        double per = (System.nanoTime() - t0) / (double) warm;
        int n = (int) Math.max(30, Math.min(3000, 6e8 / per));
        long[] t = new long[n];
        int last = 0;
        for (int i = 0; i < n; i++) {
            long s = System.nanoTime();
            last = w.run();
            t[i] = System.nanoTime() - s;
        }
        Arrays.sort(t);
        return new double[] {t[n / 2] / 1000.0D, t[Math.min(n - 1, (int) (n * 0.99))] / 1000.0D, last + (sink == 42 ? 1e-9 : 0)};
    }

    /** Median us of one solve of these contacts from rest-ish velocities, as the first spike timed it. */
    private static double timeSolve(List<Contact> contacts, int passes) {
        if (contacts.isEmpty()) {
            return 0;
        }
        double thr = ContactSolve.restitutionThreshold(GRAVITY, DT);
        List<Body> bodies = new ArrayList<>();
        for (Contact c : contacts) {
            if (!bodies.contains(c.a)) {
                bodies.add(c.a);
            }
            if (!bodies.contains(c.b)) {
                bodies.add(c.b);
            }
        }
        return time(() -> {
            for (Body b : bodies) {
                b.v.set(0, b.invMass == 0 ? 0 : -1, 0);
                b.w.zero();
            }
            for (Contact c : contacts) {
                c.pushed = 0;
                c.friction.zero();
            }
            solve(contacts, thr, RESTITUTION, KINETIC_FRICTION, passes);
            return contacts.size();
        })[0];
    }

    // --- 0. controls --------------------------------------------------------------------------------------

    private void controls() {
        line("\n## 0. Controls");
        // (a) this solve == the first spike's solve when no depth is negative
        Hull terrainH = ShipPairCollisionSpike.slab("terrain slab", 32, 2, 32, 1.0D);
        Body g = new Body(terrainH, true);
        g.placeSubAt(new Vector3d(16, 2, 16), new Vector3d(0, 0, 0));
        Body a = new Body(ShipPairCollisionSpike.seatCraft(), false);
        a.q.rotationXYZ(Math.toRadians(4), Math.toRadians(20), Math.toRadians(-3));
        a.placeSubAt(new Vector3d(2.5, 0, 1.5), new Vector3d(0.3, -0.15, -0.2));
        List<Contact> c1 = new ArrayList<>();
        new Narrowphase().collide(0, a, g, c1, new HashMap<>());
        List<Contact> c2 = new ArrayList<>();
        for (Contact c : c1) {
            c2.add(new Contact(c.key, c.a, c.b, c.rA, c.rB, c.axis, c.depth));
        }
        double thr = ContactSolve.restitutionThreshold(GRAVITY, DT);
        a.v.set(0.4, -3.0, 0.1);
        a.w.set(0.2, -0.1, 0.3);
        ShipPairCollisionSpike.solve(c1, thr, RESTITUTION, KINETIC_FRICTION, 8);
        Vector3d v1 = new Vector3d(a.v), w1 = new Vector3d(a.w);
        a.v.set(0.4, -3.0, 0.1);
        a.w.set(0.2, -0.1, 0.3);
        solve(c2, thr, RESTITUTION, KINETIC_FRICTION, 8);
        line("(a) solve with speculative row vs the first spike's solve, %d contacts, none negative: |dv| = %.3e, |dw| = %.3e",
                c1.size(), new Vector3d(a.v).sub(v1).length(), new Vector3d(a.w).sub(w1).length());

        // (b) the baked grid against the brute-force exact distance
        Random rnd = new Random(1);
        for (Hull h : new Hull[] {ShipPairCollisionSpike.seatCraft(), ShipPairCollisionSpike.deckCraft(),
                ShipPairCollisionSpike.shell("frigate 9x7x25 shell+1 deck", 9, 7, 25, 1, 5000D),
                ShipPairCollisionSpike.slab("plate 1x5x5", 1, 5, 5, SEAT_MASS)}) {
            boolean[] f = fillEnvelope(h);
            int filledN = 0;
            for (boolean b : f) {
                filledN += b ? 1 : 0;
            }
            for (int variant = 0; variant < 2; variant++) {
                GridSdf grid = variant == 0 ? GridSdf.bake(f, h.nx, h.ny, h.nz, 0.5D, 2.0D, false)
                        : GridSdf.bake(f, h.nx, h.ny, h.nz, 1.0D, 2.0D, true);
                double nodeErr = 0;
                for (int i = 0; i < 400; i++) {
                    int ni = rnd.nextInt(grid.nx), nj = rnd.nextInt(grid.ny), nk = rnd.nextInt(grid.nz);
                    double x = grid.ox + ni * grid.h, y = grid.oy + nj * grid.h, z = grid.oz + nk * grid.h;
                    nodeErr = Math.max(nodeErr, Math.abs(grid.d[(ni * grid.ny + nj) * grid.nz + nk] - bruteSdf(f, h.nx, h.ny, h.nz, x, y, z)));
                }
                double maxErr = 0, sumErr = 0, nearMax = 0, flatMax = 0;
                int n = 4000, near = 0, flat = 0;
                for (int i = 0; i < n; i++) {
                    double x = -1.5 + rnd.nextDouble() * (h.nx + 3), y = -1.5 + rnd.nextDouble() * (h.ny + 3),
                            z = -1.5 + rnd.nextDouble() * (h.nz + 3);
                    double exact = bruteSdf(f, h.nx, h.ny, h.nz, x, y, z);
                    double e = Math.abs(grid.sample(x, y, z, null) - exact);
                    maxErr = Math.max(maxErr, e);
                    sumErr += e;
                    if (Math.abs(exact) < 0.5) {
                        nearMax = Math.max(nearMax, e);
                        near++;
                    }
                }
                line("(b) %-30s filled %4d of %4d cells; grid %s: node err max %.1e; random points max %.3f mean %.4f; |sdf|<0.5 max %.3f (%d pts)",
                        h.name, filledN, h.count, variant == 0 ? "h=0.5" : "h=1 centred", nodeErr, maxErr, sumErr / n, nearMax, near);
            }
        }

        // (c) terrain distance on the spot against brute force, around the step
        Hull st = stepTerrain();
        TerrainShape ts = new TerrainShape(st);
        boolean[] stf = new boolean[st.nx * st.ny * st.nz];
        for (int x = 0; x < st.nx; x++) {
            for (int y = 0; y < st.ny; y++) {
                for (int z = 0; z < st.nz; z++) {
                    stf[(x * st.ny + y) * st.nz + z] = st.solid(x, y, z);
                }
            }
        }
        double tErr = 0, nErr = 0;
        double[] nrm = new double[3];
        for (int i = 0; i < 2000; i++) {
            double x = 45 + rnd.nextDouble() * 6, y = 1.8 + rnd.nextDouble() * 3.4, z = 45 + rnd.nextDouble() * 6;
            double got = ts.sdf(x, y, z, nrm, 3);
            // brute over a window (bedrock below y=0 does not matter for y >= 1.8 within 3 cells)
            double out = INF, in = INF;
            for (int cx = 40; cx < 56; cx++) {
                for (int cy = -1; cy <= 6; cy++) {
                    for (int cz = 40; cz < 56; cz++) {
                        boolean s = ts.solid(cx, cy, cz);
                        double dx = Math.max(0, Math.abs(x - cx - 0.5) - 0.5), dy = Math.max(0, Math.abs(y - cy - 0.5) - 0.5),
                                dz = Math.max(0, Math.abs(z - cz - 0.5) - 0.5);
                        double d2 = dx * dx + dy * dy + dz * dz;
                        if (s) {
                            out = Math.min(out, d2);
                        } else {
                            in = Math.min(in, d2);
                        }
                    }
                }
            }
            double exact = out > 0 ? Math.sqrt(out) : -Math.sqrt(in);
            if (Math.abs(exact) < 2.5) {
                tErr = Math.max(tErr, Math.abs(got - exact));
                nErr = Math.max(nErr, Math.abs(Math.sqrt(nrm[0] * nrm[0] + nrm[1] * nrm[1] + nrm[2] * nrm[2]) - 1));
            }
        }
        line("(c) terrain distance on the spot (step terrain, 2000 points within 2.5 of the surface): max |err| %.2e, max ||n|-1| %.2e, misses %d",
                tErr, nErr, ts.misses);

        // (d) the block baseline reproduces the first spike: deck on flat terrain, face
        Hull deck = ShipPairCollisionSpike.deckCraft();
        Body t = new Body(flatTerrain(), true);
        placeTerrain(t, false);
        Body d = new Body(deck, false);
        d.placeSubAt(new Vector3d(2.5, 0, 2.5), new Vector3d(0, -0.1, 0));
        List<Contact> raw = new ArrayList<>();
        new Narrowphase().collide(0, d, t, raw, new HashMap<>());
        List<Contact> merged = new ArrayList<>();
        new Gen().block(0, d, t, merged, new HashMap<>());
        line("(d) deck craft 0.1 into flat terrain: block collider %d reports (first spike: 400), %d after #829's merge",
                raw.size(), merged.size());
    }

    // --- 4. bake cost, memory, coverage ------------------------------------------------------------------

    private static Hull[] costHulls() {
        return new Hull[] {ShipPairCollisionSpike.seatCraft(), ShipPairCollisionSpike.deckCraft(),
                ShipPairCollisionSpike.slab("slab 15x1x15", 15, 1, 15, 1_296_000D),
                ShipPairCollisionSpike.shell("frigate 9x7x25 shell+1 deck", 9, 7, 25, 1, 5000D),
                ShipPairCollisionSpike.shell("station 41x15x41 shell+2 decks", 41, 15, 41, 2, 5000D)};
    }

    private void bakeAndCoverage() {
        line("\n## 4. Bake cost and memory (per hull; envelope = enclosed air filled)");
        line("%-34s %6s %6s | %-16s %9s %8s %9s %9s", "hull", "blocks", "envlp", "grid", "nodes", "KB", "bake ms", "fill ms");
        for (Hull h : costHulls()) {
            double fillMs = time(() -> fillEnvelope(h).length)[0] / 1000.0D;
            boolean[] f = fillEnvelope(h);
            int env = 0;
            for (boolean b : f) {
                env += b ? 1 : 0;
            }
            final int envN = env;
            for (double[] v : new double[][] {{0.5, 2, 0}, {0.5, 4, 0}, {1.0, 2, 1}, {1.0, 4, 1}}) {
                GridSdf gsd = GridSdf.bake(f, h.nx, h.ny, h.nz, v[0], v[1], v[2] == 1);
                double ms = time(() -> GridSdf.bake(f, h.nx, h.ny, h.nz, v[0], v[1], v[2] == 1).nx)[0] / 1000.0D;
                line("%-34s %6d %6d | h=%.1f%s m=%.0f %9d %8.1f %9.2f %9.3f", h.name, h.count, envN, v[0], v[2] == 1 ? "c" : " ",
                        v[1], gsd.d.length, gsd.bytes() / 1024.0D, ms, fillMs);
            }
            // the thin shell, not filled, for comparison
            boolean[] raw = new boolean[h.nx * h.ny * h.nz];
            for (int x = 0; x < h.nx; x++) {
                for (int y = 0; y < h.ny; y++) {
                    for (int z = 0; z < h.nz; z++) {
                        raw[(x * h.ny + y) * h.nz + z] = h.solid(x, y, z);
                    }
                }
            }
            if (env != h.count) {
                double ms = time(() -> GridSdf.bake(raw, h.nx, h.ny, h.nz, 0.5, 2, false).nx)[0] / 1000.0D;
                line("%-34s %6d %6s | h=0.5  m=2 SHELL (not filled) bake %.2f ms", h.name, h.count, "-", ms);
            }
        }

        line("\n## 4b. Sphere sets and how well each representation covers the hull");
        line("Coverage: the representation's distance at points ON the true hull surface (25 per exposed envelope face,");
        line("corners and edges included; true distance there is 0): gap = max (>0: the true surface lies OUTSIDE the");
        line("shape, i.e. the shape does not reach it), bulge = -min (the shape stands proud of the surface), mean |e|.");
        line("%-34s %-22s %7s %9s %8s %8s %8s", "hull", "representation", "count", "build ms", "gap", "bulge", "mean|e|");
        for (Hull h : costHulls()) {
            HullShape s = new HullShape(h, 4.0D);
            double[] surf = surfacePoints25(s);
            int[] scratch = new int[8192];
            for (int rep = 0; rep < 5; rep++) {
                String name;
                int count;
                double ms;
                double gap = -INF, bulge = INF, sum = 0;
                for (int i = 0; i < surf.length / 3; i++) {
                    double x = surf[i * 3], y = surf[i * 3 + 1], z = surf[i * 3 + 2], e;
                    switch (rep) {
                        case 0:
                            e = s.grid.sample(x, y, z, null);
                            break;
                        case 1:
                            e = s.grid1.sample(x, y, z, null);
                            break;
                        case 2:
                            e = s.a1.distance(x, y, z, 3.0, scratch);
                            break;
                        case 3:
                            e = s.a2.distance(x, y, z, 3.0, scratch);
                            break;
                        default:
                            e = s.a3.distance(x, y, z, 3.0, scratch);
                            break;
                    }
                    gap = Math.max(gap, e);
                    bulge = Math.min(bulge, e);
                    sum += Math.abs(e);
                }
                switch (rep) {
                    case 0:
                        name = "GRID h=0.5";
                        count = s.grid.d.length;
                        ms = 0;
                        break;
                    case 1:
                        name = "GRID h=1 centred";
                        count = s.grid1.d.length;
                        ms = 0;
                        break;
                    case 2:
                        name = "A1 cell r=0.866";
                        count = s.a1.n;
                        ms = time(() -> new HullShape(h, 4.0D).a1.n)[0] / 1000.0D;
                        break;
                    case 3:
                        name = "A2 cell r=0.5";
                        count = s.a2.n;
                        ms = 0;
                        break;
                    default:
                        name = "A3 merged cover";
                        count = s.a3.n;
                        ms = 0;
                        break;
                }
                line("%-34s %-22s %7d %9s %8.3f %8.3f %8.4f", h.name, name, count, ms > 0 ? String.format(Locale.ROOT, "%.2f*", ms) : "",
                        gap, -bulge, sum / (surf.length / 3));
            }
            double gap = -INF, bulge = INF, sum = 0;
            for (int i = 0; i < surf.length / 3; i++) {
                double e = s.a1.smoothDistance(surf[i * 3], surf[i * 3 + 1], surf[i * 3 + 2], 3.0, scratch);
                gap = Math.max(gap, e);
                bulge = Math.min(bulge, e);
                sum += Math.abs(e);
            }
            line("%-34s %-22s %7d %9s %8.3f %8.3f %8.4f", h.name, "A1 + AFFS smooth-min", s.a1.n, "", gap, -bulge, sum / (surf.length / 3));
        }
        line("(* = the whole HullShape: envelope, both grids, all three sphere sets, surface points)");
    }

    private static double[] surfacePoints25(HullShape s) {
        List<double[]> l = new ArrayList<>();
        Hull h = s.hull;
        for (int x = 0; x < h.nx; x++) {
            for (int y = 0; y < h.ny; y++) {
                for (int z = 0; z < h.nz; z++) {
                    if (!s.filled(x, y, z)) {
                        continue;
                    }
                    for (int f = 0; f < 6; f++) {
                        int ax = f >> 1;
                        int sg = (f & 1) == 1 ? 1 : -1;
                        if (s.filled(x + (ax == 0 ? sg : 0), y + (ax == 1 ? sg : 0), z + (ax == 2 ? sg : 0))) {
                            continue;
                        }
                        for (int u = 0; u <= 4; u++) {
                            for (int v = 0; v <= 4; v++) {
                                double[] p = new double[3];
                                int a1 = (ax + 1) % 3, a2 = (ax + 2) % 3;
                                int[] c = {x, y, z};
                                p[ax] = c[ax] + (sg > 0 ? 1 : 0);
                                p[a1] = c[a1] + u * 0.25;
                                p[a2] = c[a2] + v * 0.25;
                                l.add(p);
                            }
                        }
                    }
                }
            }
        }
        double[] r = new double[l.size() * 3];
        for (int i = 0; i < l.size(); i++) {
            System.arraycopy(l.get(i), 0, r, i * 3, 3);
        }
        return r;
    }

    // --- 1. ship against ship -------------------------------------------------------------------------------

    /** The first spike's placement: A over B, lowered until the block collider first reports, then sunk. */
    private static void place(Body a, Body b, String placement) {
        double sink = 0.1D;
        switch (placement) {
            case "face-yaw45":
                a.q.rotationY(Math.toRadians(45));
                break;
            case "face-bothRotated":
                b.q.rotationXYZ(Math.toRadians(3), Math.toRadians(30), Math.toRadians(-2));
                a.q.rotationXYZ(Math.toRadians(5), Math.toRadians(40), Math.toRadians(1));
                break;
            case "corner":
                a.q.rotationX(Math.toRadians(35.264)).rotateZ(Math.toRadians(45));
                sink = 0.3D;
                break;
            case "deep":
                sink = -1;
                break;
            default:
                break;
        }
        b.pos.set(0, 0, 0);
        b.updateFrame();
        a.pos.set(0, 0, 0);
        a.updateFrame();
        double bTop = b.worldYRange()[1];
        double[] ay = a.worldYRange();
        if (sink < 0) {
            sink = (ay[1] - ay[0]) / 2.0D;
        }
        double y = bTop - ay[0] + 0.5D;
        Narrowphase np = new Narrowphase();
        List<Contact> probe = new ArrayList<>();
        for (int i = 0; i < 100_000; i++) {
            a.pos.set(0, y, 0);
            probe.clear();
            np.collide(0, a, b, probe, new HashMap<>());
            if (!probe.isEmpty()) {
                break;
            }
            y -= 0.01D;
        }
        a.pos.set(0, y - sink, 0);
        a.updateFrame();
    }

    /** A constant: an unmodifiable list of enum constants. */
    private static final java.util.List<Rep> COST_REPS = java.util.Collections.unmodifiableList(java.util.Arrays.asList(
            Rep.BLOCK, Rep.GRID1, Rep.GRID2, Rep.GRID2H1, Rep.A1, Rep.A2, Rep.A3));

    private void shipShipCost() {
        line("\n## 1. Ship against ship: contact generation and solve per step per pair (warm JIT, single thread)");
        line("BLOCK = the first spike's narrowphase + #829's merge. GRID1/GRID2 = surface points (4 per exposed face)");
        line("against the other hull's h=0.5 grid, one way / both ways; GRID2H1 = both ways on h=1 centred grids.");
        line("A1/A2/A3 = sphere pairs that overlap. Poses: the first spike's (lowered until the block collider first");
        line("touches, then sunk 0.1; corner 0.3; deep = half A's height); A1/A3 hulls raised by 2*0.366 (both bulge).");
        line("%-56s %-7s %8s %9s %9s %9s %9s %9s", "A on B [placement]", "rep", "contacts", "gen med", "gen p99", "solve8",
                "gen+solve", "queries");
        Hull seat = ShipPairCollisionSpike.seatCraft();
        Hull deck = ShipPairCollisionSpike.deckCraft();
        Hull frigate = ShipPairCollisionSpike.shell("frigate 9x7x25 shell+1 deck", 9, 7, 25, 1, 5000D);
        Hull station = ShipPairCollisionSpike.shell("station 41x15x41 shell+2 decks", 41, 15, 41, 2, 5000D);
        Map<Hull, HullShape> shapes = new IdentityHashMap<>();
        for (Hull h : new Hull[] {seat, deck, frigate, station}) {
            shapes.put(h, new HullShape(h, 4.0D));
        }
        Hull[][] pairs = {{seat, seat}, {deck, deck}, {seat, frigate}, {deck, station}, {frigate, frigate},
                {frigate, station}, {station, station}};
        for (Hull[] p : pairs) {
            for (String placement : new String[] {"face", "face-yaw45", "face-bothRotated", "corner", "deep"}) {
                for (Rep rep : COST_REPS) {
                    Body a = new Body(p[0], false);
                    Body b = new Body(p[1], false);
                    place(a, b, placement);
                    if (rep == Rep.A1 || rep == Rep.A3) {
                        a.pos.y += 2 * BULGE;
                    }
                    HullShape sa = shapes.get(p[0]), sb = shapes.get(p[1]);
                    Gen gen = new Gen();
                    List<Contact> out = new ArrayList<>();
                    Map<Key, Contact>[] prev = new Map[] {new HashMap<Key, Contact>()};
                    double[] t = time(() -> {
                        out.clear();
                        gen.queries = 0;
                        gen.pair(rep, 0, a, sa, b, sb, 0.0D, out, prev[0]);
                        Map<Key, Contact> m = new HashMap<>();
                        for (Contact c : out) {
                            m.put(c.key, c);
                        }
                        prev[0] = m;
                        return out.size();
                    });
                    double solve8 = timeSolve(out, 8);
                    line("%-56s %-7s %8d %9.1f %9.1f %9.1f %9.1f %9d", shortName(p[0]) + " / " + shortName(p[1]) + " [" + placement + "]",
                            rep, out.size(), t[0], t[1], solve8, t[0] + solve8, gen.queries);
                }
            }
        }
    }

    private static String shortName(Hull h) {
        String n = h.name;
        int sp = n.indexOf(' ');
        return sp > 0 ? n.substring(0, sp) : n;
    }

    // --- 2. ship against terrain ------------------------------------------------------------------------------

    private void shipTerrainCost() {
        line("\n## 2. Ship against terrain: contact generation and solve per step (warm JIT, single thread)");
        line("Terrain: voxels, no bake. BLOCK = engine narrowphase + #829 merge (the full candidate list, i.e. #835's");
        line("loop bound corrected). GRID1 = hull surface points vs terrain distance computed on the spot; GRID2 adds");
        line("terrain exposed-face points (4 per face) vs the hull's grid. A* = each sphere vs terrain distance at its");
        line("centre. Pose: each representation sunk 0.02 below its own resting height (A1/A3 rest 0.366 up).");
        line("%-44s %-7s %8s %9s %9s %9s %9s %9s", "hull [ground]", "rep", "contacts", "gen med", "gen p99", "solve8", "gen+solve",
                "queries");
        Hull flat = flatTerrain();
        Hull step = stepTerrain();
        TerrainShape flatS = new TerrainShape(flat), stepS = new TerrainShape(step);
        for (Hull h : costHulls()) {
            HullShape s = new HullShape(h, 4.0D);
            for (String ground : new String[] {"flat", "step-overhang"}) {
                for (Rep rep : COST_REPS) {
                    boolean onStep = ground.startsWith("step");
                    Body t = new Body(onStep ? step : flat, true);
                    placeTerrain(t, onStep);
                    Body a = new Body(h, false);
                    // flat: centred on 0; step: the hull's x-extent over the step's edge with 40% hanging over the low floor
                    double x = onStep ? 0.1 * h.nx : 0.0;
                    double floor = onStep ? 1.0 : 0.0;
                    a.placeSubAt(new Vector3d(h.nx / 2.0, 0, h.nz / 2.0), new Vector3d(x, floor + rep.standOff() - 0.02, 0));
                    TerrainShape ts = onStep ? stepS : flatS;
                    Gen gen = new Gen();
                    List<Contact> out = new ArrayList<>();
                    Map<Key, Contact>[] prev = new Map[] {new HashMap<Key, Contact>()};
                    double[] tm = time(() -> {
                        out.clear();
                        gen.queries = 0;
                        gen.terrain(rep, 0, a, s, t, ts, 0.0D, out, prev[0]);
                        Map<Key, Contact> m = new HashMap<>();
                        for (Contact c : out) {
                            m.put(c.key, c);
                        }
                        prev[0] = m;
                        return out.size();
                    });
                    double solve8 = timeSolve(out, 8);
                    line("%-44s %-7s %8d %9.1f %9.1f %9.1f %9.1f %9d", shortName(h) + " " + h.nx + "x" + h.ny + "x" + h.nz + " [" + ground + "]",
                            rep, out.size(), tm[0], tm[1], solve8, tm[0] + solve8, gen.queries);
                }
            }
        }
    }

    // --- 3. accuracy ----------------------------------------------------------------------------------------

    interface TrueAxis {
        /** The true contact axis (unit, hull into support) at this contact, or null where ambiguous. */
        Vector3d at(Contact c, Body hull);
    }

    /** A constant: an unmodifiable list of enum constants. */
    private static final java.util.List<Rep> ACC_REPS = java.util.Collections.unmodifiableList(java.util.Arrays.asList(
            Rep.BLOCK, Rep.GRID1, Rep.GRID2, Rep.GRID2H1, Rep.A1, Rep.A2, Rep.A3));

    private void accuracy() {
        line("\n## 3. Accuracy: a hull resting on terrain, gravity 32, step 1/60, 10 s, 8 passes");
        line("Released with its bottom 0.4 above its own resting height (all representations drop the same 0.4).");
        line("bottom = true lowest block corner minus the support's top, mean over t=1..10 s (0 = sitting exactly on it;");
        line("<0 sunk in), jit = its std; drift = COM horizontal travel t=1..10; |w|max / |w|rms over t=2..10 (rad/s);");
        line("tilt = final angle of the hull's up from world up (deg); nErr = contact axis vs the true face normal,");
        line("max / mean (deg) and share of contacts off by > 5 deg, over t>=1; us = median generation+solve per step.");
        line("%-38s %-7s %6s %9s %8s %9s %9s %9s %7s %7s %6s %6s %8s", "case", "rep", "cont", "bottom", "jit", "drift", "|w|max",
                "|w|rms", "tilt", "nErrMx", "nErrAv", ">5deg", "us");
        Hull seat = ShipPairCollisionSpike.seatCraft();
        Hull slab5 = ShipPairCollisionSpike.slab("slab 5x2x5", 5, 2, 5, SEAT_MASS);
        Hull slab15 = ShipPairCollisionSpike.slab("slab 15x1x15", 15, 1, 15, 1_296_000D);
        Hull frigate = ShipPairCollisionSpike.shell("frigate 9x7x25 shell+1 deck", 9, 7, 25, 1, 5000D);
        Map<Hull, HullShape> shapes = new IdentityHashMap<>();
        for (Hull h : new Hull[] {seat, slab5, slab15, frigate}) {
            shapes.put(h, new HullShape(h, 4.0D));
        }
        TrueAxis down = (c, hull) -> new Vector3d(0, -1, 0);
        for (Hull h : new Hull[] {slab5, slab15, frigate, seat}) {
            for (boolean tilted : new boolean[] {false, true}) {
                for (Rep rep : ACC_REPS) {
                    restRun(shortName(h) + (tilted ? " tilted 3deg" : " level") + " [flat]", shapes.get(h), rep, "flat",
                            tilted, down);
                }
            }
        }
        // step cases, slab 5x2x5
        HullShape s5 = shapes.get(slab5);
        for (Rep rep : ACC_REPS) {
            restRun("slab5 on step, 2 of 5 overhanging", s5, rep, "s1", false, down);
        }
        TrueAxis tipping = (c, hull) -> {
            Vector3d p = new Vector3d(c.rA).add(c.a.pos);
            if (Math.abs(p.x) < 0.6 && p.y > 0.5) {
                return hull.rot.transform(new Vector3d(0, -1, 0));
            }
            if (p.x < -0.6 && p.y < 0.5) {
                return new Vector3d(0, -1, 0);
            }
            return null;
        };
        for (Rep rep : ACC_REPS) {
            restRun("slab5 on step edge, 1 of 5 on (tips)", s5, rep, "s2", false, tipping);
        }
        TrueAxis wall = (c, hull) -> {
            Vector3d p = new Vector3d(c.rA).add(c.a.pos);
            if (p.x > -0.3 - 0.4 && p.y > 0.3) {
                return new Vector3d(1, 0, 0);
            }
            if (p.y < 0.3 && p.x < -0.3 - 0.4) {
                return new Vector3d(0, -1, 0);
            }
            return null;
        };
        for (Rep rep : ACC_REPS) {
            restRun("slab5 on floor, pushed into step wall", s5, rep, "s3", false, wall);
        }
    }

    private void restRun(String name, HullShape shape, Rep rep, String ground, boolean tilted, TrueAxis truth) {
        Hull h = shape.hull;
        boolean step = !ground.equals("flat");
        Sim sim = new Sim(rep, 8, new Vector3d(0, -GRAVITY, 0));
        Body t = sim.ground(new TerrainShape(step ? stepTerrain() : flatTerrain()));
        placeTerrain(t, step);
        Body a = sim.ship(shape);
        if (tilted) {
            a.q.rotationXYZ(Math.toRadians(3), 0, Math.toRadians(2));
        }
        double off = rep.standOff();
        double support = 0;
        double x;
        switch (ground) {
            case "s1":
                x = 0.5;
                support = 1;
                break;
            case "s2":
                x = -1.5;
                support = 1;
                break;
            case "s3":
                x = -2.5 - off - 0.01;
                break;
            default:
                x = 0;
                break;
        }
        a.placeSubAt(new Vector3d(h.nx / 2.0, 0, h.nz / 2.0), new Vector3d(x, support + off + 0.4, 0));
        if (ground.equals("s3")) {
            a.v.set(0.5, 0, 0);
        }
        Vector3d start = new Vector3d();
        double sumB = 0, sumB2 = 0, wMax = 0, wSq = 0, nMax = 0, nSum = 0;
        long nCount = 0, nOff = 0;
        int samples = 0, wSamples = 0, contacts = 0;
        long[] stepNs = new long[600];
        for (int s = 0; s < 600; s++) {
            sim.step();
            stepNs[s] = sim.lastStepNs;
            if (s == 60) {
                start.set(a.pos);
            }
            if (s >= 60) {
                double bottom = a.worldYRange()[0] - support;
                sumB += bottom;
                sumB2 += bottom * bottom;
                samples++;
                contacts = sim.lastContacts.size();
                for (Contact c : sim.lastContacts) {
                    if (c.depth < 0) {
                        continue;
                    }
                    Vector3d tr = truth.at(c, a);
                    if (tr == null) {
                        continue;
                    }
                    double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, tr.dot(c.axis) / c.axis.length()))));
                    nMax = Math.max(nMax, ang);
                    nSum += ang;
                    nCount++;
                    if (ang > 5) {
                        nOff++;
                    }
                }
            }
            if (s >= 120) {
                double wl = a.w.length();
                wMax = Math.max(wMax, wl);
                wSq += wl * wl;
                wSamples++;
            }
        }
        double mean = sumB / samples;
        double jit = Math.sqrt(Math.max(0, sumB2 / samples - mean * mean));
        double drift = Math.hypot(a.pos.x - start.x, a.pos.z - start.z);
        Vector3d up = a.rot.transform(new Vector3d(0, 1, 0));
        double tilt = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, up.y))));
        Arrays.sort(stepNs);
        line("%-38s %-7s %6d %9.4f %8.1e %9.2e %9.2e %9.2e %7.2f %7.1f %6.2f %5.0f%% %8.1f", name, rep, contacts, mean, jit, drift,
                wMax, Math.sqrt(wSq / Math.max(1, wSamples)), tilt, nMax, nCount == 0 ? 0 : nSum / nCount,
                nCount == 0 ? 0 : 100.0 * nOff / nCount, stepNs[300] / 1000.0);
    }

    // --- 3s. stacked ships -------------------------------------------------------------------------------------

    private void stack() {
        line("\n## 3s. Ship resting on ship: TOP 5x2x5 slab on BOTTOM 5x2x5 slab on flat terrain, one island solve");
        line("(the first spike's 2a, per representation). drift = top's horizontal travel in bottom's frame t=1..10,");
        line("jitY = std of its height there, sep = steps with no top-bottom contact, |w|max (top, t=2..10).");
        line("%-26s %-7s %6s %6s %10s %10s %10s %5s", "case", "rep", "ratio", "passes", "drift", "jitY", "|w|max", "sep");
        Rep[] reps = {Rep.BLOCK, Rep.GRID1, Rep.GRID2, Rep.A1, Rep.A3};
        for (String which : new String[] {"light-on-heavy", "heavy-on-light"}) {
            for (double ratio : new double[] {1, 10, 100}) {
                for (int passes : new int[] {8, 32}) {
                    for (Rep rep : reps) {
                        double top = which.startsWith("light") ? SEAT_MASS : SEAT_MASS * ratio;
                        double bottom = which.startsWith("light") ? SEAT_MASS * ratio : SEAT_MASS;
                        stackRun(which + " off1", rep, ratio, passes, top, bottom, 1.0);
                    }
                }
            }
        }
    }

    private void stackRun(String name, Rep rep, double ratio, int passes, double topMass, double bottomMass, double offset) {
        Sim sim = new Sim(rep, passes, new Vector3d(0, -GRAVITY, 0));
        Body t = sim.ground(new TerrainShape(flatTerrain()));
        placeTerrain(t, false);
        Hull hb = ShipPairCollisionSpike.slab("bottom", 5, 2, 5, bottomMass);
        Hull ht = ShipPairCollisionSpike.slab("top", 5, 2, 5, topMass);
        Body bottom = sim.ship(new HullShape(hb, 4.0D));
        Body top = sim.ship(new HullShape(ht, 4.0D));
        double off = rep.standOff();
        bottom.placeSubAt(new Vector3d(2.5, 0, 2.5), new Vector3d(0, off, 0));
        top.placeSubAt(new Vector3d(2.5, 0, 2.5), new Vector3d(offset, 2 + 3 * off, 0));
        Vector3d relStart = new Vector3d();
        double sumY = 0, sumY2 = 0, wMax = 0;
        int samples = 0, sep = 0;
        for (int s = 0; s < 600; s++) {
            sim.step();
            Vector3d rel = bottom.toSub(top.pos, new Vector3d());
            if (s == 60) {
                relStart.set(rel);
            }
            if (s >= 60) {
                sumY += rel.y;
                sumY2 += rel.y * rel.y;
                samples++;
                int pc = 0;
                for (Contact c : sim.lastContacts) {
                    if ((c.a == top && c.b == bottom) || (c.a == bottom && c.b == top)) {
                        pc++;
                    }
                }
                if (pc == 0) {
                    sep++;
                }
            }
            if (s >= 120) {
                wMax = Math.max(wMax, top.w.length());
            }
        }
        Vector3d relEnd = bottom.toSub(top.pos, new Vector3d());
        double mean = sumY / samples;
        line("%-26s %-7s %6.0f %6d %10.2e %10.2e %10.2e %5d", name, rep, ratio, passes,
                Math.hypot(relEnd.x - relStart.x, relEnd.z - relStart.z), Math.sqrt(Math.max(0, sumY2 / samples - mean * mean)),
                wMax, sep);
    }

    // --- 5. tunnelling ------------------------------------------------------------------------------------------

    private void tunnelling() {
        line("\n## 5. Tunnelling: A flies +x into B (zero gravity, 1:1 mass, 8 passes, 8 step phases)");
        line("TUNNEL = A ends beyond B never having produced a contact; passed = contacts but A went through anyway;");
        line("+spec = speculative contacts: a point within skin = (relative speed bound) * dt + 0.05 of the other");
        line("shape is a row asking the gap to close no faster than gap/dt (the SDF supplies gap and normal). Grids");
        line("baked with margin 6 here so a gap of up to 5 blocks is still measured.");
        line("%-28s %6s %6s %-11s %s", "A into B", "speed", "travel", "rep", "outcomes over the 8 phases");
        Hull slabA = ShipPairCollisionSpike.slab("A", 5, 2, 5, SEAT_MASS);
        Hull slabB = ShipPairCollisionSpike.slab("B", 5, 2, 5, SEAT_MASS);
        Hull wall = ShipPairCollisionSpike.slab("wall", 1, 5, 5, SEAT_MASS);
        Hull plate = ShipPairCollisionSpike.slab("plate", 1, 5, 5, SEAT_MASS);
        Map<Hull, HullShape> shapes = new IdentityHashMap<>();
        for (Hull h : new Hull[] {slabA, slabB, wall, plate}) {
            shapes.put(h, new HullShape(h, 6.0D));
        }
        Object[][] reps = {{Rep.BLOCK, false}, {Rep.GRID2, false}, {Rep.GRID2, true}, {Rep.A1, false}, {Rep.A1, true}};
        for (double speed : new double[] {60, 100, 150, 200, 300}) {
            for (Object[] r : reps) {
                tunnelRun("slab 5x2x5 into slab 5x2x5", shapes.get(slabA), shapes.get(slabB), speed, (Rep) r[0], (Boolean) r[1]);
            }
            for (Object[] r : reps) {
                tunnelRun("slab 5x2x5 into wall 1x5x5", shapes.get(slabA), shapes.get(wall), speed, (Rep) r[0], (Boolean) r[1]);
            }
            for (Object[] r : reps) {
                tunnelRun("plate 1x5x5 into wall 1x5x5", shapes.get(plate), shapes.get(wall), speed, (Rep) r[0], (Boolean) r[1]);
            }
        }
        line("\n## 5b. What a head-on hit keeps: slab 5x2x5 into slab 5x2x5, 1:1, zero g; KE after/before");
        line("(ideal for restitution 0.52 above the threshold: (1+e^2)/2 = 0.635; perfectly plastic: 0.5); one phase");
        line("%-12s %6s %8s %8s %8s %8s", "rep", "speed", "KE", "vA", "vB", "outcome");
        for (double speed : new double[] {10, 40, 100, 200}) {
            for (Object[] r : reps) {
                impactRun(shapes.get(slabA), shapes.get(slabB), speed, (Rep) r[0], (Boolean) r[1]);
            }
        }
    }

    private void tunnelRun(String name, HullShape sa, HullShape sb, double speed, Rep rep, boolean spec) {
        int tunnels = 0, passed = 0, bounced = 0, stuck = 0;
        double penMax = 0;
        int phases = 8;
        for (int k = 0; k < phases; k++) {
            Sim sim = new Sim(rep, 8, new Vector3d());
            sim.speculative = spec;
            Body b = sim.ship(sb);
            Body a = sim.ship(sa);
            Hull ha = sa.hull, hb = sb.hull;
            double gap = 2 * rep.standOff();
            b.placeSubAt(hb.com, new Vector3d(0, 0, 0));
            double start = -(ha.nx + hb.nx) / 2.0D - gap - 0.05D - speed * DT * (1 + k / (double) phases);
            a.placeSubAt(ha.com, new Vector3d(start, 0, 0));
            a.v.set(speed, 0, 0);
            boolean touched = false;
            int quiet = 0;
            for (int s = 0; s < 240; s++) {
                sim.step();
                boolean any = false;
                for (Contact c : sim.lastContacts) {
                    if (c.depth >= 0 || c.pushed > 0) {
                        any = true;
                    }
                    penMax = Math.max(penMax, c.depth);
                }
                if (any) {
                    touched = true;
                    quiet = 0;
                } else if (touched && ++quiet > 10) {
                    break;
                }
                if (!touched && a.pos.x > b.pos.x + ha.nx + hb.nx) {
                    break;
                }
            }
            boolean anyNow = false;
            for (Contact c : sim.lastContacts) {
                if (c.depth >= 0) {
                    anyNow = true;
                }
            }
            if (anyNow) {
                stuck++;
            } else if (a.pos.x > b.pos.x && a.v.x > b.v.x) {
                if (touched) {
                    passed++;
                } else {
                    tunnels++;
                }
            } else {
                bounced++;
            }
        }
        line("%-28s %6.0f %6.2f %-11s bounced %d, passed %d, TUNNEL %d, stuck %d; deepest %.2f", name, speed, speed * DT,
                rep + (spec ? "+spec" : ""), bounced, passed, tunnels, stuck, penMax);
    }

    private void impactRun(HullShape sa, HullShape sb, double speed, Rep rep, boolean spec) {
        Sim sim = new Sim(rep, 8, new Vector3d());
        sim.speculative = spec;
        Body b = sim.ship(sb);
        Body a = sim.ship(sa);
        Hull ha = sa.hull, hb = sb.hull;
        b.placeSubAt(hb.com, new Vector3d(0, 0, 0));
        a.placeSubAt(ha.com, new Vector3d(-(ha.nx + hb.nx) / 2.0D - 2 * rep.standOff() - 0.05D - speed * DT * 1.37, 0, 0));
        a.v.set(speed, 0, 0);
        double ke0 = a.kineticEnergy() + b.kineticEnergy();
        boolean touched = false;
        int quiet = 0;
        for (int s = 0; s < 600; s++) {
            sim.step();
            boolean any = false;
            for (Contact c : sim.lastContacts) {
                if (c.depth >= 0 || c.pushed > 0) {
                    any = true;
                }
            }
            if (any) {
                touched = true;
                quiet = 0;
            } else if (touched && ++quiet > 10) {
                break;
            }
            if (!touched && a.pos.x > b.pos.x + ha.nx + hb.nx) {
                break;
            }
        }
        String outcome = a.pos.x > b.pos.x && a.v.x > b.v.x ? (touched ? "passed" : "TUNNEL") : a.v.x <= b.v.x ? "separating" : "slid";
        line("%-12s %6.0f %8.3f %8.2f %8.2f %8s", rep + (spec ? "+spec" : ""), speed, (a.kineticEnergy() + b.kineticEnergy()) / ke0,
                a.v.x, b.v.x, outcome);
    }
}
