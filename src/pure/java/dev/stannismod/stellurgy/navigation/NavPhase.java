package dev.stannismod.stellurgy.navigation;

/**
 * The deterministic per-position phase a navigation console's periodic server work is smeared
 * over: {@code phase(x, y, z, period)} is a fixed function of the console's block position and the
 * work's period, with every value in {@code [0, period)}.
 *
 * <p>Periodic work keyed on a shared clock fires for every sender in the same tick, and the peak
 * is the machine count times the per-tick work. Smearing the phase over the period spreads that
 * peak — and a phase derived from the position (rather than drawn at random) is stable across
 * restarts, so a console's rhythm does not reshuffle every time the world loads.</p>
 */
public final class NavPhase {

    private NavPhase() {
    }

    /**
     * The phase of the block at {@code (x, y, z)} in a cycle of {@code period} ticks:
     * {@code floorMod(31x + 17y + 13z, period)}. The multipliers are odd and coprime to common
     * small periods, so neighbouring positions land on different phases instead of marching in
     * step.
     */
    public static int phase(int x, int y, int z, int period) {
        return (int) Math.floorMod(x * 31L + y * 17L + z * 13L, (long) period);
    }
}
