package dev.stannismod.stellurgy.libvulpes.inventory.modules;

import dev.stannismod.stellurgy.libvulpes.util.IFluidHandlerInternal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IContainerListener;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.Map;

public class ModuleLiquidIndicator extends ModuleBase {

    IFluidHandler tile;
    IFluidHandlerInternal tile2;

    private int prevAmount;
    private int prevFluidId;
    private int receivedLow;
    private int receivedHigh;
    private int receivedFluid;
    private boolean warnedUnknownFluid;

    private static final int invalidFluid = -1;

    public ModuleLiquidIndicator(int offsetX, int offsetY, IFluidHandler progress) {
        super(offsetX, offsetY);
        this.tile = progress;
        this.sizeX = 14;
        this.sizeY = 54;
        if (progress instanceof IFluidHandlerInternal)
            this.tile2 = (IFluidHandlerInternal) progress;
        int amount = currentAmount();
        this.prevAmount = -1;
        this.prevFluidId = invalidFluid;
        this.receivedLow = amount & 0xFFFF;
        this.receivedHigh = (amount >>> 16) & 0xFFFF;
        this.receivedFluid = currentFluidId();
    }

    @Override
    public int numberOfChangesToSend() {
        return 3;
    }

    /** Resolves a registry fluid id to its fluid, or null when the id names none; never substitutes another fluid. */
    private Fluid findFluid(int id) {
        if (id == invalidFluid)
            return null;
        for (Map.Entry<Fluid, Integer> entry : FluidRegistry.getRegisteredFluidIDs().entrySet()) {
            if (entry.getValue() != null && entry.getValue() == id)
                return entry.getKey();
        }
        return null;
    }

    private int currentFluidId() {
        IFluidTankProperties[] props = tile.getTankProperties();
        if (props.length == 0 || props[0].getContents() == null)
            return invalidFluid;
        Integer id = FluidRegistry.getRegisteredFluidIDs().get(props[0].getContents().getFluid());
        return id == null ? invalidFluid : id;
    }

    private int currentAmount() {
        IFluidTankProperties[] props = tile.getTankProperties();
        return props.length == 0 || props[0].getContents() == null ? 0 : props[0].getContents().amount;
    }

    @Override
    public boolean isUpdateRequired(int localId) {
        return needsUpdate(localId);
    }

    @Override
    public void sendChanges(Container container, IContainerListener crafter,
                            int variableId, int localId) {
        int amount = currentAmount();
        int fluidId = currentFluidId();

        if (localId == 0) {
            crafter.sendWindowProperty(container, variableId, amount & 0xFFFF);
            prevAmount = (prevAmount & 0xFFFF0000) | (amount & 0xFFFF);
        } else if (localId == 1) {
            crafter.sendWindowProperty(container, variableId, (amount >>> 16) & 0xFFFF);
            prevAmount = (prevAmount & 0xFFFF) | (amount & 0xFFFF0000);
        } else if (localId == 2) {
            crafter.sendWindowProperty(container, variableId, fluidId);
            prevFluidId = fluidId;
        }
    }

    /**
     * Applies the three stored lanes to the receiver's tank as one whole state, so arrival order never
     * loses an amount or fills an empty tank to 1 mB, and a value already held causes no drain or fill.
     */
    @Override
    public void onChangeRecieved(int slot, int value) {
        if (slot == 0)
            receivedLow = value & 0xFFFF;
        else if (slot == 1)
            receivedHigh = value & 0xFFFF;
        else if (slot == 2)
            receivedFluid = value;
        else
            return;

        reconcileTank();
    }

    private void reconcileTank() {
        IFluidTankProperties[] props = tile.getTankProperties();
        if (props.length == 0)
            return;
        IFluidTankProperties info = props[0];
        FluidStack currentStack = info.getContents();

        Fluid targetFluid = findFluid(receivedFluid);
        int requestedAmount = (receivedHigh << 16) | receivedLow;
        if (receivedFluid != invalidFluid && targetFluid == null) {
            if (!warnedUnknownFluid) {
                warnedUnknownFluid = true;
                org.apache.logging.log4j.LogManager.getLogger("ModuleLiquidIndicator")
                        .warn("Window property named unknown fluid id {}; tank display left empty", receivedFluid);
            }
            targetFluid = null;
        }

        int targetAmount = targetFluid == null || requestedAmount <= 0
                ? 0 : Math.min(requestedAmount, info.getCapacity());

        if (targetAmount == 0) {
            if (currentStack != null && currentStack.amount > 0)
                drainMirror(currentStack.amount);
            return;
        }

        boolean sameFluid = currentStack != null && currentStack.getFluid() == targetFluid;
        if (!sameFluid) {
            if (currentStack != null && currentStack.amount > 0)
                drainMirror(info.getCapacity());
            fillMirror(new FluidStack(targetFluid, targetAmount));
        } else if (currentStack.amount < targetAmount) {
            fillMirror(new FluidStack(targetFluid, targetAmount - currentStack.amount));
        } else if (currentStack.amount > targetAmount) {
            drainMirror(currentStack.amount - targetAmount);
        }
    }

    private void drainMirror(int amount) {
        if (amount <= 0)
            return;
        if (tile2 != null)
            tile2.drainInternal(amount, true);
        else
            tile.drain(amount, true);
    }

    private void fillMirror(FluidStack stack) {
        if (stack == null || stack.amount <= 0)
            return;
        if (tile2 != null)
            tile2.fillInternal(stack, true);
        else
            tile.fill(stack, true);
    }

    @Override
    public boolean needsUpdate(int localId) {
        int amount = currentAmount();
        if (localId == 0) {
            return (amount & 0xFFFF) != (prevAmount & 0xFFFF);
        }
        if (localId == 1) {
            return ((amount >>> 16) & 0xFFFF) != ((prevAmount >>> 16) & 0xFFFF);
        }
        if (localId == 2) {
            return currentFluidId() != prevFluidId;
        }
        return false;
    }

    protected float getProgress() {
        IFluidTankProperties[] info = tile.getTankProperties();
        if (info.length == 0 || info[0].getCapacity() <= 0)
            return 0f;
        int fillAmount = info[0].getContents() == null ? 0 : info[0].getContents().amount;
        return Math.max(0f, Math.min(1f, fillAmount / (float) info[0].getCapacity()));
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY,
                                 FontRenderer font) {
        super.renderBackground(gui, x, y, mouseX, mouseY, font);

        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        gui.drawTexturedModalRect(x + offsetX, y + offsetY, 176, 58, 14, 54);

        IFluidTankProperties[] props = tile.getTankProperties();
        if (props.length == 0)
            return;
        IFluidTankProperties info = props[0];
        FluidStack contents = info.getContents();
        float percent = getProgress();
        if (contents != null && percent > 0f) {
            TextureMap map = Minecraft.getMinecraft().getTextureMapBlocks();
            TextureAtlasSprite sprite = map.getTextureExtry(contents.getFluid().getStill().toString());
            if (sprite == null)
                sprite = map.getMissingSprite();

            Minecraft.getMinecraft().renderEngine.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            int color = contents.getFluid().getColor(contents);
            GlStateManager.color(((color >>> 16) & 0xFF) / 255.0F, ((color >>> 8) & 0xFF) / 255.0F,
                    (color & 0xFF) / 255.0F, 1.0F);

            int ySize = 52;
            int xSize = 12;
            int height = (int) (percent * ySize);
            if (height > 0)
                gui.drawTexturedModalRect(x + offsetX + 1, y + offsetY + 1 + (ySize - height), sprite, xSize, height);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }
}
