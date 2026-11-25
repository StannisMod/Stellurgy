package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.PilotInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PilotInput.class)
public interface MixinEngineHoldAccess {
    @Accessor("engineStartHoldTicks") int stellurgyTest$holdTicks();
}
