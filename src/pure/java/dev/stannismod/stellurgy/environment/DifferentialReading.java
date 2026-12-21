package dev.stannismod.stellurgy.environment;

/**
 * One differential reading: the law's statement of what a gradiometer reads at one point, one
 * tick, under one control configuration. Immutable; built only by the response law.
 *
 * <p>The members and what each is:
 * <ul>
 * <li>{@code xG}, {@code xE} — the site's curvature projections, the −n n second derivatives of
 * the tidal contraction K and the Maxwell scalar I, in s⁻⁴ m⁻² and T² m⁻². These are the
 * reduction's regressors: the channels a record series carries. Under {@code FIELD_OFF} the
 * electromagnetic source is nulled and {@code xE} is 0, which is the control doing its work, not
 * a missing value.</li>
 * <li>{@code yPhi} — the law's prediction of the phi reading, s⁻²: the algebraic
 * A_g xG + A_e xE for a natural site, the retarded response of the source region for an
 * engineered source. The two are one law's two regimes, decided by the nonlocal ratio below —
 * never two laws.</li>
 * <li>{@code matterSystematic} — the classical tidal projection along n of the apparatus masses
 * the caller stated, s⁻², Σ G m (3(n·d̂)²−1)/d³. The reduction subtracts it; the masses and
 * positions that were not stated are not modelled.</li>
 * <li>{@code nonlocalRatio} — ℓ divided by the tightest source scale the sample reveals (the
 * tail's sheet half-thickness, the K- or I-curvature scale, the source radius for an engineered
 * source). ≪ 1 states the adiabatic regime where the algebraic relation holds; ≫ 1 states the
 * retarded regime a compact source is in. The reading carries the ratio so the caller — not the
 * law — judges the regime; where no curvature exists to scale, the ratio is 0, which is the
 * correction it would receive being zero.</li>
 * <li>{@code temporalRatio} — τ divided by the fastest event scale the sample reveals (the
 * tail's stated event duration, the tidal field's own evolution between this tick and the next).
 * The quasi-static statement, carried for the caller to check; a source set the model holds
 * static between the two ticks gives 0.</li>
 * <li>{@code control} — the configuration the reading was taken under; the differences and sums
 * of readings under paired configurations are the controls' identities.</li>
 * </ul></p>
 */
public final class DifferentialReading {

    private final double xGS4PerM2;
    private final double xET2PerM2;
    private final double yPhiS2;
    private final double matterSystematicS2;
    private final double nonlocalRatio;
    private final double temporalRatio;
    private final ControlConfiguration control;

    private DifferentialReading(double xGS4PerM2, double xET2PerM2, double yPhiS2,
                                double matterSystematicS2, double nonlocalRatio,
                                double temporalRatio, ControlConfiguration control) {
        this.xGS4PerM2 = xGS4PerM2;
        this.xET2PerM2 = xET2PerM2;
        this.yPhiS2 = yPhiS2;
        this.matterSystematicS2 = matterSystematicS2;
        this.nonlocalRatio = nonlocalRatio;
        this.temporalRatio = temporalRatio;
        this.control = control;
    }

    static DifferentialReading of(double xGS4PerM2, double xET2PerM2, double yPhiS2,
                                  double matterSystematicS2, double nonlocalRatio,
                                  double temporalRatio, ControlConfiguration control) {
        return new DifferentialReading(xGS4PerM2, xET2PerM2, yPhiS2, matterSystematicS2,
                nonlocalRatio, temporalRatio, control);
    }

    /** The gravitational curvature projection X_g, s⁻⁴ m⁻². */
    public double xGS4PerM2() {
        return xGS4PerM2;
    }

    /** The electromagnetic curvature projection X_e, T² m⁻². */
    public double xET2PerM2() {
        return xET2PerM2;
    }

    /** The predicted phi reading, s⁻². */
    public double yPhiS2() {
        return yPhiS2;
    }

    /** The apparatus masses' classical tidal projection along the reading axis, s⁻². */
    public double matterSystematicS2() {
        return matterSystematicS2;
    }

    /** ℓ over the tightest source scale the sample reveals, dimensionless. */
    public double nonlocalRatio() {
        return nonlocalRatio;
    }

    /** τ over the fastest event scale the sample reveals, dimensionless. */
    public double temporalRatio() {
        return temporalRatio;
    }

    /** The control configuration this reading was taken under. */
    public ControlConfiguration control() {
        return control;
    }
}
