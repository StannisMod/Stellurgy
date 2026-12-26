package dev.stannismod.stellurgy.environment;

import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

/**
 * The comparator instrument's measurement model: what one built differential instrument reads
 * over one integration window, how well it resolves that reading, and when it refuses to write a
 * record at all. Pure — the world enters only through an {@link EnvironmentSampler} and the
 * geometry the build measured; nothing here ticks, stores or reads a block.
 *
 * <p><b>One law, never a site law.</b> The physical reading comes from C33's
 * {@link DifferentialResponse} under {@link VacuumCalibration#UNIVERSE}, asked at the point the
 * baseline's midpoint occupies in the sampler's frame along the axis from the reference arm to
 * the measurement arm. The comparator does not re-derive phi and does not branch on a site label:
 * the record's {@code value} is the law's residual gradient {@code yPhi} (C33: the reading
 * <i>after the classical tidal projection is subtracted</i> — what a gradiometer reads over an
 * integration window), and the record's conditions carry the reduction's regressors
 * {@code X_g} and {@code X_e} plus the stated apparatus self-tide ({@code matterSystematic},
 * C33's DIFF-6 bias budget, reported alongside and never part of {@code y}), the built
 * baseline and window length, and the systematic floor the stated uncertainty carries beside
 * its random part. The value is the window's expectation (zero-mean random noise
 * averages out in expectation); what the build and the window can resolve lives in
 * {@code uncertainty}, never in a hidden random draw.</p>
 *
 * <p><b>Precision.</b> With equal independent acceleration heads of ASD {@code A_a} and baseline
 * {@code L}, the gradient ASD is {@code A_G = sqrt(2) A_a / L} — the acceleration noise divided by
 * the separation the difference is measured over. The benchmark's gradient ASD
 * ({@link GradiometerNoise#ASD_S2_PER_SQRT_HZ}) is stated for the reference 0.5 m arm separation,
 * which fixes {@code A_a} through that anchor; for any baseline {@code L} the gradient ASD is
 * therefore {@code ASD_ref · L_ref / L}, and over a window {@code T} the random floor is that ASD
 * over {@code sqrt(T)}. At {@code L = L_ref} the model reduces to {@link GradiometerNoise} exactly.</p>
 *
 * <p><b>The systematic floor does not fall with dwell.</b> Baseline calibration and gain leakage
 * multiply the total gradient before subtraction, not the residual alone, so the reference-arm
 * isolation bounds a floor proportional to the classical axial tidal background
 * {@code |nᵀ T_classical n|} — not to the tiny residual. Each unit of installed isolation adds one
 * factor of suppression. Dwell buys down only the random term: an integration target below this
 * floor is unattainable under the current systematic floor, and the model says so rather than
 * promising a longer window.</p>
 *
 * <p><b>Range is a property of the suspension and readout build.</b> A reading whose residual
 * magnitude exceeds the installed range is over range: the instrument refuses to write it as a
 * measurement, because a saturated suspension has not read the value. A reading below the stated
 * uncertainty is still evidence and IS written — the signal state and readout distinguish
 * {@code MEASURED_VALUE}, {@code BEYOND_INSTRUMENT_RESOLUTION} and {@code NO_APPLICABLE_SIGNAL}
 * rather than hiding weak data from a reduction.</p>
 *
 * <p>Immutable; stateless utilities.</p>
 */
public final class ComparatorModel {

    /**
     * The second-difference step the response law's discretisation is anchored on, metres: the law
     * states 10 km keeps the saddle's and the sheet's discretisation under 1e-6 relative (C33's
     * DIFF-1). A numerical step of the law's evaluation, never the arms' physical separation.
     */
    public static final double DISCRETISATION_STEP_M = 10e3d;

    /**
     * The arm separation the benchmark gradient ASD is stated for, metres (0.5 m — the reference
     * payload's arm spacing that the noise envelope's 20 mE/√Hz figure belongs to).
     */
    public static final double REFERENCE_BASELINE_M = 0.5d;

    /** Default provenance identifier carried by the comparator's RAW records. */
    public static final String ORIGIN_COMPARATOR = "comparator";

