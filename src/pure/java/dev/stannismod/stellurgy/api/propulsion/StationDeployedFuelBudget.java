package dev.stannismod.stellurgy.api.propulsion;

/**
 * The station-deployed flight's fuel adequacy: whether the propellant aboard, spent at a steady
 * rate, carries the craft the distance it switches to orbit at (MECH-RASM-03's fixed-climb
 * {@code NOFUEL} gate, over the drain law C10 STAT-33). The unmanned vehicle assembler asks this
 * of a scanned craft with its tanks full before it will build one.
 *
 * <p>The flight this models is a constant-acceleration climb — the SD rocket's own entity motion,
 * about 0.005 blocks/tick² — over the roughly 128 blocks after which the craft switches to orbit,
 * so the burn's length comes from the drain law and the distance from {@code s = a·t²/2}. It is a
 * budget, not a trajectory: the classic ascent's own law, tick by tick with the mass falling as
 * the propellant burns, is ClassicAscent's, which this deliberately does not model.</p>
 */
public final class StationDeployedFuelBudget {

    /** blocks/tick²: the SD flight's constant climb acceleration, as the entity's own motion applies it. */
    public static final double ACCELERATION_BLOCKS_PER_TICK_SQUARED = 0.005;

    /** blocks: the distance after which the SD rocket switches to orbit. */
    public static final double SWITCH_DISTANCE_BLOCKS = 128.0;

    private StationDeployedFuelBudget() {
    }

    /**
     * Whether {@code propellantKg} kilograms, ejected at {@code ejectedKgPerTick} kilograms per
     * tick, burn long enough for the constant acceleration to carry the craft
     * {@link #SWITCH_DISTANCE_BLOCKS} blocks. A craft that ejects nothing is refused outright: no
     * burn means no climb, whatever is in the tanks.
     */
    public static boolean reachesSwitchDistance(double propellantKg, double ejectedKgPerTick) {
        if (!(ejectedKgPerTick > 0)) {
            return false;
        }
        double burnTicks = propellantKg / ejectedKgPerTick;
        double climbBlocks = 0.5 * ACCELERATION_BLOCKS_PER_TICK_SQUARED * burnTicks * burnTicks;
        return climbBlocks >= SWITCH_DISTANCE_BLOCKS;
    }
}
