package dev.stannismod.stellurgy.environment;

/**
 * The saddle-site predicate (C24's BODY-15, C33's DIFF-2): a CONJUNCTION over what the sample
 * reports, never a body type and never an address list. A type test is a proxy for a conjunction
 * nobody wrote down; this one is written down, so a saddle nobody authored — any two masses,
 * anywhere — is found by the same legs.
 *
 * <p>The legs, in the order they fail:
 * <ol>
 * <li><b>Tidal structure the instrument can see.</b> The tidal gradient is at least the
 * one-hour gradiometer floor. Empty space is also low-|g| — that alone qualifies nothing — and
 * this leg is the one empty space fails: at the Earth/Moon force-zero the gradient
 * (2.36e-10 s⁻²) stands 708× above the floor, while interplanetary far-field space falls below
 * it.</li>
 * <li><b>Near the force-zero.</b> |g| — the INERTIAL net gravitational resultant, never a
 * rotating-frame effective potential — is no larger than the differential pull across the
 * instrument's baseline (tidal gradient × baseline): within about one baseline of wherever the
 * masses have put the zero THIS TICK. The region moves with the masses; nothing stores where it
 * was. The saddle is not an equilibrium — a platform there drifts and station-keeps — and it is
 * not L1 and not a zero tidal tensor: low |g| is this leg's contribution, not the whole
 * predicate.</li>
 * <li><b>No magnetotail.</b> The sample reports no tail member here, so the electromagnetic term
 * of the law is suppressed at this site and the field-off control isolates it exactly. This leg
 * fails inside any tail the sampler reports.</li>
 * </ol></p>
 *
 * <p>One predicate, two inputs (C24's BODY-16): a mechanic evaluates it against the true
 * environment, a readout against the knowledge model — the same conjunction over the same
 * members, never two predicate sets. The baseline is the caller's instrument parameter.</p>
 */
public final class SaddlePredicate {

    private SaddlePredicate() {
    }

    /**
     * Whether the environment one sample reports is a qualifying saddle site.
     *
     * @param environment the sample at the point in question
     * @param baselineM   the instrument's baseline, metres; must be positive
     */
    public static boolean qualifies(LocalEnvironment environment, double baselineM) {
        if (environment == null || !(baselineM > 0d)) {
            throw new IllegalArgumentException("the predicate needs a sample and a positive baseline");
        }
        java.util.Optional<LocalGravity> gravity = environment.gravity();
        if (!gravity.isPresent()) {
            return false;
        }
        LocalGravity g = gravity.get();
        // Leg 1: tidal structure above the reference-window floor — the discriminator against
        // empty space, which is low-|g| without being a saddle.
        if (!(g.tidalGradientMagnitude() >= GradiometerNoise.floorOverS2(GradiometerNoise.REFERENCE_WINDOW_S))) {
            return false;
        }
        // Leg 2: within about one baseline of the inertial force-zero.
        if (!(g.accelerationMagnitude() <= g.tidalGradientMagnitude() * baselineM)) {
            return false;
        }
        // Leg 3: no tail member — the electromagnetic contribution suppressed at this arm.
        return !environment.magnetotail().isPresent();
    }
}