    /** Condition key: the tidal regressor X_g, s⁻⁴ m⁻². */
    public static final String CONDITION_X_G = "X_g";
    /** Condition key: the electromagnetic regressor X_e, T² m⁻². */
    public static final String CONDITION_X_E = "X_e";
    /** Condition key: the stated apparatus self-tide bias budget (never part of value), s⁻². */
    public static final String CONDITION_MATTER_SYSTEMATIC = "matterSystematic";
    /** Condition key: the built arm separation the reading was taken at, m. */
    public static final String CONDITION_BASELINE = "baseline";
    /** Condition key: the integration window length in physical seconds, s. */
    public static final String CONDITION_DWELL = "dwell";
    /** Condition key: the classical axial tidal background the systematic floor was computed from, s⁻². */
    public static final String CONDITION_CLASSICAL_AXIAL = "classicalAxialTidal";
    /**
     * Condition key: the systematic floor the stated uncertainty carries beside its random part,
     * s^-2. The reduction needs it to split the record's stated uncertainty into the random part
     * its weights are keyed on and the systematic part the nuisance span absorbs - a value it
     * cannot recover from the other conditions, because the leak fraction and installed isolation
     * that produced the floor are build facts this record never states.
     */
    public static final String CONDITION_SYSTEMATIC_FLOOR = "systematicFloor";

    /** Unit of the reading and its gradient-like conditions, s⁻². */
    public static final String UNIT_GRADIENT_S2 = "s^-2";
    /** Unit of the tidal contraction's curvature projection, s⁻⁴ m⁻². */
    public static final String UNIT_XG_S4_M2 = "s^-4 m^-2";
    /** Unit of the Maxwell scalar's curvature projection, T² m⁻². */
    public static final String UNIT_XE_T2_M2 = "T^2 m^-2";
    /** Unit of a physical length, m. */
    public static final String UNIT_LENGTH_M = "m";
    /** Unit of a physical duration, s. */
    public static final String UNIT_TIME_S = "s";

    /** Why a measurement ask ended as it did. */
    public enum Status {
        /** A raw reading was produced and is ready to be held by a carrier. */
        RECORDED,
        /** The residual exceeds the installed dynamic range; no record is produced. */
        OVER_RANGE,
        /** The site offers no gravity environment along the discretisation span. */
        NO_ENVIRONMENT,
        /** The configuration needs an engineered source this instrument does not carry. */
        UNSUPPORTED_CONTROL
    }

    /** The signal verdict a recorded reading earns on the readout. */
    public enum SignalState {
        /** A valid reading was recorded and its magnitude resolves its stated uncertainty. */
        MEASURED_VALUE,
        /** A valid reading was recorded, but its magnitude lies below its stated uncertainty. */
        BEYOND_INSTRUMENT_RESOLUTION,
        /** A valid reading was recorded where both curvature regressors are identically zero. */
        NO_APPLICABLE_SIGNAL,
        /** No valid reading stands behind this outcome (a refusal). */
        NO_READING
    }

    private ComparatorModel() {
    }

    /** The gradient amplitude spectral density at baseline {@code baselineM}, s⁻² per √Hz. */
    public static double gradientAsdS2PerSqrtHz(double baselineM) {
        if (!(baselineM > 0d)) {
            throw new IllegalArgumentException("the baseline must be positive");
        }
        return GradiometerNoise.ASD_S2_PER_SQRT_HZ * (REFERENCE_BASELINE_M / baselineM);
    }

    /** The random noise floor over an integration window {@code windowS} in seconds, s⁻². */
    public static double randomFloorS2(double baselineM, double windowS) {
        if (!(windowS > 0d)) {
            throw new IllegalArgumentException("the integration window must be positive");
        }
        return gradientAsdS2PerSqrtHz(baselineM) / Math.sqrt(windowS);
    }

    /**
     * The systematic floor set by the reference-arm isolation over the classical axial tidal
     * background, s⁻². Independent of the integration window — dwell never removes it.
     */
    public static double systematicFloorS2(double isolationUnits, double classicalAxialTidalS2,
                                           double leakFraction) {
        if (isolationUnits < 0d || leakFraction < 0d) {
            throw new IllegalArgumentException("isolation and leakage are non-negative");
        }
        return (leakFraction / (1d + isolationUnits)) * Math.abs(classicalAxialTidalS2);
    }

    /** The installed dynamic range limit (largest accepted |residual|), s⁻². */
    public static double rangeLimitS2(double rangeModules, double baseRangeS2, double perModuleRangeS2) {
        if (rangeModules < 0d || baseRangeS2 <= 0d || perModuleRangeS2 < 0d) {
            throw new IllegalArgumentException("a range limit needs a positive base range and non-negative modules");
        }
        return baseRangeS2 + perModuleRangeS2 * rangeModules;
    }

    /** The combined stated uncertainty (random and systematic floors combined in quadrature), s⁻². */
    public static double uncertaintyS2(double baselineM, double windowS, double isolationUnits,
                                       double classicalAxialTidalS2, double leakFraction) {
        double random = randomFloorS2(baselineM, windowS);
        double floor = systematicFloorS2(isolationUnits, classicalAxialTidalS2, leakFraction);
        return Math.sqrt(random * random + floor * floor);
    }

