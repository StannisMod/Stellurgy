package dev.stannismod.stellurgy.api.sensor;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent;

import java.util.*;

/**
 * Immutable own-state and contact inputs shared by a console and a decision process. A missing
 * subsystem condition is no measurement, never a claim that hardware is working, lost or absent.
 */
public final class TacticalSituation {
    public final List<PictureContact> contacts;
    public final Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> subsystems;
    public final OptionalDouble fullStrength;

    public TacticalSituation(List<PictureContact> contacts,
                             Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> subsystems,
                             OptionalDouble fullStrength) {
        this.contacts = Collections.unmodifiableList(new ArrayList<>(contacts));
        Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> copy =
                new EnumMap<>(ShipConditionEvent.Subsystem.class);
        copy.putAll(subsystems);
        this.subsystems = Collections.unmodifiableMap(copy);
        this.fullStrength = fullStrength;
    }
}
