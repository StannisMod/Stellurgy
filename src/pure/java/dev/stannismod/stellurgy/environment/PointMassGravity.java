package dev.stannismod.stellurgy.environment;

/**
 * One body's own gravity as a function of distance from its centre: the surface value held flat at
 * and below the surface, and the inverse square of the radius over distance above it —
 * {@code |g|(r) = surface × min(1, (R/r)²)}, which is GM/r² with the cutoff at the surface.
 *
 * <p>This is the law every consumer of a body's OWN pull reads — the dimension baseline the entity
 * mixin scales, the space cells' loose bodies, the ships' physics and the rocket ascent. It is one
 * body's law, not the environment about it: {@link GravityFamily} answers a different question (the
 * net vector and the tidal tensor an instrument reads, the body plus its named companions) and moves
 * nothing. Where both exist the family's own member agrees with this law, because both are GM/r² of
 * the same body.</p>
 *
 * <p>Units: the surface value is in standard gravities — the multiplier a dimension states — and the
 * radius and the distance are in metres. Nothing here knows a world; the two metric conversions a
 * consumer owes (a planet world's block is a metre; a slot world's pose block is a chart block,
 * 250 metres) happen where the world is, never here.</p>
 *
 * <p>Immutable; a query, never a store.</p>
 */
public final class PointMassGravity {

    private final double surfacePerG;
    private final double radiusM;

    private PointMassGravity(double surfacePerG, double radiusM) {
        this.surfacePerG = surfacePerG;
        this.radiusM = radiusM;
    }

    /**
     * The law of a body whose surface gravity is {@code surfacePerG} standard gravities and whose
     * radius is {@code radiusM} metres.
     *
     * <p>Refuses a body with no radius: a belt, a point of interest, anything that is not a sphere
     * has no surface to stand on and no outside to fall towards, so it defines no law at all — a
     * cell such a body frames is weightless by absence, never by a number invented here. A surface
     * gravity that is not a number is refused for the same reason every consumer refuses one: it
     * would reach a solver as a craft that vanishes rather than as a value anybody can read. The
     * sign of a stated surface gravity carries: an authored override that pulls upward is honoured,
     * not second-guessed.</p>
     */
    public static PointMassGravity of(double surfacePerG, double radiusM) {
        if (!(radiusM > 0d)) {
            throw new IllegalArgumentException("a body's radius must be positive, not " + radiusM);
        }
        if (Double.isNaN(surfacePerG)) {
            throw new IllegalArgumentException("a body's surface gravity must be a number, not " + surfacePerG);
        }
        return new PointMassGravity(surfacePerG, radiusM);
    }

    /**
     * The law in one place, for a caller that holds the two numbers rather than a law: the surface
     * value at or below the surface, {@code surface × (R/r)²} above it. Assumes a finite distance, as
     * a position always is.
     */
    public static double perGAt(double surfacePerG, double radiusM, double distanceM) {
        if (!(distanceM > radiusM)) {
            return surfacePerG;
        }
        double ratio = radiusM / distanceM;
        return surfacePerG * ratio * ratio;
    }

    /** The body's surface gravity, in standard gravities. */
    public double surfacePerG() {
        return surfacePerG;
    }

    /** The body's radius, in metres. */
    public double radiusM() {
        return radiusM;
    }

    /** The body's gravity at {@code distanceM} metres from its centre, in standard gravities. */
    public double perGAt(double distanceM) {
        return perGAt(surfacePerG, radiusM, distanceM);
    }
}