    /** Physical seconds in an integration window of {@code windowTicks} environment-clock ticks. */
    public static double windowSeconds(long windowTicks, double secondsPerTick) {
        if (!(secondsPerTick > 0d)) {
            throw new IllegalArgumentException("seconds per tick must be positive");
        }
        return Math.max(1L, windowTicks) * secondsPerTick;
    }

    /**
     * The shortest whole-tick integration window whose stated uncertainty reaches
     * {@code targetUncertaintyS2}, or empty when the target lies at or below the systematic floor
     * (or is non-positive) — no window of patience can reach it without more isolation.
     */
    public static OptionalLong windowTicksForTargetUncertainty(double targetUncertaintyS2,
                                                               double baselineM, double isolationUnits,
                                                               double classicalAxialTidalS2,
                                                               double leakFraction, double secondsPerTick) {
        if (!(targetUncertaintyS2 > 0d) || !(baselineM > 0d) || !(secondsPerTick > 0d)
                || Double.isNaN(targetUncertaintyS2) || isolationUnits < 0d || leakFraction < 0d) {
            return OptionalLong.empty();
        }
        double floor = systematicFloorS2(isolationUnits, classicalAxialTidalS2, leakFraction);
        if (targetUncertaintyS2 <= floor) {
            return OptionalLong.empty();
        }
        double randomAllowance = Math.sqrt(targetUncertaintyS2 * targetUncertaintyS2 - floor * floor);
        double windowS = Math.pow(gradientAsdS2PerSqrtHz(baselineM) / randomAllowance, 2d);
        double ticksExact = Math.ceil(windowS / secondsPerTick);
        if (Double.isInfinite(ticksExact) || ticksExact > Long.MAX_VALUE) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(Math.max(1L, (long) ticksExact));
    }

