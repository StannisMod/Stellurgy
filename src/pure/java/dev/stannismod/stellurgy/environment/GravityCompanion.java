package dev.stannismod.stellurgy.environment;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * One mass the gravity family sums over, besides the body the sample is taken about: how much it
 * weighs and where it stands. Immutable; positions SI, in the sampled body's centred frame.
 *
 * <p>The two factories are two different statements. {@link #of} hands in the law the companion
 * actually obeys — an ephemeris difference, a drawn orbit. {@link #fixed} pins the companion where
 * it stands and is named for that choice, because immobility is a statement about the configuration
 * (the two-body saddle of a test, a system frozen at an instant), not a shorthand for "any
 * position will do".</p>
 */
public final class GravityCompanion {

    private final double muM3S2;
    private final CompanionPosition whereItStands;

    private GravityCompanion(double muM3S2, CompanionPosition whereItStands) {
        this.muM3S2 = muM3S2;
        this.whereItStands = whereItStands;
    }

    /**
     * A companion of gravitational parameter {@code muM3S2} (m³/s², positive) standing wherever
     * {@code whereItStands} puts it at the tick a sample is asked at.
     */
    public static GravityCompanion of(double muM3S2, CompanionPosition whereItStands) {
        if (!(muM3S2 > 0d)) {
            throw new IllegalArgumentException("a companion's mu must be positive, not " + muM3S2);
        }
        if (whereItStands == null) {
            throw new IllegalArgumentException("a companion needs a position law");
        }
        return new GravityCompanion(muM3S2, whereItStands);
    }

    /**
     * A companion that does not move: {@code positionM} at every tick, metres in the sampled body's
     * centred frame. Named for what it picks — see the class comment.
     */
    public static GravityCompanion fixed(double muM3S2, Vector3dc positionM) {
        Vector3d held = new Vector3d(positionM);
        return of(muM3S2, tick -> new Vector3d(held));
    }

    /** The companion's gravitational parameter, m³/s². */
    double mu() {
        return muM3S2;
    }

    /** Where the companion stands at {@code tick}, metres in the sampled body's centred frame. */
    Vector3dc positionAt(long tick) {
        return whereItStands.at(tick);
    }
}
