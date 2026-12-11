package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

/**
 * What a satellite's parts add up to. The one sum, read by the builder when it assembles a satellite, by a
 * repair in orbit when a part is swapped, and when the dose stops a part, so none of them can disagree
 * about what a part is worth.
 */
public final class SatelliteAssembly {

    /** The slots of a chassis' part inventory that hold the parts the sum is taken over: 1..6. Slot 0 is the primary function. */
    public static final int FIRST_PART_SLOT = 1;
    public static final int LAST_PART_SLOT = 6;
    /** Power buffer every chassis carries before any battery part, so a satellite has something to run on. */
    public static final int BASE_POWER_STORAGE = 720;

    private SatelliteAssembly() {
    }

    /**
     * The module budgets in slots 1..6, excluding chassis and primary mass, with no id.
     * Complete hardware uses {@link #assembledPropertiesOf(IInventory, String, ItemStack)}.
     */
    public static SatelliteProperties propertiesOf(IInventory parts, String satType) {
        int powerStorage = 0;
        int powerGeneration = 0;
        int maxData = 0;
        float weight = 0;
        for (int slot = FIRST_PART_SLOT; slot <= LAST_PART_SLOT; slot++) {
            ItemStack stack = parts.getStackInSlot(slot);
            SatelliteProperties part = SatelliteRegistry.getSatelliteProperty(stack);
            // A part the dose has stopped adds nothing but its mass.
            if (part != null && SatelliteLife.works(stack)) {
                int flag = part.getPropertyFlag();
                if (flag == SatelliteProperties.Property.BATTERY.getFlag())
                    powerStorage += part.getPowerStorage();
                if (flag == SatelliteProperties.Property.POWER_GEN.getFlag())
                    powerGeneration += part.getPowerGeneration();
                if (flag == SatelliteProperties.Property.DATA.getFlag())
                    maxData += part.getMaxDataStorage();
            }
            weight += Stellurgy.weights().getWeight(stack);
        }
        return new SatelliteProperties(powerGeneration, powerStorage + BASE_POWER_STORAGE, satType, maxData, weight);
    }

    /**
     * A complete assembly, including the actual bare chassis and primary function in its configured
     * mass. The two-argument calculation remains the module-only public API; operating stats come
     * from that same sum, while failed parts still contribute their configured mass.
     */
    public static SatelliteProperties assembledPropertiesOf(IInventory parts, String satType, ItemStack chassis) {
        SatelliteProperties modules = propertiesOf(parts, satType);
        float mass = modules.getWeight() + Stellurgy.weights().getWeight(chassis)
                + Stellurgy.weights().getWeight(parts.getStackInSlot(0));
        return new SatelliteProperties(modules.getPowerGeneration(), modules.getPowerStorage(), satType,
                modules.getMaxDataStorage(), mass);
    }
}
