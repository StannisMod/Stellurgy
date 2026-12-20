package dev.stannismod.stellurgy.measurement;

/**
 * The well-known measured quantities of the hyperphysics research chain, each grounded in an already
 * ruled decision. A quantity lands here only when the corpus fixes its identity and its unit; the
 * coupling coefficients of the field's source law are deliberately absent, because their units follow
 * from the response law, which is not yet chosen — a producer that measures one declares it with
 * {@link MeasuredQuantity#of} and no change here.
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

    private HyperphysicsQuantities() {
    }
}
