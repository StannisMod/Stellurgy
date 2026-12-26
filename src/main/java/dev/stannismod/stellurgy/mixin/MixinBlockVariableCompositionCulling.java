package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.client.render.variable.CompositionRenderSuppression;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps faces of blocks next to a hidden variable-composition member cell from being culled against
 * that cell's absent cube model. Reads only the active render-suppression snapshot; never changes
 * block opacity, collision, light or any gameplay state.
 *
 * <p>{@code require = 1} is deliberate: a silent miss would leave holes in neighbouring block faces
 * wherever an active composition suppresses its member cubes.</p>
 */
@Mixin(Block.class)
public abstract class MixinBlockVariableCompositionCulling {

    @Inject(method = "shouldSideBeRendered(Lnet/minecraft/block/state/IBlockState;"
            + "Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/util/math/BlockPos;"
            + "Lnet/minecraft/util/EnumFacing;)Z",
            at = @At("RETURN"), require = 1, cancellable = true)
    private void stellurgy$uncullFaceNextToVariableMember(IBlockState blockState,
                                                         IBlockAccess blockAccess, BlockPos pos,
                                                         EnumFacing side,
                                                         CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && pos != null && side != null
                && CompositionRenderSuppression.shouldCullNeighbour(blockAccess, pos.offset(side))) {
            cir.setReturnValue(true);
        }
    }
}
