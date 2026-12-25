package dev.stannismod.stellurgy.item;

import com.mojang.realmsclient.gui.ChatFormatting;
import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory;
import dev.stannismod.stellurgy.libvulpes.util.ZUtils;
import dev.stannismod.stellurgy.satellite.SatelliteData;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Locale;

public class ItemSatellite extends ItemIdWithName implements dev.stannismod.stellurgy.api.ISatelliteIdItem {

    private static final int CORE_SLOT = 0;
    private static final int FIRST_MOD_SLOT = 1;
    private static final int LAST_MOD_SLOT  = 6;

    /** The instrument's own rate while it works: one point per its ticks of work, 20 ticks a second. */
    private static double dataPerSecondWhileWorking() {
        return 20.0 / SatelliteData.TICKS_PER_POINT;
    }

    /** The instrument's draw beside the panels' output after upkeep, so a builder sees whether light alone runs it. */
    private static String makeDrawLine(int powerGeneration) {
        double draw = SatelliteData.INSTRUMENT_DRAW_PER_TICK;
        double spare = powerGeneration - dev.stannismod.stellurgy.satellite.SatelliteAccrual.UPKEEP_PER_TICK;
        String line = LibVulpes.proxy.getLocalizedString("msg.itemsatellite.draw")
                + String.format(Locale.ROOT, " %.1f / %.1f", draw, spare);
        return spare >= draw ? line : ChatFormatting.RED + line;
    }

    private static String makeDataGenLine(double dataPerSec) {
        // Stable decimal separator regardless of OS locale
        String val = String.format(Locale.ROOT, "%.3f", dataPerSec);

        // Preferred: vanilla I18n formatting (client-side tooltip)
        String localized = net.minecraft.client.resources.I18n.format("msg.itemsatellite.datagen", val);

        // If lang key is missing, I18n returns the key itself; degrade gracefully
        if ("msg.itemsatellite.datagen".equals(localized)) {
            return "Data gen: " + val + "/s";
        }
        return localized;
    }

    //Guarding inventory to ensure only valid items are placed in slots.
    public static class SatelliteModuleInventory extends EmbeddedInventory {
        public SatelliteModuleInventory() { super(7); } // slots 0-6 embedded from chassis

        @Override
        public boolean isItemValidForSlot(int slot, @Nonnull ItemStack stack) {
            if (stack.isEmpty()) return false;

            SatelliteProperties p = SatelliteRegistry.getSatelliteProperty(stack);
            if (p == null) return false;
            int f = p.getPropertyFlag();
            // only allow appropriate items in appropriate slots
            if (slot == CORE_SLOT) {
                return SatelliteProperties.Property.MAIN.isOfType(f);
            }

            if (slot >= FIRST_MOD_SLOT && slot <= LAST_MOD_SLOT) {
                return  SatelliteProperties.Property.POWER_GEN.isOfType(f) ||
                        SatelliteProperties.Property.BATTERY.isOfType(f)   ||
                        SatelliteProperties.Property.DATA.isOfType(f)      ||
                        SatelliteProperties.Property.SHIELD.isOfType(f) ||
                        SatelliteProperties.Property.RANGE.isOfType(f);
            }
            return false;
        }


        @Override
        public void setInventorySlotContents(int index, ItemStack stack) {
            if (!stack.isEmpty() && !isItemValidForSlot(index, stack)) return;
            super.setInventorySlotContents(index, stack);
        }
    }


    public EmbeddedInventory readInvFromNBT(@Nonnull ItemStack stackIn) {
        EmbeddedInventory inv = new SatelliteModuleInventory(); // slots 0-6 embedded from chassis, guarded by class above
        if (!stackIn.hasTagCompound() || !stackIn.getTagCompound().hasKey("inv"))
            return inv;

        inv.readFromNBT(stackIn.getTagCompound().getCompoundTag("inv"));
        return inv;
    }

    public void writeInvToNBT(@Nonnull ItemStack stackIn, EmbeddedInventory inv) {
        NBTTagCompound nbt = new NBTTagCompound();
        if (!stackIn.hasTagCompound())
            stackIn.setTagCompound(nbt);
        else
            nbt = stackIn.getTagCompound();

        NBTTagCompound tag = new NBTTagCompound();
        inv.writeToNBT(tag);
        nbt.setTag("inv", tag);
    }

    @Override
    public void setSatellite(@Nonnull ItemStack stack, SatelliteProperties properties) {

        SatelliteBase testSatellite = SatelliteRegistry.getNewSatellite(properties.getSatelliteType());
        if (testSatellite != null) {
            //Check to see if we have some NBT already, if so, add to it
            NBTTagCompound nbt;
            if (stack.hasTagCompound())
                nbt = stack.getTagCompound();
            else
                nbt = new NBTTagCompound();

            //Stick the properties into the NBT of the stack
            properties.writeToNBT(nbt);
            stack.setTagCompound(nbt);

            setName(stack, testSatellite.getName());
        } else
            stack.setTagCompound(null);

    }

    @Override
    public String satelliteIdNbtKey() {
        return "satId";
    }

    @Override
    public SatelliteProperties propertiesOf(@Nonnull ItemStack stack) {
        NBTTagCompound nbt = stack.getTagCompound();
        if (nbt == null) {
            return null;
        }
        SatelliteProperties properties = new SatelliteProperties(nbt.getInteger("powerGeneration"), nbt.getInteger("powerStorage"), nbt.getString("dataType"), nbt.getInteger("maxData"), nbt.getFloat("weight"));
        properties.setId(SatelliteRegistry.getSatelliteId(stack));
        return properties;
    }

