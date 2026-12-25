package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.inventory.modules.ModuleRecipeStatus;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Records what ModuleRecipeStatus actually draws through FontRenderer.drawString, the client readout
 * flag and the two display slot stacks on each distinct state or cursor move. Each string's position is
 * transformed by the live modelview and projection matrices into scaled screen coordinates, so a string
 * drawn off screen (for example by adding guiOffsetX on top of the matrix translation) is recorded where
 * it really lands, not where its local arguments claim. Forwards every drawString call unchanged.
 */
@Mixin(ModuleRecipeStatus.class)
public abstract class MixinRecipeStatusRender {

    @Unique private List<int[]> stellurgyTest$drawnPos;
    @Unique private List<String> stellurgyTest$drawnText;
    @Unique private String stellurgyTest$lastGuiKey = "";

    @Inject(method = "renderForeground(IIIIFLnet/minecraft/client/gui/inventory/GuiContainer;Lnet/minecraft/client/gui/FontRenderer;)V",
            at = @At("HEAD"), require = 1)
    private void stellurgyTest$foregroundHead(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float zLevel,
                                              GuiContainer gui, FontRenderer font, CallbackInfo ci) {
        TestTrace.instrumentHere("recipe_status_render");
        stellurgyTest$drawnPos = new ArrayList<>();
        stellurgyTest$drawnText = new ArrayList<>();
    }

