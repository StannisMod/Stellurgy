package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.List;
import java.util.Map;

/** Read-only observations of the real client frame and, independently, its native registered producer. */
public final class PreparationState {
    private PreparationState() { }

    public static JsonObject clientFrame(TileSatelliteBuilder tile) {
        JsonObject result = new JsonObject();
        java.util.Optional<NBTTagCompound> received = tile.preparationSnapshot();
        result.addProperty("available", received.isPresent());
        if (!received.isPresent()) return result;
        NBTTagCompound frame = received.get();
        result.addProperty("request", frame.getLong("request"));
        result.addProperty("readiness", frame.getString("readiness"));
        if (frame.hasKey("error")) result.addProperty("error", frame.getString("error"));
        result.addProperty("capturedTick", frame.getLong("capturedTick"));
        putRequested(result, new ItemStack(frame.getCompoundTag("requested")));
        result.addProperty("matches", frame.getInteger("matches"));
        result.addProperty("selectedRecipe", frame.getInteger("selectedRecipe"));
        if (frame.hasKey("massKg")) {
            result.addProperty("massKg", frame.getFloat("massKg"));
            result.addProperty("generationFePerTick", frame.getInteger("generationFePerTick"));
            result.addProperty("storageFe", frame.getInteger("storageFe"));
            result.addProperty("shielded", frame.getBoolean("shielded"));
            result.addProperty("shieldMassKg", frame.getFloat("shieldMassKg"));
        }
        if (frame.hasKey("recipe")) {
            NBTTagCompound recipe = frame.getCompoundTag("recipe");
            result.addProperty("kind", recipe.getString("kind"));
            for (String field : new String[]{"timeTicks", "powerFePerTick"}) {
                if (recipe.hasKey(field)) result.addProperty(field, recipe.getInteger(field));
            }
            for (String field : new String[]{"batches", "surplus"}) {
                if (recipe.hasKey(field)) result.addProperty(field, recipe.getLong(field));
            }
            JsonArray inputs = new JsonArray();
            NBTTagList declared = recipe.getTagList("inputs", 10);
            for (int slot = 0; slot < declared.tagCount(); slot++) {
                JsonArray variants = new JsonArray();
                NBTTagList alternatives = declared.getCompoundTagAt(slot).getTagList("variants", 10);
                for (int i = 0; i < alternatives.tagCount(); i++) {
                    NBTTagCompound record = alternatives.getCompoundTagAt(i);
                    JsonObject variant = stack(new ItemStack(record.getCompoundTag("stack")));
                    if (record.hasKey("owned")) variant.addProperty("owned", record.getLong("owned"));
                    if (record.hasKey("needed")) variant.addProperty("needed", record.getLong("needed"));
                    variants.add(variant);
                }
                inputs.add(variants);
            }
            result.add("inputs", inputs);
            JsonArray outputs = new JsonArray();
            NBTTagList produced = recipe.getTagList("outputs", 10);
            for (int i = 0; i < produced.tagCount(); i++) outputs.add(stack(new ItemStack(produced.getCompoundTagAt(i).getCompoundTag("stack"))));
            result.add("outputs", outputs);
            JsonArray fluids = new JsonArray();
            NBTTagList liquids = recipe.getTagList("fluids", 10);
            for (int i = 0; i < liquids.tagCount(); i++) {
                JsonObject fluid = new JsonObject();
                fluid.addProperty("fluid", liquids.getCompoundTagAt(i).getString("FluidName"));
                fluid.addProperty("amount", liquids.getCompoundTagAt(i).getInteger("Amount"));
                fluids.add(fluid);
            }
            result.add("fluids", fluids);
        }
        return result;
    }

    /** The actual recipe object in the table, not values read back from its encoded preparation frame. */
    public static JsonObject registeredSource(IRecipe source, int returnedTime) {
        JsonObject result = new JsonObject();
        boolean registered = false;
        for (Map.Entry<Class<? extends dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine>, List<IRecipe>> table
                : RecipesMachine.getInstance().recipeList.entrySet()) {
            for (IRecipe entry : table.getValue()) if (entry == source) registered = true;
        }
        result.addProperty("sourceAvailable", registered && source instanceof RecipesMachine.Recipe);
        if (!(source instanceof RecipesMachine.Recipe)) return result;
        result.addProperty("timeTicks", returnedTime);
        result.addProperty("powerFePerTick", source.getPower());
        JsonArray inputs = new JsonArray();
        for (List<ItemStack> alternatives : source.getIngredients()) {
            JsonArray variants = new JsonArray();
            for (ItemStack item : alternatives) variants.add(stack(item));
            inputs.add(variants);
        }
        result.add("inputs", inputs);
        JsonArray outputs = new JsonArray();
        for (RecipesMachine.ChanceItemStack outcome : ((RecipesMachine.Recipe) source).getChanceOutputs()) outputs.add(stack(outcome.stack));
        result.add("outputs", outputs);
        JsonArray fluids = new JsonArray();
        for (net.minecraftforge.fluids.FluidStack liquid : source.getFluidIngredients()) {
            JsonObject fluid = new JsonObject();
            fluid.addProperty("fluid", liquid.getFluid().getName());
            fluid.addProperty("amount", liquid.amount);
            fluids.add(fluid);
        }
        result.add("fluids", fluids);
        return result;
    }

    private static void putRequested(JsonObject record, ItemStack requested) {
        record.addProperty("requestedItem", requested.isEmpty() ? "empty" : requested.getItem().getRegistryName().toString());
        record.addProperty("requestedMeta", requested.getMetadata());
        record.addProperty("requestedCount", requested.getCount());
    }

    private static JsonObject stack(ItemStack stack) {
        JsonObject record = new JsonObject();
        record.addProperty("item", stack.isEmpty() ? "empty" : stack.getItem().getRegistryName().toString());
        record.addProperty("meta", stack.getMetadata());
        record.addProperty("count", stack.getCount());
        return record;
    }
}
