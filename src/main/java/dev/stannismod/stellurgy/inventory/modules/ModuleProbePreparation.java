package dev.stannismod.stellurgy.inventory.modules;

import dev.stannismod.stellurgy.api.StellurgyItems;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems;
import dev.stannismod.stellurgy.libvulpes.api.material.AllowedProducts;
import dev.stannismod.stellurgy.libvulpes.api.material.MaterialRegistry;
import dev.stannismod.stellurgy.libvulpes.inventory.TextureResources;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import net.minecraftforge.oredict.OreDictionary;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/** Viewer-local ingredient navigation over dated server snapshots, not a second production catalogue. */
public final class ModuleProbePreparation extends ModuleBase implements IButtonInventory {
    private final TileSatelliteBuilder tile;
    private final int color;
    private final ModuleButton[] buttons;
    private final List<ItemStack> goals;
    private final Deque<QueryState> history = new ArrayDeque<>();
    private ItemStack requested;
    private int selectedGoal;
    private int recipeIndex;
    private int inputIndex;
    private int variantIndex;
    private boolean sentInitialRequest;
    private long receivedRevision = -1L;
    private NBTTagCompound frame;
    private int scroll;
    private int maxScroll;
    private boolean textDirty = true;
    private String textLanguage = "";
    private String hardware = "";
    private String process = "";

    private static final class QueryState {
        private final ItemStack requested;
        private final int recipe;
        private final int input;
        private final int variant;

        private QueryState(ItemStack requested, int recipe, int input, int variant) {
            this.requested = requested.copy();
            this.recipe = recipe;
            this.input = input;
            this.variant = variant;
        }
    }

    public ModuleProbePreparation(int x, int y, int color, TileSatelliteBuilder tile, ItemStack initialGoal) {
        super(x, y);
        this.color = color;
        this.tile = tile;
        this.requested = initialGoal.copy();
        goals = Arrays.asList(new ItemStack(StellurgyItems.itemSatellitePrimaryFunction, 1, 7),
                MaterialRegistry.getMaterialFromName("Aluminum").getProduct(AllowedProducts.getProductByName("SHEET")),
                new ItemStack(StellurgyItems.itemSatellite), new ItemStack(StellurgyItems.itemSatellitePowerSource, 1, 0),
                new ItemStack(LibVulpesItems.itemBattery), new ItemStack(StellurgyItems.itemSatelliteIdChip));
        for (int i = 0; i < goals.size(); i++) {
            if (ItemStack.areItemsEqual(goals.get(i), initialGoal)) selectedGoal = i;
        }
        buttons = new ModuleButton[]{
                button(56, 20, 20, tr("refresh"), 56, "refresh_hint"),
                button(120, 20, 21, tr("part_short") + "<", 24, "previous_part"),
                button(148, 20, 22, tr("part_short") + ">", 24, "next_part"),
                button(184, 20, 23, tr("recipe_short") + "<", 24, "previous_recipe"),
                button(212, 20, 24, tr("recipe_short") + ">", 24, "next_recipe"),
                button(244, 20, 25, tr("history"), 68, "history_hint"),
                button(8, 40, 26, tr("input_short") + "<", 24, "previous_input"),
                button(36, 40, 27, tr("input_short") + ">", 24, "next_input"),
                button(68, 40, 28, tr("variant_short") + "<", 24, "previous_variant"),
                button(96, 40, 29, tr("variant_short") + ">", 24, "next_variant"),
                button(128, 40, 30, tr("source"), 72, "source_hint"),
                button(212, 40, 31, "^", 24, "scroll_up"),
                button(240, 40, 32, "v", 24, "scroll_down")
        };
    }

    private ModuleButton button(int x, int y, int id, String label, int width, String hint) {
        return new ModuleButton(x, y, id, label, this, TextureResources.buttonBuild, tr(hint), width, 16);
    }

    private String tr(String key) { return LibVulpes.proxy.getLocalizedString("msg.satprepare." + key); }

    private boolean current() {
        return frame != null && frame.getLong("request") == tile.preparationRequest();
    }

    private void request(ItemStack target, int recipe, boolean preserveInput) {
        requested = target.copy();
        recipeIndex = recipe;
        if (!preserveInput) {
            inputIndex = 0;
            variantIndex = 0;
        }
        scroll = 0;
        textDirty = true;
        tile.requestPreparation(requested, recipeIndex);
    }

