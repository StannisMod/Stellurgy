package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererRollingMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only access to the rolling renderer's loaded OBJ model, so a test reads the instance production draws. */
@Mixin(RendererRollingMachine.class)
public interface RollingModelAccessor {
    @Accessor("model") WavefrontObject stellurgyTest$model();
}
