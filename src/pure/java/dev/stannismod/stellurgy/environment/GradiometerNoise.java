package dev.stannismod.stellurgy.environment;

/**
 * The benchmark gradiometer's noise envelope — the instrument the differential response is read
 * against, reduced to the one number its measurements are stated over. The instrument itself is
 * not modelled here; this is the envelope a reading's detectability is judged by.
 *
 * <p>The amplitude spectral density is the conservative GOCE-class figure — 20 mE/√Hz on the
 * less precise of the gradiometer's component pairs (1 E = 1e-9 s⁻², so 20 mE = 20e-12 s⁻² per
 * √Hz; Rummel, Yi &amp; Stummer 2011, Journal of Geodesy 85:777). The reduction to a floor is the
 * matched-filter form for a known-phase in-band template: σ = ASD/√T over an integration window
 * T, the derivation the one-sided convention and the ∫sin² = T/2 identity give.</p>
 */
public final class GradiometerNoise {

    /**
     * 20 mE = 20e-12 s⁻² per √Hz — the conservative component pair's amplitude spectral density.
     */
    public static final double ASD_S2_PER_SQRT_HZ = 20e-12d;

    /**
     * The reference integration window, seconds: one hour. The window the floor is stated over
     * and the window the site predicates' thresholds are stated against — chosen deliberately so
     * that the home planet's own magnetotail event duration (3600 s as derived) sits exactly on
     * the tail predicate's inclusive boundary: no threshold of this envelope excludes the home
     * tail. In the environment chain's day-based clock (one game day is one Earth day) this is
     * 1000 ticks.
     */
    public static final double REFERENCE_WINDOW_S = 3600d;

    private GradiometerNoise() {
    }

    /**
     * The noise floor over an integration window, s⁻²: ASD/√window, the matched-filter reduction.
     *
     * @param windowS the integration window in seconds; must be positive
     */
    public static double floorOverS2(double windowS) {
        if (!(windowS > 0d)) {
            throw new IllegalArgumentException("the integration window must be positive");
        }
        return ASD_S2_PER_SQRT_HZ / Math.sqrt(windowS);
    }
}
