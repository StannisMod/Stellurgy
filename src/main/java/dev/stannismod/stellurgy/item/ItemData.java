package dev.stannismod.stellurgy.item;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.libvulpes.items.ItemIngredient;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

public class ItemData extends ItemIngredient implements IDataItem, IMeasurementCarrier {

    public ItemData() {
        super(1);
        setMaxStackSize(1);
    }

    // ---- OLD API (keep) ----
    public int getMaxData(int damage) {
        return damage == 0 ? 1000 : 0;
    }

    // ---- NEW API (IDataItem) ----
    @Override
    public int getMaxData(@Nonnull ItemStack stack) {
        return getMaxData(stack.getItemDamage());
    }

    @Override
    public int getItemStackLimit(@Nonnull ItemStack stack) {
        return getData(stack) == 0 ? super.getItemStackLimit(stack) : 1;
    }

    public int getData(@Nonnull ItemStack stack) {
        return getDataStorage(stack).getData();
    }

    public DataStorage.DataType getDataType(@Nonnull ItemStack stack) {
        return getDataStorage(stack).getDataType();
    }

    @Override
    @Nonnull
    public DataStorage getDataStorage(@Nonnull ItemStack item) {

        DataStorage data = new DataStorage();

        if (!item.hasTagCompound()) {
            data.setMaxData(getMaxData(item));
            NBTTagCompound nbt = new NBTTagCompound();
            data.writeToNBT(nbt);
            // NOTE: original ItemData does NOT auto-attach tag here.
            // Keep behavior to avoid subtle side effects.
        } else {
            data.readFromNBT(item.getTagCompound());
            // make sure capacity is correct for this item
            data.setMaxData(getMaxData(item));
        }

        return data;
    }

    @Override
    public int addData(@Nonnull ItemStack item, int amount, @Nonnull DataStorage.DataType dataType) {
        DataStorage data = getDataStorage(item);

        int amt = data.addData(amount, dataType, true);

        writeStoragePreservingOthers(item, data);

        return amt;
    }

    @Override
    public int removeData(@Nonnull ItemStack item, int amount, @Nonnull DataStorage.DataType dataType) {
        DataStorage data = getDataStorage(item);

        int amt = data.removeData(amount, true);

        writeStoragePreservingOthers(item, data);

        return amt;
    }

    @Override
    public void setData(@Nonnull ItemStack item, int amount, @Nonnull DataStorage.DataType dataType) {
        DataStorage data = getDataStorage(item);

        data.setData(amount, dataType);

        writeStoragePreservingOthers(item, data);
    }

    /**
     * Writes the count storage into the stack's tag compound without discarding the other keys the
     * stack carries — a data stick also holds raw measurement records under their own key, and a count
     * transfer (the data bus moves counts through these methods) must not cost a player his evidence.
     */
    private void writeStoragePreservingOthers(@Nonnull ItemStack item, @Nonnull DataStorage data) {
        NBTTagCompound nbt = item.hasTagCompound() ? item.getTagCompound() : new NBTTagCompound();
        data.writeToNBT(nbt);
        item.setTagCompound(nbt);
    }

    // ---- Held measurements ----

    @Override
    @Nonnull
    public MeasurementLog measurementsOf(@Nonnull ItemStack stack) {
        if (!stack.hasTagCompound()) {
            return new MeasurementLog();
        }
        return MeasurementLog.readFromNBT(stack.getTagCompound());
    }

    @Override
    public void writeMeasurements(@Nonnull ItemStack stack, @Nonnull MeasurementLog log) {
        NBTTagCompound nbt = stack.hasTagCompound() ? stack.getTagCompound() : new NBTTagCompound();
        log.writeToNBT(nbt);
        stack.setTagCompound(nbt);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(@Nonnull ItemStack stack, @Nullable World world,
                               List<String> list, ITooltipFlag flag) {
        super.addInformation(stack, world, list, flag);

        DataStorage data = getDataStorage(stack);

        // Type:
        list.add(I18n.format("tooltip.stellurgy.itemdata.header"));
        String typeText = I18n.format(data.getDataType().toString());
        list.add(I18n.format("tooltip.stellurgy.itemdata.type") + typeText);

        // Data:
        list.add(I18n.format("tooltip.stellurgy.itemdata.data")
                + TextFormatting.GOLD + data.getData()
                + TextFormatting.WHITE + " / "
                + TextFormatting.GOLD + data.getMaxData());

        // Held measurements — the same records a gate or a reduction reads, listed by the shared readout.
        MeasurementLog held = measurementsOf(stack);
        MeasurementTooltips.addLines(list, held);

        // Hold Shift: the item's own usage note, as before. The hold-shift hint is the measurement
        // readout's line whenever it lists something, so an empty stick shows the hint from here and
        // a carrying stick shows it from the readout — one hint, never two.
        if (net.minecraft.client.gui.GuiScreen.isShiftKeyDown()) {
            list.add(TextFormatting.GRAY +
                    I18n.format("tooltip.stellurgy.itemdataunit.shift.1"));
        } else if (held.isEmpty() && I18n.hasKey("tooltip.stellurgy.hold_shift")) {
            list.add(TextFormatting.DARK_GRAY.toString() +
                    TextFormatting.ITALIC +
                    I18n.format("tooltip.stellurgy.hold_shift"));
        }
    }
}
