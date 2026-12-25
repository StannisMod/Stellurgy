package dev.stannismod.stellurgy.inventory.modules;

import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IContainerListener;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.ArrayList;
import java.util.List;

/**
 * Side panel in the strip beside a machine's 176-wide modular background showing the executing
 * recipe as text and item icons. On a fluid-using machine its tank's mB text sits above the tank
 * column placed below this panel.
 * Display slots are read-only views: they never accept or release items, and vanilla's slot sync fills
 * them. The recipe's fluid requirement, cycle length and tank level ride the tile's recipe readout NBT
 * rather than 16-bit window properties. The only hover tooltip here is vanilla's own tooltip on an item
 * under the cursor; the panel itself opens none.
 */
public class ModuleRecipeStatus extends ModuleBase {

    private static final int PANEL_WIDTH = 68;
    private static final int PANEL_HEIGHT = 72;
    private static final int INPUT_SLOT_LOCAL_X = 4;
    private static final int OUTPUT_SLOT_LOCAL_X = 40;
    private static final int ITEM_SLOT_LOCAL_Y = 4;
    private static final int TANK_LABEL_LOCAL_X = 10;
    private static final int TANK_LABEL_LOCAL_Y = 82;
    private static final int ARROW_LOCAL_X = 26;
    private static final int ARROW_LOCAL_Y = 8;
    private static final int TEXT_LEFT_LOCAL_X = 4;
    private static final int TEXT_TOP_LOCAL_Y = 26;
    private static final int TEXT_LINE_STEP = 8;
    private static final int TEXT_WIDTH = 60;
    private static final int MAX_TEXT_LINES = 5;
    private static final int TEXT_COLOR = 0x2D2D2D;

    private final TileMultiblockMachine tile;
    private final boolean showFluidTank;
    private final InventoryBasic displayInventory;
    private final Slot inputSlot;
    private final Slot outputSlot;
    private NBTTagCompound sent;

    public ModuleRecipeStatus(int offsetX, int offsetY, TileMultiblockMachine tile, boolean showFluidTank) {
        super(offsetX, offsetY);
        this.tile = tile;
        this.showFluidTank = showFluidTank;
        this.sizeX = PANEL_WIDTH;
        this.sizeY = PANEL_HEIGHT;
        this.displayInventory = new InventoryBasic("machine.recipe.view", false, 2);
        this.inputSlot = new DisplaySlot(displayInventory, 0, offsetX + INPUT_SLOT_LOCAL_X, offsetY + ITEM_SLOT_LOCAL_Y);
        this.outputSlot = new DisplaySlot(displayInventory, 1, offsetX + OUTPUT_SLOT_LOCAL_X, offsetY + ITEM_SLOT_LOCAL_Y);
    }

    @Override
    public List<Slot> getSlots(Container container) {
        if (tile.getWorld() == null || !tile.getWorld().isRemote) {
            NBTTagCompound readout = tile.recipeReadoutTag();
            displayInventory.setInventorySlotContents(0, stackFrom(readout, "itemInput"));
            displayInventory.setInventorySlotContents(1, stackFrom(readout, "itemOutput"));
        }
        slotList.clear();
        slotList.add(inputSlot);
        slotList.add(outputSlot);
        return slotList;
    }

    @Override
    public int numberOfChangesToSend() {
        return 1;
    }

    @Override
    public boolean isUpdateRequired(int localId) {
        if (localId != 0 || tile.getWorld() == null || tile.getWorld().isRemote)
            return false;
        return !tile.recipeReadoutTag().equals(sent);
    }

    @Override
    public void sendChanges(Container container, IContainerListener crafter, int variableId, int localId) {
        NBTTagCompound tag = tile.recipeReadoutTag();
        if (tile.getWorld() != null && !tile.getWorld().isRemote) {
            displayInventory.setInventorySlotContents(0, stackFrom(tag, "itemInput"));
            displayInventory.setInventorySlotContents(1, stackFrom(tag, "itemOutput"));
        }
        sent = tag.copy();
        if (crafter instanceof EntityPlayerMP) {
            PacketHandler.sendToPlayer(new PacketMachine(tile, TileMultiblockMachine.NET_RECIPE_READOUT),
                    (EntityPlayerMP) crafter);
        }
    }

