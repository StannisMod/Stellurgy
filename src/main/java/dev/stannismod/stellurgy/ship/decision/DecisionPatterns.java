package dev.stannismod.stellurgy.ship.decision;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import java.util.*;

/** Two different initial archetype ladders, authored entirely from the public typed vocabulary. */
public final class DecisionPatterns {
    private DecisionPatterns() { }

    public static DecisionDoctrine defender(MotionIntent escapeRoute, double scanRangeBlocks, double weaponRangeBlocks,
            double resolvedQuality, long maximumContactAgeTicks, int minimumIntervalTicks, int cadenceTicks,
            ContactTolerance tolerance, Map<ShipConditionEvent.Subsystem, DecisionDoctrine.PartThresholds> fleeSystems) {
        checkQuality(resolvedQuality);
        DecisionBehaviour flee = new DecisionBehaviour("stellurgy:flee", DecisionBehaviour.Motion.ROUTE, 0,
                Objects.requireNonNull(escapeRoute), DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        DecisionBehaviour scan = new DecisionBehaviour("stellurgy:scan", DecisionBehaviour.Motion.HOLD_CONTACT,
                scanRangeBlocks, null, DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.ACTIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        DecisionBehaviour attack = new DecisionBehaviour("stellurgy:attack", DecisionBehaviour.Motion.HOLD_CONTACT,
                weaponRangeBlocks, null, DecisionBehaviour.Weapons.ENGAGE, SensorMode.ACTIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        DecisionBehaviour ignore = new DecisionBehaviour("stellurgy:ignore", DecisionBehaviour.Motion.HOLD_POSITION,
                0, null, DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        List<DecisionLadder.Rung> rungs = lostSystems(fleeSystems, flee);
        rungs.add(new DecisionLadder.Rung("resolved red contact", Arrays.asList(
                DecisionPredicate.contactClass(ContactClass.RED),
                DecisionPredicate.measured(DecisionPredicate.Quantity.QUALITY, DecisionPredicate.Comparison.AT_LEAST, resolvedQuality),
                DecisionPredicate.measured(DecisionPredicate.Quantity.AGE_TICKS, DecisionPredicate.Comparison.AT_MOST, maximumContactAgeTicks)), attack));
        rungs.add(new DecisionLadder.Rung("unresolved yellow contact", Arrays.asList(
                DecisionPredicate.contactClass(ContactClass.YELLOW),
                DecisionPredicate.measured(DecisionPredicate.Quantity.QUALITY, DecisionPredicate.Comparison.LESS, resolvedQuality),
                DecisionPredicate.measured(DecisionPredicate.Quantity.AGE_TICKS, DecisionPredicate.Comparison.AT_MOST, maximumContactAgeTicks)), scan));
        rungs.add(new DecisionLadder.Rung("otherwise hold the region", Collections.emptyList(), ignore));
        return new DecisionDoctrine(new DecisionLadder(rungs, minimumIntervalTicks, cadenceTicks), tolerance, fleeSystems);
    }

    public static DecisionDoctrine surveyor(MotionIntent escapeRoute, double scanRangeBlocks, double resolvedQuality,
            long maximumContactAgeTicks, long hitWindowTicks, int minimumIntervalTicks, int cadenceTicks,
            ContactTolerance tolerance, Map<ShipConditionEvent.Subsystem, DecisionDoctrine.PartThresholds> fleeSystems) {
        checkQuality(resolvedQuality);
        DecisionBehaviour flee = new DecisionBehaviour("stellurgy:flee", DecisionBehaviour.Motion.ROUTE, 0,
                Objects.requireNonNull(escapeRoute), DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        DecisionBehaviour scan = new DecisionBehaviour("stellurgy:scan", DecisionBehaviour.Motion.HOLD_CONTACT,
                scanRangeBlocks, null, DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.ACTIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        DecisionBehaviour leave = new DecisionBehaviour("stellurgy:ignore", DecisionBehaviour.Motion.ROUTE, 0,
                escapeRoute, DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        DecisionBehaviour ignore = new DecisionBehaviour("stellurgy:ignore", DecisionBehaviour.Motion.RETAIN, 0,
                null, DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, maximumContactAgeTicks);
        List<DecisionLadder.Rung> rungs = lostSystems(fleeSystems, flee);
        rungs.add(new DecisionLadder.Rung("observed recent hit", Collections.singletonList(
                DecisionPredicate.hitsInWindow(DecisionPredicate.Comparison.AT_LEAST, 1, hitWindowTicks)), flee));
        rungs.add(new DecisionLadder.Rung("red contact", Collections.singletonList(DecisionPredicate.contactClass(ContactClass.RED)), flee));
        for (ContactClass classification : Arrays.asList(ContactClass.YELLOW, ContactClass.WHITE)) {
            rungs.add(new DecisionLadder.Rung("unresolved " + classification, Arrays.asList(
                    DecisionPredicate.contactClass(classification),
                    DecisionPredicate.measured(DecisionPredicate.Quantity.QUALITY, DecisionPredicate.Comparison.LESS, resolvedQuality),
                    DecisionPredicate.measured(DecisionPredicate.Quantity.AGE_TICKS, DecisionPredicate.Comparison.AT_MOST, maximumContactAgeTicks)), scan));
        }
        for (ContactClass classification : Arrays.asList(ContactClass.YELLOW, ContactClass.WHITE)) {
            rungs.add(new DecisionLadder.Rung("survey complete " + classification, Arrays.asList(
                    DecisionPredicate.contactClass(classification),
                    DecisionPredicate.measured(DecisionPredicate.Quantity.QUALITY, DecisionPredicate.Comparison.AT_LEAST, resolvedQuality),
                    DecisionPredicate.measured(DecisionPredicate.Quantity.AGE_TICKS, DecisionPredicate.Comparison.AT_MOST, maximumContactAgeTicks)), leave));
        }
        rungs.add(new DecisionLadder.Rung("otherwise continue", Collections.emptyList(), ignore));
        return new DecisionDoctrine(new DecisionLadder(rungs, minimumIntervalTicks, cadenceTicks), tolerance, fleeSystems);
    }

    private static List<DecisionLadder.Rung> lostSystems(Map<ShipConditionEvent.Subsystem, DecisionDoctrine.PartThresholds> systems,
                                                        DecisionBehaviour flee) {
        Map<ShipConditionEvent.Subsystem, DecisionDoctrine.PartThresholds> ordered = new EnumMap<>(ShipConditionEvent.Subsystem.class);
        ordered.putAll(systems);
        List<DecisionLadder.Rung> rungs = new ArrayList<>();
        for (ShipConditionEvent.Subsystem subsystem : ordered.keySet()) rungs.add(new DecisionLadder.Rung(
                "critical " + subsystem + " lost", Collections.singletonList(
                        DecisionPredicate.subsystem(subsystem, ShipConditionEvent.Condition.LOST)), flee));
        return rungs;
    }
    private static void checkQuality(double quality) {
        if (!Double.isFinite(quality) || quality < 0 || quality > 1)
            throw new IllegalArgumentException("resolved quality must be a fraction");
    }
}
