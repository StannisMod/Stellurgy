package dev.stannismod.stellurgy.api.propulsion;

/**
 * The rocket's flight arithmetic over plain numbers: the physical constants every consumer
 * agrees on, and the thrust/mass/gravity relations the launch gate and the flight model compute
 * from them.
 *
 * <p>This is the LAW half of the old {@code StatsRocket} (the WeightEngine→WeightTables shape):
 * configuration — the thrust multiplier, the weight system, the minimum launch TWR, whether
 * gravity is felt — is NOT read here. The shell that owns the numbers passes each value it
 * means to judge by, so this class stays movable behind the module boundary.</p>
 */
public final class RocketPhysics {

    private RocketPhysics() {
    }

    /** Standard gravity, m/s². One unit of {@code gravitationalMultiplier} is one standard gravity. */
    public static final float STANDARD_GRAVITY = 9.81f;

    /**
     * Free-fall acceleration in blocks per tick squared, at one standard gravity: vanilla's own
     * {@code motionY -= 0.08} (`EntityLivingBase.travel`).
     *
     * <p>This is 9.81 m/s² and not a stronger gravity, because one tick is <b>90.3 ms</b>, not 50:
     * {@code 0.08 / 0.0903² = 9.81}. Four unrelated vanilla constants agree with that tick length —
     * terminal velocity 3.92 blocks/tick = 43.4 m/s, the jump impulse 0.42 blocks/tick = 4.65 m/s,
     * walking 2.39 m/s, sprinting 3.11 m/s — so the game is SI-consistent at one metre per block and
     * only its SECOND differs from ours. Every derived readout in m/s² converts by dividing a
     * per-tick quantity by 0.0903², never by 0.05².</p>
     *
     * <p>A rocket, a player and a tier-2 ship all fall at this rate. They did not before: the classic
     * ascent used 0.05, the classic descent 0.04905, free flight 0.04 and a ship 0.0245, so a ship
     * descended out from under the crew standing on it.</p>
     */
    public static final double GRAVITY_BLOCKS_PER_TICK_SQUARED = 0.08D;

    /**
     * How long one tier-1 flight tick lasts in the flight's own physics, seconds: the tick vanilla's
     * gravity of 0.08 blocks/tick² takes to be 9.81 m/s² ({@link #GRAVITY_BLOCKS_PER_TICK_SQUARED}). The
     * drain spends propellant over this same tick, so the impulse a tick gives the craft is the
     * impulse its propellant carries away (C10 STAT-33, STAT-24).
     */
    public static final double TICK_SECONDS = Math.sqrt(GRAVITY_BLOCKS_PER_TICK_SQUARED / STANDARD_GRAVITY);

    /**
     * Mass per tick a nozzle must eject to sustain a force, in kilograms: the momentum relation
     * {@code F = ṁ · ve}. A non-positive exhaust velocity or force answers nothing.
     */
    public static double ejectedMassPerTick(double forceNewtons, double exhaustVelocity) {
        return exhaustVelocity > 0 ? Math.max(0, forceNewtons) * TICK_SECONDS / exhaustVelocity : 0;
    }

    /**
     * The gravity actually seen by the flight model, in standard gravities. Reading it through
     * one method is what keeps the launch gate and the flight model from disagreeing about which
     * planet the rocket is on: {@code gravityAffectsFuel = false} pins both to one gee.
     */
    public static float effectiveGravityMultiplier(float gravitationalMultiplier, boolean gravityAffectsFuel) {
        return gravityAffectsFuel ? gravitationalMultiplier : 1f;
    }

    /** Local weight in newtons of a given mass — the force the engines have to beat to hover. */
    public static float weightNewtons(float massKg, float gravitationalMultiplier, boolean gravityAffectsFuel) {
        return massKg * STANDARD_GRAVITY * effectiveGravityMultiplier(gravitationalMultiplier, gravityAffectsFuel);
    }

    /**
     * Thrust-to-weight ratio against a weight in newtons. 0 if the weight is non-positive and the
     * thrust is not: a body with no gravity is left by any thrust at all, so the ratio is
     * effectively infinite there.
     */
    public static float thrustToWeightRatio(long thrustN, float weightN) {
        if (weightN <= 0) {
            return thrustN > 0 ? Float.POSITIVE_INFINITY : 0;
        }
        return thrustN / weightN;
    }
}
