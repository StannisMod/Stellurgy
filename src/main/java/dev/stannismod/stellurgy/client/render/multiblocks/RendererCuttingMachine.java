package dev.stannismod.stellurgy.client.render.multiblocks;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.ModelResourceLoader;
import dev.stannismod.stellurgy.client.render.socket.SocketRenderContext;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.render.RenderHelper;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.List;

public class RendererCuttingMachine extends TileEntitySpecialRenderer {

    /** Effectively final, process lifetime: built once at class initialisation. */
    public final static ResourceLocation texture = new ResourceLocation("stellurgy:textures/models/cuttingMachine.png");
    private WavefrontObject model;
    private final SocketRenderContext socketContext;

    public RendererCuttingMachine(SocketRenderContext socketContext) {
        model = ModelResourceLoader.load(new ResourceLocation("stellurgy:models/cuttingMachine.obj"));
        this.socketContext = socketContext;
    }

    @Override
    public void render(TileEntity tile, double x, double y, double z,
                       float partialTicks, int destroyStage, float a) {
        TileMultiblockMachine multiBlockTile = (TileMultiblockMachine) tile;

        if (!multiBlockTile.canRender())
            return;

        GL11.glPushMatrix();

        //Rotate and move the model into position
        GL11.glTranslated(x + .5f, y, z + 0.5f);
        EnumFacing front = RotatableBlock.getFront(tile.getWorld().getBlockState(tile.getPos()));
        GL11.glRotatef((front.getFrontOffsetX() == 1 ? 180 : 0) + front.getFrontOffsetZ() * 90f, 0, 1, 0);
        GL11.glTranslated(-.5f, 0, -1.5f);

        if (multiBlockTile.isRunning()) {

            float progress = multiBlockTile.getTotalProgress(0) > 0
                    ? multiBlockTile.getProgress(0) / (float) multiBlockTile.getTotalProgress(0) : 0f;
            float tray;
            tray = 2.2f * progress;


            // The saw bed's upward face is at model y = 0.93; Rx(90) maps local -z onto model y, so -0.95 rests on it.
            ItemStack workpiece = ItemStack.EMPTY;
            List<ItemStack> workpieceList = progress < 0.65 ? multiBlockTile.getInputs() : multiBlockTile.getOutputs();
            if (workpieceList != null) {
                for (ItemStack stack : workpieceList) {
                    if (stack != null && !stack.isEmpty()) {
                        workpiece = stack;
                        break;
                    }
                }
            }
            if (!workpiece.isEmpty()) {
                GL11.glPushMatrix();
                GL11.glRotatef(90, 1, 0, 0);
                GL11.glTranslated(1f, tray + .45, -0.95);
                RenderHelper.renderItem(multiBlockTile, workpiece, Minecraft.getMinecraft().getRenderItem());
                GL11.glPopMatrix();
            }

            bindTexture(texture);
            socketContext.renderSockets(multiBlockTile, model);

            GL11.glPushMatrix();

            GL11.glTranslatef(1f, 1f, 1.5f);

            GL11.glRotatef(-6 * multiBlockTile.getProgress(0) % 360, 1, 0, 0);
            GL11.glTranslatef(-1f, -1f, -1.5f);
            model.renderPart("Saw");
            GL11.glPopMatrix();

        } else {
            bindTexture(texture);
            socketContext.renderSockets(multiBlockTile, model);
            model.renderPart("Saw");
        }
        GL11.glPopMatrix();
    }

}
