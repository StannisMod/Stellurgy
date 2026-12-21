package dev.stannismod.stellurgy.environment;

import java.util.Optional;

/**
 * The magnetotail-site predicate (C24's BODY-15, C33's DIFF-2): the conjunction over the tail's
 * own structure descriptors — the legs ruled for the tail condition, written in the coherent
 * region scale L and the event duration τ beside field variability and plasma density, so that
 * no threshold excludes the home tail and the physics ranks home (coarse) below a giant
 * (precise) without either failing.
 *
 * <p>The legs, in the order they fail:
 * <ol>
 * <li><b>A tail at all.</b> The sample reports a magnetotail member — the point is inside some
 * body's tail. No member, no site; the absence is a fact about the place, never a stand-in
 * value.</li>
 * <li><b>Structure the apparatus resolves.</b> The tail's coherent-region scale L is at least
 * the instrument's baseline: the variation the site supplies is wider than the apparatus
 * measuring it.</li>
 * <li><b>Events at least one reference window long.</b> The event duration τ is at least the
 * reference window (3600 s), INCLUSIVE — the home tail's derived τ is exactly 3600 s and sits on
 * the boundary by the derivation's own construction, so the comparison must not round it off the
 * qualifying side. A gas giant's τ (three days at the Jupiter-like anchor) clears the leg by 72×;
 * home clears it by zero margin and yields a coarse coefficient, which is the ruled ranking, not
 * a defect.</li>
 * <li><b>The field varies.</b> The tail's field variability is positive: the site supplies
 * independent variation over the window — a static field is a measurement of nothing
 * time-dependent.</li>
 * <li><b>The current sheet's neighbourhood, not the far lobes.</b> The plasma density is at
 * least halfway up the tail's own universal Harris profile — 0.275 cm⁻³, midway between the
 * lobes' 0.05 and the sheet's 0.5, the densities every derived tail carries. The sheet is where
 * the response's spatial structure is (the curvature through the field zero); the far lobes are
 * where it is not. The threshold is on the tail's own profile, not on any body's name.</li>
 * </ol></p>
 *
 * <p>One predicate, two inputs (C24's BODY-16), as for the saddle. The baseline is the caller's
 * instrument parameter.</p>
 */
public final class MagnetotailPredicate {

    /**
     * Halfway up the universal Harris density profile, cm⁻³: (0.5 + 0.05)/2, midway between the
     * sheet density and the lobe density every derived tail carries. The sheet's neighbourhood
     * (within about 0.88 sheet half-thicknesses of the centre, where sech² ≥ 1/2) is what this
     * selects.
     */
    public static final double SHEET_NEIGHBOURHOOD_DENSITY_PER_CM3 = 0.275d;

    private MagnetotailPredicate() {
    }

    /**
     * Whether the environment one sample reports is a qualifying magnetotail site.
     *
     * @param environment the sample at the point in question
     * @param baselineM   the instrument's baseline, metres; must be positive
     */
    public static boolean qualifies(LocalEnvironment environment, double baselineM) {
        if (environment == null || !(baselineM > 0d)) {
            throw new IllegalArgumentException("the predicate needs a sample and a positive baseline");
        }
        Optional<LocalMagnetotail> member = environment.magnetotail();
        if (!member.isPresent()) {
            return false;
        }
        LocalMagnetotail tail = member.get();
        if (!(tail.coherentRegionScaleM() >= baselineM)) {
            return false;
        }
        // Inclusive on purpose: the home tail sits exactly on this boundary, and no threshold of
        // this predicate may exclude it.
        if (!(tail.eventDurationS() >= GradiometerNoise.REFERENCE_WINDOW_S)) {
            return false;
        }
        if (!(tail.fieldVariability() > 0d)) {
            return false;
        }
        return tail.plasmaDensityPerCm3() >= SHEET_NEIGHBOURHOOD_DENSITY_PER_CM3;
    }
}
