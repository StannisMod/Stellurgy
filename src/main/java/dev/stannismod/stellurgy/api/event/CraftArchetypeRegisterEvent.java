package dev.stannismod.stellurgy.api.event;

import dev.stannismod.stellurgy.ship.archetype.CraftArchetypes;
import net.minecraftforge.fml.common.eventhandler.Event;

import java.util.Objects;

/** Provisional engine extension: register code-provided craft before this server loads pack files. */
public final class CraftArchetypeRegisterEvent extends Event {
    public final CraftArchetypes registry;

    public CraftArchetypeRegisterEvent(CraftArchetypes registry) {
        this.registry = Objects.requireNonNull(registry);
    }
}
