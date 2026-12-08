package dev.stannismod.stellurgy.ship.decision;

import dev.stannismod.stellurgy.api.sensor.TacticalSituation;
import net.minecraft.util.math.Vec3d;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable information held by this observer, never a target lookup capability. */
public final class DecisionInput {
    public final long tick;
    public final TacticalSituation situation;
    public final Vec3d ownPosition;
    public final Vec3d ownVelocity;
    public final List<Long> hitTicks;
    public final java.util.OptionalLong historyObservedSince;

    public DecisionInput(long tick, TacticalSituation situation, Vec3d ownPosition, Vec3d ownVelocity,
                         List<Long> hitTicks, java.util.OptionalLong historyObservedSince) {
        this.tick = tick;
        this.situation = Objects.requireNonNull(situation);
        this.ownPosition = Objects.requireNonNull(ownPosition);
        this.ownVelocity = Objects.requireNonNull(ownVelocity);
        this.hitTicks = Collections.unmodifiableList(new ArrayList<>(hitTicks));
        this.historyObservedSince = Objects.requireNonNull(historyObservedSince);
    }
}
