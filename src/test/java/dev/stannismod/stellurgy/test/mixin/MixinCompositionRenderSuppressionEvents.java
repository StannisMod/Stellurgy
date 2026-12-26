package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.client.render.variable.CompositionRenderSuppression;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Observes the cube-suppression decision on member blocks during client chunk mesh builds. Records
 * only member positions on a client world; changes nothing about the answer.
 */
@Mixin(value = CompositionRenderSuppression.class, remap = false)
public abstract class MixinCompositionRenderSuppressionEvents {

    @Inject(method = "shouldSuppress", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$cubeSuppressionDecided(IBlockState state, IBlockAccess blockAccess,
                                                             BlockPos pos,
                                                             CallbackInfoReturnable<Boolean> cir) {
        if (state == null || pos == null || blockAccess == null) {
            return;
        }
        World world = blockAccess instanceof World ? (World) blockAccess
                : blockAccess instanceof ChunkCache ? ((ChunkCache) blockAccess).world : null;
        if (world == null || !world.isRemote) {
            return;
        }
        TestTrace.instrument(world, "var_vc_cube_gate_trace");
        Block block = state.getBlock();
        boolean member = block == StellurgyBlocks.blockGunBarrel
                || block == StellurgyBlocks.blockGunAmmoFeed
                || block == StellurgyBlocks.blockGunCooling
                || block == StellurgyBlocks.blockGunBeamEmitter
                || block == StellurgyBlocks.blockHyperdriveCoil
                || block == StellurgyBlocks.blockJumpCapacitorCell
                || block == StellurgyBlocks.blockJumpHeatSink;
        if (!member) {
            return;
        }
        Boolean suppressed = cir.getReturnValue();
        TestTrace.record(world, "var_vc_cube_gate", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"suppressed\":" + suppressed);
    }
}
