package dev.stannismod.stellurgy.recipe;

import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.crafting.IShapedRecipe;
import net.minecraftforge.common.crafting.IngredientNBT;
import net.minecraftforge.common.crafting.CompoundIngredient;
import net.minecraftforge.oredict.OreDictionary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Read-only inspection of static production declarations, with no independent price catalogue. */
public final class ProductionRecipeQuery {
    private final Map<? extends Class<?>, ? extends List<? extends IRecipe>> machines;
    private final Iterable<net.minecraft.item.crafting.IRecipe> crafting;
    private final Map<ItemStack, ItemStack> smelting;

    public ProductionRecipeQuery(Map<? extends Class<?>, ? extends List<? extends IRecipe>> machines,
                                 Iterable<net.minecraft.item.crafting.IRecipe> crafting,
                                 Map<ItemStack, ItemStack> smelting) {
        this.machines = machines;
        this.crafting = crafting;
        this.smelting = smelting;
    }

    public static ProductionRecipeQuery fromRegisteredTables() {
        return new ProductionRecipeQuery(RecipesMachine.getInstance().recipeList,
                CraftingManager.REGISTRY, FurnaceRecipes.instance().getSmeltingList());
    }

    public static final class Result {
        public final List<Process> processes;
        public final int unindexedDeclarations;

        private Result(List<Process> processes, int unindexedDeclarations) {
            this.processes = Collections.unmodifiableList(new ArrayList<>(processes));
            this.unindexedDeclarations = unindexedDeclarations;
        }
    }

    /** Immutable declaration; inventory counts are captured separately when its viewer requests them. */
    public static final class Process {
        private final Class<?> machineType;
        private final NBTTagCompound definition;

        private Process(Class<?> machineType, NBTTagCompound definition) {
            this.machineType = machineType;
            this.definition = definition.copy();
        }

        public Class<?> machineType() { return machineType; }

        public NBTTagCompound snapshot(ItemStack requested, IInventory inspected, ItemStack controller) {
            NBTTagCompound view = definition.copy();
            if (!controller.isEmpty()) view.setTag("controller", controller.writeToNBT(new NBTTagCompound()));
            NBTTagList outputs = view.getTagList("outputs", 10);
            long perBatch = 0L;
            for (int i = 0; i < outputs.tagCount(); i++) {
                ItemStack output = new ItemStack(outputs.getCompoundTagAt(i).getCompoundTag("stack"));
                if (matches(requested, output)) perBatch += output.getCount();
            }
            long batches = 0L;
            if (view.getInteger("draws") == 0 && perBatch > 0L) {
                batches = (requested.getCount() + perBatch - 1L) / perBatch;
                view.setLong("batches", batches);
                view.setLong("surplus", batches * perBatch - requested.getCount());
            }
            NBTTagList inputs = view.getTagList("inputs", 10);
            for (int slot = 0; slot < inputs.tagCount(); slot++) {
                NBTTagList variants = inputs.getCompoundTagAt(slot).getTagList("variants", 10);
                for (int variant = 0; variant < variants.tagCount(); variant++) {
                    NBTTagCompound supplied = variants.getCompoundTagAt(variant);
                    ItemStack expected = new ItemStack(supplied.getCompoundTag("stack"));
                    if (batches > 0L) supplied.setLong("needed", expected.getCount() * batches);
                    if (!supplied.getBoolean("stockKnown")) continue;
                    long owned = 0L;
                    for (int position = 0; position < inspected.getSizeInventory(); position++) {
                        ItemStack held = inspected.getStackInSlot(position);
                        boolean same = supplied.getBoolean("matchTags")
                                ? !held.isEmpty() && expected.isItemEqual(held) && ItemStack.areItemStackShareTagsEqual(expected, held)
                                : matchesItem(expected, held);
                        if (same) owned += held.getCount();
                    }
                    supplied.setLong("owned", owned);
                }
            }
            return view;
        }
    }

