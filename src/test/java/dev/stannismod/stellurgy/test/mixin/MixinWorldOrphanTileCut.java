package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.OrphanTileCutWindow;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Holds {@code World.removeTileEntity} for exactly the one dimension and block position a scenario
 * armed with an {@link OrphanTileCutWindow}, while that window is open and nothing else.
 *
 * <p>Changes what the game does (a tile that would be removed and invalidated stays in place and
 * stays valid), so it is a mechanics child's environment only, never applied where an e2e is
 * served, and inert whenever no window is open for the position.</p>
 */
@Mixin(World.class)
public abstract class MixinWorldOrphanTileCut {

    @Inject(method = "removeTileEntity", at = @At("HEAD"), cancellable = true)
    private void stellurgyTest$keepCutTile(BlockPos pos, CallbackInfo ci) {
        if (OrphanTileCutWindow.suppressRemoval((World) (Object) this, pos)) {
            ci.cancel();
        }
    }
}
