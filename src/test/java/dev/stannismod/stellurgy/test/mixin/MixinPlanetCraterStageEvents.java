package dev.stannismod.stellurgy.test.mixin;

/** Actual crater passes inside the native surface pipeline, with no replacement decisions. */
@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.world.ChunkProviderPlanet.class)
public abstract class MixinPlanetCraterStageEvents {
    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/world/decoration/MapGenGeode;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$geode(dev.stannismod.stellurgy.world.decoration.MapGenGeode generator,
            net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        net.minecraft.block.state.IBlockState[] before = new net.minecraft.block.state.IBlockState[16 * 256 * 16];
        int index = 0;
        for (int bx = 0; bx < 16; bx++) for (int y = 0; y < 256; y++) for (int bz = 0; bz < 16; bz++)
            before[index++] = primer.getBlockState(bx, y, bz);
        try {
            generator.generate(world, x, z, primer);
        } catch (RuntimeException failure) {
            com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
            fields.addProperty("dim", world.provider.getDimension());
            fields.addProperty("chunkX", x);
            fields.addProperty("chunkZ", z);
            fields.addProperty("failureClass", failure.getClass().getName());
            fields.addProperty("failureMessage", failure.getMessage());
            com.google.gson.JsonArray stack = new com.google.gson.JsonArray();
            for (StackTraceElement frame : failure.getStackTrace()) stack.add(frame.toString());
            fields.add("failureStack", stack);
            String json = fields.toString();
            dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "planet_geode_failed", json.substring(1, json.length() - 1));
            throw failure;
        }
        int changed = 0, geode = 0;
        java.util.Map<String, Integer> changedToBlocks = new java.util.LinkedHashMap<>();
        index = 0;
        for (int bx = 0; bx < 16; bx++) for (int y = 0; y < 256; y++) for (int bz = 0; bz < 16; bz++) {
            net.minecraft.block.state.IBlockState state = primer.getBlockState(bx, y, bz);
            if (state != before[index++]) {
                changed++;
                changedToBlocks.merge(state.getBlock().getRegistryName().toString(), 1, Integer::sum);
                if (state.getBlock() == dev.stannismod.stellurgy.api.StellurgyBlocks.blocksGeode) geode++;
            }
        }
        dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "planet_geode_generated", "\"dim\":" + world.provider.getDimension()
                + ",\"chunkX\":" + x + ",\"chunkZ\":" + z + ",\"changedBlocks\":" + changed + ",\"newGeodeBlocks\":" + geode
                + ",\"changedToBlocks\":" + new com.google.gson.Gson().toJson(changedToBlocks));
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/world/decoration/MapGenCraterSmall;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$small(dev.stannismod.stellurgy.world.decoration.MapGenCraterSmall generator,
            net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "small");
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/world/decoration/MapGenCrater;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$regular(dev.stannismod.stellurgy.world.decoration.MapGenCrater generator,
            net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        try {
            java.lang.reflect.Field large = dev.stannismod.stellurgy.world.decoration.MapGenCrater.class.getDeclaredField("largeCraters");
            large.setAccessible(true);
            stellurgyTest$record(world, x, z, large.getBoolean(generator) ? "regular-large" : "regular");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot observe the native regular-crater variant", failure);
        }
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getChunkPrimer(IILnet/minecraft/world/biome/BiomeProvider;)Lnet/minecraft/world/chunk/ChunkPrimer;", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/world/decoration/MapGenCraterHuge;generate(Lnet/minecraft/world/World;IILnet/minecraft/world/chunk/ChunkPrimer;)V"))
    private void stellurgyTest$huge(dev.stannismod.stellurgy.world.decoration.MapGenCraterHuge generator,
            net.minecraft.world.World world, int x, int z, net.minecraft.world.chunk.ChunkPrimer primer) {
        generator.generate(world, x, z, primer);
        stellurgyTest$record(world, x, z, "huge");
    }

    @org.spongepowered.asm.mixin.Unique
    private void stellurgyTest$record(net.minecraft.world.World world, int x, int z, String tier) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(world, "planet_crater_stages");
        dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "planet_crater_generated", "\"dim\":" + world.provider.getDimension()
                + ",\"chunkX\":" + x + ",\"chunkZ\":" + z + ",\"tier\":\"" + tier + "\"");
    }
}
