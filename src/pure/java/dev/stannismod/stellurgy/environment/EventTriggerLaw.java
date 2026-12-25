package dev.stannismod.stellurgy.environment;

import java.util.List;

/**
 * The comparator's local trigger and release law: pure functions over the instrument's OWN observed
 * magnetic-field magnitudes at its site, never over an event schedule, an event id, {@code phi} or a site
 * predicate. Trigger arms from a full finite baseline buffer of at least {@code minSamples} pre-trigger
 * observations whose mean exceeds zero, and fires when the current local {@code |B|} deviates from that
 * baseline mean by at least {@code relativeThreshold} (fraction, dimensionless). Release is a Schmitt
 * hysteresis threshold at {@link #RELEASE_FRACTION} of the trigger threshold measured against the
 * trigger-time baseline mean: it is a strict {@code <} comparison, while triggering is {@code >=}, so the
 * dead band between the two never chatters.
 */
public final class EventTriggerLaw {

    /**
     * Schmitt release fraction of the trigger threshold, dimensionless. Half the trigger threshold:
     * for the ruled sine-squared substorm envelope and the Earth-like tail's measured off-centre field
     * swing, local {@code |B|} crosses 5% of baseline at about 9% of the event and falls back below 2.5%
     * only at about 94% — so a release at half the threshold closes the window after the event's main
     * phase has decayed rather than on a mid-rise wiggle, while still closing before a later quiet window
     * can dilute the record's precision statement.
     */
    public static final double RELEASE_FRACTION = 0.5d;

    private EventTriggerLaw() {
    }

    /** Release threshold fraction derived from the trigger threshold fraction (0.5 × trigger). */
    public static double releaseThresholdFor(double relativeThreshold) {
        if (Double.isNaN(relativeThreshold) || Double.isInfinite(relativeThreshold) || relativeThreshold < 0d) {
            throw new IllegalArgumentException("relative trigger threshold must be finite and non-negative: "
                    + relativeThreshold);
        }
        return RELEASE_FRACTION * relativeThreshold;
    }

    /**
     * The baseline mean of pre-trigger samples (arithmetic mean in sample order). Requires a non-null,
     * non-empty list of finite non-negative field magnitudes in tesla; throws on invalid input rather than
     * substituting a stand-in baseline.
     */
    public static double referenceMean(List<Double> preTriggerSamples) {
        if (preTriggerSamples == null || preTriggerSamples.isEmpty()) {
            throw new IllegalArgumentException("baseline mean needs at least one observed sample");
        }
        double sum = 0d;
        for (Double sample : preTriggerSamples) {
            if (sample == null || Double.isNaN(sample) || Double.isInfinite(sample) || sample < 0d) {
                throw new IllegalArgumentException("baseline samples must be finite non-negative magnitudes: "
                        + sample);
            }
            sum += sample;
        }
        return sum / preTriggerSamples.size();
    }

    /**
     * Whether local {@code currentB} (tesla, finite, non-negative) should start a triggered window from
     * the pre-trigger buffer {@code preTriggerSamples}: requires at least {@code minSamples} samples,
     * a positive baseline mean, and {@code |currentB − mean| / mean >= relativeThreshold}.
     */
    public static boolean shouldTrigger(List<Double> preTriggerSamples, int minSamples,
                                        double currentB, double relativeThreshold) {
        if (minSamples < 1) {
            throw new IllegalArgumentException("minSamples must be at least 1, got " + minSamples);
        }
        if (Double.isNaN(currentB) || Double.isInfinite(currentB) || currentB < 0d) {
            throw new IllegalArgumentException("current field magnitude must be finite and non-negative: " + currentB);
        }
        releaseThresholdFor(relativeThreshold);
        if (preTriggerSamples == null || preTriggerSamples.size() < minSamples) {
            return false;
        }
        double mean = referenceMean(preTriggerSamples);
        if (!(mean > 0d)) {
            return false;
        }
        return Math.abs(currentB - mean) / mean >= relativeThreshold;
    }

    /**
     * Whether the quiet re-arm interval after a closed window has elapsed: always true when no window
     * has closed yet ({@code lastClosedSpaceTick < 0}); otherwise requires non-negative {@code nowSpaceTick}
     * and {@code nowSpaceTick - lastClosedSpaceTick >= refractoryTicks}.
     */
    public static boolean refractoryElapsed(long nowSpaceTick, long lastClosedSpaceTick, long refractoryTicks) {
        if (refractoryTicks < 0L) {
            throw new IllegalArgumentException("refractory ticks must be non-negative: " + refractoryTicks);
        }
        if (lastClosedSpaceTick < 0L) {
            return true;
        }
        if (nowSpaceTick < lastClosedSpaceTick) {
            return false;
        }
        return nowSpaceTick - lastClosedSpaceTick >= refractoryTicks;
    }

    /**
     * Local event-end release test against the trigger-time baseline mean: true iff
     * {@code |currentB − triggerReferenceB| / triggerReferenceB < releaseThreshold} (strict {@code <}).
     */
    public static boolean released(double currentB, double triggerReferenceB, double releaseThreshold) {
        if (Double.isNaN(currentB) || Double.isInfinite(currentB) || currentB < 0d) {
            throw new IllegalArgumentException("current field magnitude must be finite and non-negative: " + currentB);
        }
        if (Double.isNaN(triggerReferenceB) || Double.isInfinite(triggerReferenceB) || !(triggerReferenceB > 0d)) {
            throw new IllegalArgumentException("trigger reference field must be positive finite tesla: "
                    + triggerReferenceB);
        }
        if (Double.isNaN(releaseThreshold) || Double.isInfinite(releaseThreshold) || releaseThreshold < 0d) {
            throw new IllegalArgumentException("release threshold must be finite and non-negative: " + releaseThreshold);
        }
        return Math.abs(currentB - triggerReferenceB) / triggerReferenceB < releaseThreshold;
    }
}