    /**
     * Take one reading over an already-elapsed integration window at the stated site and build.
     * Refusals ({@code OVER_RANGE}, {@code NO_ENVIRONMENT}, {@code UNSUPPORTED_CONTROL}) produce NO
     * record — a refusal is never a number standing in for one. A reading below its stated
     * uncertainty is recorded normally and marked beyond resolution by its own numbers.
     *
     * @param sampler          the environment to read (truth for the mechanic), in whose frame
     *                         {@code positionM} and {@code axis} are stated
     * @param positionM        the baseline midpoint in the sampler's frame, metres
     * @param axis             the direction from the reference arm to the measurement arm, in the
     *                         sampler's frame; any nonzero vector
     * @param tick             the moment at the end of the window, in the sampler chain's clock
     * @param baselineM        the measured arm separation, metres
     * @param isolationUnits   the installed reference-arm isolation (non-negative)
     * @param windowTicks      how many sampler-clock ticks the window integrated over (at least 1)
     * @param secondsPerTick   physical seconds per tick of that clock
     * @param control          the control configuration the window was taken under
     * @param rangeLimitS2     the installed dynamic range limit, s⁻²
     * @param leakFraction     base leakage fraction before isolation (non-negative)
     * @param armMassKg        the stated mass of each proof-mass arm, kilograms (self-tide bias budget;
     *                         0 states no proof-mass model)
     * @param origin           the instrument class identifier carried by the record's provenance
     *                         (null or empty selects {@link #ORIGIN_COMPARATOR})
     */
    public static Outcome read(EnvironmentSampler sampler, Vector3dc positionM, Vector3dc axis,
                               long tick, double baselineM, double isolationUnits,
                               long windowTicks, double secondsPerTick,
                               ControlConfiguration control, double rangeLimitS2,
                               double leakFraction, double armMassKg, String origin) {
        if (sampler == null || positionM == null || axis == null || control == null
                || axis.lengthSquared() == 0d || !(baselineM > 0d) || !(secondsPerTick > 0d)
                || !(rangeLimitS2 > 0d) || isolationUnits < 0d || leakFraction < 0d || armMassKg < 0d
                || Double.isNaN(leakFraction) || Double.isNaN(armMassKg)) {
            throw new IllegalArgumentException("a comparator reading needs a sampler, a nonzero axis, a positive baseline, range and tick length and non-negative floors");
        }
        if (control == ControlConfiguration.REVERSED_CURRENT || control == ControlConfiguration.DUMMY_LOAD) {
            return Outcome.refused(Status.UNSUPPORTED_CONTROL,
                    "control " + control + " needs an engineered current source this instrument does not carry");
        }

        Vector3d nHat = new Vector3d(axis).normalize();
        Vector3d pMinus = new Vector3d(positionM).fma(-DISCRETISATION_STEP_M, nHat);
        Vector3d pAt = new Vector3d(positionM);
        Vector3d pPlus = new Vector3d(positionM).fma(DISCRETISATION_STEP_M, nHat);
        LocalEnvironment eMinus = sampler.sample(pMinus, tick);
        LocalEnvironment eAt = sampler.sample(positionM, tick);
        LocalEnvironment ePlus = sampler.sample(pPlus, tick);
        if (eMinus == null || eAt == null || ePlus == null
                || !eMinus.gravity().isPresent() || !eAt.gravity().isPresent()
                || !ePlus.gravity().isPresent()) {
            return Outcome.refused(Status.NO_ENVIRONMENT,
                    "no gravity environment along the comparator's discretisation span");
        }

        double tAxial = axialProjection(eAt.gravity().get().tidalTensor(), nHat);
        double windowS = windowSeconds(windowTicks, secondsPerTick);
        double systematicFloor = systematicFloorS2(isolationUnits, tAxial, leakFraction);
        double uncertainty = uncertaintyS2(baselineM, windowS, isolationUnits, tAxial, leakFraction);

        EnvironmentSampler spanSampler = new SpanSampler(sampler, tick, pMinus, eMinus, positionM, eAt,
                pPlus, ePlus);
        DifferentialResponse law;
        if (armMassKg > 0d) {
            ApparatusMass minus = ApparatusMass.of(armMassKg, new Vector3d(nHat).mul(-baselineM / 2d));
            ApparatusMass plus = ApparatusMass.of(armMassKg, new Vector3d(nHat).mul(baselineM / 2d));
            law = DifferentialResponse.of(VacuumCalibration.UNIVERSE, secondsPerTick, minus, plus);
        } else {
            law = DifferentialResponse.of(VacuumCalibration.UNIVERSE, secondsPerTick);
        }
        DifferentialReading reading = law.reading(spanSampler, positionM, tick, nHat,
                DISCRETISATION_STEP_M, control);

        double yPhi = reading.yPhiS2();
        if (Math.abs(yPhi) > rangeLimitS2) {
            return Outcome.refusedWithReading(Status.OVER_RANGE,
                    "residual gradient " + yPhi + " s^-2 exceeds the installed range " + rangeLimitS2 + " s^-2",
                    yPhi, uncertainty, reading.xGS4PerM2(), reading.xET2PerM2());
        }
        List<MeasurementCondition> conditions = new ArrayList<>();
        conditions.add(MeasurementCondition.unquantified(CONDITION_X_G, UNIT_XG_S4_M2,
                reading.xGS4PerM2()));
        conditions.add(MeasurementCondition.unquantified(CONDITION_X_E, UNIT_XE_T2_M2,
                reading.xET2PerM2()));
        conditions.add(MeasurementCondition.unquantified(CONDITION_MATTER_SYSTEMATIC, UNIT_GRADIENT_S2,
                reading.matterSystematicS2()));
        conditions.add(MeasurementCondition.exact(CONDITION_BASELINE, UNIT_LENGTH_M, baselineM));
        conditions.add(MeasurementCondition.exact(CONDITION_DWELL, UNIT_TIME_S, windowS));
        conditions.add(MeasurementCondition.unquantified(CONDITION_CLASSICAL_AXIAL, UNIT_GRADIENT_S2, tAxial));
        conditions.add(MeasurementCondition.unquantified(CONDITION_SYSTEMATIC_FLOOR, UNIT_GRADIENT_S2,
                systematicFloor));
        String statedOrigin = origin == null || origin.isEmpty() ? ORIGIN_COMPARATOR : origin;
        MeasurementRecord record = new MeasurementRecord(HyperphysicsQuantities.GRAVITY_GRADIENT,
                MeasurementRecord.Kind.RAW_READING, yPhi, uncertainty, tick, statedOrigin, conditions);
        return Outcome.recorded(record, yPhi, uncertainty, tAxial, reading.xGS4PerM2(), reading.xET2PerM2());
    }

    /** nᵀ T n for a symmetric tidal tensor. */
    private static double axialProjection(org.joml.Matrix3dc tensor, Vector3dc n) {
        double nx = n.x(), ny = n.y(), nz = n.z();
        return nx * nx * tensor.m00() + ny * ny * tensor.m11() + nz * nz * tensor.m22()
                + 2d * nx * ny * tensor.m01() + 2d * nx * nz * tensor.m02() + 2d * ny * nz * tensor.m12();
    }

