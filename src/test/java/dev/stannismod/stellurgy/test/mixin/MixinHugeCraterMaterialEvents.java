package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.world.decoration.MapGenCraterHuge.class)
public abstract class MixinHugeCraterMaterialEvents {
    @org.spongepowered.asm.mixin.Unique
    private final dev.stannismod.stellurgy.test.trace.FeatureMaterialTrace stellurgyTest$materialTrace = new dev.stannismod.stellurgy.test.trace.FeatureMaterialTrace();

    @org.spongepowered.asm.mixin.injection.Inject(method = "generate", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$begin(net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        stellurgyTest$materialTrace.begin(primer);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "generate", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$end(net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        stellurgyTest$materialTrace.end(world, x, z, "huge", primer);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = {"getBlockToPlace", "getBlockToPlaceRich"}, at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 2)
    private void stellurgyTest$choice(net.minecraft.world.World world, int x, int z, java.util.List<net.minecraft.block.state.IBlockState> ores,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.block.state.IBlockState> result) {
        stellurgyTest$materialTrace.chose(ores.size(), result.getReturnValue(), world.getBiome(new net.minecraft.util.math.BlockPos(x * 16, 0, z * 16)).topBlock);
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = {"getBlockToPlace", "getBlockToPlaceRich"}, require = 4,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ljava/util/Random;nextInt(I)I"))
    private int stellurgyTest$draw(java.util.Random random, int bound) {
        int value = random.nextInt(bound);
        stellurgyTest$materialTrace.drew(bound);
        return value;
    }
}
