package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.collision.ContactSolve;
import org.valkyrienskies.mod.common.collision.HullDistance;
import org.valkyrienskies.mod.common.collision.ShipPairCollider;
import org.valkyrienskies.mod.common.collision.TerrainShape;
import org.valkyrienskies.mod.common.collision.WorldPhysicsCollider;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import valkyrienwarfare.api.TransformType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * The LAWS of the shapes the terrain collider meets ({@code valkyrienskies} INV-VSK-17 to INV-VSK-22): a hull's
 * envelope, how near its baked distance is to the true one, which way it says is out, and its surface points; the
 * terrain's distance computed on the spot, and the points its convex edges offer.
 *
 * <p>The subjects are {@link HullDistance} and {@link TerrainShape}. The ORACLE is the experiment's own:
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

    /**
     * INV-VSK-20: a hull's surface points are four on every exposed face of its envelope, at the face's quarter
     * points, and none elsewhere — over a closed shell (whose inner faces meet enclosed air), the same shell opened,
     * and the swept height fields. The expected set is built from the envelope each hull is known to have.
     */
    @Pins("INV-VSK-20")
    @Regions(of = "INV-VSK-20", value = {"exposed face", "face against the envelope", "enclosed air"})
    @RedWitness(verdict = "INV-VSK-20 exposed face", member = "HullDistance#surface",
            at = "for (int quarter = 0; quarter < 4; quarter++) {", replacedBy = "for (int quarter = 0; quarter < 3; quarter++) {",
            fails = "INV-VSK-20 exposed face", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-20 face against the envelope", member = "HullDistance#surface",
            at = "if (neighbour) {", replacedBy = "if (false) {", fails = "INV-VSK-20 face against the envelope",
            on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-20 enclosed air", member = "HullDistance#envelope",
            at = "envelope[c] = solid[c] || !outside[((x + 1) * ey + y + 1) * ez + z + 1];",
            replacedBy = "envelope[c] = solid[c];", fails = "INV-VSK-20 enclosed air", on = "2026-10-23")
    @Test
    public void surfacePointsCoverEveryExposedFaceAndNothingElse() {
        // R11-OK: the point set is HullDistance#surface's decision, asserted in pointsMatch.
        Set<Long> shell = shell(5);
        Set<Long> interior = new HashSet<>();
        for (int x = 1; x < 4; x++) {
            for (int y = 1; y < 4; y++) {
                for (int z = 1; z < 4; z++) {
                    interior.add(key(x, y, z));
                }
            }
        }
        Set<Long> closedEnvelope = new HashSet<>(shell);
        closedEnvelope.addAll(interior);
        int faces = pointsMatch("closed shell", bake(shell), closedEnvelope, interior);

        Set<Long> open = new HashSet<>(shell);
        open.remove(key(2, 4, 2));
        faces += pointsMatch("open shell", bake(open), open, new HashSet<>());
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            faces += pointsMatch("height field " + seed, bake(cells), cells, new HashSet<>());
        }
        assertTrue("arrival: exposed faces judged " + faces, faces >= HULLS * SIZE * SIZE);
    }

    /**
     * Checks a hull's surface points against the faces of {@code envelope} that face out of it: every expected point
     * present, and no other — an extra point named by what lies across its face, a block of
     * the hull or enclosed air ({@code enclosed}, which the envelope contains). Answers how many faces were expected.
     */
    private static int pointsMatch(String hull, HullDistance subject, Set<Long> envelope, Set<Long> enclosed) {
        Set<String> expected = new HashSet<>();
        int faces = 0;
        for (long cell : envelope) {
            int cx = cellX(cell);
            int cy = cellY(cell);
            int cz = cellZ(cell);
            for (int face = 0; face < 6; face++) {
                int[] n = normalOf(face);
                if (envelope.contains(key(cx + n[0], cy + n[1], cz + n[2]))) {
                    continue;
                }
                faces++;
                for (double u : new double[]{0.25D, 0.75D}) {
                    for (double v : new double[]{0.25D, 0.75D}) {
                        expected.add(onFace(cx, cy, cz, n, u, v));
                    }
                }
            }
        }
        Set<String> actual = new HashSet<>();
        for (HullDistance.SurfacePoint p : subject.surfacePoints()) {
            actual.add(point(p.x(), p.y(), p.z()));
        }
        for (String e : expected) {
            assertTrue("INV-VSK-20 exposed face: the " + hull + " has no surface point at " + e, actual.contains(e));
        }
        // An extra point is named by what lies across its face: a block of the hull first, then enclosed air.
        for (boolean acrossEnclosedAir : new boolean[]{false, true}) {
            for (HullDistance.SurfacePoint p : subject.surfacePoints()) {
                String at = point(p.x(), p.y(), p.z());
                if (expected.contains(at)) {
                    continue;
                }
                int[] n = normalOf(p.index() / 4);
                boolean enclosedAcross = enclosed.contains(key(p.cellX() + n[0], p.cellY() + n[1], p.cellZ() + n[2]));
                if (enclosedAcross != acrossEnclosedAir) {
                    continue;
                }
                assertTrue("INV-VSK-20 " + (acrossEnclosedAir ? "enclosed air" : "face against the envelope")
                        + ": the " + hull + " has a surface point at " + at
                        + " on a face that does not face out of its envelope", false);
            }
        }
        return faces;
    }

    private static int cellX(long k) {
        return (int) (k >> 20) - 512;
    }

    private static int cellY(long k) {
        return (int) ((k >> 10) & 1023) - 512;
    }

    private static int cellZ(long k) {
        return (int) (k & 1023) - 512;
    }

    /** The normal of face {@code face}, numbered as {@code ContactSolve#face} numbers them: −x, +x, −y, +y, −z, +z. */
    private static int[] normalOf(int face) {
        int[] n = new int[3];
        n[face / 2] = face % 2 == 1 ? 1 : -1;
        return n;
    }

    /** The point on the face of cell {@code (x, y, z)} with outward normal {@code n}, at {@code (u, v)} across it. */
    private static String onFace(int x, int y, int z, int[] n, double u, double v) {
        int axis = n[0] != 0 ? 0 : n[1] != 0 ? 1 : 2;
        double[] p = {x, y, z};
        int first = axis == 0 ? 1 : 0;
        int second = axis == 2 ? 1 : 2;
        p[axis] += n[axis] > 0 ? 1.0D : 0.0D;
        p[first] += u;
        p[second] += v;
        return point(p[0], p[1], p[2]);
    }

    private static String point(double x, double y, double z) {
        return x + "," + y + "," + z;
    }

    /**
     * INV-VSK-21: terrain's distance is the exact signed distance to the union of its solid blocks within the reach
     * asked, with its gradient the way out, and the reach with its sign past it — swept over random block fields,
     * judged by a brute-force oracle over every block of the field (everything outside the field is open).
     */
    @Pins("INV-VSK-21")
    @Regions(of = "INV-VSK-21", value = {"in air", "in a block", "past the reach"})
    @RedWitness(verdict = "INV-VSK-21 in air", member = "TerrainShape#distance",
            at = "double sign = inside ? -1.0D : 1.0D;", replacedBy = "double sign = -1.0D;",
            fails = "INV-VSK-21 in air", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-21 in a block", member = "TerrainShape#distance",
            at = "return inside ? -distance : distance;", replacedBy = "return distance;",
            fails = "INV-VSK-21 in a block", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-21 past the reach", member = "TerrainShape#distance",
            at = "double best = reach * reach;", replacedBy = "double best = Double.MAX_VALUE;",
            fails = "INV-VSK-21 past the reach", on = "2026-10-23")
    @Test
    public void theTerrainDistanceIsExactWithinItsReach() {
        int inAir = 0;
        int inBlock = 0;
        int past = 0;
        for (int seed = 0; seed < HULLS; seed++) {
            Random random = new Random(2_000_000L + seed);
            Set<Long> blocks = new HashSet<>();
            double density = 0.1D + 0.6D * random.nextDouble();
            for (int x = 0; x < SIZE; x++) {
                for (int y = 0; y < SIZE; y++) {
                    for (int z = 0; z < SIZE; z++) {
                        if (random.nextDouble() < density) {
                            blocks.add(key(x, y, z));
                        }
                    }
                }
            }
            TerrainShape.Solid solid = (x, y, z) -> blocks.contains(key(x, y, z));
            for (int p = 0; p < POINTS; p++) {
                // Over the field grown by twice the reach, so points past the reach are drawn as well as near ones.
                double x = -2 * REACH + random.nextDouble() * (SIZE + 4 * REACH);
                double y = -2 * REACH + random.nextDouble() * (SIZE + 4 * REACH);
                double z = -2 * REACH + random.nextDouble() * (SIZE + 4 * REACH);
                double truth = exact(blocks, x, y, z);
                Vector3d gradient = new Vector3d();
                double read = TerrainShape.distance(solid, x, y, z, REACH, gradient);
                if (Math.abs(truth) > REACH) {
                    past++;
                    assertTrue("INV-VSK-21 past the reach: field " + seed + " at (" + x + ", " + y + ", " + z
                                    + ") is " + truth + " from its blocks and reads " + read,
                            Math.abs(read - Math.signum(truth) * REACH) <= EXACT);
                    continue;
                }
                String region = truth < 0.0D ? "in a block" : "in air";
                if (truth < 0.0D) {
                    inBlock++;
                } else {
                    inAir++;
                }
                assertTrue("INV-VSK-21 " + region + ": field " + seed + " at (" + x + ", " + y + ", " + z + ") is "
                        + truth + " from its blocks and reads " + read, Math.abs(read - truth) <= EXACT);
                // The way out: a short step along the gradient moves the oracle's distance up by that step.
                if (Math.abs(truth) > 2.0D * STEP) {
                    double after = exact(blocks, x + STEP * gradient.x, y + STEP * gradient.y, z + STEP * gradient.z);
                    assertTrue("INV-VSK-21 " + region + ": field " + seed + " at (" + x + ", " + y + ", " + z
                            + ") the gradient " + gradient + " is not the way out (" + truth + " then " + after + ")",
                            Math.abs(after - truth - STEP) <= 0.01D * STEP && Math.abs(gradient.length() - 1.0D) <= EXACT);
                }
            }
        }
        // Arrival: a fifth of the draw falls in the field's box, about half of that in a block; a twenty-fifth of the
        // points each way is a floor that a draw reaching one region by chance alone would not pass.
        assertTrue("arrival: in air " + inAir, inAir >= HULLS * POINTS / 25);
        assertTrue("arrival: in a block " + inBlock, inBlock >= HULLS * POINTS / 25);
        assertTrue("arrival: past the reach " + past, past >= HULLS * POINTS / 25);
    }

    /** A constant: the reach terrain is asked to, blocks — an experiment input, below the field's half-width. */
    private static final double REACH = 1.5D;

    /** A constant: doubles throughout the terrain distance, so a few ulps of the largest distance asked. */
    private static final double EXACT = 1e-12;

    /**
     * A constant: the step the gradient is judged over, blocks — short against the distances judged, so a straight
     * line from the point stays nearest the same feature of the oracle's union.
     */
    private static final double STEP = 1e-7;

    /**
     * INV-VSK-22: a solid block offers points at the quarter points of every convex edge and none other — alone in
     * the air (all twelve edges), against a wall (the four edges on the wall's face give none), in the middle of a
     * one-layer floor (none), and with a block across one edge's corner (that edge gives none).
     */
    @Pins("INV-VSK-22")
    @Regions(of = "INV-VSK-22", value = {"convex edge", "edge into a wall", "edge on a flat floor", "inner corner"})
    @RedWitness(verdict = "INV-VSK-22 convex edge", member = "TerrainShape#forEachConvexEdgePoint",
            at = "p[along] += quarter == 0 ? 0.25D : 0.75D;", replacedBy = "p[along] += 0.5D;",
            fails = "INV-VSK-22 convex edge", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-22 edge into a wall", member = "TerrainShape#forEachConvexEdgePoint",
            at = "if (solid.solid(x + da[0], y + da[1], z + da[2])", replacedBy = "if (false",
            fails = "INV-VSK-22 edge into a wall", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-22 inner corner", member = "TerrainShape#forEachConvexEdgePoint",
            at = "|| solid.solid(x + da[0] + db[0], y + da[1] + db[1], z + da[2] + db[2])) {", replacedBy = ") {",
            fails = "INV-VSK-22 inner corner", on = "2026-10-23")
    @Test
    public void convexEdgesAndOnlyThoseOfferPoints() {
        // R11-OK: the offered points are TerrainShape#forEachConvexEdgePoint's decision, asserted in edgesAre.
        Set<Long> alone = new HashSet<>();
        alone.add(key(0, 0, 0));
        edgesAre("convex edge", alone, cubeEdgePoints(edge -> true));

        // A wall block against +x: every edge with an end on the +x face gives none.
        Set<Long> wall = new HashSet<>(alone);
        wall.add(key(1, 0, 0));
        edgesAre("edge into a wall", wall, cubeEdgePoints(edge -> edge[0] != 1));

        // The middle of a 3 × 3 one-layer floor: each edge has a face against a neighbour.
        Set<Long> floor = new HashSet<>();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                floor.add(key(x, 0, z));
            }
        }
        edgesAre("edge on a flat floor", floor, new HashSet<>());

        // A block across the corner of the (+x, +y) edge, both faces of that edge open.
        Set<Long> corner = new HashSet<>(alone);
        corner.add(key(1, 1, 0));
        edgesAre("inner corner", corner, cubeEdgePoints(edge -> !(edge[0] == 1 && edge[1] == 1)));
    }

    /**
     * The quarter points of the edges of the unit cube at the origin that {@code keep} accepts; an edge is given as
     * its fixed coordinates, {@code -1} on the axis it runs along.
     */
    private static Set<String> cubeEdgePoints(java.util.function.Predicate<int[]> keep) {
        Set<String> points = new HashSet<>();
        for (int along = 0; along < 3; along++) {
            for (int a = 0; a <= 1; a++) {
                for (int b = 0; b <= 1; b++) {
                    int[] edge = new int[3];
                    edge[along] = -1;
                    edge[(along + 1) % 3] = a;
                    edge[(along + 2) % 3] = b;
                    if (!keep.test(edge)) {
                        continue;
                    }
                    for (double q : new double[]{0.25D, 0.75D}) {
                        double[] p = {edge[0], edge[1], edge[2]};
                        p[along] = q;
                        points.add(point(p[0], p[1], p[2]));
                    }
                }
            }
        }
        return points;
    }

    private static void edgesAre(String region, Set<Long> blocks, Set<String> expected) {
        Set<String> offered = new HashSet<>();
        TerrainShape.forEachConvexEdgePoint((x, y, z) -> blocks.contains(key(x, y, z)), 0, 0, 0,
                (x, y, z, index) -> offered.add(point(x, y, z)));
        assertTrue("INV-VSK-22 " + region + ": the block at the origin offers " + offered + ", expected " + expected,
                offered.equals(expected));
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

    // ---- two hulls ----------------------------------------------------------------------------------------------

    /** A constant: how far one hull is sunk into another, blocks — less than a quarter block, so no side point sinks. */
    private static final double SINK = 0.1D;

    /** A constant: the gap between two hulls held apart, blocks. */
    private static final double GAP = 0.1D;

    /** A constant: how close a contact's axis and depth must come to the construction's — the rounding of a few
     *  transforms of world coordinates near a hundred blocks, each exact to a part in 1e16. */
    private static final double TURNED_ROUNDING = 1.0e-9D;

    /** A constant: by construction, the slab's top points under the cube's edge and inside it — x = 0.25, |z| < 1. */
    private static final int UNDER_THE_EDGE = 4;

    /** A constant: by construction, the points of a 3 × 3 face — nine cells, four each. */
    private static final int FACE_POINTS = 36;

    /** A constant: by construction, a 3 × 3 face's points at least a grid spacing inside the other slab's sides, both ways. */
    private static final int WELL_INSIDE_BOTH_WAYS = 2 * 16;

    /** A constant: the steps of the resting stretch that touch — every second one of ten. */
    private static final int TOUCHING_STEPS = 5;

    /** A constant: how exactly an arrangement's own position is checked — a few double operations near a block. */
    private static final double PLACED_ROUNDING = 1.0e-12D;

    /** A solid box hull of {@code nx × ny × nz} blocks, from the subspace origin, baked with production's band. */
    private static HullDistance box(int nx, int ny, int nz) {
        return HullDistance.bake(0, 0, 0, nx, ny, nz, (x, y, z) -> true, WorldPhysicsCollider.HULL_BAND);
    }

    /** A pose putting the box's middle {@code (nx/2, ny/2, nz/2)} — its centre of mass — at {@code at}, turned by {@code q}. */
    private static ShipTransform pose(Vector3d at, Quaterniond q, int nx, int ny, int nz) {
        return new ShipTransform(at.x, at.y, at.z, q, new Vector3d(nx / 2.0D, ny / 2.0D, nz / 2.0D));
    }

    /**
     * INV-VSK-27: two hulls meet at each one's surface points inside the other, along the other's way out turned into
     * the world, as deep as each point lies.
     *
     * <p>In this order, so the inversion of each verdict reddens that verdict first. APART: two 3 × 1 × 3 slabs a
     * {@link #GAP} apart, turned, so each one's world box takes in points of the other outside its hull — none.
     * EDGE ON FACE: a 2 × 2 × 2 cube turned 45° to stand on an edge sunk {@link #SINK} into a slab's top — none of the
     * cube's own points sink (the nearest lie a quarter block up its faces, 0.18 above the edge), and by construction
     * four of the slab's top points lie under the edge, inside the cube: only a collider asking both hulls meets it,
     * and those contacts push the slab's points out of the cube. FACE ON FACE: a slab sunk {@link #SINK} into another's
     * top — by construction the upper one's 36 underside points lie inside the lower one, against its top's normal,
     * and the lower one's 36 top points inside the upper one, against the upper one's underside's normal; no side
     * point lies in either. TURNED: the same pair, both turned by one rotation and carried far from the origin: the
     * same contacts, their axes turned with them.</p>
     *
     * <p>The oracle is the construction; the distances come from production's bake. INV-VSK-18 makes a distance exact
     * where its grid cell lies nearest one face — every point at least a grid spacing inside the other hull's sides,
     * judged exactly (16 each way) — and bounds the rest by half a cell's diagonal, which is what they are judged
     * by.</p>
     */
    @Pins("INV-VSK-27")
    @Regions(of = "INV-VSK-27", value = {"face on face", "edge on face", "turned", "apart"})
    @RedWitness(verdict = "INV-VSK-27 face on face", member = "ShipPairCollider#pointsOfIn",
            at = "axis, -d);", replacedBy = "axis, -d * 0.5D);", fails = "INV-VSK-27 face on face",
            on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-27 edge on face", member = "ShipPairCollider#findContacts",
            at = "pointsOfIn(second, secondPose, first, firstPose, SECOND_IN_FIRST, previous, secondInFirst);",
            replacedBy = "", fails = "INV-VSK-27 edge on face", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-27 turned", member = "ShipPairCollider#pointsOfIn",
            at = "otherPose.transformDirection(axis, TransformType.SUBSPACE_TO_GLOBAL);", replacedBy = "",
            fails = "INV-VSK-27 turned", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-27 apart", member = "ShipPairCollider#pointsOfIn",
            at = "if (!(d < 0.0D) || gradient.lengthSquared() == 0.0D) {",
            replacedBy = "if (gradient.lengthSquared() == 0.0D) {", fails = "INV-VSK-27 apart", on = "2026-10-23")
    @Test
    public void twoHullsMeetAtEachOnesPointsInTheOther() {
        HullDistance slab = box(3, 1, 3);
        Quaterniond level = new Quaterniond();
        Quaterniond turn = new Quaterniond().rotationAxis(Math.toRadians(30.0D), 1.0D / Math.sqrt(2.0D),
                1.0D / Math.sqrt(2.0D), 0.0D);
        Vector3d far = new Vector3d(100.0D, 64.0D, -50.0D);

        // Apart: the turned pair, so each one's world box takes in points of the other that lie outside its hull.
        ContactSolve.StepContacts upper = new ContactSolve.StepContacts();
        ContactSolve.StepContacts lower = new ContactSolve.StepContacts();
        ShipPairCollider.findContacts(slab, pose(turn.transform(new Vector3d(0, 1.0D + GAP, 0)).add(far), turn, 3, 1, 3),
                slab, pose(new Vector3d(far), turn, 3, 1, 3), new HashMap<>(), upper, lower);
        assertTrue("INV-VSK-27 apart: two slabs " + GAP + " apart must make no contact; they made "
                + upper.contacts().size() + " and " + lower.contacts().size(), upper.contacts().isEmpty()
                && lower.contacts().isEmpty());

        // Edge on face: the cube's lowest edge (subspace x = y = 0) turned to stand under its centre.
        HullDistance cube = box(2, 2, 2);
        ShipTransform floor = pose(new Vector3d(), level, 3, 1, 3);
        ShipTransform onEdge = pose(new Vector3d(0.25D, 0.5D + Math.sqrt(2.0D) - SINK, 0.0D),
                new Quaterniond().rotationZ(Math.toRadians(45.0D)), 2, 2, 2);
        Vector3d lowest = new Vector3d(0, 0, 1);
        onEdge.transformPosition(lowest, TransformType.SUBSPACE_TO_GLOBAL);
        requireArranged("edge on face: the cube's lowest edge must stand " + SINK + " into the slab's top at x = 0.25 ("
                + lowest + ")", Math.abs(lowest.x - 0.25D) < PLACED_ROUNDING
                && Math.abs(lowest.y - (0.5D - SINK)) < PLACED_ROUNDING);
        ContactSolve.StepContacts cubeInSlab = new ContactSolve.StepContacts();
        ContactSolve.StepContacts slabInCube = new ContactSolve.StepContacts();
        ShipPairCollider.findContacts(cube, onEdge, slab, floor, new HashMap<>(), cubeInSlab, slabInCube);
        java.util.List<ContactSolve.Contact> fromSlab = slabInCube.contacts();
        boolean intoTheCube = true;
        for (ContactSolve.Contact c : fromSlab) {
            intoTheCube &= c.axis().y > 0 && c.depth() > 0;
        }
        assertTrue("INV-VSK-27 edge on face: none of the cube's points sink (" + cubeInSlab.contacts().size() + "), and the"
                        + " four slab points under its edge must each push out of the cube (" + fromSlab.size()
                        + " contacts, each up and sunk: " + intoTheCube + ")",
                cubeInSlab.contacts().isEmpty() && fromSlab.size() == UNDER_THE_EDGE && intoTheCube);

        facesMeet("face on face", slab, new Vector3d(), level);
        facesMeet("turned", slab, far, turn);
    }

    /**
     * {@link #twoHullsMeetAtEachOnesPointsInTheOther}'s face-on-face pair, turned by {@code q} and carried to
     * {@code at}: the upper slab's 36 underside points in the lower one, the lower one's 36 top points in the upper one,
     * each along its own turned axis and sunk {@link #SINK}.
     */
    private static void facesMeet(String region, HullDistance slab, Vector3d at, Quaterniond q) {
        Vector3d upperAt = q.transform(new Vector3d(0, 1.0D - SINK, 0)).add(at);
        ShipTransform upperPose = pose(upperAt, q, 3, 1, 3);
        ShipTransform lowerPose = pose(new Vector3d(at), q, 3, 1, 3);
        ContactSolve.StepContacts upper = new ContactSolve.StepContacts();
        ContactSolve.StepContacts lower = new ContactSolve.StepContacts();
        ShipPairCollider.findContacts(slab, upperPose, slab, lowerPose, new HashMap<>(), upper, lower);
        String verdict = "turned".equals(region) ? "INV-VSK-27 turned" : "INV-VSK-27 face on face";
        assertTrue(verdict + ": the upper slab's 36 underside points must meet the lower slab and its 36 top points"
                + " the upper one; they made " + upper.contacts().size() + " and " + lower.contacts().size(),
                upper.contacts().size() == FACE_POINTS && lower.contacts().size() == FACE_POINTS);
        int exact = judgeFace(verdict, "an underside point", upper.contacts(), upperAt, lowerPose,
                q.transform(new Vector3d(0, -1, 0)));
        exact += judgeFace(verdict, "a top point", lower.contacts(), at, upperPose, q.transform(new Vector3d(0, 1, 0)));
        // By construction: of each face's 36 points, the 16 at least a grid spacing inside the other slab's sides.
        requireArranged(region + ": 16 points each way must lie a grid spacing inside the other slab's sides (" + exact
                + ")", exact == WELL_INSIDE_BOTH_WAYS);
    }

    /**
     * Judges one way of a face-on-face pair: every contact pushes along {@code into} (its axis within the angle and its
     * depth within the bound INV-VSK-18 gives the distance between nodes), and where its point lies at least a grid
     * spacing inside every side of the other hull — so its grid cell lies nearest that hull's face — exactly so, at
     * exactly {@link #SINK}. Answers how many it judged exactly.
     */
    private static int judgeFace(String verdict, String what, List<ContactSolve.Contact> contacts, Vector3d ownCentre,
                                 ShipTransform otherPose, Vector3d into) {
        int exact = 0;
        for (ContactSolve.Contact c : contacts) {
            Vector3d inOther = c.inBody().add(ownCentre);
            otherPose.transformPosition(inOther, TransformType.GLOBAL_TO_SUBSPACE);
            boolean wellInside = inOther.x >= HullDistance.SPACING && inOther.x <= 3.0D - HullDistance.SPACING
                    && inOther.z >= HullDistance.SPACING && inOther.z <= 3.0D - HullDistance.SPACING;
            if (wellInside) {
                exact++;
                assertTrue(verdict + ": " + what + " well inside the other slab must push along " + into + ", " + SINK
                                + " deep; it pushes along " + c.axis() + ", " + c.depth() + " deep",
                        c.axis().distance(into) <= TURNED_ROUNDING && Math.abs(c.depth() - SINK) <= TURNED_ROUNDING);
            } else {
                assertTrue(verdict + ": " + what + " near the other slab's side must still push into it, along " + into
                                + " within the grid's bound, no deeper than " + (SINK + BETWEEN) + "; it pushes along "
                                + c.axis() + ", " + c.depth() + " deep",
                        c.axis().dot(into) > 0 && c.depth() > 0 && c.depth() <= SINK + BETWEEN);
            }
        }
        return exact;
    }

    /**
     * INV-VSK-29: two ships meet once per encounter, on its first step with a touch.
     *
     * <p>Two 3 × 1 × 3 slabs, one above the other, through the steps a physics loop takes ({@link
     * ShipPairCollider#beginStep}, each encounter's search, {@link ShipPairCollider#endStep}) and the game thread's
     * drain. The upper one is moved between steps: far ({@code 3} blocks up, beyond the boxes' block of reach), NEAR
     * BUT APART (half a block over the lower one's top: an encounter, no touch), FIRST TOUCH (sunk {@link #SINK}: one
     * meeting, naming the lesser identity first), RESTING (sunk and lifted off by {@link #GAP} in turn for ten steps:
     * the touch comes and goes inside one encounter — no meeting), PARTED AND BACK (far, then sunk again: one meeting),
     * SWITCHED OFF (far, then sunk with collision switched off: none — and switched back on while still touching: one,
     * which shows it was the switch).</p>
     */
    @Pins("INV-VSK-29")
    @Regions(of = "INV-VSK-29", value = {"first touch", "resting", "parted and back", "near but apart", "switched off"})
    @RedWitness(verdict = "INV-VSK-29 first touch", member = "ShipPairCollider#endStep",
            at = "meetings.add(new UUID[]{e.pair.first, e.pair.second});", replacedBy = "",
            fails = "INV-VSK-29 first touch", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 resting", member = "ShipPairCollider#endStep",
            at = "if (!e.met && !e.previous.isEmpty()) {", replacedBy = "if (!e.previous.isEmpty()) {",
            fails = "INV-VSK-29 resting", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 near but apart", member = "ShipPairCollider#endStep",
            at = "if (!e.met && !e.previous.isEmpty()) {", replacedBy = "if (!e.met) {",
            fails = "INV-VSK-29 near but apart", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 parted and back", member = "ShipPairCollider#beginStep",
            at = "encounters.clear();", replacedBy = "", fails = "INV-VSK-29 parted and back", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 switched off", member = "ShipPairCollider#beginStep", at = "if (collide) {",
            replacedBy = "if (true) {", fails = "INV-VSK-29 switched off", on = "2026-10-23")
    @Test
    public void twoShipsMeetOncePerEncounter() {
        HullDistance slab = box(3, 1, 3);
        UUID lesser = new UUID(0L, 1L);
        UUID greater = new UUID(0L, 2L);
        ShipPairCollider pairs = new ShipPairCollider();
        Encounters run = new Encounters(pairs, slab, Arrays.asList(greater, lesser));

        run.step(3.0D, true);
        requireArranged("far: three blocks up the pair is no encounter (" + run.encounters + ")", run.encounters == 0);
        List<UUID[]> met = run.step(0.5D, true);
        requireArranged("near but apart: half a block over the top the pair is an encounter (" + run.encounters + ")",
                run.encounters == 1);
        assertTrue("INV-VSK-29 near but apart: boxes near, hulls apart: no meeting; there were " + met.size(),
                met.isEmpty());
        met = run.step(-SINK, true);
        assertTrue("INV-VSK-29 first touch: the first touch of the encounter must be one meeting naming " + lesser
                        + " then " + greater + "; there were " + met.size() + (met.isEmpty() ? "" : ": "
                        + met.get(0)[0] + ", " + met.get(0)[1]),
                met.size() == 1 && lesser.equals(met.get(0)[0]) && greater.equals(met.get(0)[1]));
        int again = 0;
        int touching = 0;
        for (int s = 0; s < 10; s++) {
            boolean sunk = s % 2 == 1;
            again += run.step(sunk ? -SINK : GAP, true).size();
            touching += sunk && run.touched ? 1 : 0;
        }
        requireArranged("resting: the touch must have come and gone, five touching steps (" + touching + ")",
                touching == TOUCHING_STEPS);
        assertTrue("INV-VSK-29 resting: a touch coming and going in one encounter is no further meeting; there were "
                + again, again == 0);
        run.step(3.0D, true);
        met = run.step(-SINK, true);
        assertTrue("INV-VSK-29 parted and back: parted and touching again, the pair meets again, once; it met "
                + met.size() + " times", met.size() == 1);
        run.step(3.0D, true);
        int off = 0;
        for (int s = 0; s < 3; s++) {
            off += run.step(-SINK, false).size();
        }
        assertTrue("INV-VSK-29 switched off: with ship collision off nothing meets; there were " + off + " meetings",
                off == 0);
        met = run.step(-SINK, true);
        requireArranged("switched off: switched back on, still touching, the pair must meet (" + met.size() + ")",
                met.size() == 1);
    }

    /** The steps of {@link #twoShipsMeetOncePerEncounter}: a lower slab at the origin and an upper one moved between steps. */
    private static final class Encounters {
        private final ShipPairCollider pairs;
        private final List<HullDistance> hulls;
        private final List<UUID> ids;
        int encounters;
        boolean touched;

        Encounters(ShipPairCollider pairs, HullDistance slab, List<UUID> ids) {
            this.pairs = pairs;
            this.hulls = Arrays.asList(slab, slab);
            this.ids = ids;
        }

        /** One step with the upper slab's underside {@code over} above the lower one's top; the meetings it made. */
        List<UUID[]> step(double over, boolean collide) {
            Quaterniond level = new Quaterniond();
            List<ShipTransform> poses = Arrays.asList(pose(new Vector3d(0, 1.0D + over, 0), level, 3, 1, 3),
                    pose(new Vector3d(), level, 3, 1, 3));
            List<ShipPairCollider.Encounter> found = pairs.beginStep(ids, hulls, poses, collide);
            encounters = found.size();
            touched = false;
            for (ShipPairCollider.Encounter e : found) {
                e.search();
                touched |= !e.firstInSecond().isEmpty() || !e.secondInFirst().isEmpty();
            }
            pairs.endStep();
            List<UUID[]> met = new ArrayList<>();
            pairs.drainMeetings((a, b) -> met.add(new UUID[]{a, b}));
            return met;
        }
    }
}
