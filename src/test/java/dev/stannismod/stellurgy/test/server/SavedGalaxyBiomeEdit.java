package dev.stannismod.stellurgy.test.server;

/** Authored unavailable biome references in a galaxy the preceding native boot actually saved. */
public final class SavedGalaxyBiomeEdit implements com.github.stannismod.forge.testing.server.BetweenBootsBinaryEdit {
    private final int dimension;
    private final boolean retainResolved;

    public SavedGalaxyBiomeEdit(int dimension, boolean retainResolved) {
        this.dimension = dimension;
        this.retainResolved = retainResolved;
    }

    @Override
    public String file() {
        return com.github.stannismod.forge.testing.server.ServerRoot.LEVEL_NAME + "/"
                + dev.stannismod.stellurgy.dimension.DimensionManager.workingPath
                + dev.stannismod.stellurgy.dimension.DimensionManager.tempFile;
    }

    @Override
    public byte[] edit(byte[] saved) throws java.io.IOException {
        net.minecraft.nbt.NBTTagCompound galaxy = net.minecraft.nbt.CompressedStreamTools.readCompressed(new java.io.ByteArrayInputStream(saved));
        net.minecraft.nbt.NBTTagCompound dims = galaxy.getCompoundTag("dimList");
        String key = Integer.toString(dimension);
        if (!dims.hasKey(key, 10)) throw new IllegalStateException("No saved planet " + dimension);
        net.minecraft.nbt.NBTTagCompound planet = dims.getCompoundTag(key);
        for (String field : new String[]{"biomeNames", "craterBiomeNames"}) {
            if (!planet.hasKey(field, 9)) throw new IllegalStateException("No native saved biome list " + field);
            net.minecraft.nbt.NBTTagList names = retainResolved ? planet.getTagList(field, 8) : new net.minecraft.nbt.NBTTagList();
            names.appendTag(new net.minecraft.nbt.NBTTagString("missingmod:retired_biome"));
            names.appendTag(new net.minecraft.nbt.NBTTagString("No Such Biome??"));
            planet.setTag(field, names);
        }
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        net.minecraft.nbt.CompressedStreamTools.writeCompressed(galaxy, bytes);
        return bytes.toByteArray();
    }
}
