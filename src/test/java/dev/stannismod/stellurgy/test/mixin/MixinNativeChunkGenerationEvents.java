package dev.stannismod.stellurgy.test.mixin;

/** The vanilla loader's actual generator call, not a read of an already stored chunk. */
@org.spongepowered.asm.mixin.Mixin(net.minecraft.world.gen.ChunkProviderServer.class)
public abstract class MixinNativeChunkGenerationEvents {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    public net.minecraft.world.WorldServer world;

    @org.spongepowered.asm.mixin.injection.Redirect(method = "provideChunk", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/world/gen/IChunkGenerator;generateChunk(II)Lnet/minecraft/world/chunk/Chunk;"))
    private net.minecraft.world.chunk.Chunk stellurgyTest$generated(net.minecraft.world.gen.IChunkGenerator generator, int x, int z) {
        net.minecraft.world.chunk.Chunk chunk = generator.generateChunk(x, z);
        com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
        fields.addProperty("dim", world.provider.getDimension());
        fields.addProperty("chunkX", x);
        fields.addProperty("chunkZ", z);
        fields.addProperty("seed", world.getSeed());
        fields.addProperty("generator", generator.getClass().getName());
        fields.addProperty("chunkPresent", chunk != null);
        fields.addProperty("savingEnabled", !world.disableLevelSaving);
        if (chunk != null) {
            if (world.disableLevelSaving) {
                com.google.gson.JsonArray topStates = new com.google.gson.JsonArray();
                com.google.gson.JsonArray topHeights = new com.google.gson.JsonArray();
                com.google.gson.JsonArray biomes = new com.google.gson.JsonArray();
                for (int zInChunk = 0; zInChunk < 16; zInChunk++) for (int xInChunk = 0; xInChunk < 16; xInChunk++) {
                    int y = world.getHeight() - 1;
                    while (y >= 0 && chunk.getBlockState(new net.minecraft.util.math.BlockPos(x * 16 + xInChunk, y, z * 16 + zInChunk))
                            .getBlock() == net.minecraft.init.Blocks.AIR) y--;
                    topHeights.add(y);
                    if (y >= 0) topStates.add(net.minecraft.block.Block.getStateId(chunk.getBlockState(
                            new net.minecraft.util.math.BlockPos(x * 16 + xInChunk, y, z * 16 + zInChunk))));
                    else topStates.add(com.google.gson.JsonNull.INSTANCE);
                    biomes.add(chunk.getBiomeArray()[xInChunk + zInChunk * 16] & 255);
                }
                fields.add("surfaceTopStateIds", topStates);
                fields.add("surfaceTopYBlocks", topHeights);
                fields.add("surfaceBiomeIds", biomes);
            }
            int top = world.getHeight() - 1;
            while (top >= 0 && chunk.getBlockState(new net.minecraft.util.math.BlockPos(x * 16 + 8, top, z * 16 + 8))
                    .getBlock() == net.minecraft.init.Blocks.AIR) top--;
            fields.addProperty("topPresent", top >= 0);
            fields.addProperty("topYBlocks", top);
            if (top >= 0) fields.addProperty("topBlock", chunk.getBlockState(
                    new net.minecraft.util.math.BlockPos(x * 16 + 8, top, z * 16 + 8)).getBlock().getRegistryName().toString());
            else fields.add("topBlock", com.google.gson.JsonNull.INSTANCE);
            int biomeId = chunk.getBiomeArray()[8 + 8 * 16] & 255;
            fields.addProperty("biomeId", biomeId);
        }
        dev.stannismod.stellurgy.dimension.DimensionManager manager = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance();
        if (manager.isDimensionCreated(world.provider.getDimension())) {
            dev.stannismod.stellurgy.dimension.DimensionProperties props = manager.getDimensionProperties(world.provider.getDimension());
            fields.addProperty("densityCentiAtm", props.getAtmosphereDensity());
            fields.addProperty("planetCraters", props.canGenerateCraters());
            fields.addProperty("globalCraters", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().generateCraters);
        }
        String json = fields.toString();
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(world, "native_chunk_generation");
        dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "native_chunk_generated", json.substring(1, json.length() - 1));
        return chunk;
    }
}
