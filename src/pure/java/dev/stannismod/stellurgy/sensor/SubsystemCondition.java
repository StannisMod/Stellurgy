package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition;

import java.util.Collection;

/**
 * Player-installation condition from the damage/existence of its own known parts.
 */
public final class SubsystemCondition {
    private SubsystemCondition() {
    }

    public static Condition ofDamage(Collection<Double> partDamageFractions) {
        boolean intact = true;
        boolean remaining = false;
        for (double fraction : partDamageFractions) {
            if (!Double.isFinite(fraction) || fraction < 0.0D || fraction > 1.0D) {
                throw new IllegalArgumentException("invalid part damage fraction: " + fraction);
            }
            intact &= fraction == 0.0D;
            remaining |= fraction < 1.0D;
        }
        return !remaining ? Condition.LOST : intact ? Condition.WORKING : Condition.DEGRADED;
    }
}
