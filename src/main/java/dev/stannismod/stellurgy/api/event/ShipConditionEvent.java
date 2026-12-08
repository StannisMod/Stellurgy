package dev.stannismod.stellurgy.api.event;

import dev.stannismod.stellurgy.api.sensor.InstallationId;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Provisional pre-release API. Victim-side server game-thread facts, not cancellable.
 * Concrete because Forge EventBus.java:130 instantiates the subscribed event type during registration.
 */
public class ShipConditionEvent extends Event {
    public enum Subsystem {MOTION, WEAPONS, SENSORS, POWER, SHIELD, THERMAL, COMMS, CREW}

    public enum Condition {WORKING, DEGRADED, LOST}

    public final InstallationId installation;

    protected ShipConditionEvent(InstallationId installation) {
        this.installation = installation;
    }

    public static final class HitTaken extends ShipConditionEvent {
        /**
         * World-space origin of the declared effect; one distributed walk can reach several installations.
         */
        public final Vec3d point;
        /**
         * The actual launch site, when the source supplied one.
         */
        public final java.util.Optional<Vec3d> launchOrigin;
        /**
         * Incoming impact budget at this installation's first affected part.
         */
        public final double energy;
        public final double shieldEnergySpent;
        public final double structuralEnergySpent;

        public HitTaken(InstallationId installation, Vec3d point, Vec3d launchOrigin, double energy,
                        double shieldEnergySpent, double structuralEnergySpent) {
            super(installation);
            this.point = point;
            this.launchOrigin = java.util.Optional.ofNullable(launchOrigin);
            this.energy = energy;
            this.shieldEnergySpent = shieldEnergySpent;
            this.structuralEnergySpent = structuralEnergySpent;
        }
    }

    public static final class SubsystemChanged extends ShipConditionEvent {
        public final Subsystem subsystem;
        public final Condition from;
        public final Condition to;

        public SubsystemChanged(InstallationId installation, Subsystem subsystem, Condition from,
                                Condition to) {
            super(installation);
            this.subsystem = subsystem;
            this.from = from;
            this.to = to;
        }
    }

    /** Raw own-part evidence for archetype thresholds; empty means that survey became unobserved. */
    public static final class PartsChanged extends ShipConditionEvent {
        public final Subsystem subsystem;
        public final java.util.Optional<java.util.List<Double>> damageFractions;
        public PartsChanged(InstallationId installation, Subsystem subsystem, java.util.List<Double> damageFractions) {
            super(installation);
            this.subsystem = subsystem;
            this.damageFractions = damageFractions == null ? java.util.Optional.empty()
                    : java.util.Optional.of(java.util.Collections.unmodifiableList(new java.util.ArrayList<>(damageFractions)));
        }
    }
}
