package dev.stannismod.stellurgy.inventory;

import dev.stannismod.stellurgy.item.ItemMemoryCrystal;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/**
 * The navigation console's crystal slot. It accepts memory crystals only, and
 * one at a time: the console's two slots are a copy FROM and a copy INTO, and
 * the addresses a jump can be aimed at are read off the lower one, so a slot
 * that held two different crystals would make "which crystal did I just aim
 * with" a question the panel cannot answer.
 *
 * <p>Vanilla {@link Slot} consults neither {@code IInventory.isItemValidForSlot}
 * nor any console rule when the cursor places a stack, so the refusal lives
 * here where vanilla actually asks.</p>
 */
class NavCrystalSlot extends Slot {

    NavCrystalSlot(IInventory inventory, int index, int xPosition, int yPosition) {
        super(inventory, index, xPosition, yPosition);
    }

    @Override
    public boolean isItemValid(ItemStack stack) {
        return ItemMemoryCrystal.isCrystal(stack);
    }

    @Override
    public int getSlotStackLimit() {
        return 1;
    }

    @Override
    public int getItemStackLimit(ItemStack stack) {
        return 1;
    }
}
