package dev.stannismod.stellurgy.integration.dh;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;

import java.util.UUID;

/** Identifies a save independently of its seed, folder name, server address and dimension slots. */
public final class LodSaveIdentity extends WorldSavedData {
    private UUID identity;

    public LodSaveIdentity(String name) {
        super(name);
    }

    public static UUID getOrCreate(WorldServer world) {
        WorldServer overworld = world.provider.getDimension() == 0
                ? world : world.getMinecraftServer().getWorld(0);
        MapStorage storage = overworld.getMapStorage();
        return getOrCreate(storage, "stellurgy_lod_identity");
    }

    /** The incarnation is deleted with its chunk store; regeneration cannot inherit a stale client cache. */
    public static UUID getOrCreateStore(WorldServer world) {
        return getOrCreate(world.getPerWorldStorage(), "stellurgy_lod_store_identity");
    }

    private static UUID getOrCreate(MapStorage storage, String name) {
        LodSaveIdentity data = (LodSaveIdentity) storage.getOrLoadData(LodSaveIdentity.class, name);
        if (data == null) {
            data = new LodSaveIdentity(name);
            data.identity = UUID.randomUUID();
            data.markDirty();
            storage.setData(name, data);
        }
        return data.identity;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        identity = UUID.fromString(nbt.getString("identity"));
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        nbt.setString("identity", identity.toString());
        return nbt;
    }
}
