package dev.stannismod.stellurgy.test.mixin;

/** The completed native primer and actual construction gates, including the terraforming overload. */
@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.world.ChunkProviderPlanet.class)
public abstract class MixinPlanetPrimerCompletionEvents {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private net.minecraft.world.World worldObj;
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private boolean mapFeaturesEnabled;
    @org.spongepowered.asm.mixin.Shadow private boolean habitable;
    @org.spongepowered.asm.mixin.Shadow private dev.stannismod.stellurgy.world.decoration.MapGenCraterSmall craterGeneratorSmall;
    @org.spongepowered.asm.mixin.Shadow private dev.stannismod.stellurgy.world.decoration.MapGenCrater craterGenerator;
    @org.spongepowered.asm.mixin.Shadow private dev.stannismod.stellurgy.world.decoration.MapGenCraterHuge craterGeneratorHuge;

    @org.spongepowered.asm.mixin.injection.Inject(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private void stellurgyTest$completed(int x, int z, net.minecraft.world.biome.BiomeProvider provider,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.chunk.ChunkPrimer> result) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(worldObj, "planet_primer_completion");
        dev.stannismod.stellurgy.test.trace.TestTrace.record(worldObj, "planet_primer_completed", "\"dim\":" + worldObj.provider.getDimension()
                + ",\"chunkX\":" + x + ",\"chunkZ\":" + z + ",\"terraforming\":" + (provider != null)
                + ",\"resultPresent\":" + (result.getReturnValue() != null) + ",\"mapFeaturesEnabled\":" + mapFeaturesEnabled
                + ",\"habitable\":" + habitable + ",\"smallPresent\":" + (craterGeneratorSmall != null)
                + ",\"regularPresent\":" + (craterGenerator != null) + ",\"hugePresent\":" + (craterGeneratorHuge != null));
    }
}
