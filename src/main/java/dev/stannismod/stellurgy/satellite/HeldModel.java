package dev.stannismod.stellurgy.satellite;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The model of a field the player holds: what the dose rate is expected to be at a place, from the readings
 * he has downloaded. Pure.
 *
 * <p>Until a region holds a reading, the model is a uniform field — one dose rate for the whole orbit, the
 * mean of every reading held. A region that holds readings expects their mean. A reading's residual is its
 * value less that expectation, and is reported with the standard error of the readings behind it. Nothing
 * stores an explanation: the readings behind the tallies ARE the model's term, so a reading where readings
 * are already held finds a residual within what they scatter by.</p>
 *
 * <p>The model is fed by {@link Tally} — the count, sum and sum of squares of the readings folded in — so a
 * holder that keeps tallies per region composes exactly: two contacts' tallies merged give the same mean and
 * standard error as tallying every reading of both, whatever order they arrived in. The tally never forgets
 * a reading except by {@link Tally#minus} unfolding the one being judged.</p>
 */
public final class HeldModel {

    /**
     * A region's side, radians of latitude and of longitude: the arc of orbit one segment spans
     * ({@link SatelliteAccrual#SEGMENTS_PER_PERIOD}), which is as fine as one reading tells places apart.
     */
    public static final double REGION_RAD = 2d * Math.PI / SatelliteAccrual.SEGMENTS_PER_PERIOD;

    private HeldModel() {
    }

    /**
     * Count, sum and sum of squares of the values folded in: the exact inputs a mean and its standard error
     * are computed from. Immutable; the identity of the fold is {@link #EMPTY}, and {@link #plus} /
     * {@link #minus} are its two moves — a value folded in, and the one being judged unfolded again.
     */
    public static final class Tally {
        /** The fold's identity: no value. A genuinely immutable value object. */
        public static final Tally EMPTY = new Tally(0, 0d, 0d);

        /** How many values are folded in. */
        public final int n;
        public final double sum;
        public final double sumSq;

        /** The fold of exactly the stated terms; the reader of a saved aggregate builds one back with it. */
        public Tally(int n, double sum, double sumSq) {
            this.n = n;
            this.sum = sum;
            this.sumSq = sumSq;
        }

        /** This fold with {@code value} folded in. */
        public Tally plus(double value) {
            return new Tally(n + 1, sum + value, sumSq + value * value);
        }

        /** This fold with every value of {@code other} folded in; the merge of two contacts' aggregates. */
        public Tally plus(Tally other) {
            return new Tally(n + other.n, sum + other.sum, sumSq + other.sumSq);
        }

        /**
         * This fold with ONE {@code value} previously folded in unfolded again — the leave-one-out the
         * expectation of the reading being judged is built from. The caller states a value the fold actually
         * holds; on an empty fold there is nothing to unfold and the identity is the answer.
         */
        public Tally minus(double value) {
            return n <= 0 ? EMPTY : new Tally(n - 1, sum - value, sumSq - value * value);
        }

        /** The mean of the values folded in; NaN when nothing is. */
        public double mean() {
            return sum / n;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Tally && ((Tally) o).n == n && ((Tally) o).sum == sum && ((Tally) o).sumSq == sumSq;
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(n, sum, sumSq);
        }

        @Override
        public String toString() {
            return "Tally[" + n + "," + sum + "," + sumSq + "]";
        }
    }

    /**
     * A cell of a body's surface, counted from the south pole and from 180° west. The rows of cells are centred
     * on the equator, so an equatorial orbit — a release with no orbit stated — flies along the middle of one
     * row rather than along an edge between two. Immutable.
     */
    public static final class Region {
        public final int north;
        public final int east;

        Region(int north, int east) {
            this.north = north;
            this.east = east;
        }

        /** The cell's index among all cells, row-major: {@code north} columns plus {@code east}. The flat key a
         *  per-region store packs its aggregates under. */
        public int index() {
            return north * SatelliteAccrual.SEGMENTS_PER_PERIOD + east;
        }

        /** The cell of {@code index}, as {@link #index()} packs it; an index outside the cells is refused. */
        public static Region atIndex(int index) {
            int cells = SatelliteAccrual.SEGMENTS_PER_PERIOD;
            if (index < 0 || index >= ROWS * cells) {
                throw new IndexOutOfBoundsException("region index " + index);
            }
            return new Region(index / cells, index % cells);
        }

        /** The cell's centre, degrees north. */
        public double centreNorthDeg() {
            return Math.toDegrees((north - ROWS / 2) * REGION_RAD);
        }

        /** The cell's centre, degrees east. */
        public double centreEastDeg() {
            return Math.toDegrees((east + 0.5d) * REGION_RAD - Math.PI);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Region && ((Region) o).north == north && ((Region) o).east == east;
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(north, east);
        }

        @Override
        public String toString() {
            return "Region[" + north + "," + east + "]";
        }
    }

    /** Rows of cells from pole to pole: one on the equator and half the segments' worth on either side. */
    private static final int ROWS = SatelliteAccrual.SEGMENTS_PER_PERIOD / 2 + 1;

    /** The region holding {@code point}. */
    public static Region regionOf(Downlink.GroundPoint point) {
        int cells = SatelliteAccrual.SEGMENTS_PER_PERIOD;
        int north = (int) Math.floor(point.northRad / REGION_RAD + 0.5d) + ROWS / 2;
        int east = (int) Math.floor((point.eastRad + Math.PI) / REGION_RAD);
        // A pole sits on its row's far edge and belongs to it, as 180° east belongs to the last column.
        return new Region(Math.min(Math.max(north, 0), ROWS - 1), Math.min(Math.max(east, 0), cells - 1));
    }

    /** What the model expects of a reading. */
    public enum Basis {
        /** The reading's own region held readings: their mean. */
        REGION,
        /** It held none: the uniform field, the mean of every reading held. */
        ORBIT
    }

    /** An expectation and how much it is known to. Immutable. */
    public static final class Expectation {
        public final Basis basis;
        public final double gyPerS;
        /** How many readings it is the mean of. */
        public final int readings;
        private final double standardError;

        Expectation(Basis basis, double gyPerS, int readings, double standardError) {
            this.basis = basis;
            this.gyPerS = gyPerS;
            this.readings = readings;
            this.standardError = standardError;
        }

        /** The standard error of the mean, Gy/s; empty behind fewer than two readings, where there is no scatter to take. */
        public OptionalDouble standardError() {
            return readings < 2 ? OptionalDouble.empty() : OptionalDouble.of(standardError);
        }

        /** A reading's residual against this expectation, Gy/s. */
        public double residualOf(double gyPerS) {
            return gyPerS - this.gyPerS;
        }
    }

    /**
     * What a reading of {@code value} in {@code region} is expected to read, from the tallies of the readings
     * held — the OTHER readings of its region ({@code regionTally} with the judged reading unfolded), or of
     * the whole orbit ({@code orbitTally} unfolded the same way) while its region holds no other. The reading
     * being judged is never among the readings that judge it. Empty when nothing else is held.
     */
    public static Optional<Expectation> expect(Region region, double value, Tally regionTally, Tally orbitTally) {
        Optional<Expectation> here = meanOf(Basis.REGION, regionTally.minus(value));
        return here.isPresent() ? here : meanOf(Basis.ORBIT, orbitTally.minus(value));
    }

    /**
     * The mean of a tally's values and its standard error, as one {@link Expectation} of the stated basis.
     * Empty when the tally holds nothing. The quantity a map's closed cells are coloured by and a tooltip
     * quotes beside it.
     */
    public static Optional<Expectation> meanOf(Basis basis, Tally of) {
        if (of.n == 0) {
            return Optional.empty();
        }
        double mean = of.sum / of.n;
        // Sum of squared deviations from the mean, composed from the tally's own terms; clamped at zero
        // because rounding can push the algebra's tail minutely below it.
        double squares = Math.max(0d, of.sumSq - of.sum * of.sum / of.n);
        double error = of.n < 2 ? 0d : Math.sqrt(squares / (of.n - 1) / of.n);
        return Optional.of(new Expectation(basis, mean, of.n, error));
    }
}
