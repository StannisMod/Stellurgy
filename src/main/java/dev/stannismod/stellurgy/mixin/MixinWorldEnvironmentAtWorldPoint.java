package dev.stannismod.stellurgy.mixin;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckFrameWorld;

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
public abstract class MixinWorldEnvironmentAtWorldPoint implements DeckFrameWorld {

    /** Raw-coordinate queries belong to their invocation thread and never leak into an entity's reads. */
    @Unique
    private final ThreadLocal<java.util.ArrayDeque<Boolean>> stellurgy$rawEnvironmentScopes =
            ThreadLocal.withInitial(java.util.ArrayDeque::new);

    private boolean stellurgy$readingRawCoordinates() {
        return !stellurgy$rawEnvironmentScopes.get().isEmpty();
    }

    @Override
    public boolean stellurgy$rawCanSeeSky(BlockPos pos) {
        java.util.ArrayDeque<Boolean> scopes = stellurgy$rawEnvironmentScopes.get();
        scopes.push(Boolean.TRUE);
        try {
            return ((World) (Object) this).canSeeSky(pos);
        } finally {
            scopes.pop();
        }
    }

    private boolean stellurgy$rawRainingAt(BlockPos pos) {
        java.util.ArrayDeque<Boolean> scopes = stellurgy$rawEnvironmentScopes.get();
        scopes.push(Boolean.TRUE);
        try {
            return ((World) (Object) this).isRainingAt(pos);
        } finally {
            scopes.pop();
        }
    }

    private Biome stellurgy$rawBiome(BlockPos pos) {
        java.util.ArrayDeque<Boolean> scopes = stellurgy$rawEnvironmentScopes.get();
        scopes.push(Boolean.TRUE);
        try {
            return ((World) (Object) this).getBiome(pos);
        } finally {
            scopes.pop();
        }
    }

    @Inject(method = "canSeeSky", at = @At("HEAD"), cancellable = true, require = 1)
    private void stellurgy$skyVisibilityAtWorldPoint(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (stellurgy$readingRawCoordinates()) return;
        World self = (World) (Object) this;
        BlockPos at = DeckFrameTick.worldFactPoint(self, pos);
        if (at != null) {
            cir.setReturnValue(stellurgy$rawCanSeeSky(pos) && stellurgy$rawCanSeeSky(at));
        }
    }

    @Redirect(method = "getRawLight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;canSeeSky(Lnet/minecraft/util/math/BlockPos;)Z"), require = 1)
    private boolean stellurgy$engineSkyVisibility(World world, BlockPos pos) {
        return ((DeckFrameWorld) world).stellurgy$rawCanSeeSky(pos);
    }

    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void stellurgy$rainAtWorldPoint(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (stellurgy$readingRawCoordinates()) return;
        World self = (World) (Object) this;
        BlockPos at = DeckFrameTick.worldFactPoint(self, pos);
        if (at != null) {
            cir.setReturnValue(stellurgy$rawCanSeeSky(pos) && stellurgy$rawRainingAt(at));
        }
    }

    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void stellurgy$biomeAtWorldPoint(BlockPos pos, CallbackInfoReturnable<Biome> cir) {
        if (stellurgy$readingRawCoordinates()) return;
        World self = (World) (Object) this;
        BlockPos at = DeckFrameTick.worldFactPoint(self, pos);
        if (at != null) {
            cir.setReturnValue(stellurgy$rawBiome(at));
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
        if (stellurgy$readingRawCoordinates()) return;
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
                ? DeckFrameTick.environmentSkyLight(self, pos) - self.getSkylightSubtracted()
                : 0;
        int block = self.getChunkFromBlockCoords(in).getLightFor(EnumSkyBlock.BLOCK, in);
        cir.setReturnValue(Math.max(sky, block));
    }

}
