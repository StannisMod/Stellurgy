package dev.stannismod.stellurgy.measurement;

import java.util.Objects;

/**
 * The identity of WHAT a measurement measured: a stable key, the real-world unit the value is stated
 * in, and how the measured thing behaves in time.
 *
 * <p>A quantity is not a count of survey data and not a navigation address: it is a physical reading,
 * so it carries the unit its value is stated in — a quantity identity without a unit is meaningless,
 * and a value read under one unit can never be reinterpreted under another. Two quantities are the
 * same only when key, unit and staleness all agree: the same key with a different unit is a different
 * definition of the quantity, and a holder refuses to treat the two as one rather than silently
 * merging numbers that are not in the same unit.</p>
 *
 * <p>Immutable. Identities are created by the producers that measure them; the well-known identities
 * of the research chain live in {@link HyperphysicsQuantities}.</p>
 */
public final class MeasuredQuantity {

    /** How the measured thing behaves in time — a property of WHAT was measured, never of the instrument. */
    public enum Staleness {
        /** A constant of the world: a mass, a period, a coupling coefficient. It never goes stale. */
        GEOMETRIC,
        /**
         * A phase-and-period quantity: stale but recoverable, because holding a phase and a period lets
         * the clock be advanced. Age costs compute, not validity.
         */
        CYCLIC,
        /** A state: an old sample gives the rate, never the current state. */
        STOCHASTIC
    }

    private final String key;
    private final String unit;
    private final Staleness staleness;

    /**
     * @param key       the stable identity of the quantity, e.g. {@code "gravityGradient"}; two producers
     *                  measuring the same thing must use the same key
     * @param unit      the real-world unit every value of this quantity is stated in, e.g. {@code "s^-2"}
     * @param staleness how the measured thing behaves in time
     */
    public static MeasuredQuantity of(String key, String unit, Staleness staleness) {
        return new MeasuredQuantity(key, unit, staleness);
    }

    private MeasuredQuantity(String key, String unit, Staleness staleness) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("a measured quantity without a key cannot be identified");
        }
        if (unit == null || unit.isEmpty()) {
            throw new IllegalArgumentException("a measured quantity without a unit is not a physical quantity: " + key);
        }
        this.key = key;
        this.unit = unit;
        this.staleness = Objects.requireNonNull(staleness, "staleness class of " + key);
    }

    /** The stable identity: what two records of the same quantity agree on. */
    public String key() {
        return key;
    }

    /** The unit every value of this quantity is stated in. */
    public String unit() {
        return unit;
    }

    /** How the measured thing behaves in time; drives how a holder retains records of it. */
    public Staleness staleness() {
        return staleness;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MeasuredQuantity)) {
            return false;
        }
        MeasuredQuantity other = (MeasuredQuantity) o;
        return key.equals(other.key) && unit.equals(other.unit) && staleness == other.staleness;
    }

    @Override
    public int hashCode() {
        return 31 * key.hashCode() + unit.hashCode();
    }

    @Override
    public String toString() {
        return key + " [" + unit + ", " + staleness + "]";
    }
}
