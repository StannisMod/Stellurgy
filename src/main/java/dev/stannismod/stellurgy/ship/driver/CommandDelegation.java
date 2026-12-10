package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem;
import dev.stannismod.stellurgy.api.sensor.OrderProvenance;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Writer ownership, independent of physical admission and of the subsystem's retained command. */
public final class CommandDelegation {
    private final Map<Subsystem, OrderProvenance> writers = new EnumMap<>(Subsystem.class);
    private final Consumer<Subsystem> clearCommand;

    public CommandDelegation(OrderProvenance initialWriter, Consumer<Subsystem> clearCommand) {
        Objects.requireNonNull(initialWriter);
        this.clearCommand = Objects.requireNonNull(clearCommand);
        for (Subsystem subsystem : Subsystem.values()) writers.put(subsystem, initialWriter);
    }

    /** Physical admission belongs to the endpoint; the handover itself always discards the old order. */
    public void handTo(Subsystem subsystem, OrderProvenance writer) {
        writers.put(Objects.requireNonNull(subsystem), Objects.requireNonNull(writer));
        clearCommand.accept(subsystem);
    }

    /** An ineligible writer never reaches the effectors, even to reassert the previous order. */
    public boolean submit(Subsystem subsystem, OrderProvenance writer, Runnable command) {
        Objects.requireNonNull(command);
        if (writers.get(Objects.requireNonNull(subsystem)) != Objects.requireNonNull(writer)) return false;
        command.run();
        return true;
    }

    public Map<Subsystem, OrderProvenance> snapshot() {
        return Collections.unmodifiableMap(new EnumMap<>(writers));
    }

    public OrderProvenance writer(Subsystem subsystem) {
        return writers.get(Objects.requireNonNull(subsystem));
    }

    /** Reloading a complete snapshot preserves its already saved commands; it is not a handover. */
    public void restore(Map<Subsystem, OrderProvenance> saved) {
        Map<Subsystem, OrderProvenance> complete = new EnumMap<>(Subsystem.class);
        for (Subsystem subsystem : Subsystem.values()) complete.put(subsystem, Objects.requireNonNull(saved.get(subsystem)));
        writers.clear();
        writers.putAll(complete);
    }
}
