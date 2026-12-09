package dev.stannismod.stellurgy.util;

import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * A box turned by any rotation, standing where vanilla expects an axis-aligned obstacle: its own
 * {@link #calculateXOffset}, {@link #calculateYOffset}, {@link #calculateZOffset} and {@link #intersects}
 * answer for the TURNED box, so vanilla's {@code Entity.move} — its axis order, its step up, its ground
 * contact — collides an axis-aligned body against it unchanged; {@link #clip} answers the same for a move in
 * any direction, and {@link #overlaps} whether another turned box overlaps it. Its own min/max fields are the
 * turned box's bounds, for the callers that only ask where it roughly is.
 *
 * <p>The offsets are a swept separating-axis test over the fifteen axes of two boxes, with vanilla's rule
 * for contact: two boxes that only touch do not overlap, a body moving into a box it touches is stopped
 * where it stands, and a body that already overlaps a box is not stopped by it (vanilla's
 * {@code AxisAlignedBB.calculateYOffset} returns the offset unchanged for a box that overlaps on every axis).
 * Overlaps under {@link #CONTACT} are taken as touching, so the turned box's own rounding never reads as a
 * wall; a body clipped against it rests up to that far inside.</p>
 */
public final class OrientedBox extends AxisAlignedBB {

    /** How deep an overlap may be and still be read as two faces touching, in blocks. */
    public static final double CONTACT = 1.0e-7;

    private final double cx, cy, cz;
    /** The box's own axes, unit and orthogonal: {@code axes[i]} is axis i's direction. */
    private final double[][] axes;
    /** Half the box's extent along each of its own axes. */
    private final double[] half;

    /**
     * The box centred at {@code (cx, cy, cz)} whose i-th edge runs along unit {@code axes[i]} for
     * {@code 2 * half[i]}; the three axes must be orthogonal.
     */
    public OrientedBox(double cx, double cy, double cz, double[][] axes, double[] half) {
        super(cx - reach(axes, half, 0), cy - reach(axes, half, 1), cz - reach(axes, half, 2),
                cx + reach(axes, half, 0), cy + reach(axes, half, 1), cz + reach(axes, half, 2));
        this.cx = cx;
        this.cy = cy;
        this.cz = cz;
        this.axes = new double[][]{axes[0].clone(), axes[1].clone(), axes[2].clone()};
        this.half = half.clone();
    }

    private static double reach(double[][] axes, double[] half, int k) {
        return Math.abs(axes[0][k]) * half[0] + Math.abs(axes[1][k]) * half[1] + Math.abs(axes[2][k]) * half[2];
    }

    @Override
    public double calculateXOffset(AxisAlignedBB body, double offset) {
        return offset * clip(body, offset, 0.0, 0.0);
    }

    @Override
    public double calculateYOffset(AxisAlignedBB body, double offset) {
        return offset * clip(body, 0.0, offset, 0.0);
    }

    @Override
    public double calculateZOffset(AxisAlignedBB body, double offset) {
        return offset * clip(body, 0.0, 0.0, offset);
    }

    @Override
    public boolean intersects(AxisAlignedBB other) {
        return overlaps(other, 0, 0.0);
    }

    @Override
    public boolean intersects(double x1, double y1, double z1, double x2, double y2, double z2) {
        return intersects(new AxisAlignedBB(x1, y1, z1, x2, y2, z2));
    }

    /** Whether {@code other}, a box turned its own way, overlaps this one beyond contact. */
    public boolean overlaps(OrientedBox other) {
        List<double[]> candidates = new ArrayList<>(15);
        candidates.addAll(Arrays.asList(axes));
        candidates.addAll(Arrays.asList(other.axes));
        for (double[] u : axes) {
            for (double[] w : other.axes) {
                double[] c = {u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]};
                double len = Math.sqrt(dot(c, c));
                if (len >= 1.0e-9) {
                    candidates.add(new double[]{c[0] / len, c[1] / len, c[2] / len});
                }
            }
        }
        for (double[] l : candidates) {
            double s = (other.cx - cx) * l[0] + (other.cy - cy) * l[1] + (other.cz - cz) * l[2];
            if (Math.abs(s) >= boxRadius(l) + other.boxRadius(l) - CONTACT) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code body}, moved {@code t} along world axis {@code axis}, overlaps this box beyond contact. */
    private boolean overlaps(AxisAlignedBB body, int axis, double t) {
        double[] shift = new double[3];
        shift[axis] = t;
        for (double[] l : separatingAxes()) {
            if (l == null) {
                continue;
            }
            double s = gap(body, l, shift);
            double r = bodyRadius(body, l) + boxRadius(l) - CONTACT;
            if (Math.abs(s) >= r) {
                return false;
            }
        }
        return true;
    }

    /**
     * The fraction, from 0 to 1, of the displacement {@code (dx, dy, dz)} that {@code body} may travel in a
     * straight line before it meets this box; 1 when it never meets it within the move, and 1 when it already
     * overlaps it, by vanilla's rule.
     */
    public double clip(AxisAlignedBB body, double dx, double dy, double dz) {
        if (dx == 0.0 && dy == 0.0 && dz == 0.0) {
            return 1.0;
        }
        double first = Double.NEGATIVE_INFINITY;
        double last = Double.POSITIVE_INFINITY;
        double[] none = new double[3];
        for (double[] l : separatingAxes()) {
            if (l == null) {
                continue;
            }
            double s0 = gap(body, l, none);
            double r = bodyRadius(body, l) + boxRadius(l) - CONTACT;
            // The body moves by t * (dx, dy, dz); its gap along l shrinks by t times the move's share of l.
            double v = dx * l[0] + dy * l[1] + dz * l[2];
            if (Math.abs(v) < 1.0e-15) {
                if (Math.abs(s0) >= r) {
                    return 1.0; // separated along l for the whole move: never meets
                }
                continue; // overlapping along l for the whole move: l says nothing about when
            }
            double a = (s0 - r) / v;
            double b = (s0 + r) / v;
            first = Math.max(first, Math.min(a, b));
            last = Math.min(last, Math.max(a, b));
        }
        if (first >= last || last <= 0.0 || first >= 1.0) {
            return 1.0; // never overlaps within the move
        }
        if (first < 0.0) {
            return 1.0; // already overlapping: vanilla does not stop a body inside a box
        }
        return first;
    }

    /** The open interval along a ray where the two shapes overlap, with the entering outward normal. */
    public static final class ContactInterval {
        public final double enter, exit;
        public final Vec3d normal;

        private ContactInterval(double enter, double exit, Vec3d normal) {
            this.enter = enter;
            this.exit = exit;
            this.normal = normal;
        }
    }

    /** Unlike clip, the interval also describes an initially penetrating body's way out. */
    public Optional<ContactInterval> contactInterval(AxisAlignedBB body, Vec3d displacement) {
        double enter = Double.NEGATIVE_INFINITY, exit = Double.POSITIVE_INFINITY;
        Vec3d normal = Vec3d.ZERO;
        for (double[] axis : separatingAxes()) {
            if (axis == null) continue;
            double gap = gap(body, axis, new double[3]);
            double radius = bodyRadius(body, axis) + boxRadius(axis);
            double speed = displacement.x * axis[0] + displacement.y * axis[1] + displacement.z * axis[2];
            if (Math.abs(speed) <= 32 * Math.ulp(displacement.lengthVector())) {
                if (Math.abs(gap) >= radius - CONTACT) return Optional.empty();
                continue;
            }
            double a = (gap - radius) / speed, b = (gap + radius) / speed;
            double start = Math.min(a, b), end = Math.max(a, b);
            if (start > enter) {
                enter = start;
                double sign = speed > 0 ? -1 : 1;
                normal = new Vec3d(sign * axis[0], sign * axis[1], sign * axis[2]);
            }
            exit = Math.min(exit, end);
            if (enter >= exit) return Optional.empty();
        }
        return Optional.of(new ContactInterval(enter, exit, normal));
    }

    /** Candidate separating directions, including both signs; returned vectors have unit length. */
    public List<Vec3d> separatingDirections() {
        List<Vec3d> result = new ArrayList<>();
        for (double[] axis : separatingAxes()) {
            if (axis == null) continue;
            result.add(new Vec3d(axis[0], axis[1], axis[2]));
            result.add(new Vec3d(-axis[0], -axis[1], -axis[2]));
        }
        return result;
    }

    /** The gap between the centres along {@code l}, the body shifted by {@code shift}: box minus body. */
    private double gap(AxisAlignedBB body, double[] l, double[] shift) {
        double bx = (body.minX + body.maxX) * 0.5 + shift[0];
        double by = (body.minY + body.maxY) * 0.5 + shift[1];
        double bz = (body.minZ + body.maxZ) * 0.5 + shift[2];
        return (cx - bx) * l[0] + (cy - by) * l[1] + (cz - bz) * l[2];
    }

    private static double bodyRadius(AxisAlignedBB body, double[] l) {
        return Math.abs(l[0]) * (body.maxX - body.minX) * 0.5
                + Math.abs(l[1]) * (body.maxY - body.minY) * 0.5
                + Math.abs(l[2]) * (body.maxZ - body.minZ) * 0.5;
    }

    private double boxRadius(double[] l) {
        return Math.abs(dot(axes[0], l)) * half[0] + Math.abs(dot(axes[1], l)) * half[1]
                + Math.abs(dot(axes[2], l)) * half[2];
    }

    /**
     * The fifteen candidate axes: the body's three (the world's), this box's three, and their nine
     * crossings, each unit; a crossing of two parallel axes is {@code null}, as it separates nothing the
     * faces do not.
     */
    private double[][] separatingAxes() {
        double[][] out = new double[15][];
        double[][] world = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        int n = 0;
        for (double[] w : world) {
            out[n++] = w;
        }
        for (double[] u : axes) {
            out[n++] = u;
        }
        for (double[] w : world) {
            for (double[] u : axes) {
                double[] c = {w[1] * u[2] - w[2] * u[1], w[2] * u[0] - w[0] * u[2], w[0] * u[1] - w[1] * u[0]};
                double len = Math.sqrt(dot(c, c));
                out[n++] = len < 1.0e-9 ? null : new double[]{c[0] / len, c[1] / len, c[2] / len};
            }
        }
        return out;
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
