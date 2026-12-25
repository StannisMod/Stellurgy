package dev.stannismod.stellurgy.client.render.multiblocks;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.ModelResourceLoader;
import dev.stannismod.stellurgy.client.render.socket.SocketRenderContext;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.render.RenderHelper;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.List;

public class RendererPrecisionAssembler extends TileEntitySpecialRenderer {
    WavefrontObject model;
    private final SocketRenderContext socketContext;

    ResourceLocation texture = new ResourceLocation("stellurgy:textures/models/precisionassembler.png");

    public RendererPrecisionAssembler(SocketRenderContext socketContext) {
        model = ModelResourceLoader.load(new ResourceLocation("stellurgy:models/precisionassembler.obj"));
        this.socketContext = socketContext;
    }

    @Override
    public void render(TileEntity tile, double x,
                       double y, double z, float f, int damage, float a) {

        TileMultiblockMachine multiBlockTile = (TileMultiblockMachine) tile;

        if (!multiBlockTile.canRender())
            return;

        GL11.glPushMatrix();

        //Rotate and move the model into position
        GL11.glTranslated(x + .5f, y, z + .5f);
        EnumFacing front = RotatableBlock.getFront(tile.getWorld().getBlockState(tile.getPos()));
        GL11.glRotatef((front.getFrontOffsetX() == 1 ? 180 : 0) + front.getFrontOffsetZ() * 90f, 0, 1, 0);
        GL11.glTranslated(-.5f, 0, -.5f);

        if (multiBlockTile.isRunning()) {

            float progress = multiBlockTile.getProgress(0) / (float) multiBlockTile.getTotalProgress(0);
            float process, tray;
            tray = process = 3 * progress;


            List<ItemStack> outputList = multiBlockTile.getOutputs();
            if (outputList != null && !outputList.isEmpty()) {
                ItemStack stack = outputList.get(0);
                EntityItem entity = new EntityItem(tile.getWorld());

                entity.setItem(stack);
                entity.hoverStart = 0;

                GL11.glPushMatrix();
                GL11.glRotatef(90, 1, 0, 0);
                GL11.glTranslated(1, tray + .75, -1.2f);
                RenderHelper.renderItem(multiBlockTile, entity, Minecraft.getMinecraft().getRenderItem());
                GL11.glPopMatrix();
            }

            bindTexture(texture);
            socketContext.renderSockets(multiBlockTile, model);

            GL11.glTranslated(0, 0, tray);
            model.renderPart("Tray"); // 0-> 3
            GL11.glTranslated(0, 0, -tray);

            process *= 6;
            if (process > 2 && process < 4) {
                // 0 -> -.25
                if (process < 3) {
                    process -= 2;
                } else {
                    process = -process + 4;
                }
                GL11.glTranslatef(0, -.25f * process, 0); // 0 -> -.25
                model.renderPart("ProcessA");
                GL11.glTranslatef(0, .25f * process, 0);
            } else
                model.renderPart("ProcessA");


            process -= 6;
            if (process > 2 && process < 4) {
                // 0 -> -.25
                if (process < 3) {
                    process -= 2;
                } else {
                    process = -process + 4;
                }
                GL11.glTranslatef(0, -.25f * process, 0); // 0 -> -.25
                model.renderPart("ProcessB");
                GL11.glTranslatef(0, .25f * process, 0);
            } else
                model.renderPart("ProcessB");

            process -= 6;
            if (process > 1 && process < 3) {
                if (process < 2) {
                    process -= 1;

                } else {
                    process = -process + 3;

                }
                GL11.glTranslated(1.55, 1.47, 0);
                GL11.glRotatef(90 * process, 0, 0, 1);
                GL11.glTranslated(-1.55, -1.47, 0);
                model.renderPart("ProcessC");
            } else
                model.renderPart("ProcessC");


        } else {
            bindTexture(texture);
            socketContext.renderSockets(multiBlockTile, model);
            model.renderOnly("Tray", "ProcessA", "ProcessB", "ProcessC");
        }


        GL11.glPopMatrix();

    }

}
