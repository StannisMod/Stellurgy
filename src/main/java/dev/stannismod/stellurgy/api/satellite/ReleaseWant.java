package dev.stannismod.stellurgy.api.satellite;

import java.util.OptionalDouble;

/**
 * What a satellite type's purpose wants of the orbit it is released on: the quantity its function
 * optimizes, and the inclination it prefers when it has one. Derived from the type, never stored —
 * the same form {@link SatelliteBase#payload()} and {@link SatelliteBase#instrumentSubject()} have.
 *
 * <p>The panel shows this beside what the release position admits, so a mismatch is SEEN; it is
 * never a refusal — a type released onto an orbit its purpose did not want still works, it just
 * serves it worse. A preferred inclination the position cannot hold is part of that mismatch, not
 * an error.</p>
 */
public final class ReleaseWant {

    /** The quantity a purpose's orbit serves. */
    public enum Optimand {
        /** Cover latitudes: the track's band, so the inclination sets what the orbit crosses. */
        COVERAGE,
        /** Hold contact windows with a ground receiver: altitude for window length, inclination to reach its latitude. */
        WINDOWS,
        /** Serve power: eclipse behaviour against the star, no place on the body it prefers. */
        POWER,
        /** Pass over a target region: the track must cross the target's band, and revisit it. */
        OVER_TARGET,
        /** No positional want: any admitted orbit serves the function alike. */
        NONE
    }

    private final Optimand optimand;
    private final Double preferredInclinationRad;

    private ReleaseWant(Optimand optimand, Double preferredInclinationRad) {
        this.optimand = optimand;
        this.preferredInclinationRad = preferredInclinationRad;
    }

    public static ReleaseWant of(Optimand optimand) {
        return new ReleaseWant(optimand, null);
    }

    /** A want with an inclination its purpose prefers, radians; 0 is equatorial. */
    public static ReleaseWant of(Optimand optimand, double preferredInclinationRad) {
        return new ReleaseWant(optimand, preferredInclinationRad);
    }

    public Optimand optimand() {
        return optimand;
    }

    /** The inclination this purpose prefers, radians; empty when any admitted inclination serves it alike. */
    public OptionalDouble preferredInclinationRad() {
        return preferredInclinationRad == null ? OptionalDouble.empty() : OptionalDouble.of(preferredInclinationRad);
    }
}
