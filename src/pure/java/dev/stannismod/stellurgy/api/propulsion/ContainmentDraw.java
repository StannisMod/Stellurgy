package dev.stannismod.stellurgy.api.propulsion;

/**
 * What holding a plasma chamber's wall COSTS, per containment unit, per tick — and the state its
 * store answers from (C32). Two legs, both sustained:
 *
 * <ul>
 * <li><b>Wall maintenance</b> — a flat {@code SE/tick per m²} of field surface, split between the
 * units that hold it. Same law, same coefficient as a spherical emitter's own per-surface cost; a
 * wall is an emitter bent into a box.</li>
 * <li><b>Absorption recovery</b> — the fraction of the wall's loading the unit must re-cohere,
 * linear in the loading the plasma puts on the wall. This is the leg that scales with the burn:
 * an idle chamber costs its maintenance, a burning one costs maintenance plus what it absorbs.</li>
 * </ul>
 *
 * <p>The conversion rate and the store decide the equilibrium: loading whose draw the unit's own
 * FE→SE conversion covers is indefinitely sustainable; loading past that is a BURST the store
 * buys seconds of. The failure ladder reads the same two numbers the draw does — the store's level
 * and the loading fraction — so the gauges a pilot watches are the quantities the economy actually
 * spends.</p>
 *
 * <p>All parameters, no defaults: the machine's own knobs and tier factors are passed by each
 * caller, and every quantity is SE per tick unless its name says otherwise.</p>
 */
public final class ContainmentDraw {

    private ContainmentDraw() {
    }

    /**
     * SE/tick one unit pays to hold its share of the wall: {@code perSquareMetre · A_field / units}.
     * The units split the chamber's surface between them, so the total is the whole surface's cost
     * however many units hold it — and a chamber short of units is refused at assembly, so no unit
     * is ever billed for more wall than its reach.
     */
    public static double maintenancePerTickPerUnit(double fieldAreaSquareMetres, int units,
                                                   double maintenancePerSquareMetre) {
        if (units <= 0 || !(fieldAreaSquareMetres >= 0) || !(maintenancePerSquareMetre >= 0)) {
            return 0;
        }
        return maintenancePerSquareMetre * fieldAreaSquareMetres / units;
    }

    /**
     * SE/tick one unit pays to re-cohere the share of the wall's capacity in use:
     * {@code loadingFraction · recoveryPerUnit · tierFactor}. The fraction is of the chamber's
     * {@code w_cap} — the same quantity the warning rung reads — so recovery is priced against
     * capacity and not against whatever the plasma happens to be doing this second.
     */
    public static double recoveryPerTickPerUnit(double loadingFraction, double recoveryPerUnit,
                                                double tierFactor) {
        if (!(loadingFraction >= 0) || !(recoveryPerUnit >= 0) || !(tierFactor > 0)) {
            return 0;
        }
        return loadingFraction * recoveryPerUnit * tierFactor;
    }

    /** SE/tick the unit's own FE→SE conversion yields at its tier. */
    public static double conversionPerTick(double conversionPerUnit, double tierFactor) {
        if (!(conversionPerUnit >= 0) || !(tierFactor > 0)) {
            return 0;
        }
        return conversionPerUnit * tierFactor;
    }

    /** SE the unit's store holds at its tier. */
    public static double storeCapacity(double storePerUnit, double tierFactor) {
        if (!(storePerUnit >= 0) || !(tierFactor > 0)) {
            return 0;
        }
        return storePerUnit * tierFactor;
    }

    /** SE the store must hold before the wall raises: {@code capacity · activationFraction}. */
    public static double activationSe(double storeCapacitySe, double activationFraction) {
        return Math.ceil(storeCapacitySe * activationFraction);
    }

    /**
     * The loading fraction at which the unit's conversion exactly pays its draw — the boundary of
     * indefinite sustainability. Loading below it refills the store; loading above it is a burst
     * the store pays for. Infinite when the unit has no recovery leg to pay.
     */
    public static double sustainableLoadingFraction(double conversionPerTickSe, double maintenancePerTickSe,
                                                    double recoveryPerUnit, double tierFactor) {
        double recovery = recoveryPerUnit * tierFactor;
        if (recovery <= 0) {
            return conversionPerTickSe >= maintenancePerTickSe
                    ? Double.POSITIVE_INFINITY : 0;
        }
        if (conversionPerTickSe <= maintenancePerTickSe) {
            return 0;
        }
        return (conversionPerTickSe - maintenancePerTickSe) / recovery;
    }

    /**
     * SE/tick the store gains (positive) or loses (negative) at this loading:
     * {@code conversion − maintenance − recovery}. The sign of this number is the store's verdict on
     * the burn the wall is holding.
     */
    public static double netSePerTick(double conversionPerTickSe, double maintenancePerTickSe,
                                      double loadingFraction, double recoveryPerUnit, double tierFactor) {
        return conversionPerTickSe - maintenancePerTickSe
                - recoveryPerTickPerUnit(loadingFraction, recoveryPerUnit, tierFactor);
    }

    /**
     * Ticks the store's headroom buys at a draining net rate: {@code availableSe / drain}. The
     * transient a full-step into overload survives — the number a pilot flying past the
     * sustainable bound is spending.
     */
    public static double ticksOfHeadroom(double availableSe, double netSePerTick) {
        if (!(availableSe >= 0)) {
            return 0;
        }
        if (netSePerTick >= 0) {
            return Double.POSITIVE_INFINITY;
        }
        return availableSe / -netSePerTick;
    }

    /**
     * Whether the unit's wall is up, from its store: the corpus's own field hysteresis. A raised
     * wall holds until the store is EMPTY; a fallen one re-raises only at the activation energy —
     * so the wall never flickers at a threshold, and re-raising is a real refill, not a tick's luck.
     */
    public static boolean shouldHoldWall(double storeSe, double activationSe, boolean currentlyUp) {
        return currentlyUp ? storeSe > 0 : storeSe >= activationSe;
    }

    /**
     * Whether the unit is on the WARNING rung: loading past {@code warningLoadingFraction} of the
     * wall's capacity, or the store below {@code warningStoreFraction} and falling. The control
     * system argues from this state; it never refuses — the pilot can keep pushing, and the wall
     * answers (D487-12's rider).
     */
    public static boolean isWarning(double loadingFraction, double warningLoadingFraction,
                                    double storeSe, double storeCapacitySe, double warningStoreFraction,
                                    boolean storeFalling) {
        boolean hot = loadingFraction > warningLoadingFraction;
        boolean draining = storeSe < storeCapacitySe * warningStoreFraction && storeFalling;
        return hot || draining;
    }
}
