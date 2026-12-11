package dev.stannismod.stellurgy.util;

import java.util.function.IntToDoubleFunction;

/** The discrete vertical climb used to price a classic rocket's remaining ascent. */
public final class ClassicAscent {
    private ClassicAscent() { }

    /**
     * Powered steps burn before accelerating, followed by unpowered upward coast.
     * The caller supplies the acceleration after each numbered burn, starting at 1.
     * Height is displacement to the transfer line, velocity is blocks/tick and
     * gravity is blocks/tick squared. Crossing, rather than equality, reaches it.
     */
    public static boolean reachesTransferLine(double heightBlocks, double velocityBlocksPerTick,
            double gravityBlocksPerTickSquared, int poweredTicks,
            IntToDoubleFunction accelerationAfterBurn) {
        if (!Double.isFinite(heightBlocks) || !Double.isFinite(velocityBlocksPerTick)
                || !Double.isFinite(gravityBlocksPerTickSquared)
                || gravityBlocksPerTickSquared < 0 || poweredTicks < 0) {
            throw new IllegalArgumentException("invalid ascent quantities");
        }
        double climbed = 0;
        double velocity = velocityBlocksPerTick;
        for (int step = 0; step < poweredTicks; step++) {
            double acceleration = accelerationAfterBurn.applyAsDouble(step + 1);
            if (!Double.isFinite(acceleration)) {
                throw new IllegalArgumentException("non-finite powered acceleration");
            }
            velocity += acceleration;
            climbed += velocity;
            if (climbed > heightBlocks) return true;
        }
        if (climbed > heightBlocks) return true;
        if (velocity <= 0) return false;
        if (gravityBlocksPerTickSquared == 0) return true;
        double risingTicks = Math.max(0, Math.ceil(velocity / gravityBlocksPerTickSquared) - 1);
        double coast = risingTicks * velocity
                - gravityBlocksPerTickSquared * risingTicks * (risingTicks + 1) / 2;
        return climbed + coast > heightBlocks;
    }
}
