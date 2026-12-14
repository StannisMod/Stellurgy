package dev.stannismod.stellurgy.ship.control;

/**
 * The flight computer's periodic-work timing, as a decision the hull does not change: a round the
 * computer runs on a period is phased by the SHIP'S OWN seed — the durable id's low bits — never
 * aligned on the shared world clock, so a fleet of craft spreads the same work over the period
 * instead of stacking every hull walk onto one tick. The period itself is never jittered: the phase
 * carries the spread, and moving the period would change how long a change can go unseen.
 */
public final class FlightComputerCadence {

    private FlightComputerCadence() {}

    /**
     * Whether the round keyed on the ship's identity — the mass round and the load round — is due
     * at world time {@code now}: {@code now} has reached this ship's phase within the period.
     *
     * @param seed        the ship's durable id, low bits; two ships fire together only when their
     *                    seeds are congruent modulo the period
     * @param periodTicks the round's period, ticks; positive
     */
    public static boolean identityRoundDue(long now, long seed, int periodTicks) {
        long phase = Math.floorMod(seed, periodTicks);
        return Math.floorMod(now + phase, periodTicks) == 0L;
    }
}
