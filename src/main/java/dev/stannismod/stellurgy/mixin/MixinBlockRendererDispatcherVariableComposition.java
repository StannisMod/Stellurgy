package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.client.render.variable.CompositionRenderSuppression;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hides the real chunk cube of a variable-composition member cell only while that cell belongs to an
 * active, current, valid generated revision. Every non-member block and every cell of an unresolved,
 * unsupported or pending revision keeps its real block model.
 *
 * <p>{@code require = 1} is deliberate: without this injection the composed model would overlap its
 * real member cubes, so a silent injector miss must fail loudly rather than double-draw.</p>
 */
@Mixin(BlockRendererDispatcher.class)
public abstract class MixinBlockRendererDispatcherVariableComposition {

    @Inject(method = "renderBlock(Lnet/minecraft/block/state/IBlockState;"
            + "Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/IBlockAccess;"
            + "Lnet/minecraft/client/renderer/BufferBuilder;)Z",
            at = @At("HEAD"), require = 1, cancellable = true)
    private void stellurgy$suppressVariableMemberCube(IBlockState state, BlockPos pos,
                                                     IBlockAccess blockAccess,
                                                     BufferBuilder bufferBuilder,
                                                     CallbackInfoReturnable<Boolean> cir) {
        if (CompositionRenderSuppression.shouldSuppress(state, blockAccess, pos)) {
            cir.setReturnValue(false);
        }
    }
}
