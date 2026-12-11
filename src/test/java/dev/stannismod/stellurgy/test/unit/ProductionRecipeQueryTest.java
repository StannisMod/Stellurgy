package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine;
import dev.stannismod.stellurgy.recipe.ProductionRecipeQuery;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileRollingMachine;
import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.NonNullList;
import net.minecraftforge.common.crafting.CompoundIngredient;
import net.minecraftforge.common.crafting.IngredientNBT;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Inspection laws over owned native recipe objects, without a mod registry or world. */
public class ProductionRecipeQueryTest {
    @Test
    @Pins({"INV-RCP-05", "INV-RCP-06"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Process#snapshot",
            at = "batches = (requested.getCount() + perBatch - 1L) / perBatch;",
            replacedBy = "batches = requested.getCount() / perBatch;",
            fails = "recipe: integer batches satisfy the requested quantity", on = "2026-11-04")
    public void aCapturedPriceFollowsTheDeclarationAndUsesWholeBatches() {
        MinecraftBootstrap.ensure();
        for (int wanted = 1; wanted <= 17; wanted++) {
            for (int batch = 1; batch <= 5; batch++) {
                int required = wanted % 4 + 1;
                ItemStack blue = new ItemStack(Items.DYE, required, 4);
                if (wanted % 2 == 0) {
                    NBTTagCompound irrelevantMachineTag = new NBTTagCompound();
                    irrelevantMachineTag.setInteger("calibration", wanted);
                    blue.setTagCompound(irrelevantMachineTag);
                }
                ItemStack purple = new ItemStack(Items.DYE, required, 5);
                RecipesMachine.Recipe recipe = new RecipesMachine.Recipe(
                        Collections.singletonList(new RecipesMachine.ChanceItemStack(new ItemStack(Items.IRON_INGOT, batch), 0f)),
                        Collections.singletonList(Arrays.asList(blue, purple)), 17 + batch, 10 + wanted, Collections.emptyMap());
                Map<Class<?>, List<IRecipe>> source = new LinkedHashMap<>();
                source.put(TileRollingMachine.class, Collections.singletonList(recipe));
                ProductionRecipeQuery query = new ProductionRecipeQuery(source, Collections.emptyList(), Collections.emptyMap());
                ProductionRecipeQuery.Process captured = query.find(new ItemStack(Items.IRON_INGOT, wanted)).processes.get(0);
                InventoryBasic stock = new InventoryBasic("owned", false, 3);
                stock.setInventorySlotContents(0, new ItemStack(Items.DYE, 3, 4));
                stock.setInventorySlotContents(1, new ItemStack(Items.DYE, 10, 6));
                stock.setInventorySlotContents(2, new ItemStack(Items.DYE, 1, 5));
                NBTTagCompound price = captured.snapshot(new ItemStack(Items.IRON_INGOT, wanted), stock, ItemStack.EMPTY);
                long batches = (wanted + batch - 1L) / batch;
                assertEquals("recipe: the declared processing time is inspected", 17 + batch, price.getInteger("timeTicks"));
                assertEquals("recipe: the declared energy rate is inspected", 10 + wanted, price.getInteger("powerFePerTick"));
                assertEquals("recipe: integer batches satisfy the requested quantity", batches, price.getLong("batches"));
                assertEquals("recipe: the last batch's surplus is explicit", batches * batch - wanted, price.getLong("surplus"));
                NBTTagList variants = price.getTagList("inputs", 10).getCompoundTagAt(0).getTagList("variants", 10);
                assertEquals("recipe: both registered alternatives remain available to inspect", 2, variants.tagCount());
                assertEquals("stock: another metadata is not this variant", 3L, variants.getCompoundTagAt(0).getLong("owned"));
                assertEquals("stock: the other declared variant is counted independently", 1L, variants.getCompoundTagAt(1).getLong("owned"));
                assertEquals("recipe: batch scaling uses the producer's ingredient quantity", required * batches,
                        variants.getCompoundTagAt(0).getLong("needed"));
                assertEquals("stock: inspection does not consume inventory", 3, stock.getStackInSlot(0).getCount());
                blue.setCount(required + 1);
                NBTTagCompound held = captured.snapshot(new ItemStack(Items.IRON_INGOT, wanted), stock, ItemStack.EMPTY);
                assertEquals("recipe: a capture does not change when its producer is edited", required,
                        new ItemStack(held.getTagList("inputs", 10).getCompoundTagAt(0).getTagList("variants", 10)
                                .getCompoundTagAt(0).getCompoundTag("stack")).getCount());
                NBTTagCompound refreshed = query.find(new ItemStack(Items.IRON_INGOT, wanted)).processes.get(0)
                        .snapshot(new ItemStack(Items.IRON_INGOT, wanted), stock, ItemStack.EMPTY);
                assertEquals("recipe: refresh reads the changed producer", required + 1,
                        new ItemStack(refreshed.getTagList("inputs", 10).getCompoundTagAt(0).getTagList("variants", 10)
                                .getCompoundTagAt(0).getCompoundTag("stack")).getCount());
            }
        }
    }

    @Test
    @Pins("INV-RCP-05")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ProductionRecipeQuery#matchesItem",
            at = "OreDictionary.itemMatches(expected, actual, false)",
            replacedBy = "expected.getItem() == actual.getItem()",
            fails = "recipe: an unrelated metadata is not silently substituted", on = "2026-11-04")
    public void metadataAndDeclaredRandomOutcomesDoNotBecomeADifferentProductOrAGuarantee() {
        MinecraftBootstrap.ensure();
        RecipesMachine.Recipe recipe = new RecipesMachine.Recipe(Arrays.asList(
                new RecipesMachine.ChanceItemStack(new ItemStack(Items.DYE, 2, 7), 1f),
                new RecipesMachine.ChanceItemStack(new ItemStack(Items.DYE, 1, 8), 3f),
                new RecipesMachine.ChanceItemStack(new ItemStack(Items.COAL), 0f)),
                Collections.singletonList(Collections.singletonList(new ItemStack(Items.IRON_INGOT))),
                41, 23, Collections.emptyMap());
        recipe.setMaxOutputSize(1);
        Map<Class<?>, List<IRecipe>> source = new LinkedHashMap<>();
        source.put(TileRollingMachine.class, Collections.singletonList(recipe));
        ProductionRecipeQuery query = new ProductionRecipeQuery(source, Collections.emptyList(), Collections.emptyMap());
        assertTrue("recipe: a zero-weight random outcome is not a production route",
                query.find(new ItemStack(Items.COAL)).processes.isEmpty());
        assertTrue("recipe: an unrelated metadata is not silently substituted",
                query.find(new ItemStack(Items.DYE, 1, 5)).processes.isEmpty());
        NBTTagCompound price = query.find(new ItemStack(Items.DYE, 5, 7)).processes.get(0)
                .snapshot(new ItemStack(Items.DYE, 5, 7), new InventoryBasic("owned", false, 1), ItemStack.EMPTY);
        assertEquals("recipe: the draw count is a declared operation", 1, price.getInteger("draws"));
        assertEquals("recipe: inspection retains all possible outcomes, not one random roll", 2, price.getTagList("outputs", 10).tagCount());
        assertEquals("recipe: the outcome's declared relative probability is preserved", 0.25d,
                price.getTagList("outputs", 10).getCompoundTagAt(0).getDouble("probabilityPerDraw"), 0d);
        assertFalse("recipe: random output cannot promise a guaranteed number of batches", price.hasKey("batches"));
    }

