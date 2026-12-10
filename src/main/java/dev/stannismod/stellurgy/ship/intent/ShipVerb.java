package dev.stannismod.stellurgy.ship.intent;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem;

/** The shared command words. Target scale and parameter level never introduce another verb. */
public enum ShipVerb {
    GO_TO(Subsystem.MOTION),
    HOLD(Subsystem.MOTION),
    BREAK_OFF(Subsystem.MOTION),
    SCAN(Subsystem.SENSORS),
    ENGAGE(Subsystem.WEAPONS),
    HOLD_FIRE(Subsystem.WEAPONS),
    SET_PROFILE(Subsystem.POWER),
    SET_WALL(Subsystem.SHIELD),
    THERMAL(Subsystem.THERMAL),
    TRANSMIT(Subsystem.COMMS),
    CREW(Subsystem.CREW);

    public final Subsystem subsystem;

    ShipVerb(Subsystem subsystem) { this.subsystem = subsystem; }
}
