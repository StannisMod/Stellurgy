package dev.stannismod.stellurgy.test.trace;

/** Per-generator, per-pass raw material writes and primer changes; no ore verdict is computed here. */
public final class FeatureMaterialTrace {
    private net.minecraft.block.state.IBlockState[] before;
    private final java.util.Map<String, Integer> writes = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Integer> choices = new java.util.LinkedHashMap<>();
    private final java.util.Map<Integer, Integer> poolSizes = new java.util.LinkedHashMap<>();
    private final java.util.Map<Integer, Integer> randomBounds = new java.util.LinkedHashMap<>();
    private final java.util.Set<String> biomeTops = new java.util.TreeSet<>();

    public void begin(net.minecraft.world.chunk.ChunkPrimer primer) {
        before = new net.minecraft.block.state.IBlockState[16 * 256 * 16];
        int index = 0;
        for (int x = 0; x < 16; x++) for (int y = 0; y < 256; y++) for (int z = 0; z < 16; z++)
            before[index++] = primer.getBlockState(x, y, z);
        writes.clear();
        choices.clear();
        poolSizes.clear();
        randomBounds.clear();
        biomeTops.clear();
        ((PrimerMaterialTraceAccess) primer).stellurgyTest$setMaterialTrace(this);
    }

    public void wrote(net.minecraft.block.state.IBlockState state) {
        writes.merge(state.getBlock().getRegistryName().toString(), 1, Integer::sum);
    }

    public void chose(int poolSize, net.minecraft.block.state.IBlockState state, net.minecraft.block.state.IBlockState biomeTop) {
        poolSizes.merge(poolSize, 1, Integer::sum);
        choices.merge(state.getBlock().getRegistryName().toString(), 1, Integer::sum);
        biomeTops.add(biomeTop.getBlock().getRegistryName().toString());
    }

    public void drew(int bound) {
        randomBounds.merge(bound, 1, Integer::sum);
    }

    public void end(net.minecraft.world.World world, int chunkX, int chunkZ, String kind, net.minecraft.world.chunk.ChunkPrimer primer) {
        if (before == null) throw new IllegalStateException("Material trace ended without its native pass entry");
        ((PrimerMaterialTraceAccess) primer).stellurgyTest$setMaterialTrace(null);
        java.util.Set<String> inputBlocks = new java.util.TreeSet<>();
        java.util.Map<String, Integer> changedTo = new java.util.LinkedHashMap<>();
        int index = 0, changed = 0;
        for (int x = 0; x < 16; x++) for (int y = 0; y < 256; y++) for (int z = 0; z < 16; z++) {
            net.minecraft.block.state.IBlockState old = before[index++], state = primer.getBlockState(x, y, z);
            inputBlocks.add(old.getBlock().getRegistryName().toString());
            if (old != state) {
                changed++;
                changedTo.merge(state.getBlock().getRegistryName().toString(), 1, Integer::sum);
            }
        }
        com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
        fields.addProperty("dim", world.provider.getDimension());
        fields.addProperty("chunkX", chunkX);
        fields.addProperty("chunkZ", chunkZ);
        fields.addProperty("kind", kind);
        fields.addProperty("changedBlocks", changed);
        com.google.gson.Gson gson = new com.google.gson.Gson();
        fields.add("inputBlocks", gson.toJsonTree(inputBlocks));
        fields.add("changedToBlocks", gson.toJsonTree(changedTo));
        fields.add("writtenBlocks", gson.toJsonTree(writes));
        fields.add("chosenBlocks", gson.toJsonTree(choices));
        fields.add("choicePoolSizes", gson.toJsonTree(poolSizes));
        fields.add("randomBounds", gson.toJsonTree(randomBounds));
        fields.add("biomeTopInputs", gson.toJsonTree(biomeTops));
        String json = fields.toString();
        TestTrace.instrument(world, "crater_materials_" + kind);
        TestTrace.record(world, "planet_crater_materials", json.substring(1, json.length() - 1));
        before = null;
    }
}
