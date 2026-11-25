package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A render-readiness input, restored by its one-render window. */
@Mixin(TileMultiBlock.class)
public interface MixinMachineRenderAccess {
    @Accessor("canRender") void stellurgyTest$setRenderable(boolean value);
}
