package dev.stannismod.stellurgy.api;

import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.item.ItemSatellite;
import dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nonnull;
import java.util.HashMap;
import java.util.Map.Entry;
import java.util.logging.Logger;

public class SatelliteRegistry {
    /*
     * Both maps are effectively final for the life of the side: filled by the mod (and add-ons
     * through this API) in the FML init phases, and only read afterwards. A test that adds an
     * entry takes it back when it is done.
     */
    /** Effectively final, process lifetime: filled only by SatelliteRegistry.registerSatellite. */
    static HashMap<String, Class<? extends SatelliteBase>> registry = new HashMap<>();

    /** Effectively final, process lifetime: filled only by SatelliteRegistry.registerSatelliteProperty. */
    static HashMap<ItemStack, SatelliteProperties> itemPropertiesRegistry = new HashMap<>();

    /**
     * Registers an itemStack with a satellite property, this is used in the Satellite Builder to determine the effect of a component
     *
     * @param stack      stack to register, stacksize insensitive
     * @param properties Satellite Properties to register the ItemStack with
     */
    public static void registerSatelliteProperty(@Nonnull ItemStack stack, SatelliteProperties properties) {
        if (stack.isEmpty()) {
            Logger.getLogger(Constants.modId).warning("Empty satellite property being registered!");
        } else if (!itemPropertiesRegistry.containsKey(stack))
            itemPropertiesRegistry.put(stack, properties);
        else
            Logger.getLogger(Constants.modId).warning("Duplicate satellite property being registered for " + stack);
    }

    /**
     * @param stack ItemStack to get the SatelliteProperties of, stacksize insensitive
     * @return the registered SatelliteProperties of the stack, or null if not registered
     */
    public static SatelliteProperties getSatelliteProperty(@Nonnull ItemStack stack) {

        for (ItemStack keyStack : itemPropertiesRegistry.keySet()) {
            if (keyStack.getItem() == stack.getItem() && (!keyStack.getHasSubtypes() || keyStack.getItemDamage() == stack.getItemDamage())) {
                return itemPropertiesRegistry.get(keyStack);
            }
        }

        return null;
    }

    /**
     * Registers a satellite class with a string ID, used for loading and saving satellites
     *
     * @param name  String id to register the satellite class to
     * @param clazz class to register
     */
    public static void registerSatellite(String name, Class<? extends SatelliteBase> clazz) {
        registry.put(name, clazz);
    }

    /**
     * @param clazz Satellite Class to get the String identifier for
     * @return String identifier for clazz
     */
    public static String getKey(Class<? extends SatelliteBase> clazz) {

        for (Entry<String, Class<? extends SatelliteBase>> entrySet : registry.entrySet()) {
            if (entrySet.getValue() == clazz)
                return entrySet.getKey();
        }
        //TODO: throw exception
        return "poo";
    }

    /**
     * Handles loading a satellite from nbt, does NOT add it to list of functioning satellites
     *
     * @param nbt NBT to create a satellite Object from
     * @return Satellite constructed from the passed NBT
     */
    public static SatelliteBase createFromNBT(NBTTagCompound nbt) {
        SatelliteBase satellite = getNewSatellite(nbt.getString("dataType"));

        if (satellite == null) {
            // Unknown / unresolvable dataType (e.g. loading a save or receiving a
            // satellite-sync packet from a modpack that once had a companion
            // satellite mod). Return null and let callers drop it — DO NOT
            // substitute a placeholder: an unregistered stand-in would re-save
            // with dataType="poo" (getKey fallback), permanently destroying the
            // original type so it could never be restored even with the mod back.
            // Callers must null-guard (DimensionProperties.readFromNBT,
            // PacketSatellite.executeClient, PacketSatellitesUpdate.executeClient). See C002/C155.
            Logger.getLogger(Constants.modId).warning(
                    "Dropping satellite with unknown dataType '" + nbt.getString("dataType") + "'");
            return null;
        }

        satellite.readFromNBT(nbt);

        return satellite;
    }

    /**
     * @param name String identifier for a satellite
     * @return a new satellite instance for the registered type, or {@code null}
     *         if {@code name} is not registered (or instantiation fails). Save /
     *         wire callers load through {@link #createFromNBT}, which returns
     *         null for an unresolvable type; those callers must null-guard and
     *         drop the satellite rather than crash.
     */
    public static SatelliteBase getNewSatellite(String name) {
        Class<? extends SatelliteBase> clazz = registry.get(name);

        if (clazz == null) {
            return null;
        } else
            try {
                return clazz.newInstance();
            } catch (Exception e) {
                return null;
            }
    }

    /**
     * @param stack Satellite Chip or Satellite Chassis to get the ID of
     * @return ID of the satellite, or -1 if the stack carries none. Ids are handed out from 0, so a
     *         missing key must not be read as the 0 {@code getLong} answers for it.
     */
    public static long getSatelliteId(@Nonnull ItemStack stack) {
        if (stack.hasTagCompound()) {
            NBTTagCompound nbt = stack.getTagCompound();

            if (nbt != null) {
                if (stack.getItem() instanceof ItemSatelliteIdentificationChip) {
                    if (nbt.hasKey("satelliteId", net.minecraftforge.common.util.Constants.NBT.TAG_ANY_NUMERIC))
                        return nbt.getLong("satelliteId");
                } else if (nbt.hasKey("satId", net.minecraftforge.common.util.Constants.NBT.TAG_ANY_NUMERIC)) {
                    return nbt.getLong("satId");
                }
            }
        }
        return -1;
    }

    /**
     * @param stack Satellite Chip or Satellite Chassis to get the SatelliteBase of
     * @return SatelliteBase the satellite is, or null if not found
     */
    public static SatelliteBase getSatellite(@Nonnull ItemStack stack) {
        if (SatelliteRegistry.getSatelliteId(stack) != -1)
            return DimensionManager.getInstance().getSatellite(SatelliteRegistry.getSatelliteId(stack));
        return null;
    }

    public static SatelliteProperties getSatelliteProperties(@Nonnull ItemStack stack) {
        if (SatelliteRegistry.getSatelliteId(stack) != -1) {
            NBTTagCompound nbt = stack.getTagCompound();

            if (nbt != null) {
                if (stack.getItem() instanceof ItemSatellite) {
                    SatelliteProperties properties = new SatelliteProperties(nbt.getInteger("powerGeneration"), nbt.getInteger("powerStorage"), nbt.getString("dataType"), nbt.getInteger("maxData"), nbt.getFloat("weight"));
                    properties.setId(SatelliteRegistry.getSatelliteId(stack));
                    return properties;
                }
            }
        }
        return null;
    }
}
