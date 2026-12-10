package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/** Public embedded-inventory laws; every inventory and callback is owned by this test. */
public class EmbeddedInventoryTest {
    @BeforeClass public static void vanillaItems() { MinecraftBootstrap.ensure(); }

    /** INV-LV-01: bulk removal preserves the container, including slots closed to automation. */
    @Test
    @Pins("INV-LV-01")
    @Regions(of = "INV-LV-01", value = {"empty", "partial", "full", "bulk update", "retained configuration", "repeated clear"})
    @RedWitness(member = "EmbeddedInventory#clear", at = "this.stacks.set(slot, ItemStack.EMPTY);",
            replacedBy = "", fails = "A clear callback observes no remaining contents", on = "2026-12-08")
    @RedWitness(member = "EmbeddedInventory#clear", at = "for (Integer slot : changed) onContentsChanged(slot);",
            replacedBy = "", fails = "Each changed slot is reported once", on = "2026-12-08")
    @RedWitness(member = "EmbeddedInventory#clear", at = "this.stacks.set(slot, ItemStack.EMPTY);",
            replacedBy = "onContentsChanged(slot); this.stacks.set(slot, ItemStack.EMPTY);",
            fails = "A clear callback observes no remaining contents", on = "2026-12-08")
    @RedWitness(member = "EmbeddedInventory#clear", at = "this.stacks.set(slot, ItemStack.EMPTY);",
            replacedBy = "this.stacks = NonNullList.withSize(0, ItemStack.EMPTY);",
            fails = "Clearing retains slot capacity", on = "2026-12-08")
    @RedWitness(member = "EmbeddedInventory#clear", at = "ArrayList<Integer> changed = new ArrayList<>();",
            replacedBy = "this.slotInsert = NonNullList.withSize(this.stacks.size(), true); this.slotExtract = NonNullList.withSize(this.stacks.size(), true); ArrayList<Integer> changed = new ArrayList<>();",
            fails = "Clearing retains slot IO permissions", on = "2026-12-08")
    public void clearingContentsRetainsTheContainerAndPublishesACompleteChange() {
        int empty = 0, partial = 0, full = 0;
        // Nine capacities, each empty, alternating or full: at least 9 empty, 7 partial and 8 full calls.
        for (int size : new int[]{0, 1, 2, 4, 9, 64, 128, 256, 512}) {
            for (int filling = 0; filling < 3; filling++) {
                EmbeddedInventory[] reference = new EmbeddedInventory[1];
                boolean[] observing = {false};
                List<Integer> callbacks = new ArrayList<>();
                reference[0] = new EmbeddedInventory(size, slot -> {
                    if (!observing[0]) return;
                    for (int at = 0; at < reference[0].getSizeInventory(); at++)
                        assertTrue("A clear callback observes no remaining contents", reference[0].getStackInSlot(at).isEmpty());
                    callbacks.add(slot);
                });
                EmbeddedInventory inventory = reference[0];
                Set<Integer> populated = new HashSet<>();
                for (int slot = 0; slot < size; slot++) {
                    inventory.setCanInsertSlot(slot, slot % 2 == 0);
                    inventory.setCanExtractSlot(slot, slot % 3 == 0);
                    if (filling == 2 || filling == 1 && slot % 2 == 0) {
                        inventory.setInventorySlotContents(slot, new ItemStack(Items.DIAMOND, slot % 64 + 1));
                        populated.add(slot);
                    }
                }
                if (populated.isEmpty()) empty++;
                else if (populated.size() == size) full++;
                else partial++;
                observing[0] = true;
                ((IInventory) inventory).clear();
                assertEquals("Clearing retains slot capacity", size, inventory.getSizeInventory());
                assertTrue("Clear removes all items", inventory.isEmpty());
                for (int slot = 0; slot < size; slot++) {
                    assertTrue("Clear empties every actual slot", inventory.getStackInSlot(slot).isEmpty());
                    assertEquals("Clearing retains slot IO permissions", slot % 2 == 0,
                            inventory.canInsertItem(slot, ItemStack.EMPTY, EnumFacing.UP));
                    assertEquals("Clearing retains slot IO permissions", slot % 3 == 0,
                            inventory.canExtractItem(slot, ItemStack.EMPTY, EnumFacing.UP));
                }
                assertEquals("Each changed slot is reported once", populated.size(), callbacks.size());
                assertEquals("The reported slots are the changed slots", populated, new HashSet<>(callbacks));
                inventory.clear();
                assertEquals("Clearing twice reports no fictitious change", populated.size(), callbacks.size());
            }
        }
        assertTrue(empty >= 9);
        assertTrue(partial >= 7);
        assertTrue(full >= 8);
    }
}
