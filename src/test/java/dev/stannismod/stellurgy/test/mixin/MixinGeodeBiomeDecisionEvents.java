package dev.stannismod.stellurgy.test.mixin;

/** The native geode guard's answer and the biome tags it actually examined. */
@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.world.decoration.MapGenGeode.class)
public abstract class MixinGeodeBiomeDecisionEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "canGeodeGenerate", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private static void stellurgyTest$decision(net.minecraft.world.World world, int x, int z,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> result) {
        net.minecraft.world.biome.Biome biome = world.getBiome(new net.minecraft.util.math.BlockPos(x, 0, z));
        com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
        fields.addProperty("dim", world.provider.getDimension());
        fields.addProperty("x", x);
        fields.addProperty("z", z);
        fields.addProperty("biome", biome.getRegistryName().toString());
        fields.addProperty("ocean", net.minecraftforge.common.BiomeDictionary.hasType(biome, net.minecraftforge.common.BiomeDictionary.Type.OCEAN));
        fields.addProperty("river", net.minecraftforge.common.BiomeDictionary.hasType(biome, net.minecraftforge.common.BiomeDictionary.Type.RIVER));
        fields.addProperty("beach", net.minecraftforge.common.BiomeDictionary.hasType(biome, net.minecraftforge.common.BiomeDictionary.Type.BEACH));
        fields.addProperty("allowed", result.getReturnValue());
        String json = fields.toString();
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(world, "geode_biome_decisions");
        dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "geode_biome_decision", json.substring(1, json.length() - 1));
    }
}