    @Override
    public void onInventoryButtonPressed(int id) {
        if (id == 20) {
            request(requested, recipeIndex, true);
        } else if (id == 21 || id == 22) {
            selectedGoal = Math.floorMod(selectedGoal + (id == 21 ? -1 : 1), goals.size());
            history.clear();
            request(goals.get(selectedGoal), 0, false);
        } else if (id == 25 && !history.isEmpty()) {
            QueryState previous = history.pop();
            request(previous.requested, previous.recipe, false);
            inputIndex = previous.input;
            variantIndex = previous.variant;
        } else if (id == 31 || id == 32) {
            scroll = Math.max(0, Math.min(maxScroll, scroll + (id == 31 ? -3 : 3)));
        } else if (current() && !frame.hasKey("error")) {
            if (id == 23 || id == 24) {
                if (frame.getInteger("matches") > 0) request(requested,
                        Math.floorMod(recipeIndex + (id == 23 ? -1 : 1), frame.getInteger("matches")), false);
            } else if (id == 26 || id == 27) {
                NBTTagList inputs = frame.getCompoundTag("recipe").getTagList("inputs", 10);
                if (inputs.tagCount() > 0) inputIndex = Math.floorMod(inputIndex + (id == 26 ? -1 : 1), inputs.tagCount());
                variantIndex = 0;
                scroll = 0;
                textDirty = true;
            } else if (id == 28 || id == 29) {
                NBTTagList alternatives = selectedVariants();
                if (alternatives.tagCount() > 0) variantIndex = Math.floorMod(variantIndex + (id == 28 ? -1 : 1), alternatives.tagCount());
                scroll = 0;
                textDirty = true;
            } else if (id == 30) {
                NBTTagList alternatives = selectedVariants();
                if (alternatives.tagCount() > 0) {
                    ItemStack ingredient = new ItemStack(alternatives.getCompoundTagAt(variantIndex).getCompoundTag("stack"));
                    if (!ingredient.isEmpty()) {
                        history.push(new QueryState(requested, recipeIndex, inputIndex, variantIndex));
                        request(ingredient, 0, false);
                    }
                }
            }
        }
    }

