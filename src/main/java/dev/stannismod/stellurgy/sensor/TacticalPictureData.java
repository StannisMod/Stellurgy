package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.sensor.ContactTolerance;
import dev.stannismod.stellurgy.api.sensor.InstallationId;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.fml.common.eventhandler.Event;

import java.util.*;
import java.util.function.Consumer;

/**
 * Durable observer memory on the overworld store, keyed independently of a ship's current dimension.
 */
public final class TacticalPictureData extends WorldSavedData {
    private final Map<String, NBTTagCompound> stored = new TreeMap<>();
    private final Map<String, TacticalPicture> live = new TreeMap<>();

    public TacticalPictureData() {
        super("stellurgy_tactical_memory");
    }

    public TacticalPictureData(String name) {
        super(name);
    }

    static TacticalPictureData of(World world) {
        World overworld = world.getMinecraftServer().getWorld(0);
        if (overworld == null) {
            throw new IllegalStateException("tactical memory needs the server's overworld storage");
        }
        TacticalPictureData data = (TacticalPictureData) overworld.getMapStorage().getOrLoadData(
                TacticalPictureData.class, "stellurgy_tactical_memory");
        if (data == null) {
            data = new TacticalPictureData();
            overworld.getMapStorage().setData("stellurgy_tactical_memory", data);
        }
        return data;
    }

    /**
     * Open the same installation's memory in its current observer frame, retaining no old measurements.
     */
    public TacticalPicture open(String owner, InstallationId observer, ContactTolerance initial,
                                Consumer<Event> events, long tick) {
        TacticalPicture picture = new TacticalPicture(observer, initial, events, this::markDirty);
        NBTTagCompound saved = live.containsKey(owner) ? live.get(owner).writeMemory() : stored.get(owner);
        if (saved != null) {
            picture.readMemory(saved);
        }
        picture.advance(tick);
        live.put(owner, picture);
        markDirty();
        return picture;
    }

    void detach(String owner, TacticalPicture picture) {
        if (live.get(owner) == picture) {
            stored.put(owner, picture.writeMemory());
            live.remove(owner);
            markDirty();
        }
    }

    /**
     * Inheritance is idempotent: a split's duplicated past cannot be charged twice on reconnection.
     */
    public void inherit(TacticalPicture destination, Collection<String> owners, long tick) {
        for (String owner : new TreeSet<>(owners)) {
            TacticalPicture source = live.get(owner);
            if (source == destination) {
                continue;
            }
            NBTTagCompound memory = source == null ? stored.get(owner) : source.writeMemory();
            if (memory != null) {
                destination.mergeMemory(memory, tick);
            }
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        stored.clear();
        live.clear();
        NBTTagList entries = tag.getTagList("installations", 10);
        for (int index = 0; index < entries.tagCount(); index++) {
            NBTTagCompound entry = entries.getCompoundTagAt(index);
            stored.put(entry.getString("owner"), entry.getCompoundTag("memory"));
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        Map<String, NBTTagCompound> snapshots = new TreeMap<>(stored);
        live.forEach((owner, picture) -> snapshots.put(owner, picture.writeMemory()));
        NBTTagList entries = new NBTTagList();
        snapshots.forEach((owner, memory) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("owner", owner);
            entry.setTag("memory", memory);
            entries.appendTag(entry);
        });
        tag.setTag("installations", entries);
        return tag;
    }
}
