package dev.stannismod.stellurgy.client.render.variable;

import dev.stannismod.stellurgy.api.StellurgyBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import java.util.Set;

/**
 * Render-only membership test for hiding real member cubes of an active variable composition.
 * Stateless: the immutable suppression snapshot lives in the client world's runtime part and is
 * replaced atomically on publication, invalidation and disposal. Never consulted on a server world,
 * never changes block state or opacity.
 */
public final class CompositionRenderSuppression {

    private CompositionRenderSuppression() {
    }

    public static boolean shouldSuppress(IBlockState state, IBlockAccess access, BlockPos pos) {
        if (state == null || access == null || pos == null || !isMemberBlock(state.getBlock())) {
            return false;
        }
        World world = worldOf(access);
        if (world == null || !world.isRemote) {
            return false;
        }
        return isSuppressedPosition(world, pos);
    }

    public static boolean shouldCullNeighbour(IBlockAccess access, BlockPos neighbourPos) {
        if (access == null || neighbourPos == null) {
            return false;
        }
        World world = worldOf(access);
        if (world == null || !world.isRemote) {
            return false;
        }
        return isSuppressedPosition(world, neighbourPos);
    }

    private static boolean isSuppressedPosition(World world, BlockPos pos) {
        Set<Long> snapshot = VariableCompositionWorldPart.suppressedSnapshotOf(world);
        return !snapshot.isEmpty() && snapshot.contains(Long.valueOf(pos.toLong()));
    }

    private static boolean isMemberBlock(Block block) {
        return block == StellurgyBlocks.blockGunBarrel
                || block == StellurgyBlocks.blockGunAmmoFeed
                || block == StellurgyBlocks.blockGunCooling
                || block == StellurgyBlocks.blockGunBeamEmitter
                || block == StellurgyBlocks.blockHyperdriveCoil
                || block == StellurgyBlocks.blockJumpCapacitorCell
                || block == StellurgyBlocks.blockJumpHeatSink;
    }

    private static World worldOf(IBlockAccess access) {
        if (access instanceof World) {
            return (World) access;
        }
        if (access instanceof ChunkCache) {
            return ((ChunkCache) access).world;
        }
        return null;
    }
}