    private NBTTagList selectedVariants() {
        NBTTagList inputs = frame.getCompoundTag("recipe").getTagList("inputs", 10);
        inputIndex = inputs.tagCount() == 0 ? 0 : Math.min(inputIndex, inputs.tagCount() - 1);
        NBTTagList alternatives = inputs.tagCount() == 0 ? new NBTTagList()
                : inputs.getCompoundTagAt(inputIndex).getTagList("variants", 10);
        variantIndex = alternatives.tagCount() == 0 ? 0 : Math.min(variantIndex, alternatives.tagCount() - 1);
        return alternatives;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public List<GuiButton> addButtons(int x, int y) {
        List<GuiButton> result = super.addButtons(x, y);
        for (ModuleButton button : buttons) result.addAll(button.addButtons(x, y));
        return result;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void actionPerform(GuiButton clicked) {
        for (ModuleButton button : buttons) button.actionPerform(clicked);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY, FontRenderer font) {
        ScaledResolution viewport = new ScaledResolution(Minecraft.getMinecraft());
        net.minecraft.client.gui.Gui.drawRect(x, y, x + viewport.getScaledWidth(), y + viewport.getScaledHeight(), 0xffc6c6c6);
        for (ModuleButton button : buttons) button.renderBackground(gui, x, y, mouseX, mouseY, font);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderForeground(int x, int y, int mouseX, int mouseY, float zLevel, GuiContainer gui, FontRenderer font) {
        if (!sentInitialRequest) {
            sentInitialRequest = true;
            request(requested, 0, false);
        }
        if (receivedRevision != tile.preparationRevision()) {
            receivedRevision = tile.preparationRevision();
            frame = tile.preparationSnapshot().orElse(null);
            if (current() && !frame.hasKey("error")) recipeIndex = frame.getInteger("selectedRecipe");
            textDirty = true;
        }
        ScaledResolution viewport = new ScaledResolution(Minecraft.getMinecraft());
        int width = viewport.getScaledWidth();
        int height = viewport.getScaledHeight();
        boolean usable = current() && !frame.hasKey("error");
        buttons[3].setEnabled(usable && frame.getInteger("matches") > 1);
        buttons[4].setEnabled(usable && frame.getInteger("matches") > 1);
        buttons[5].setEnabled(!history.isEmpty());
        for (int i = 6; i <= 10; i++) buttons[i].setEnabled(usable && frame.hasKey("recipe"));
        if (usable && frame.hasKey("recipe")) buttons[10].setEnabled(selectedVariants().tagCount() > 0);
        if (!current()) {
            font.drawString(tr("loading"), x + offsetX, y + offsetY, color);
        } else if (frame.hasKey("error")) {
            font.drawSplitString(LibVulpes.proxy.getLocalizedString(frame.getString("error")), x + offsetX,
                    y + offsetY, width - 16, color);
        } else {
            refreshText();
            int columnWidth = Math.max(32, width / 2 - 16);
            List<String> a = font.listFormattedStringToWidth(hardware, columnWidth);
            List<String> b = font.listFormattedStringToWidth(process, columnWidth);
            int visible = Math.max(1, (height - offsetY - 36) / font.FONT_HEIGHT);
            maxScroll = Math.max(0, Math.max(a.size(), b.size()) - visible);
            scroll = Math.min(scroll, maxScroll);
            for (int line = 0; line < visible; line++) {
                int at = scroll + line;
                if (at < a.size()) font.drawString(a.get(at), x + offsetX, y + offsetY + line * font.FONT_HEIGHT, color);
                if (at < b.size()) font.drawString(b.get(at), x + width / 2 + 4, y + offsetY + line * font.FONT_HEIGHT, color);
            }
            font.drawString(font.trimStringToWidth(tr("stock_scope"), width - 16), x + offsetX, y + height - 24, color);
            long minutes = (long) (frame.getLong("capturedTick") * AstronomicalBodyHelper.SECONDS_PER_TICK / 60d);
            String stamp = tr("captured") + " " + String.format(Locale.ROOT, "%d %s %02d:%02d", minutes / 1440L,
                    tr("days"), minutes / 60L % 24L, minutes % 60L) + "; " + tr("refresh_after_changes");
            font.drawString(font.trimStringToWidth(stamp, width - 16), x + offsetX, y + height - 12, color);
        }
        for (ModuleButton button : buttons) button.renderForeground(x, y, mouseX, mouseY, zLevel, gui, font);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderToolTip(int x, int y, int mouseX, int mouseY, float zLevel, GuiContainer gui, FontRenderer font) {
        for (ModuleButton button : buttons) button.renderToolTip(x, y, mouseX, mouseY, zLevel, gui, font);
    }

    @SideOnly(Side.CLIENT)
    private void refreshText() {
        String language = Minecraft.getMinecraft().getLanguageManager().getCurrentLanguage().getLanguageCode();
        if (!textDirty && language.equals(textLanguage)) return;
        textDirty = false;
        textLanguage = language;
        StringBuilder left = new StringBuilder(tr("hardware")).append("\n")
                .append(tr("reason." + frame.getString("readiness").toLowerCase(Locale.ROOT))).append("\n");
        if (frame.hasKey("massKg")) {
            left.append(tr("mass")).append(" ").append(String.format(Locale.ROOT, "%.1f", frame.getFloat("massKg"))).append(" ").append(tr("kg")).append("\n")
                    .append(tr("generation")).append(" ").append(frame.getInteger("generationFePerTick")).append(" FE/t\n")
                    .append(tr("storage")).append(" ").append(frame.getInteger("storageFe")).append(" FE\n");
            if (frame.hasKey("workingDrawFePerTick")) left.append(tr("working_draw")).append(" ")
                    .append(number(frame.getDouble("workingDrawFePerTick"))).append(" FE/t\n");
            left.append(tr("data")).append(" ").append(frame.getInteger("dataCapacity")).append("\n")
                    .append(tr("positions")).append(" ").append(frame.getInteger("occupiedModules")).append("/6\n")
                    .append(tr("shield")).append(" ").append(tr(frame.getBoolean("shielded") ? "yes" : "no")).append("\n")
                    .append(tr("shield_mass")).append(" ").append(number(frame.getFloat("shieldMassKg"))).append(" ").append(tr("kg")).append("\n")
                    .append(tr("attenuation")).append(" p/ ").append(number(frame.getDouble("protonFactor")))
                    .append(", e/ ").append(number(frame.getDouble("electronFactor"))).append("\n")
                    .append(tr("panels_outside")).append("\n");
            NBTTagList parts = frame.getTagList("parts", 10);
            for (int i = 0; i < parts.tagCount(); i++) {
                NBTTagCompound part = parts.getCompoundTagAt(i);
                left.append(part.getInteger("slot")).append(": ").append(name(new ItemStack(part.getCompoundTag("stack"))))
                        .append(part.getBoolean("functioning") ? "" : " [" + tr("failed") + "]").append("\n");
            }
        } else left.append(tr("unknown_hardware")).append("\n");
        left.append(tr("flight_elsewhere"));
        hardware = left.toString();

        StringBuilder right = new StringBuilder(name(requested)).append(" ×").append(requested.getCount()).append("\n");
        int matches = frame.getInteger("matches");
        if (matches == 0) {
            right.append(tr("no_static_recipe"));
            if (frame.getInteger("unindexed") > 0) right.append("\n").append(tr("dynamic_not_indexed"));
            process = right.toString();
            return;
        }
        NBTTagCompound recipe = frame.getCompoundTag("recipe");
        right.append(tr("recipe")).append(" ").append(recipeIndex + 1).append("/").append(matches).append("\n");
        String kind = recipe.getString("kind");
        ItemStack controller = new ItemStack(recipe.getCompoundTag("controller"));
        right.append(kind.equals("machine") ? (controller.isEmpty() ? tr("unknown_machine") : name(controller))
                : tr(kind)).append("\n");
        if (kind.equals("furnace")) right.append(tr("furnace_fuel")).append("\n");
        if (kind.equals("crafting") && !recipe.hasKey("gridWidth")) right.append(tr("shapeless")).append("\n");
        if (recipe.hasKey("timeTicks")) right.append(tr("recipe_time")).append(" ").append(recipe.getInteger("timeTicks")).append(" t\n")
                .append(tr("recipe_power")).append(" ").append(recipe.getInteger("powerFePerTick")).append(" FE/t\n");
        if (recipe.hasKey("batches")) right.append(tr("batches")).append(" ").append(recipe.getLong("batches"))
                .append("; ").append(tr("surplus")).append(" ").append(recipe.getLong("surplus")).append("\n");
        else right.append(tr("random_batch")).append("\n");
        NBTTagList inputs = recipe.getTagList("inputs", 10);
        NBTTagList selected = selectedVariants();
        right.append(tr("input")).append(" ").append(inputs.tagCount() == 0 ? 0 : inputIndex + 1).append("/").append(inputs.tagCount())
                .append("; ").append(tr("variant")).append(" ").append(selected.tagCount() == 0 ? 0 : variantIndex + 1).append("/").append(selected.tagCount()).append("\n");
        if (selected.tagCount() > 0) {
            NBTTagCompound chosen = selected.getCompoundTagAt(variantIndex);
            ItemStack stack = new ItemStack(chosen.getCompoundTag("stack"));
            right.append("> ").append(name(stack)).append(" ×").append(stack.getCount()).append("\n")
                    .append(tr("owned")).append(" ").append(chosen.hasKey("owned") ? Long.toString(chosen.getLong("owned")) : tr("unknown")).append("\n");
            if (chosen.hasKey("needed")) right.append(tr("needed")).append(" ").append(chosen.getLong("needed")).append("\n");
        }
        right.append(tr("all_inputs")).append("\n");
        for (int i = 0; i < inputs.tagCount(); i++) {
            NBTTagCompound slot = inputs.getCompoundTagAt(i);
            NBTTagList variants = slot.getTagList("variants", 10);
            right.append(i + 1).append(": ");
            if (slot.getBoolean("emptySlot")) right.append("·");
            else if (variants.tagCount() == 0) right.append(tr("unknown_input"));
            else {
                ItemStack item = new ItemStack(variants.getCompoundTagAt(0).getCompoundTag("stack"));
                right.append(name(item)).append(" ×").append(item.getCount());
                if (variants.tagCount() > 1) right.append(" (+").append(variants.tagCount() - 1).append(" ").append(tr("alternatives")).append(")");
            }
            right.append("\n");
        }
        if (recipe.hasKey("gridWidth")) right.append(tr("grid")).append(" ").append(recipe.getInteger("gridWidth"))
                .append("×").append(recipe.getInteger("gridHeight")).append("\n");
        NBTTagList fluids = recipe.getTagList("fluids", 10);
        for (int i = 0; i < fluids.tagCount(); i++) {
            NBTTagCompound amount = fluids.getCompoundTagAt(i);
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(amount);
            right.append(fluid == null ? tr("unknown_fluid") : fluid.getLocalizedName()).append(" ")
                    .append(amount.getInteger("Amount")).append(" mB\n");
        }
        if (fluids.tagCount() > 0) right.append(tr("fluid_scope")).append("\n");
        right.append(tr("outputs")).append("\n");
        NBTTagList outputs = recipe.getTagList("outputs", 10);
        for (int i = 0; i < outputs.tagCount(); i++) {
            NBTTagCompound outcome = outputs.getCompoundTagAt(i);
            ItemStack stack = new ItemStack(outcome.getCompoundTag("stack"));
            right.append(name(stack)).append(" ×").append(stack.getCount());
            if (outcome.hasKey("probabilityPerDraw")) right.append(" (")
                    .append(number(outcome.getDouble("probabilityPerDraw") * 100d)).append("%/").append(tr("draw")).append(")");
            right.append("\n");
        }
        right.append(tr("counts_not_allocation"));
        process = right.toString();
    }

    private String number(double value) {
        return String.format(Locale.ROOT, value == Math.rint(value) ? "%.0f" : "%.4g", value);
    }

    @SideOnly(Side.CLIENT)
    private String name(ItemStack stack) {
        if (stack.isEmpty()) return tr("unknown");
        if (stack.getMetadata() == OreDictionary.WILDCARD_VALUE) return tr("any_variant") + " " + stack.getItem().getRegistryName();
        return stack.getDisplayName();
    }

    @Override
    public List<Slot> getSlots(Container container) { return Collections.emptyList(); }
}
