package dev.stannismod.stellurgy.measurement;

/**
 * The well-known measured quantities of the hyperphysics research chain, each grounded in an already
 * ruled decision. A quantity lands here only when the corpus fixes its identity and its unit; the
 * two response couplings landed when the differential-response law was ratified — their units are
 * the law's own — and any further quantity a producer measures that the corpus has not fixed is
 * declared with {@link MeasuredQuantity#of} and no change here.
 */
public final class HyperphysicsQuantities {

    /**
     * What a gradiometer reads: the differential acceleration of separated test masses, stated as a
     * gravity-gradient component. Unit s⁻², the same dimension as a tidal gradient. The instrument is
     * the ruled one (a gravity-mapping gradiometer, one concept for every placement), and this is its
     * primary observable — an indirect readout, never the field value itself.
     *
     * <p>Staleness STOCHASTIC: a reading is a sample of one moment, and the part of it the research
     * chain is after varies with the environment's events, so an old sample gives the rate, never the
     * current state. A holder therefore retains the series, not one best reading.</p>
     */
    public static final MeasuredQuantity GRAVITY_GRADIENT =
            MeasuredQuantity.of("gravityGradient", "s^-2", MeasuredQuantity.Staleness.STOCHASTIC);

    /**
     * The gravitational response coupling A_g of the vacuum's source law — the coefficient turning
     * the tidal contraction's curvature projection into the residual gradient a differential
     * instrument reads, in the law y = A_g X_g + A_e X_e (the differential-response contract's
     * DIFF-1). Unit m² s², the law's own, fixed by its ratification — the identity this vocabulary
     * deferred until a response law existed to fix the unit. Staleness GEOMETRIC: a world constant
     * of the vacuum, stated once in the universe calibration, so a holder keeps the best-precision
     * record of it.
     *
     * <p>No instrument reads this coupling directly: it is recovered by reducing a record series,
     * so the records that carry it are DERIVED_COEFFICIENT ones. A certification that consumes it
     * requires the derived coefficient, never the raw readings it was reduced from.</p>
     */
    public static final MeasuredQuantity RESPONSE_COUPLING_TIDAL =
            MeasuredQuantity.of("responseCouplingTidal", "m^2 s^2", MeasuredQuantity.Staleness.GEOMETRIC);

    /**
     * The electromagnetic response coupling A_e of the vacuum's source law — the coefficient
     * turning the Maxwell scalar's curvature projection into the same residual gradient, the
     * second term of y = A_g X_g + A_e X_e. Unit m² s⁻² T⁻², the law's own. Staleness GEOMETRIC
     * for the same reason as {@link #RESPONSE_COUPLING_TIDAL}, and recovered by reduction the same
     * way — a DERIVED_COEFFICIENT record is what a holder can be certified on.
     */
    public static final MeasuredQuantity RESPONSE_COUPLING_ELECTROMAGNETIC =
            MeasuredQuantity.of("responseCouplingElectromagnetic", "m^2 s^-2 T^-2",
                    MeasuredQuantity.Staleness.GEOMETRIC);

    private HyperphysicsQuantities() {
    }
}