    /**
     * Serves the three already-queried discretisation samples verbatim to the law (so the law
     * never re-queries a point whose gravity member was already checked, and the point query
     * costs what C33's DIFF-10 states), and delegates any other point — the next-tick temporal
     * query — to the world sampler.
     */
    private static final class SpanSampler implements EnvironmentSampler {
        private final EnvironmentSampler delegate;
        private final long tick;
        private final Vector3dc[] positions;
        private final LocalEnvironment[] samples;

        SpanSampler(EnvironmentSampler delegate, long tick,
                    Vector3dc p0, LocalEnvironment e0, Vector3dc p1, LocalEnvironment e1,
                    Vector3dc p2, LocalEnvironment e2) {
            this.delegate = delegate;
            this.tick = tick;
            this.positions = new Vector3dc[]{new Vector3d(p0), new Vector3d(p1), new Vector3d(p2)};
            this.samples = new LocalEnvironment[]{e0, e1, e2};
        }

        @Override
        public LocalEnvironment sample(Vector3dc positionM, long atTick) {
            if (atTick == tick) {
                for (int i = 0; i < positions.length; i++) {
                    if (positions[i].x() == positionM.x() && positions[i].y() == positionM.y()
                            && positions[i].z() == positionM.z()) {
                        return samples[i];
                    }
                }
            }
            return delegate.sample(positionM, atTick);
        }
    }

    /**
     * One measurement ask's result. Immutable. A refusal carries a status and a reason a player
     * readout can show and NO record; a recorded ask carries the record and the numbers the
     * readout needs.
     */
    public static final class Outcome {
        private final Status status;
        private final MeasurementRecord record;
        private final double residualS2;
        private final double uncertaintyS2;
        private final double classicalAxialTidalS2;
        private final double xG;
        private final double xE;
        private final String reason;

        private Outcome(Status status, MeasurementRecord record, double residualS2,
                        double uncertaintyS2, double classicalAxialTidalS2,
                        double xG, double xE, String reason) {
            this.status = status;
            this.record = record;
            this.residualS2 = residualS2;
            this.uncertaintyS2 = uncertaintyS2;
            this.classicalAxialTidalS2 = classicalAxialTidalS2;
            this.xG = xG;
            this.xE = xE;
            this.reason = reason;
        }

        static Outcome recorded(MeasurementRecord record, double residualS2,
                                double uncertaintyS2, double classicalAxialTidalS2,
                                double xG, double xE) {
            return new Outcome(Status.RECORDED, record, residualS2, uncertaintyS2,
                    classicalAxialTidalS2, xG, xE, "");
        }

        static Outcome refused(Status status, String reason) {
            return new Outcome(status, null, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, reason);
        }

        static Outcome refusedWithReading(Status status, String reason,
                                          double residualS2, double uncertaintyS2, double xG, double xE) {
            return new Outcome(status, null, residualS2, uncertaintyS2, Double.NaN,
                    xG, xE, reason);
        }

        public Status status() {
            return status;
        }

        /** The record to hold, or null on a refusal. */
        public MeasurementRecord record() {
            return record;
        }

        /**
         * The residual gradient yPhi, s⁻²: the record's value on RECORDED, the saturated value that
         * failed the range check on OVER_RANGE, and NaN where no reading was taken.
         */
        public double residualS2() {
            return residualS2;
        }

        /** The stated uncertainty over the window, s^-2; NaN on a refusal with no reading, finite on OVER_RANGE. */
        public double uncertaintyS2() {
            return uncertaintyS2;
        }

        /** The classical axial tidal background used for the systematic floor, s⁻². */
        public double classicalAxialTidalS2() {
            return classicalAxialTidalS2;
        }

        public String reason() {
            return reason;
        }

        /** The measured second derivative of K along the axis, s^-4 m^-2; NaN when no reading was taken. */
        public double xGS4PerM2() {
            return xG;
        }

        /** The measured second derivative of the Maxwell scalar along the axis, T^2 m^-2; NaN when no reading was taken. */
        public double xET2PerM2() {
            return xE;
        }

        /**
         * Whether the residual was resolved against its stated uncertainty. Never true on a
         * refusal.
         */
        public boolean resolved() {
            return status == Status.RECORDED && Math.abs(residualS2) >= uncertaintyS2;
        }

        /** The readout's signal verdict for this outcome (C37 CMP). */
        public SignalState signalState() {
            if (status != Status.RECORDED) {
                return SignalState.NO_READING;
            }
            if (xG == 0d && xE == 0d) {
                return SignalState.NO_APPLICABLE_SIGNAL;
            }
            return resolved() ? SignalState.MEASURED_VALUE : SignalState.BEYOND_INSTRUMENT_RESOLUTION;
        }
    }
}
