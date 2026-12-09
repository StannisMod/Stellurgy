package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.FieldHostDataWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "dev.stannismod.stellurgy.integration.vs.VSBridge", remap = false)
public abstract class MixinFieldHostChunkInput {
    @Redirect(method = "shipBlocksWithinDistance", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/IChunkProvider;getLoadedChunk(II)Lnet/minecraft/world/chunk/Chunk;",
            remap = true), require = 1)
    private static Chunk stellurgyTest$distanceChunk(IChunkProvider provider, int x, int z,
            World world, String ship, Vec3d point, double radius) {
        TestTrace.instrumentHere("field_host_data_distance_chunk");
        return FieldHostDataWindow.chunk(world, ship, provider, x, z);
    }

    @Redirect(method = "shipTileEntitiesIfChunksLoaded", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/IChunkProvider;getLoadedChunk(II)Lnet/minecraft/world/chunk/Chunk;",
            remap = true), require = 1)
    private static Chunk stellurgyTest$tileChunk(IChunkProvider provider, int x, int z,
            World world, String ship) {
        TestTrace.instrumentHere("field_host_data_tile_chunk");
        return FieldHostDataWindow.chunk(world, ship, provider, x, z);
    }
}
