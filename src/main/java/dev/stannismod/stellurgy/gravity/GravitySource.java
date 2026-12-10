package dev.stannismod.stellurgy.gravity;

import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;

/**
 * One gravity field, in the coordinates of the frame it stands in: a shape, a magnitude in g, a box
 * region and a blend width.
 *
 * <p>A magnitude in g is a multiple of the pull a body's own class feels in one g, so one field moves an
 * item and a living body the way the same gravity would. Its {@link #coverage} is 1 at least one blend
 * width inside the region and falls to 0 at the region's surface; its {@link #force} is the shape's.
 * Both are continuous everywhere — the region's edge, the centre of a radial field and the axis or plane
 * of the other two included — so the sum of several never jumps (system doc gravity-field,
 * INV-GRV-01..03).</p>
 */
public final class GravitySource {

    /** What a field pulls toward. */
    public enum Shape {
        /** One vector everywhere. */
        UNIFORM,
        /** Toward a centre; away from it for a negative magnitude. */
        RADIAL,
        /** Toward the nearest point of an axis. */
        LINE,
        /** Toward a plane, along its normal. */
        PLANE
    }

    private final Shape shape;
    /** The centre, a point of the axis, or a point of the plane; unused for a uniform field. */
    private final Vec3d anchor;
    /** A uniform field's unit direction, a line's unit axis, a plane's unit normal; unused for radial. */
    private final Vec3d direction;
    /** In g; a uniform field's is its vector's length. */
    private final double magnitude;
    private final AxisAlignedBB region;
    /** In blocks: how far inside the region coverage reaches 1, and how close to the singular set force does. */
    private final double blend;

    private GravitySource(Shape shape, Vec3d anchor, Vec3d direction, double magnitude, AxisAlignedBB region,
                          double blend) {
        if (!(blend > 0) || Double.isInfinite(blend)) {
            throw new IllegalArgumentException("a blend width must be a positive finite length, was " + blend);
        }
        if (!Double.isFinite(magnitude)) {
            throw new IllegalArgumentException("a magnitude must be finite, was " + magnitude);
        }
        this.shape = shape;
        this.anchor = anchor;
        this.direction = direction;
        this.magnitude = magnitude;
        this.region = region;
        this.blend = blend;
    }

    /** A field of {@code force} (in g, any direction) everywhere in {@code region}. */
    public static GravitySource uniform(Vec3d force, AxisAlignedBB region, double blend) {
        double length = length(force);
        return new GravitySource(Shape.UNIFORM, Vec3d.ZERO,
                length == 0 ? Vec3d.ZERO : force.scale(1 / length), length, region, blend);
    }

    /** A field of {@code magnitude} g toward {@code centre}; away from it when negative. */
    public static GravitySource radial(Vec3d centre, double magnitude, AxisAlignedBB region, double blend) {
        return new GravitySource(Shape.RADIAL, centre, Vec3d.ZERO, magnitude, region, blend);
    }

    /** A field of {@code magnitude} g toward the line through {@code point} along {@code axis}. */
    public static GravitySource towardLine(Vec3d point, Vec3d axis, double magnitude, AxisAlignedBB region,
                                           double blend) {
        return new GravitySource(Shape.LINE, point, unit(axis, "an axis"), magnitude, region, blend);
    }

    /** A field of {@code magnitude} g toward the plane through {@code point} with normal {@code normal}. */
    public static GravitySource towardPlane(Vec3d point, Vec3d normal, double magnitude, AxisAlignedBB region,
                                            double blend) {
        return new GravitySource(Shape.PLANE, point, unit(normal, "a normal"), magnitude, region, blend);
    }

    private static Vec3d unit(Vec3d v, String what) {
        double length = length(v);
        if (!(length > 0) || Double.isInfinite(length)) {
            throw new IllegalArgumentException(what + " must have a direction, was " + v);
        }
        return v.scale(1 / length);
    }

    /** The region this field covers, in its own frame. */
    public AxisAlignedBB region() {
        return region;
    }

    /**
     * How much of this field acts at {@code p}: 1 at least one blend width inside the region, 0 on its
     * surface and outside, and a smoothstep of the depth between — whose steepest slope, 1.5 per blend
     * width, is the reason the contract can promise 2.
     */
    public double coverage(Vec3d p) {
        double depth = -signedDistance(p);
        if (depth <= 0) {
            return 0;
        }
        if (depth >= blend) {
            return 1;
        }
        double t = depth / blend;
        return t * t * (3 - 2 * t);
    }

    /**
     * This field's shape at {@code p}, before coverage: full magnitude beyond one blend width from the
     * centre, axis or plane, falling linearly to zero on it — a pull toward a point is otherwise undefined
     * AT the point, and a body crossing it would see the force reverse in one step.
     */
    public Vec3d force(Vec3d p) {
        switch (shape) {
            case UNIFORM:
                return direction.scale(magnitude);
            case RADIAL: {
                Vec3d toward = anchor.subtract(p);
                return toward.scale(magnitude / Math.max(length(toward), blend));
            }
            case LINE: {
                Vec3d toward = anchor.subtract(p);
                Vec3d across = toward.subtract(direction.scale(direction.dotProduct(toward)));
                return across.scale(magnitude / Math.max(length(across), blend));
            }
            case PLANE: {
                double above = direction.dotProduct(p.subtract(anchor));
                return direction.scale(-magnitude * Math.max(-1, Math.min(1, above / blend)));
            }
            default:
                throw new IllegalStateException("unknown shape " + shape);
        }
    }

    /** What this field adds to the resultant at {@code p}: its force weighted by its coverage. */
    public Vec3d contribution(Vec3d p) {
        double weight = coverage(p);
        return weight == 0 ? Vec3d.ZERO : force(p).scale(weight);
    }

    /**
     * A vector's length to double precision. {@link Vec3d#lengthVector} takes a FLOAT square root, which
     * leaves a uniform field's vector off the one it was given by about 1e-7 of its length.
     */
    private static double length(Vec3d v) {
        return Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
    }

    /** Distance from {@code p} to the region's surface: positive outside, negative inside. */
    private double signedDistance(Vec3d p) {
        double dx = Math.max(region.minX - p.x, p.x - region.maxX);
        double dy = Math.max(region.minY - p.y, p.y - region.maxY);
        double dz = Math.max(region.minZ - p.z, p.z - region.maxZ);
        double ox = Math.max(dx, 0), oy = Math.max(dy, 0), oz = Math.max(dz, 0);
        double outside = Math.sqrt(ox * ox + oy * oy + oz * oz);
        double inside = Math.min(Math.max(dx, Math.max(dy, dz)), 0);
        return outside + inside;
    }

    @Override
    public String toString() {
        return shape + "{" + magnitude + " g, anchor " + anchor + ", direction " + direction + ", region "
                + region + ", blend " + blend + "}";
    }
}
