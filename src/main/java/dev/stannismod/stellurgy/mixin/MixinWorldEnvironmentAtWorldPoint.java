package dev.stannismod.stellurgy.mixin;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;

/**
 * The world's facts at the world point, for a body a deck holds (C30 ENT-9). Its own update runs in its
 * craft's subspace, so every environment read it makes - rain on it, the biome it is in, the light of the
 * sky over it - names a point of the craft's shipyard, where no weather falls and no biome lies. Each read
 * here answers the world's fact at the world point the craft carries that point over
 * ({@link DeckFrameTick#worldFactPoint}), and keeps the craft's own part where it is asked: whether the
 * craft roofs the point over, and the light of the craft's own lamps.
 *
 * <p>Sky light is the smaller of the two: the sky's light where the craft is in the world, as far as the
 * craft lets it in. Block light is the craft's alone - a world torch beside a moving deck is not read.</p>
 */
@Mixin(World.class)
public abstract class MixinWorldEnvironmentAtWorldPoint {

    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void stellurgy$rainAtWorldPoint(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        World self = (World) (Object) this;
        BlockPos at = DeckFrameTick.worldFactPoint(self, pos);
        if (at != null) {
            cir.setReturnValue(self.canSeeSky(pos) && self.isRainingAt(at));
        }
    }

    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void stellurgy$biomeAtWorldPoint(BlockPos pos, CallbackInfoReturnable<Biome> cir) {
        World self = (World) (Object) this;
        BlockPos at = DeckFrameTick.worldFactPoint(self, pos);
        if (at != null) {
            cir.setReturnValue(self.getBiome(at));
        }
    }

    /**
     * The combined light vanilla reads for a body's brightness (`getLightFromNeighbors`, `getLightBrightness`),
     * with its sky part the smaller of the world's at the world point and the craft's own. The raw
     * `getLightFor` is left alone: the light engine propagates the craft's own light through it, and a held
     * body's update can run that engine (an explosion aboard relights the hull) - answered with the world's
     * sky, it would write the world's light into the craft.
     */
    @Inject(method = "getLight(Lnet/minecraft/util/math/BlockPos;Z)I", at = @At("HEAD"), cancellable = true)
    private void stellurgy$lightAtWorldPoint(BlockPos pos, boolean checkNeighbors, CallbackInfoReturnable<Integer> cir) {
        World self = (World) (Object) this;
        if (pos.getY() < 0 || (checkNeighbors && self.getBlockState(pos).useNeighborBrightness())) {
            return;
        }
        BlockPos at = DeckFrameTick.worldFactPoint(self, pos);
        if (at == null) {
            return;
        }
        BlockPos in = pos.getY() >= 256 ? new BlockPos(pos.getX(), 255, pos.getZ()) : pos;
        int sky = self.provider.hasSkyLight()
                ? Math.min(craftSkyLight(self, in), self.getLightFor(EnumSkyBlock.SKY, at)) - self.getSkylightSubtracted()
                : 0;
        int block = self.getChunkFromBlockCoords(in).getLightFor(EnumSkyBlock.BLOCK, in);
        cir.setReturnValue(Math.max(sky, block));
    }

    /** The sky's light at {@code pos} of the craft's subspace as the craft's own blocks let it in. */
    private static int craftSkyLight(World world, BlockPos pos) {
        BlockPos in = pos.getY() < 0 ? new BlockPos(pos.getX(), 0, pos.getZ())
                : pos.getY() >= 256 ? new BlockPos(pos.getX(), 255, pos.getZ()) : pos;
        Chunk chunk = world.getChunkFromBlockCoords(in);
        return chunk.getLightFor(EnumSkyBlock.SKY, in);
    }
}
