package dev.stannismod.stellurgy.ship.decision;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition;
import dev.stannismod.stellurgy.api.sensor.ContactTolerance;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import java.util.*;

/** Typed archetype inputs; this save representation is not an external archetype-file format. */
public final class DecisionDoctrine {
    public final DecisionLadder ladder;
    public final ContactTolerance tolerance;
    public final Map<Subsystem, PartThresholds> conditions;

    public DecisionDoctrine(DecisionLadder ladder, ContactTolerance tolerance, Map<Subsystem, PartThresholds> conditions) {
        this.ladder = Objects.requireNonNull(ladder);
        this.tolerance = Objects.requireNonNull(tolerance);
        Map<Subsystem, PartThresholds> copy = new EnumMap<>(Subsystem.class);
        copy.putAll(conditions);
        for (PartThresholds thresholds : copy.values()) Objects.requireNonNull(thresholds);
        for (DecisionLadder.Rung rung : ladder.rungs) for (DecisionPredicate predicate : rung.predicates)
            if (predicate.conditionSubsystem().isPresent() && !copy.containsKey(predicate.conditionSubsystem().get()))
                throw new IllegalArgumentException("condition predicate needs explicit archetype thresholds");
        this.conditions = Collections.unmodifiableMap(copy);
    }

    /** A missing part survey remains unknown; it is not a lost subsystem. */
    public Map<Subsystem, Condition> assess(Map<Subsystem, List<Double>> ownParts) {
        Map<Subsystem, Condition> result = new EnumMap<>(Subsystem.class);
        conditions.forEach((subsystem, thresholds) -> {
            List<Double> parts = ownParts.get(subsystem);
            if (parts != null) result.put(subsystem, thresholds.assess(parts));
        });
        return result;
    }

    public static final class PartThresholds {
        public final double minimumIntactFractionForWorking;
        public final double minimumFunctioningFraction;
        public PartThresholds(double minimumIntactFractionForWorking, double minimumFunctioningFraction) {
            if (!Double.isFinite(minimumIntactFractionForWorking) || minimumIntactFractionForWorking < 0
                    || minimumIntactFractionForWorking > 1 || !Double.isFinite(minimumFunctioningFraction)
                    || minimumFunctioningFraction < 0 || minimumFunctioningFraction > 1)
                throw new IllegalArgumentException("part thresholds must be fractions");
            this.minimumIntactFractionForWorking = minimumIntactFractionForWorking;
            this.minimumFunctioningFraction = minimumFunctioningFraction;
        }
        public Condition assess(Collection<Double> parts) {
            int intact = 0, functioning = 0;
            for (double damage : parts) {
                if (!Double.isFinite(damage) || damage < 0 || damage > 1)
                    throw new IllegalArgumentException("invalid own part measurement");
                if (damage == 0) intact++;
                if (damage < 1) functioning++;
            }
            if (functioning == 0 || (double) functioning / parts.size() < minimumFunctioningFraction) return Condition.LOST;
            return (double) intact / parts.size() >= minimumIntactFractionForWorking ? Condition.WORKING : Condition.DEGRADED;
        }
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("ladder", ladder.write());
        tag.setDouble("firstDamageFraction", tolerance.firstStepFraction);
        tag.setDouble("secondDamageFraction", tolerance.secondStepFraction);
        tag.setDouble("forgivenessFractionPerTick", tolerance.forgivenessFractionPerTick);
        NBTTagList policies = new NBTTagList();
        conditions.forEach((subsystem, thresholds) -> {
            NBTTagCompound row = new NBTTagCompound();
            row.setString("subsystem", subsystem.name());
            row.setDouble("minimumIntactFractionForWorking", thresholds.minimumIntactFractionForWorking);
            row.setDouble("minimumFunctioningFraction", thresholds.minimumFunctioningFraction);
            policies.appendTag(row);
        });
        tag.setTag("partThresholds", policies);
        return tag;
    }

    public static DecisionDoctrine read(NBTTagCompound tag) {
        if (!tag.hasKey("ladder", 10) || !tag.hasKey("partThresholds", 9)
                || !tag.hasKey("firstDamageFraction", 6) || !tag.hasKey("secondDamageFraction", 6)
                || !tag.hasKey("forgivenessFractionPerTick", 6))
            throw new IllegalArgumentException("saved doctrine lacks explicit ladder, thresholds or tolerance");
        Map<Subsystem, PartThresholds> conditions = new EnumMap<>(Subsystem.class);
        NBTTagList rows = tag.getTagList("partThresholds", 10);
        for (int i = 0; i < rows.tagCount(); i++) {
            NBTTagCompound row = rows.getCompoundTagAt(i);
            if (!row.hasKey("minimumIntactFractionForWorking", 6) || !row.hasKey("minimumFunctioningFraction", 6))
                throw new IllegalArgumentException("saved subsystem lacks explicit thresholds");
            Subsystem subsystem = Subsystem.valueOf(row.getString("subsystem"));
            if (conditions.put(subsystem, new PartThresholds(row.getDouble("minimumIntactFractionForWorking"),
                    row.getDouble("minimumFunctioningFraction"))) != null)
                throw new IllegalArgumentException("duplicate subsystem thresholds");
        }
        return new DecisionDoctrine(DecisionLadder.read(tag.getCompoundTag("ladder")), new ContactTolerance(
                tag.getDouble("firstDamageFraction"), tag.getDouble("secondDamageFraction"),
                tag.getDouble("forgivenessFractionPerTick")), conditions);
    }
}