    @Test
    @Pins("INV-RCP-06")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Process#snapshot",
            at = "boolean same = supplied.getBoolean(\"matchTags\")", replacedBy = "boolean same = false",
            fails = "stock: the strict ingredient excludes another tag and an untagged stack", on = "2026-11-04")
    public void craftingStockRetainsNbtPredicatesInsideAnAlternative() throws Exception {
        MinecraftBootstrap.ensure();
        ItemStack calibrated = new ItemStack(Items.DYE, 1, 4);
        NBTTagCompound firstTag = new NBTTagCompound();
        firstTag.setInteger("calibration", 1);
        calibrated.setTagCompound(firstTag);
        ItemStack other = calibrated.copy();
        other.getTagCompound().setInteger("calibration", 2);
        Constructor<IngredientNBT> nbt = IngredientNBT.class.getDeclaredConstructor(ItemStack.class);
        nbt.setAccessible(true);
        Ingredient strict = nbt.newInstance(calibrated);
        Ingredient secondStrict = nbt.newInstance(other);
        Constructor<CompoundIngredient> compound = CompoundIngredient.class.getDeclaredConstructor(Collection.class);
        compound.setAccessible(true);
        Ingredient choices = compound.newInstance(Arrays.asList(Ingredient.fromStacks(new ItemStack(Items.DYE, 1, 6)), secondStrict));
        NonNullList<Ingredient> ingredients = NonNullList.create();
        ingredients.add(strict);
        ingredients.add(choices);
        ShapelessRecipes recipe = new ShapelessRecipes("", new ItemStack(Items.IRON_INGOT), ingredients);
        ProductionRecipeQuery query = new ProductionRecipeQuery(Collections.emptyMap(), Collections.singletonList(recipe), Collections.emptyMap());
        InventoryBasic stock = new InventoryBasic("owned", false, 4);
        ItemStack ownedFirst = calibrated.copy();
        ownedFirst.setCount(3);
        ItemStack ownedSecond = other.copy();
        ownedSecond.setCount(7);
        stock.setInventorySlotContents(0, ownedFirst);
        stock.setInventorySlotContents(1, ownedSecond);
        stock.setInventorySlotContents(2, new ItemStack(Items.DYE, 5, 4));
        stock.setInventorySlotContents(3, new ItemStack(Items.DYE, 2, 6));
        NBTTagCompound price = query.find(new ItemStack(Items.IRON_INGOT)).processes.get(0)
                .snapshot(new ItemStack(Items.IRON_INGOT), stock, ItemStack.EMPTY);
        assertEquals("stock: the strict ingredient excludes another tag and an untagged stack", 3L,
                price.getTagList("inputs", 10).getCompoundTagAt(0).getTagList("variants", 10).getCompoundTagAt(0).getLong("owned"));
        NBTTagList variants = price.getTagList("inputs", 10).getCompoundTagAt(1).getTagList("variants", 10);
        assertEquals("stock: a simple child keeps its own stock", 2L, variants.getCompoundTagAt(0).getLong("owned"));
        assertEquals("stock: the strict child of an alternative keeps its tag predicate", 7L, variants.getCompoundTagAt(1).getLong("owned"));
    }
}