    @Redirect(method = "renderForeground(IIIIFLnet/minecraft/client/gui/inventory/GuiContainer;Lnet/minecraft/client/gui/FontRenderer;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I"),
            require = 1)
    private int stellurgyTest$recordDrawString(FontRenderer font, String text, int x, int y, int color) {
        if (stellurgyTest$drawnPos == null || stellurgyTest$drawnText == null) {
            stellurgyTest$drawnPos = new ArrayList<>();
            stellurgyTest$drawnText = new ArrayList<>();
        }
        stellurgyTest$drawnPos.add(stellurgyTest$screenPoint(x, y));
        stellurgyTest$drawnText.add(text);
        return font.drawString(text, x, y, color);
    }

    @Unique
    private int[] stellurgyTest$screenPoint(int x, int y) {
        FloatBuffer mv = BufferUtils.createFloatBuffer(16);
        FloatBuffer pr = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mv);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, pr);
        float vx = mv.get(0) * x + mv.get(4) * y + mv.get(12);
        float vy = mv.get(1) * x + mv.get(5) * y + mv.get(13);
        float vz = mv.get(2) * x + mv.get(6) * y + mv.get(14);
        float vw = mv.get(3) * x + mv.get(7) * y + mv.get(15);
        float cx = pr.get(0) * vx + pr.get(4) * vy + pr.get(8) * vz + pr.get(12) * vw;
        float cy = pr.get(1) * vx + pr.get(5) * vy + pr.get(9) * vz + pr.get(13) * vw;
        float cw = pr.get(3) * vx + pr.get(7) * vy + pr.get(11) * vz + pr.get(15) * vw;
        if (cw == 0.0F) {
            return new int[]{x, y};
        }
        ScaledResolution sr = new ScaledResolution(Minecraft.getMinecraft());
        int screenX = Math.round(((cx / cw) + 1.0F) * 0.5F * sr.getScaledWidth());
        int screenY = Math.round((1.0F - (cy / cw)) * 0.5F * sr.getScaledHeight());
        return new int[]{screenX, screenY};
    }

    @Inject(method = "renderForeground(IIIIFLnet/minecraft/client/gui/inventory/GuiContainer;Lnet/minecraft/client/gui/FontRenderer;)V",
            at = @At("RETURN"), require = 1)
    private void stellurgyTest$foregroundReturn(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float zLevel,
                                                GuiContainer gui, FontRenderer font, CallbackInfo ci) {
        stellurgyTest$publish(guiOffsetX, guiOffsetY, mouseX, mouseY, font);
    }

    @Unique
    private void stellurgyTest$publish(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, FontRenderer font) {
        ModuleRecipeStatus self = (ModuleRecipeStatus) (Object) this;
        TileMultiblockMachine tile = ((ModuleRecipeStatusTileAccess) (Object) this).stellurgyTest$tile();
        List<Slot> slots = ((ModuleBaseSlotsAccess) (Object) this).stellurgyTest$slotList();

        NBTTagCompound readout = tile.recipeReadoutTag();
        boolean active = readout.getBoolean("active");
        BlockPos pos = tile.getPos();
        int panelLeft = guiOffsetX + self.offsetX;
        int panelTop = guiOffsetY + self.offsetY;
        int panelRight = panelLeft + self.getSizeX() - 1;
        int panelBottom = panelTop + self.getSizeY();

        String mBText = "";
        int mBTextX = 0;
        int mBTextRight = 0;
        int mBTextTop = 0;
        int detailCount = 0;
        int arrowCount = 0;
        int arrowX = 0;
        int arrowY = 0;
        int minTextLeft = Integer.MAX_VALUE;
        int maxTextRight = Integer.MIN_VALUE;
        int minTextTop = Integer.MAX_VALUE;
        int maxTextBottom = Integer.MIN_VALUE;
        if (stellurgyTest$drawnPos != null && stellurgyTest$drawnText != null) {
            for (int i = 0; i < stellurgyTest$drawnPos.size(); i++) {
                String text = stellurgyTest$drawnText.get(i);
                int[] pt = stellurgyTest$drawnPos.get(i);
                int sx = pt[0], sy = pt[1];
                int right = sx + font.getStringWidth(text);
                int bottom = sy + font.FONT_HEIGHT;
                if (!">".equals(text) && sy >= panelBottom) {
                    mBText = text;
                    mBTextX = sx;
                    mBTextRight = right;
                    mBTextTop = sy;
                } else {
                    if (sx < minTextLeft) minTextLeft = sx;
                    if (right > maxTextRight) maxTextRight = right;
                    if (sy < minTextTop) minTextTop = sy;
                    if (bottom > maxTextBottom) maxTextBottom = bottom;
                    if (">".equals(text)) {
                        arrowCount++;
                        arrowX = sx;
                        arrowY = sy;
                    } else {
                        detailCount++;
                    }
                }
            }
        }
        if (minTextLeft == Integer.MAX_VALUE) {
            minTextLeft = 0;
            minTextTop = 0;
            maxTextRight = 0;
            maxTextBottom = 0;
        }

        ItemStack in = slots != null && slots.size() > 0 && slots.get(0) != null
                ? slots.get(0).getStack() : ItemStack.EMPTY;
        ItemStack out = slots != null && slots.size() > 1 && slots.get(1) != null
                ? slots.get(1).getStack() : ItemStack.EMPTY;
        if (in == null) {
            in = ItemStack.EMPTY;
        }
        if (out == null) {
            out = ItemStack.EMPTY;
        }
        String inputItem = in.isEmpty() || in.getItem().getRegistryName() == null
                ? "" : in.getItem().getRegistryName().toString();
        String outputItem = out.isEmpty() || out.getItem().getRegistryName() == null
                ? "" : out.getItem().getRegistryName().toString();
        int inputMeta = in.isEmpty() ? -1 : in.getMetadata();
        int inputCount = in.isEmpty() ? 0 : in.getCount();
        int outputMeta = out.isEmpty() ? -1 : out.getMetadata();
        int outputCount = out.isEmpty() ? 0 : out.getCount();
        int slotsSeen = slots == null ? 0 : slots.size();
        int fontHeight = font.FONT_HEIGHT;

        String key = pos + "|" + active + "|" + inputItem + "|" + inputMeta + "|" + inputCount
                + "|" + outputItem + "|" + outputMeta + "|" + outputCount + "|" + detailCount
                + "|" + mBText + "|" + mBTextX + "|" + mBTextRight + "|" + mBTextTop
                + "|" + minTextLeft + "|" + maxTextRight + "|" + minTextTop + "|" + maxTextBottom
                + "|" + arrowCount + "|" + arrowX + "|" + arrowY
                + "|" + panelLeft + "|" + panelTop + "|" + panelRight + "|" + panelBottom
                + "|" + guiOffsetX + "|" + guiOffsetY + "|" + mouseX + "|" + mouseY;
        if (key.equals(stellurgyTest$lastGuiKey)) {
            return;
        }
        stellurgyTest$lastGuiKey = key;

        TestTrace.recordHere("machine_recipe_gui", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"active\":" + active
                + ",\"inputItem\":\"" + inputItem + "\",\"inputMeta\":" + inputMeta + ",\"inputCount\":" + inputCount
                + ",\"outputItem\":\"" + outputItem + "\",\"outputMeta\":" + outputMeta + ",\"outputCount\":" + outputCount
                + ",\"detailLineCount\":" + detailCount + ",\"mBText\":\"" + mBText + "\",\"mBTextX\":" + mBTextX
                + ",\"mBTextRight\":" + mBTextRight + ",\"mBTextTop\":" + mBTextTop
                + ",\"minTextLeft\":" + minTextLeft + ",\"maxTextRight\":" + maxTextRight
                + ",\"minTextTop\":" + minTextTop + ",\"maxTextBottom\":" + maxTextBottom
                + ",\"arrowCount\":" + arrowCount + ",\"arrowX\":" + arrowX + ",\"arrowY\":" + arrowY
                + ",\"panelLeft\":" + panelLeft + ",\"panelTop\":" + panelTop
                + ",\"panelRight\":" + panelRight + ",\"panelBottom\":" + panelBottom
                + ",\"fontHeight\":" + fontHeight
                + ",\"guiLeft\":" + guiOffsetX + ",\"guiTop\":" + guiOffsetY
                + ",\"slotsSeen\":" + slotsSeen + ",\"mouseX\":" + mouseX + ",\"mouseY\":" + mouseY);
    }
}
