package dev.stannismod.stellurgy.test.mixin;

/** Forwards and records each vanilla-structure pass inside native planet primer generation. */
@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.world.ChunkProviderPlanet.class)
public abstract class MixinPlanetStructureStageEvents {
    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/gen/structure/MapGenMineshaft;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$mineshaft(net.minecraft.world.gen.structure.MapGenMineshaft generator, net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "mineshaft");
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/gen/structure/MapGenVillage;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$village(net.minecraft.world.gen.structure.MapGenVillage generator, net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "village");
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/gen/structure/MapGenStronghold;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$stronghold(net.minecraft.world.gen.structure.MapGenStronghold generator, net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "stronghold");
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/gen/structure/MapGenScatteredFeature;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$scattered(net.minecraft.world.gen.structure.MapGenScatteredFeature generator, net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "scattered");
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/gen/structure/StructureOceanMonument;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$monument(net.minecraft.world.gen.structure.StructureOceanMonument generator, net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "monument");
    }

    @org.spongepowered.asm.mixin.Unique
    private void stellurgyTest$record(net.minecraft.world.World world, int x, int z, String kind) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(world, "planet_structure_" + kind);
        dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "planet_structure_generated", "\"dim\":" + world.provider.getDimension()
                + ",\"chunkX\":" + x + ",\"chunkZ\":" + z + ",\"kind\":\"" + kind + "\"");
    }
}
