package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.collision.HullDistance;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertTrue;

/**
 * The LAWS of a hull's baked distance ({@code valkyrienskies} INV-VSK-17, INV-VSK-18, INV-VSK-19): what the
 * envelope is, how near the baked distance is to the true one, and which way it says is out.
 *
 * <p>The subject is {@link HullDistance#bake} and {@link HullDistance#at}. The ORACLE is the experiment's own:
 * every hull here is built so its envelope is known by construction — a shell whose enclosed interior the test
 * names, or a height field, which encloses no air — and the expected distance is a brute-force minimum over
 * that declared cell set, sharing nothing with the bake.</p>
 *
 * <p>Not seen: where production's cells come from (a ship's blocks), and every caller of the distance — the
 * collision built on it is the collider's to pin.</p>
 */
public class HullDistanceLawsTest {

    /** A constant: the band the grid is baked to, blocks — an experiment input, of the order a contact skin needs. */
    private static final double BAND = 3.0D;

    /**
     * A constant: the precision the grid claims for a node — it stores floats, a 24-bit mantissa, so a distance
     * up to the band carries a rounding of {@code BAND · 2⁻²⁴} = 1.8e-7; a hundred times that, 1.8e-5, still hides
     * nothing a contact feels (a texture pixel is 1/16 block).
     */
    private static final double FLOAT = 100.0D * BAND / (1 << 24);

    /** A constant: the contract's bound between nodes, half a grid cell's diagonal. */
    private static final double BETWEEN = HullDistance.SPACING * Math.sqrt(3.0D) / 2.0D;

    /** A constant: hulls in the sweep — a seed each, so a red names the one it broke on. */
    private static final int HULLS = 40;

    /** A constant: random points asked of every hull of the sweep. */
    private static final int POINTS = 400;

    /** A constant: the side of every swept hull's box, blocks — an experiment input. */
    private static final int SIZE = 10;

    /**
     * INV-VSK-17: the distance is signed to the ENVELOPE. A closed shell's interior is enclosed air and inside;
     * an interior cell whose only contact with outside air is along an edge is enclosed too (air moves face to
     * face); the same shell with one face block removed is an open cavity and outside; a block is inside; a point
     * past the box is outside.
     */
    @Pins("INV-VSK-17")
    @Regions(of = "INV-VSK-17", value = {"solid", "enclosed air", "open cavity", "outside"})
    @RedWitness(verdict = "INV-VSK-17 enclosed air", member = "HullDistance#envelope",
            at = "envelope[c] = solid[c] || !outside[((x + 1) * ey + y + 1) * ez + z + 1];",
            replacedBy = "envelope[c] = solid[c];", fails = "INV-VSK-17 enclosed air", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-17 open cavity", member = "HullDistance#envelope",
            at = "for (int face = 0; face < 6; face++) {", replacedBy = "for (int face = 0; face < 0; face++) {",
            fails = "INV-VSK-17 open cavity", on = "2026-10-23")
    @Test
    public void theDistanceIsSignedToTheEnvelope() {
        // R11-OK: the sign is HullDistance#bake's envelope decision (HullDistance#envelope), asserted in signIs.
        Set<Long> shell = shell(5);
        HullDistance closed = bake(shell);
        signIs("solid", closed, 0.5D, 2.5D, 2.5D, -1);
        signIs("enclosed air", closed, 2.5D, 2.5D, 2.5D, -1);

        // An edge block of the shell gone: the air at (0,0,2) is outside air now, and the interior cell (1,1,2)
        // meets it only along an edge, every one of its faces still against a block.
        Set<Long> edgeLeak = new HashSet<>(shell);
        edgeLeak.remove(key(0, 0, 2));
        signIs("enclosed air", bake(edgeLeak), 1.5D, 1.5D, 2.5D, -1);

        Set<Long> open = new HashSet<>(shell);
        open.remove(key(2, 4, 2));
        signIs("open cavity", bake(open), 2.5D, 2.5D, 2.5D, +1);
        signIs("outside", closed, -1.5D, 2.5D, 2.5D, +1);
    }

