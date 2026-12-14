package dev.stannismod.stellurgy.api.sensor;

/**
 * Explicit installation policy. Damage and forgiveness are fractions of its full shield/hull strength.
 */
public final class ContactTolerance {
    public final double firstStepFraction;
    public final double secondStepFraction;
    public final double forgivenessFractionPerTick;

    public ContactTolerance(double firstStepFraction, double secondStepFraction,
                            double forgivenessFractionPerTick) {
        if (!Double.isFinite(firstStepFraction) || firstStepFraction < 0.0D
                || !Double.isFinite(secondStepFraction) || secondStepFraction < firstStepFraction
                || !Double.isFinite(forgivenessFractionPerTick) || forgivenessFractionPerTick < 0.0D) {
            throw new IllegalArgumentException("invalid contact tolerance");
        }
        this.firstStepFraction = firstStepFraction;
        this.secondStepFraction = secondStepFraction;
        this.forgivenessFractionPerTick = forgivenessFractionPerTick;
    }
}
