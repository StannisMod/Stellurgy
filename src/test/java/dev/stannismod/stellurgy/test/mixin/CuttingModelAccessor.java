package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererCuttingMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only access to the cutting renderer's loaded OBJ model, so a test reads the instance production draws. */
@Mixin(RendererCuttingMachine.class)
public interface CuttingModelAccessor {
    @Accessor("model") WavefrontObject stellurgyTest$model();
}