    /**
     * INV-VSK-18: the distance is exact at every node within the band, exact where a point's whole cell lies
     * nearest the inside of one face, within half a cell's diagonal anywhere between nodes; beyond the band it
     * keeps its sign and reads no nearer than the band less half a cell's diagonal, and more than a cell's diagonal
     * past it, the band itself — swept over height fields, which enclose no air, so the envelope is the blocks.
     */
    @Pins("INV-VSK-18")
    @Regions(of = "INV-VSK-18", value = {"node", "off a face", "between nodes", "beyond the band"})
    @RedWitness(verdict = "INV-VSK-18 node", member = "HullDistance#bake",
            at = "double d = toEnvelope[i] > 0.0D ? Math.sqrt(toEnvelope[i]) : -Math.sqrt(toAir[i]);",
            replacedBy = "double d = toEnvelope[i] > 0.0D ? toEnvelope[i] : -Math.sqrt(toAir[i]);",
            fails = "INV-VSK-18 node", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-18 between nodes", member = "HullDistance#at",
            at = "return c0 + (c1 - c0) * tx;", replacedBy = "return c0;", fails = "INV-VSK-18 between nodes",
            on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-18 off a face", member = "HullDistance#at",
            at = "double c0 = c00 + (c01 - c00) * ty;", replacedBy = "double c0 = c00;",
            fails = "INV-VSK-18 off a face", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-18 beyond the band", member = "HullDistance#at", at = "return band;",
            replacedBy = "return 0.0D;", fails = "INV-VSK-18 beyond the band", on = "2026-10-23")
    @Test
    public void theDistanceIsExactWhereItMustBeAndBoundedElsewhere() {
        int nodes = 0;
        int faces = 0;
        int between = 0;
        int beyond = 0;
        int farBeyond = 0;
        // One pass per region, in this order, each over every hull: a witness that breaks one region's decision
        // is caught first by that region's verdict.
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            HullDistance hull = bake(cells);
            for (double[] p : points(seed)) {
                // The node nearest each drawn point.
                double nx = Math.round(p[0] / HullDistance.SPACING) * HullDistance.SPACING;
                double ny = Math.round(p[1] / HullDistance.SPACING) * HullDistance.SPACING;
                double nz = Math.round(p[2] / HullDistance.SPACING) * HullDistance.SPACING;
                double truth = exact(cells, nx, ny, nz);
                if (Math.abs(truth) > BAND) {
                    continue;
                }
                nodes++;
                double read = hull.at(nx, ny, nz, null);
                assertTrue("INV-VSK-18 node: hull " + seed + " at node (" + nx + ", " + ny + ", " + nz
                        + ") reads " + read + " where the envelope is " + truth, Math.abs(read - truth) <= FLOAT);
            }
        }
        for (int seed = 0; seed < HULLS; seed++) {
            Random random = new Random(seed);
            Set<Long> cells = heightField(random);
            HullDistance hull = bake(cells);
            // Straight above a column top with a ring of equal neighbours, by a random height up to the band — where
            // the oracle says the point's whole grid cell (its eight nodes) lies nearest that flat top.
            for (int cx = 1; cx < SIZE - 1; cx++) {
                for (int cz = 1; cz < SIZE - 1; cz++) {
                    int top = topOf(cells, cx, cz);
                    if (!plateau(cells, cx, cz, top)) {
                        continue;
                    }
                    double h = random.nextDouble() * BAND;
                    double x = cx + 0.25D + 0.5D * random.nextDouble();
                    double z = cz + 0.25D + 0.5D * random.nextDouble();
                    if (!cellNearestTheTop(cells, x, top + 1 + h, z, top + 1)) {
                        continue;
                    }
                    faces++;
                    double read = hull.at(x, top + 1 + h, z, null);
                    assertTrue("INV-VSK-18 off a face: hull " + seed + " at (" + x + ", " + (top + 1 + h) + ", " + z
                            + "), " + h + " above a flat top, reads " + read, Math.abs(read - h) <= FLOAT);
                }
            }
        }
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            HullDistance hull = bake(cells);
            for (double[] p : points(seed)) {
                double truth = exact(cells, p[0], p[1], p[2]);
                if (Math.abs(truth) > BAND) {
                    continue;
                }
                between++;
                double read = hull.at(p[0], p[1], p[2], null);
                assertTrue("INV-VSK-18 between nodes: hull " + seed + " at (" + p[0] + ", " + p[1] + ", " + p[2]
                                + ") reads " + read + " where the envelope is " + truth,
                        Math.abs(read - truth) <= BETWEEN + FLOAT);
            }
        }
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            HullDistance hull = bake(cells);
            for (double[] p : points(seed)) {
                double truth = exact(cells, p[0], p[1], p[2]);
                if (Math.abs(truth) <= BAND) {
                    continue;
                }
                beyond++;
                double read = hull.at(p[0], p[1], p[2], null);
                boolean far = Math.abs(truth) > BAND + 2.0D * BETWEEN;
                if (far) {
                    farBeyond++;
                }
                assertTrue("INV-VSK-18 beyond the band: hull " + seed + " at (" + p[0] + ", " + p[1] + ", " + p[2]
                                + ") is " + truth + " from its envelope and reads " + read,
                        Math.signum(read) == Math.signum(truth) && Math.abs(read) >= BAND - BETWEEN - FLOAT
                                && (!far || Math.abs(Math.abs(read) - BAND) <= FLOAT));
            }
        }
        // Arrival: every region visited — the random regions at least a fifth of the points each, a face judged on
        // average once per hull, and a tenth of the points more than a cell's diagonal past the band.
        assertTrue("arrival: node " + nodes, nodes >= HULLS * POINTS / 5);
        assertTrue("arrival: off a face " + faces, faces >= HULLS);
        assertTrue("arrival: between nodes " + between, between >= HULLS * POINTS / 5);
        assertTrue("arrival: beyond the band " + beyond, beyond >= HULLS * POINTS / 5);
        assertTrue("arrival: more than a cell's diagonal past the band " + farBeyond, farBeyond >= HULLS * POINTS / 10);
    }

    /**
     * The points drawn for hull {@code seed}: over its box grown by twice the band on every side, so every region
     * is drawn, from a stream of their own so a region's pass sees the same points as every other.
     */
    private static double[][] points(int seed) {
        Random random = new Random(1_000_000L + seed);
        double[][] points = new double[POINTS][];
        for (int p = 0; p < POINTS; p++) {
            points[p] = new double[]{
                    -2 * BAND + random.nextDouble() * (SIZE + 4 * BAND),
                    -2 * BAND + random.nextDouble() * (SIZE + 4 * BAND),
                    -2 * BAND + random.nextDouble() * (SIZE + 4 * BAND)};
        }
        return points;
    }

    /**
     * INV-VSK-19: straight off the inside of each of a cube's six faces the gradient is that face's outward unit
     * normal.
     */
    @Pins("INV-VSK-19")
    @Regions(of = "INV-VSK-19", value = {"six faces"})
    @RedWitness(member = "HullDistance#at", at = "gradient.set((c1 - c0) / SPACING,",
            replacedBy = "gradient.set((c0 - c1) / SPACING,", fails = "INV-VSK-19 six faces", on = "2026-10-23")
    @Test
    public void offAFaceTheGradientIsItsNormal() {
        Set<Long> cube = new HashSet<>();
        for (int x = 0; x < 6; x++) {
            for (int y = 0; y < 6; y++) {
                for (int z = 0; z < 6; z++) {
                    cube.add(key(x, y, z));
                }
            }
        }
        HullDistance hull = bake(cube);
        double[][] normals = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        Random random = new Random(19L);
        int judged = 0;
        for (double[] n : normals) {
            int axis = n[0] != 0 ? 0 : n[1] != 0 ? 1 : 2;
            for (int p = 0; p < 50; p++) {
                // A point over the face's interior, a block clear of its edges, at a height up to the band.
                double[] at = new double[3];
                for (int a = 0; a < 3; a++) {
                    at[a] = 1.0D + 4.0D * random.nextDouble();
                }
                double h = random.nextDouble() * BAND;
                at[axis] = n[axis] > 0 ? 6.0D + h : -h;
                Vector3d gradient = new Vector3d();
                hull.at(at[0], at[1], at[2], gradient);
                judged++;
                assertTrue("INV-VSK-19 six faces: off the (" + n[0] + ", " + n[1] + ", " + n[2] + ") face at ("
                                + at[0] + ", " + at[1] + ", " + at[2] + ") the gradient is " + gradient,
                        gradient.distance(n[0], n[1], n[2]) <= FLOAT / HullDistance.SPACING);
            }
        }
        assertTrue("arrival: points judged " + judged, judged == 300);
    }

    /** A closed cubic shell of side {@code n}: every cell on the box's surface, the interior enclosed air. */
    private static Set<Long> shell(int n) {
        Set<Long> cells = new HashSet<>();
        for (int x = 0; x < n; x++) {
            for (int y = 0; y < n; y++) {
                for (int z = 0; z < n; z++) {
                    if (x == 0 || y == 0 || z == 0 || x == n - 1 || y == n - 1 || z == n - 1) {
                        cells.add(key(x, y, z));
                    }
                }
            }
        }
        return cells;
    }

    /**
     * Columns filled from the floor of the box to a random height (some empty), terraced in random runs of one to
     * four columns along each axis so flat tops wide enough to have an inside occur as well as single spikes: no
     * air is enclosed.
     */
    private static Set<Long> heightField(Random random) {
        int[] runX = runs(random);
        int[] runZ = runs(random);
        int[][] terrace = new int[SIZE][SIZE];
        for (int[] row : terrace) {
            for (int i = 0; i < SIZE; i++) {
                row[i] = random.nextInt(SIZE + 1);
            }
        }
        Set<Long> cells = new HashSet<>();
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                int height = terrace[runX[x]][runZ[z]];
                for (int y = 0; y < height; y++) {
                    cells.add(key(x, y, z));
                }
            }
        }
        return cells;
    }

    /** Which run each column index falls in: runs of one to four, numbered from zero. */
    private static int[] runs(Random random) {
        int[] run = new int[SIZE];
        int index = 0;
        int i = 0;
        while (i < SIZE) {
            int length = 1 + random.nextInt(4);
            for (int k = 0; k < length && i < SIZE; k++) {
                run[i++] = index;
            }
            index++;
        }
        return run;
    }

    private static int topOf(Set<Long> cells, int x, int z) {
        int top = -1;
        for (int y = 0; y < SIZE; y++) {
            if (cells.contains(key(x, y, z))) {
                top = y;
            }
        }
        return top;
    }

    /** Whether the column's top has a ring of equal neighbours, so its face is flat a block around. */
    private static boolean plateau(Set<Long> cells, int x, int z, int top) {
        if (top < 0) {
            return false;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (topOf(cells, x + dx, z + dz) != top) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether every node of the grid cell holding {@code (x, y, z)} is, by the oracle, exactly its height above the
     * plane {@code y = face} — the cell lies nearest that face.
     */
    private static boolean cellNearestTheTop(Set<Long> cells, double x, double y, double z, double face) {
        double s = HullDistance.SPACING;
        double x0 = Math.floor(x / s) * s;
        double y0 = Math.floor(y / s) * s;
        double z0 = Math.floor(z / s) * s;
        for (int i = 0; i <= 1; i++) {
            for (int j = 0; j <= 1; j++) {
                for (int k = 0; k <= 1; k++) {
                    double ny = y0 + j * s;
                    if (Math.abs(exact(cells, x0 + i * s, ny, z0 + k * s) - (ny - face)) > 1e-12) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Baked over the box {@code [0, SIZE)³} every hull here lives in. */
    private static HullDistance bake(Set<Long> cells) {
        return HullDistance.bake(0, 0, 0, SIZE, SIZE, SIZE, (x, y, z) -> cells.contains(key(x, y, z)), BAND);
    }

    private static void signIs(String region, HullDistance hull, double x, double y, double z, int sign) {
        double read = hull.at(x, y, z, null);
        assertTrue("INV-VSK-17 " + region + ": at (" + x + ", " + y + ", " + z + ") the distance reads " + read
                + ", expected " + (sign < 0 ? "inside" : "outside"), Math.signum(read) == sign);
    }

    /**
     * The oracle: the exact signed distance to the union of {@code cells}, by brute force over the box and a ring
     * of air around it (everything outside the box is air, and the ring is the nearest of it to any point inside).
     */
    private static double exact(Set<Long> cells, double x, double y, double z) {
        double toCells = Double.MAX_VALUE;
        double toAir = Double.MAX_VALUE;
        for (int i = -1; i <= SIZE; i++) {
            for (int j = -1; j <= SIZE; j++) {
                for (int k = -1; k <= SIZE; k++) {
                    double dx = Math.max(0.0D, Math.abs(x - i - 0.5D) - 0.5D);
                    double dy = Math.max(0.0D, Math.abs(y - j - 0.5D) - 0.5D);
                    double dz = Math.max(0.0D, Math.abs(z - k - 0.5D) - 0.5D);
                    double d = dx * dx + dy * dy + dz * dz;
                    if (cells.contains(key(i, j, k))) {
                        toCells = Math.min(toCells, d);
                    } else {
                        toAir = Math.min(toAir, d);
                    }
                }
            }
        }
        return toCells > 0.0D ? Math.sqrt(toCells) : -Math.sqrt(toAir);
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 512) << 20) | ((long) (y + 512) << 10) | (z + 512);
    }
}