    public Result find(ItemStack requested) {
        List<Process> found = new ArrayList<>();
        int unindexed = 0;
        if (requested.isEmpty()) return new Result(found, 0);
        List<Class<?>> types = new ArrayList<>(machines.keySet());
        types.sort(Comparator.comparing(Class::getName));
        for (Class<?> type : types) {
            for (IRecipe recipe : machines.get(type)) {
                if (!(recipe instanceof RecipesMachine.Recipe)) {
                    unindexed++;
                    continue;
                }
                RecipesMachine.Recipe declared = (RecipesMachine.Recipe) recipe;
                int draws = Math.max(0, declared.getRequiredEmptyOutputs());
                NBTTagList outputs = new NBTTagList();
                float totalChance = 0f;
                if (draws > 0) {
                    for (RecipesMachine.ChanceItemStack output : declared.getChanceOutputs()) totalChance += output.chance;
                }
                boolean produces = false;
                for (RecipesMachine.ChanceItemStack output : declared.getChanceOutputs()) {
                    if (draws > 0 && !(output.chance > 0f && totalChance > 0f)) continue;
                    NBTTagCompound entry = new NBTTagCompound();
                    entry.setTag("stack", output.stack.writeToNBT(new NBTTagCompound()));
                    if (draws > 0) entry.setDouble("probabilityPerDraw", output.chance / (double) totalChance);
                    outputs.appendTag(entry);
                    produces |= matches(requested, output.stack);
                }
                if (!produces) continue;
                NBTTagCompound definition = definition("machine", recipe.getIngredients(), outputs, false, draws);
                definition.setInteger("timeTicks", recipe.getTime());
                definition.setInteger("powerFePerTick", recipe.getPower());
                NBTTagList fluids = new NBTTagList();
                for (net.minecraftforge.fluids.FluidStack fluid : recipe.getFluidIngredients()) {
                    fluids.appendTag(fluid.writeToNBT(new NBTTagCompound()));
                }
                definition.setTag("fluids", fluids);
                found.add(new Process(type, definition));
            }
        }
        for (net.minecraft.item.crafting.IRecipe recipe : crafting) {
            ItemStack output = recipe.getRecipeOutput();
            if (output.isEmpty()) {
                unindexed++;
                continue;
            }
            if (!matches(requested, output)) continue;
            NBTTagCompound definition = definition("crafting", Collections.emptyList(), fixedOutput(output), false, 0);
            NBTTagList inputs = new NBTTagList();
            for (Ingredient ingredient : recipe.getIngredients()) {
                NBTTagCompound slot = new NBTTagCompound();
                slot.setBoolean("emptySlot", ingredient == Ingredient.EMPTY);
                slot.setTag("variants", ingredientVariants(ingredient));
                inputs.appendTag(slot);
            }
            definition.setTag("inputs", inputs);
            if (recipe instanceof IShapedRecipe) {
                definition.setInteger("gridWidth", ((IShapedRecipe) recipe).getRecipeWidth());
                definition.setInteger("gridHeight", ((IShapedRecipe) recipe).getRecipeHeight());
            }
            if (recipe.getRegistryName() != null) definition.setString("recipe", recipe.getRegistryName().toString());
            found.add(new Process(null, definition));
        }
        List<Map.Entry<ItemStack, ItemStack>> furnace = new ArrayList<>(smelting.entrySet());
        furnace.sort(Comparator.comparing(entry -> entry.getKey().getItem().getRegistryName() + ":" + entry.getKey().getMetadata()));
        for (Map.Entry<ItemStack, ItemStack> recipe : furnace) {
            if (matches(requested, recipe.getValue())) {
                found.add(new Process(null, definition("furnace",
                        Collections.singletonList(Collections.singletonList(recipe.getKey())), fixedOutput(recipe.getValue()), false, 0)));
            }
        }
        return new Result(found, unindexed);
    }

    private static NBTTagList fixedOutput(ItemStack output) {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setTag("stack", output.writeToNBT(new NBTTagCompound()));
        NBTTagList list = new NBTTagList();
        list.appendTag(entry);
        return list;
    }

    private static NBTTagCompound definition(String kind, List<List<ItemStack>> ingredients, NBTTagList outputs,
                                             boolean matchTags, int randomDraws) {
        NBTTagCompound definition = new NBTTagCompound();
        definition.setString("kind", kind);
        definition.setInteger("draws", randomDraws);
        definition.setTag("outputs", outputs);
        NBTTagList inputs = new NBTTagList();
        for (List<ItemStack> alternatives : ingredients) {
            NBTTagCompound slot = new NBTTagCompound();
            NBTTagList variants = new NBTTagList();
            for (ItemStack stack : alternatives) {
                if (stack.isEmpty()) continue;
                NBTTagCompound variant = new NBTTagCompound();
                variant.setTag("stack", stack.writeToNBT(new NBTTagCompound()));
                variant.setBoolean("matchTags", matchTags);
                variant.setBoolean("stockKnown", true);
                variants.appendTag(variant);
            }
            slot.setTag("variants", variants);
            inputs.appendTag(slot);
        }
        definition.setTag("inputs", inputs);
        return definition;
    }

    private static NBTTagList ingredientVariants(Ingredient ingredient) {
        NBTTagList variants = new NBTTagList();
        if (ingredient instanceof CompoundIngredient) {
            for (Ingredient child : ((CompoundIngredient) ingredient).getChildren()) {
                NBTTagList nested = ingredientVariants(child);
                for (int i = 0; i < nested.tagCount(); i++) variants.appendTag(nested.getCompoundTagAt(i).copy());
            }
        } else {
            for (ItemStack stack : ingredient.getMatchingStacks()) {
                if (stack.isEmpty()) continue;
                NBTTagCompound variant = new NBTTagCompound();
                variant.setTag("stack", stack.writeToNBT(new NBTTagCompound()));
                variant.setBoolean("matchTags", ingredient instanceof IngredientNBT);
                variant.setBoolean("stockKnown", ingredient.isSimple() || ingredient instanceof IngredientNBT);
                variants.appendTag(variant);
            }
        }
        return variants;
    }

    private static boolean matches(ItemStack expected, ItemStack actual) {
        return matchesItem(expected, actual)
                && (!expected.hasTagCompound() || ItemStack.areItemStackTagsEqual(expected, actual));
    }

    private static boolean matchesItem(ItemStack expected, ItemStack actual) {
        return !expected.isEmpty() && !actual.isEmpty() && OreDictionary.itemMatches(expected, actual, false);
    }
}
