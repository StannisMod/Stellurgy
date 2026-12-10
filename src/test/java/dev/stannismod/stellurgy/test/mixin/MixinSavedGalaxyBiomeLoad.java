package dev.stannismod.stellurgy.test.mixin;

/** Stellurgy.java:1735 loads before :1743 registers the event log; retain results on this server's manager. */
@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.dimension.DimensionManager.class)
public abstract class MixinSavedGalaxyBiomeLoad implements dev.stannismod.stellurgy.command.test.SavedBiomeLoadProbe {
    @org.spongepowered.asm.mixin.Unique
    private java.util.List<String> stellurgyTest$savedBiomeLoads = java.util.Collections.emptyList();

    @Override
    public java.util.List<String> savedBiomeLoadRecords() {
        return java.util.Collections.unmodifiableList(stellurgyTest$savedBiomeLoads);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "loadDimensions", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$loaded(String path, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<java.util.Map<Integer, dev.stannismod.stellurgy.api.dimension.IDimensionProperties>> result) {
        java.util.List<String> records = new java.util.ArrayList<>();
        for (java.util.Map.Entry<Integer, dev.stannismod.stellurgy.api.dimension.IDimensionProperties> entry : result.getReturnValue().entrySet()) {
            dev.stannismod.stellurgy.dimension.DimensionProperties properties = (dev.stannismod.stellurgy.dimension.DimensionProperties) entry.getValue();
            com.google.gson.JsonObject frame = new com.google.gson.JsonObject();
            frame.addProperty("dim", entry.getKey());
            int nullEntries = 0;
            for (String kind : new String[]{"biomes", "craterBiomes"}) {
                com.google.gson.JsonArray names = new com.google.gson.JsonArray();
                java.util.List<net.minecraftforge.common.BiomeManager.BiomeEntry> biomes =
                        "biomes".equals(kind) ? properties.getBiomes() : properties.getCraterBiomeWeights();
                for (net.minecraftforge.common.BiomeManager.BiomeEntry biome : biomes) {
                    if (biome == null || biome.biome == null || biome.biome.getRegistryName() == null) {
                        nullEntries++;
                        names.add(com.google.gson.JsonNull.INSTANCE);
                    } else names.add(biome.biome.getRegistryName().toString());
                }
                frame.add(kind, names);
            }
            frame.addProperty("nullBiomeEntries", nullEntries);
            records.add(frame.toString());
        }
        stellurgyTest$savedBiomeLoads = records;
    }
}
