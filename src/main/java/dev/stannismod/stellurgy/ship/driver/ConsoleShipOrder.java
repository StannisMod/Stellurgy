package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.api.sensor.SensorMode;
import dev.stannismod.stellurgy.ship.decision.DecisionBehaviour;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import java.util.Locale;

/** Each named operator command edits one slot; composed autonomous orders use these same slots. */
public enum ConsoleShipOrder {
    APPROACH, HOLD, SCAN, ENGAGE, HOLD_POSITION, CEASE_FIRE, PASSIVE, MARK_HOSTILE, FLY_ROUTE, BREAK_OFF;

    public boolean needsContact() { return this == APPROACH || this == HOLD || this == ENGAGE || this == MARK_HOSTILE; }
    public boolean needsRange() { return this == HOLD; }
    public boolean usesHeldRoute() { return this == FLY_ROUTE || this == BREAK_OFF; }

    public DecisionBehaviour commands(double rangeBlocks, long maximumAgeTicks, MotionIntent route) {
        DecisionBehaviour.Motion motion = DecisionBehaviour.Motion.RETAIN;
        DecisionBehaviour.Weapons weapons = DecisionBehaviour.Weapons.RETAIN;
        DecisionBehaviour.Classification classification = DecisionBehaviour.Classification.RETAIN;
        SensorMode sensors = null;
        switch (this) {
            case APPROACH: motion = DecisionBehaviour.Motion.GO_TO_CONTACT; break;
            case HOLD: motion = DecisionBehaviour.Motion.HOLD_CONTACT; break;
            case SCAN: sensors = SensorMode.ACTIVE; break;
            case ENGAGE: weapons = DecisionBehaviour.Weapons.ENGAGE; break;
            case HOLD_POSITION: motion = DecisionBehaviour.Motion.HOLD_POSITION; break;
            case CEASE_FIRE: weapons = DecisionBehaviour.Weapons.HOLD_FIRE; break;
            case PASSIVE: sensors = SensorMode.PASSIVE; break;
            case MARK_HOSTILE: classification = DecisionBehaviour.Classification.MARK_HOSTILE; break;
            case FLY_ROUTE:
                if (route == null) throw new IllegalArgumentException("no retained route");
                motion = DecisionBehaviour.Motion.ROUTE;
                break;
            case BREAK_OFF:
                if (route == null) throw new IllegalArgumentException("no explicit escape destination");
                route = MotionIntent.breakOff(route.target());
                motion = DecisionBehaviour.Motion.ROUTE;
                break;
            default: throw new AssertionError(this);
        }
        return new DecisionBehaviour("stellurgy:operator/" + name().toLowerCase(Locale.ROOT), motion,
                needsRange() ? rangeBlocks : 0, usesHeldRoute() ? route : null, weapons, sensors,
                classification, needsContact() ? maximumAgeTicks : 0);
    }
}