    private static ItemStack stackFrom(NBTTagCompound tag, String key) {
        if (!tag.hasKey(key, 10))
            return ItemStack.EMPTY;
        return new ItemStack(tag.getCompoundTag(key));
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY, FontRenderer font) {
        int left = x + offsetX;
        int top = y + offsetY;
        int right = left + sizeX;
        int bottom = top + sizeY;
        Gui.drawRect(left, top, right, bottom, 0xFF555555);
        Gui.drawRect(left + 1, top + 1, right - 1, bottom - 1, 0xFFC6C6C6);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        super.renderBackground(gui, x, y, mouseX, mouseY, font);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void renderForeground(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float zLevel,
                                 GuiContainer gui, FontRenderer font) {
        // GuiContainer translates the modelview matrix by (guiLeft, guiTop) before the foreground pass,
        // so drawString takes module-local coordinates; adding guiOffsetX would shift text twice.
        NBTTagCompound readout = tile.recipeReadoutTag();
        if (showFluidTank) {
            String amountText = Integer.toString(readout.getInteger("tankAmount"));
            int labelX = offsetX + TANK_LABEL_LOCAL_X;
            int labelY = offsetY + TANK_LABEL_LOCAL_Y;
            // Label sits below the panel and right of the GUI background on dark world pixels:
            // give it the panel's own grey plate so the dark text reads on screen.
            Gui.drawRect(labelX - 2, labelY - 1, labelX + font.getStringWidth(amountText) + 2,
                    labelY + font.FONT_HEIGHT, 0xFFC6C6C6);
            font.drawString(amountText, offsetX + TANK_LABEL_LOCAL_X, offsetY + TANK_LABEL_LOCAL_Y, TEXT_COLOR);
        }
        font.drawString(">", offsetX + ARROW_LOCAL_X, offsetY + ARROW_LOCAL_Y, TEXT_COLOR);

        List<String> lines = buildDetailLines(readout);
        int lineX = offsetX + TEXT_LEFT_LOCAL_X;
        int lineY = offsetY + TEXT_TOP_LOCAL_Y;
        int drawn = 0;
        for (String line : lines) {
            List<String> wrapped = font.listFormattedStringToWidth(line, TEXT_WIDTH);
            for (String part : wrapped) {
                if (drawn < MAX_TEXT_LINES) {
                    font.drawString(part, lineX, lineY, TEXT_COLOR);
                    lineY += TEXT_LINE_STEP;
                    drawn++;
                }
            }
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @SideOnly(Side.CLIENT)
    private List<String> buildDetailLines(NBTTagCompound readout) {
        List<String> lines = new ArrayList<>();
        if (!readout.getBoolean("active")) {
            lines.add(I18n.format("msg.stellurgy.machine.recipe.idle"));
            return lines;
        }

        ItemStack input = stackFrom(readout, "itemInput");
        if (!input.isEmpty())
            lines.add(I18n.format("msg.stellurgy.machine.recipe.input", input.getDisplayName(), input.getCount()));

        NBTTagList fluids = readout.getTagList("fluidInputs", 10);
        if (fluids.tagCount() == 0) {
            lines.add(I18n.format("msg.stellurgy.machine.recipe.fluidnone"));
        } else {
            for (int i = 0; i < fluids.tagCount(); i++) {
                FluidStack fluid = FluidStack.loadFluidStackFromNBT(fluids.getCompoundTagAt(i));
                if (fluid != null)
                    lines.add(I18n.format("msg.stellurgy.machine.recipe.fluid", fluid.getLocalizedName(), fluid.amount));
            }
        }

        ItemStack output = stackFrom(readout, "itemOutput");
        if (!output.isEmpty())
            lines.add(I18n.format("msg.stellurgy.machine.recipe.output", output.getDisplayName(), output.getCount()));

        lines.add(I18n.format("msg.stellurgy.machine.recipe.time", readout.getInteger("timeTicks")));
        return lines;
    }

    /** A slot the player can look at and whose item names its tooltip, never one he can take from or fill. */
    private static final class DisplaySlot extends Slot {
        DisplaySlot(InventoryBasic inventory, int slotIndex, int x, int y) {
            super(inventory, slotIndex, x, y);
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            return false;
        }

        @Override
        public boolean canTakeStack(EntityPlayer player) {
            return false;
        }

        @Override
        public int getSlotStackLimit() {
            return 0;
        }

        @Override
        public int getItemStackLimit(ItemStack stack) {
            return 0;
        }
    }
}