    @Override
    public void addInformation(@Nonnull ItemStack stack, World world, List<String> list, ITooltipFlag flag) {
        // The allocator starts at zero; only negative ids are unassigned.
        SatelliteProperties props = SatelliteRegistry.getSatelliteProperties(stack);
        final boolean isAssembled = (props != null && props.getId() >= 0);

        if (isAssembled) {
            int dataStorage, powerGeneration, powerStorage;
            float weight;

            String display = getName(stack); // fallback (may be key)
            SatelliteBase base = SatelliteRegistry.getNewSatellite(props.getSatelliteType());
            if (base != null) display = base.getName();

            // translate if it’s a key; if not, returns input unchanged
            display = net.minecraft.client.resources.I18n.format(display);

            list.add(display);
            list.add("ID: " + props.getId());

            if (SatelliteProperties.Property.BATTERY.isOfType(props.getPropertyFlag())) {
                powerStorage = props.getPowerStorage();
                list.add((powerStorage > 0)
                    ? LibVulpes.proxy.getLocalizedString("msg.itemsatellite.pwr") + powerStorage
                    : ChatFormatting.RED + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.nopwr"));
            }

            if (SatelliteProperties.Property.POWER_GEN.isOfType(props.getPropertyFlag())) {
                powerGeneration = props.getPowerGeneration();
                list.add((powerGeneration > 0)
                    ? LibVulpes.proxy.getLocalizedString("msg.itemsatellite.pwrgen") + powerGeneration
                    : ChatFormatting.RED + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.nopwrgen"));
            }

            if (SatelliteProperties.Property.DATA.isOfType(props.getPropertyFlag())) {
                dataStorage = props.getMaxDataStorage();
                list.add((dataStorage > 0)
                    ? LibVulpes.proxy.getLocalizedString("msg.itemsatellite.data") + ZUtils.formatNumber(dataStorage)
                    : ChatFormatting.YELLOW + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.nodata"));
            }
            // Data gen line only meaningful when the satellite has BOTH power generation and data storage.
            int pg = props.getPowerGeneration();
            int maxData = props.getMaxDataStorage();

            if (base instanceof SatelliteData && maxData > 0) {
                list.add(makeDataGenLine(dataPerSecondWhileWorking()));
                list.add(makeDrawLine(pg));
            }
            weight = props.getWeight();
            list.add((weight > 0f)
                ? LibVulpes.proxy.getLocalizedString("msg.itemsatellite.weight") + weight
                : ChatFormatting.YELLOW + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.noweight"));
            return;
        }

        // --- Preview for unassembled chassis ---
        EmbeddedInventory inv = readInvFromNBT(stack);

        boolean hasParts = false;
        for (int i = CORE_SLOT; i <= LAST_MOD_SLOT; i++) {
            if (!inv.getStackInSlot(i).isEmpty()) { hasParts = true; break; }
        }
        if (!hasParts) {
            list.add(ChatFormatting.RED + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.empty"));
            return;
        }

        int flags = 0;
        int powerGen = 0, powerStor = 0, dataMax = 0;
        float weight = 0f;
        boolean showDataGenPreview = false;

        // Core first: flags and preview type name.
        ItemStack core = inv.getStackInSlot(CORE_SLOT);

        String satType = "";
        SatelliteBase satBase = null;

        if (!core.isEmpty()) {
            SatelliteProperties cp = SatelliteRegistry.getSatelliteProperty(core);
            if (cp != null) {
                flags |= cp.getPropertyFlag();
                satType = cp.getSatelliteType() == null ? "" : cp.getSatelliteType();
                satBase = SatelliteRegistry.getNewSatellite(satType);

                if (satBase != null) {
                    // Show same display name users will see after assembly
                    list.add(satBase.getName());
                }
            }
        }

        // Preview: show for "type empty" OR data collectors
        showDataGenPreview = satType.isEmpty() || (satBase instanceof SatelliteData);


        // Module capabilities; numerical budgets use the assembly authority below.
        for (int i = FIRST_MOD_SLOT; i <= LAST_MOD_SLOT; i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (s.isEmpty()) continue;

            SatelliteProperties p = SatelliteRegistry.getSatelliteProperty(s);
            if (p != null) {
                flags |= p.getPropertyFlag();
            }
        }

        SatelliteProperties preview = dev.stannismod.stellurgy.satellite.SatelliteAssembly
                .assembledPropertiesOf(inv, satType, stack);
        powerGen = preview.getPowerGeneration();
        powerStor = preview.getPowerStorage();
        dataMax = preview.getMaxDataStorage();
        weight = preview.getWeight();

        // Always show power storage in preview (even if no battery modules are installed)
        list.add(LibVulpes.proxy.getLocalizedString("msg.itemsatellite.pwr") + powerStor);

        if (SatelliteProperties.Property.POWER_GEN.isOfType(flags)) {
            list.add((powerGen > 0)
                ? LibVulpes.proxy.getLocalizedString("msg.itemsatellite.pwrgen") + powerGen
                : ChatFormatting.RED + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.nopwrgen"));
        }
        if (SatelliteProperties.Property.DATA.isOfType(flags)) {
            list.add((dataMax > 0)
                ? LibVulpes.proxy.getLocalizedString("msg.itemsatellite.data") + ZUtils.formatNumber(dataMax)
                : ChatFormatting.YELLOW + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.nodata"));
        }
        if (showDataGenPreview && dataMax > 0) {
            list.add(makeDataGenLine(dataPerSecondWhileWorking()));
            list.add(makeDrawLine(powerGen));
        }
        if (weight > 0f) {
            list.add(LibVulpes.proxy.getLocalizedString("msg.itemsatellite.weight") + weight);
        }

        // Footer LAST
        list.add(ChatFormatting.RED + LibVulpes.proxy.getLocalizedString("msg.itemsatellite.unassembled"));
    }

}
