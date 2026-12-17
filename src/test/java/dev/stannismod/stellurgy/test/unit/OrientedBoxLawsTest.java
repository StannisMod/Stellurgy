package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.util.math.AxisAlignedBB;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The law of a turned box as an obstacle (integration-vs INV-VSI-19): a body moved along one axis, or in any
 * direction, stops where
 * it would first overlap the turned box and nowhere before; touching does not stop it; overlapping already
 * does not stop it; turned by a right angle the box is vanilla's.
 *
 * <p>Two oracles, neither of them a second separating-axis test. At a right angle, vanilla's own
 * {@code AxisAlignedBB} of the same bounds. At any angle, a LINEAR PROGRAM: the largest margin {@code t} by
 * which some point lies inside both boxes — inside each of their twelve faces by at least {@code t} — found
 * exactly at a vertex of the twelve constraints, every four of them solved. Positive is an overlap, zero is
 * contact, negative is apart; it knows nothing of axes or projections.</p>
 *
 * <p>Not a sampling oracle: one was tried first and is wrong for this law. A body that meets a turned box
 * at a glancing angle stays in a thin sliver of it however far it then moves, and a grid of points 0.25 past
 * the contact found nothing (measured on the first run: the stop at the exact first contact read as "a
 * quarter block early").</p>
 */
public class OrientedBoxLawsTest {

    /** Cases per sweep: enough that every region below is visited well past its minimum. */
    private static final int CASES = 3000;

    /**
     * How far apart the two answers may be at a right angle: the turned box lets a body rest up to
     * {@link OrientedBox#CONTACT} inside it, where vanilla stops it on the face — twice that, for both faces
     * of a move.
     */
    private static final double RIGHT_ANGLE_TOLERANCE = 2 * OrientedBox.CONTACT;

    /**
     * How deep the two may overlap after a clipped move and still be contact: the {@link OrientedBox#CONTACT}
     * the box allows, with room for the rotation's own rounding at these coordinates.
     */
    private static final double RESTING_DEPTH = 1.0e-6;

    /**
     * How much further than the clip the liveness check moves the body: a thousandth of a block, a thousand
     * times {@link #RESTING_DEPTH}'s scale, so any overlap it makes — a glancing one included — reads
     * positive in the linear program, which is exact.
     */
    private static final double FURTHER = 1.0e-3;

    @RedWitness(verdict = "answers as vanilla", member = "OrientedBox#clip",
            at = "double r = bodyRadius(body, l) + boxRadius(l) - CONTACT;",
            replacedBy = "double r = bodyRadius(body, l) + boxRadius(l) + CONTACT;",
            fails = "INV-VSI-19: turned by right angle", on = "2026-10-21")
    @RedWitness(verdict = "answers as vanilla", member = "OrientedBox#clip",
            at = "if (first < 0.0) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-VSI-19: turned by right angle", on = "2026-10-21")
    @Pins("INV-VSI-19")
    @Regions(of = "INV-VSI-19", value = {"right-angle turn", "touching", "already overlapping",
            "separated for the whole move"})
    @Test
    public void aBoxTurnedByARightAngleAnswersAsVanillasBoxOfTheSameBounds() {
        Random rnd = new Random(0x19L);
        int touching = 0, overlapping = 0, separated = 0, clipped = 0;
        for (int n = 0; n < CASES; n++) {
            double[][] axes = rightAngleTurn(rnd.nextInt(24));
            double[] half = {0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble()};
            OrientedBox turned = new OrientedBox(0, 0, 0, axes, half);
            AxisAlignedBB vanilla = new AxisAlignedBB(turned.minX, turned.minY, turned.minZ,
                    turned.maxX, turned.maxY, turned.maxZ);
            AxisAlignedBB body = randomBody(rnd);
            int axis = rnd.nextInt(3);
            String kind = "random";
            if (n % 4 == 1) {
                body = touchingOnTop(vanilla, body);
                axis = 1;
                kind = "touching";
            } else if (n % 4 == 2) {
                body = body.offset(-centre(body)[0], -centre(body)[1], -centre(body)[2]);
                kind = "overlapping";
            }
            double offset = (rnd.nextDouble() * 2 - 1) * 3;
            if (kind.equals("touching")) {
                offset = -Math.abs(offset);
            } else if (n % 4 == 3) {
                double[] aimed = new double[1];
                body = aimedBody(rnd, axis, aimed);
                offset = aimed[0];
                kind = "aimed";
            }
            double expected = offset(vanilla, body, axis, offset);
            double got = offset(turned, body, axis, offset);
            if (Math.abs(got - expected) > RIGHT_ANGLE_TOLERANCE) {
                fail("INV-VSI-19: turned by right angle " + n % 24 + " the box answered " + got + " where vanilla's"
                        + " box of the same bounds answers " + expected + " (body " + body + ", axis " + axis
                        + ", offset " + offset + ", obstacle " + vanilla + ", case " + kind + ")");
            }
            if (kind.equals("touching")) {
                touching++;
            } else if (vanilla.intersects(body)) {
                overlapping++;
            } else if (expected == offset) {
                separated++;
            } else {
                clipped++;
            }
        }
        assertTrue("the sweep must visit touching faces (" + touching + ")", touching >= CASES / 5);
        assertTrue("the sweep must visit bodies already overlapping (" + overlapping + ")", overlapping >= CASES / 5);
        assertTrue("the sweep must visit moves that never meet (" + separated + ")", separated >= CASES / 20);
        assertTrue("the sweep must visit moves vanilla clips (" + clipped + ")", clipped >= CASES / 20);
    }

    @RedWitness(verdict = "stopped short of any overlap", member = "OrientedBox#separatingAxes",
            at = "double len = Math.sqrt(dot(c, c));",
            replacedBy = "double len = 0;",
            fails = "INV-VSI-19: the body was stopped short of any overlap", on = "2026-10-21")
    @RedWitness(verdict = "must not be stopped by it", member = "OrientedBox#clip",
            at = "if (first < 0.0) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-VSI-19: a body already inside a turned box must not be stopped by it", on = "2026-10-21")
    @Pins("INV-VSI-19")
    @Regions(of = "INV-VSI-19", value = {"any turn", "already overlapping"})
    @Test
    public void aBoxTurnedAnyWayStopsABodyWhereTheyFirstOverlapAndNowhereBefore() {
        Random rnd = new Random(0x1919L);
        int clipped = 0, overlapping = 0, checkedFurther = 0;
        for (int n = 0; n < CASES; n++) {
            double[][] axes = anyTurn(rnd);
            double[] half = {0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble()};
            OrientedBox turned = new OrientedBox(0, 0, 0, axes, half);
            int axis = rnd.nextInt(3);
            AxisAlignedBB body;
            double offset;
            if (n % 2 == 0) {
                double[] aimed = new double[1];
                body = aimedBody(rnd, axis, aimed);
                offset = aimed[0];
            } else {
                body = randomBody(rnd);
                offset = (rnd.nextDouble() * 2 - 1) * 3;
            }
            double got = offset(turned, body, axis, offset);
            boolean startsInside = margin(body, axes, half) > RESTING_DEPTH;
            String at = " (rotation " + java.util.Arrays.deepToString(axes) + ", half " + java.util.Arrays.toString(half)
                    + ", body " + body + ", axis " + axis + ", offset " + offset + ", answered " + got + ")";
            if (startsInside) {
                overlapping++;
                if (got != offset) {
                    fail("INV-VSI-19: a body already inside a turned box must not be stopped by it" + at);
                }
                continue;
            }
            AxisAlignedBB moved = shift(body, axis, got);
            double depth = margin(moved, axes, half);
            if (depth > RESTING_DEPTH) {
                fail("INV-VSI-19: moved by the clip the body lies " + depth + " inside the turned box" + at);
            }
            if (got != offset) {
                clipped++;
                double further = got + Math.signum(offset) * FURTHER;
                if (Math.abs(further) <= Math.abs(offset)) {
                    checkedFurther++;
                    double past = margin(shift(body, axis, further), axes, half);
                    if (past <= 0.0) {
                        fail("INV-VSI-19: the body was stopped short of any overlap: " + FURTHER + " further it"
                                + " is still " + (-past) + " clear" + at);
                    }
                }
            }
        }
        assertTrue("the sweep must clip moves at any turn (" + clipped + ")", clipped >= CASES / 10);
        assertTrue("the sweep must check the stop is not early (" + checkedFurther + ")", checkedFurther >= CASES / 20);
        assertTrue("the sweep must visit bodies already inside (" + overlapping + ")", overlapping >= CASES / 50);
    }

    @RedWitness(member = "OrientedBox#clip", at = "double v = dx * l[0] + dy * l[1] + dz * l[2];",
            replacedBy = "double v = dx * l[0] + dy * l[1];",
            fails = "INV-VSI-19: the body was stopped short of any overlap", on = "2026-10-24")
    @Pins("INV-VSI-19")
    @Regions(of = "INV-VSI-19", value = {"any turn", "any direction", "already overlapping"})
    @Test
    public void aBodyMovedInAnyDirectionStopsWhereItFirstMeetsATurnedBox() {
        Random rnd = new Random(0x1990L);
        int clipped = 0, overlapping = 0, checkedFurther = 0, oblique = 0;
        for (int n = 0; n < CASES; n++) {
            double[][] axes = anyTurn(rnd);
            double[] half = {0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble()};
            OrientedBox turned = new OrientedBox(0, 0, 0, axes, half);
            AxisAlignedBB body = randomBody(rnd);
            double[] u = unitVector(rnd);
            double[] d;
            if (n % 2 == 0) {
                // Put to one side of the box and sent toward it, a little off the line through its centre.
                double[] c = centre(body);
                double away = 2 + rnd.nextDouble();
                body = body.offset(u[0] * away - c[0], u[1] * away - c[1], u[2] * away - c[2]);
                double length = 1 + rnd.nextDouble() * 4;
                double[] off = unitVector(rnd);
                d = new double[]{-u[0] * length + 0.5 * off[0], -u[1] * length + 0.5 * off[1],
                        -u[2] * length + 0.5 * off[2]};
            } else {
                double length = rnd.nextDouble() * 3;
                d = new double[]{u[0] * length, u[1] * length, u[2] * length};
            }
            double t = turned.clip(body, d[0], d[1], d[2]);
            String at = " (rotation " + java.util.Arrays.deepToString(axes) + ", half " + java.util.Arrays.toString(half)
                    + ", body " + body + ", move " + java.util.Arrays.toString(d) + ", answered " + t + ")";
            if (t < 0.0 || t > 1.0) {
                fail("INV-VSI-19: the share of the move travelled must lie between 0 and 1" + at);
            }
            if (margin(body, axes, half) > RESTING_DEPTH) {
                overlapping++;
                if (t != 1.0) {
                    fail("INV-VSI-19: a body already inside a turned box must not be stopped by it" + at);
                }
                continue;
            }
            double depth = margin(body.offset(d[0] * t, d[1] * t, d[2] * t), axes, half);
            if (depth > RESTING_DEPTH) {
                fail("INV-VSI-19: moved by the clip the body lies " + depth + " inside the turned box" + at);
            }
            if (t < 1.0) {
                clipped++;
                int moving = 0;
                for (double k : d) {
                    moving += Math.abs(k) > 1.0e-3 ? 1 : 0;
                }
                oblique += moving >= 2 ? 1 : 0;
                double length = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                double further = t + FURTHER / length;
                if (further <= 1.0) {
                    checkedFurther++;
                    double past = margin(body.offset(d[0] * further, d[1] * further, d[2] * further), axes, half);
                    if (past <= 0.0) {
                        fail("INV-VSI-19: the body was stopped short of any overlap: " + FURTHER + " further it"
                                + " is still " + (-past) + " clear" + at);
                    }
                }
            }
        }
        assertTrue("the sweep must clip moves (" + clipped + ")", clipped >= CASES / 10);
        assertTrue("the sweep must clip moves off every axis (" + oblique + ")", oblique >= CASES / 10);
        assertTrue("the sweep must check the stop is not early (" + checkedFurther + ")", checkedFurther >= CASES / 20);
        assertTrue("the sweep must visit bodies already inside (" + overlapping + ")", overlapping >= CASES / 50);
    }

    /** A direction drawn uniformly over the sphere. */
    /**
     * Two boxes each turned any way overlap — beyond contact — exactly when some point lies inside both by more
     * than the contact allowance: the turned box's own answer against the linear program over their twelve
     * faces. Cases within {@link #RESTING_DEPTH} of contact are left out: there either answer is the rounding of
     * the allowance.
     */
    @RedWitness(member = "OrientedBox#overlaps(OrientedBox)", at = "if (len >= 1.0e-9) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-VSI-19: two turned boxes", on = "2026-10-26")
    @Pins("INV-VSI-19")
    @Regions(of = "INV-VSI-19", value = {"two turned boxes"})
    @Test
    public void twoBoxesTurnedAnyWayOverlapExactlyWhenSomePointIsInsideBoth() {
        Random rnd = new Random(0x1919L);
        int overlapping = 0, apart = 0;
        for (int n = 0; n < CASES; n++) {
            double[][] a = anyTurn(rnd), b = anyTurn(rnd);
            double[] ha = {0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble()};
            double[] hb = {0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble(), 0.1 + rnd.nextDouble()};
            double[] ca = {0, 0, 0};
            double[] cb = {4 * rnd.nextDouble() - 2, 4 * rnd.nextDouble() - 2, 4 * rnd.nextDouble() - 2};
            double m = margin(ca, a, ha, cb, b, hb);
            if (Math.abs(m) < RESTING_DEPTH) {
                continue;
            }
            boolean said = new OrientedBox(ca[0], ca[1], ca[2], a, ha).overlaps(new OrientedBox(cb[0], cb[1], cb[2], b, hb));
            if (said != m > 0) {
                fail("INV-VSI-19: two turned boxes, case " + n + ": overlaps answered " + said + ", the linear"
                        + " program's margin is " + m);
            }
            if (m > 0) {
                overlapping++;
            } else {
                apart++;
            }
        }
        assertTrue("INV-VSI-19: both answers must be visited (" + overlapping + " overlapping, " + apart + " apart)",
                overlapping >= CASES / 10 && apart >= CASES / 10);
    }

    private static double[] unitVector(Random rnd) {
        double z = rnd.nextDouble() * 2 - 1, phi = 2 * Math.PI * rnd.nextDouble(), r = Math.sqrt(1 - z * z);
        return new double[]{r * Math.cos(phi), r * Math.sin(phi), z};
    }

    private static double offset(AxisAlignedBB obstacle, AxisAlignedBB body, int axis, double offset) {
        switch (axis) {
            case 0:
                return obstacle.calculateXOffset(body, offset);
            case 1:
                return obstacle.calculateYOffset(body, offset);
            default:
                return obstacle.calculateZOffset(body, offset);
        }
    }

    private static AxisAlignedBB shift(AxisAlignedBB body, int axis, double by) {
        return body.offset(axis == 0 ? by : 0, axis == 1 ? by : 0, axis == 2 ? by : 0);
    }

    /**
     * A body put to one side of the origin along {@code axis}, within a block of it across, and the offset
     * that moves it toward the origin by up to five blocks — a move that usually meets a box there.
     */
    private static AxisAlignedBB aimedBody(Random rnd, int axis, double[] offsetOut) {
        AxisAlignedBB body = randomBody(rnd);
        double[] c = centre(body);
        double side = rnd.nextBoolean() ? 1 : -1;
        double[] at = {(rnd.nextDouble() * 2 - 1), (rnd.nextDouble() * 2 - 1), (rnd.nextDouble() * 2 - 1)};
        at[axis] = side * (2 + rnd.nextDouble());
        offsetOut[0] = -side * (1 + rnd.nextDouble() * 4);
        return body.offset(at[0] - c[0], at[1] - c[1], at[2] - c[2]);
    }

    private static AxisAlignedBB randomBody(Random rnd) {
        double w = 0.2 + rnd.nextDouble() * 0.6, h = 0.2 + rnd.nextDouble() * 1.8;
        double x = (rnd.nextDouble() * 2 - 1) * 3, y = (rnd.nextDouble() * 2 - 1) * 3, z = (rnd.nextDouble() * 2 - 1) * 3;
        return new AxisAlignedBB(x - w / 2, y, z - w / 2, x + w / 2, y + h, z + w / 2);
    }

    /**
     * A body of {@code body}'s size standing on {@code box}'s top face, centred over it: its bottom IS the
     * face's height, set rather than reached by an offset, whose rounding can leave it a hair inside.
     */
    private static AxisAlignedBB touchingOnTop(AxisAlignedBB box, AxisAlignedBB body) {
        double w = (body.maxX - body.minX) / 2, d = (body.maxZ - body.minZ) / 2, h = body.maxY - body.minY;
        double bx = (box.minX + box.maxX) / 2, bz = (box.minZ + box.maxZ) / 2;
        return new AxisAlignedBB(bx - w, box.maxY, bz - d, bx + w, box.maxY + h, bz + d);
    }

    private static double[] centre(AxisAlignedBB b) {
        return new double[]{(b.minX + b.maxX) / 2, (b.minY + b.maxY) / 2, (b.minZ + b.maxZ) / 2};
    }

    /**
     * The largest {@code t} such that some point lies inside every face of both boxes by at least {@code t}:
     * the body's six faces and the turned box's six (centred at the origin). The maximum of a linear program
     * over (point, t) sits where four of the twelve constraints are tight, so every four are solved and the
     * best feasible answer taken. Positive is an overlap, zero contact, negative apart.
     */
    private static double margin(AxisAlignedBB body, double[][] axes, double[] half) {
        // Each face as n . p + c >= t.
        double[][] n = new double[12][];
        double[] c = new double[12];
        double[] lo = {body.minX, body.minY, body.minZ}, hi = {body.maxX, body.maxY, body.maxZ};
        for (int k = 0; k < 3; k++) {
            double[] e = new double[3];
            e[k] = 1;
            n[2 * k] = e;
            c[2 * k] = -lo[k];
            n[2 * k + 1] = new double[]{-e[0], -e[1], -e[2]};
            c[2 * k + 1] = hi[k];
            n[6 + 2 * k] = new double[]{-axes[k][0], -axes[k][1], -axes[k][2]};
            c[6 + 2 * k] = half[k];
            n[6 + 2 * k + 1] = axes[k].clone();
            c[6 + 2 * k + 1] = half[k];
        }
        return largestMargin(n, c);
    }

    /**
     * {@link #margin} for two turned boxes: box A centred at {@code ca} with rows {@code a} and half extents
     * {@code ha}, and the same for B — each face as {@code n . p + c >= t}.
     */
    private static double margin(double[] ca, double[][] a, double[] ha, double[] cb, double[][] b, double[] hb) {
        double[][] n = new double[12][];
        double[] c = new double[12];
        double[][][] axes = {a, b};
        double[][] centres = {ca, cb};
        double[][] halves = {ha, hb};
        for (int box = 0; box < 2; box++) {
            for (int k = 0; k < 3; k++) {
                double[] u = axes[box][k];
                double along = u[0] * centres[box][0] + u[1] * centres[box][1] + u[2] * centres[box][2];
                n[6 * box + 2 * k] = u.clone();
                c[6 * box + 2 * k] = halves[box][k] - along;
                n[6 * box + 2 * k + 1] = new double[]{-u[0], -u[1], -u[2]};
                c[6 * box + 2 * k + 1] = halves[box][k] + along;
            }
        }
        return largestMargin(n, c);
    }

    /** The largest {@code t} with some point {@code p} meeting every {@code n[j] . p + c[j] >= t}, by vertices. */
    private static double largestMargin(double[][] n, double[] c) {
        double best = Double.NEGATIVE_INFINITY;
        for (int a = 0; a < 12; a++) {
            for (int b = a + 1; b < 12; b++) {
                for (int d = b + 1; d < 12; d++) {
                    for (int e = d + 1; e < 12; e++) {
                        int[] tight = {a, b, d, e};
                        double[][] m = new double[4][5];
                        for (int r = 0; r < 4; r++) {
                            int j = tight[r];
                            m[r] = new double[]{n[j][0], n[j][1], n[j][2], -1, -c[j]};
                        }
                        double[] x = solve(m);
                        if (x == null) {
                            continue;
                        }
                        boolean feasible = true;
                        for (int j = 0; j < 12 && feasible; j++) {
                            feasible = n[j][0] * x[0] + n[j][1] * x[1] + n[j][2] * x[2] + c[j] >= x[3] - 1.0e-12;
                        }
                        if (feasible) {
                            best = Math.max(best, x[3]);
                        }
                    }
                }
            }
        }
        return best;
    }

    /** Gaussian elimination with partial pivoting on an augmented 4x5 system; null when it is singular. */
    private static double[] solve(double[][] m) {
        for (int col = 0; col < 4; col++) {
            int pivot = col;
            for (int r = col + 1; r < 4; r++) {
                if (Math.abs(m[r][col]) > Math.abs(m[pivot][col])) {
                    pivot = r;
                }
            }
            if (Math.abs(m[pivot][col]) < 1.0e-12) {
                return null;
            }
            double[] swap = m[col];
            m[col] = m[pivot];
            m[pivot] = swap;
            for (int r = 0; r < 4; r++) {
                if (r != col) {
                    double f = m[r][col] / m[col][col];
                    for (int k = col; k < 5; k++) {
                        m[r][k] -= f * m[col][k];
                    }
                }
            }
        }
        return new double[]{m[0][4] / m[0][0], m[1][4] / m[1][1], m[2][4] / m[2][2], m[3][4] / m[3][3]};
    }

    /** The {@code k}-th of the 24 rotations that take the axes onto the axes, as rows. */
    private static double[][] rightAngleTurn(int k) {
        int[][] perms = {{0, 1, 2}, {1, 2, 0}, {2, 0, 1}, {0, 2, 1}, {2, 1, 0}, {1, 0, 2}};
        int[] perm = perms[k % 6];
        boolean odd = k % 6 >= 3;
        int signs = k / 6;
        double[] sign = {(signs & 1) == 0 ? 1 : -1, (signs & 2) == 0 ? 1 : -1, 1};
        double det = sign[0] * sign[1] * sign[2] * (odd ? -1 : 1);
        sign[2] *= det; // a rotation, not a reflection
        double[][] rows = new double[3][3];
        for (int i = 0; i < 3; i++) {
            rows[i][perm[i]] = sign[i];
        }
        return rows;
    }

    /** A rotation drawn uniformly, as the rows of its matrix: three orthonormal axes. */
    private static double[][] anyTurn(Random rnd) {
        double u1 = rnd.nextDouble(), u2 = rnd.nextDouble(), u3 = rnd.nextDouble();
        double w = Math.sqrt(1 - u1) * Math.sin(2 * Math.PI * u2), x = Math.sqrt(1 - u1) * Math.cos(2 * Math.PI * u2);
        double y = Math.sqrt(u1) * Math.sin(2 * Math.PI * u3), z = Math.sqrt(u1) * Math.cos(2 * Math.PI * u3);
        return new double[][]{
                {1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y)},
                {2 * (x * y - w * z), 1 - 2 * (x * x + z * z), 2 * (y * z + w * x)},
                {2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y)}};
    }
}
