package dev.stannismod.stellurgy.test.mixin;

import java.util.UUID;
import dev.stannismod.stellurgy.network.DeckMountHandoff;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** OBSERVATION: immutable fields actually decoded from the passenger stream. */
@Mixin(value = DeckMountHandoff.class, remap = false)
public interface MountHandoffReading {
    @Accessor("body") UUID stellurgyTest$body();
    @Accessor("controller") UUID stellurgyTest$controller();
    @Accessor("intent") long stellurgyTest$intent();
    @Accessor("ship") String stellurgyTest$ship();
    @Accessor("x") double stellurgyTest$x();
    @Accessor("y") double stellurgyTest$y();
    @Accessor("z") double stellurgyTest$z();
}
