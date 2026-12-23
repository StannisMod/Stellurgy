package dev.stannismod.stellurgy.client.render.multiblocks;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.ModelResourceLoader;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.render.RenderHelper;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.List;

public class RendererRollingMachine extends TileEntitySpecialRenderer {
    WavefrontObject model;

    ResourceLocation texture = new ResourceLocation("stellurgy:textures/models/rollingMachine.png");

    public RendererRollingMachine() {
        model = ModelResourceLoader.load(new ResourceLocation("stellurgy:models/rollingMachine.obj"));
        model.renderOnly("Hull");
    }

    @Override
    public void render(TileEntity tile, double x,
                       double y, double z, float f, int damage, float a) {
        TileMultiblockMachine multiBlockTile = (TileMultiblockMachine) tile;

        if (!multiBlockTile.canRender())
            return;

        GL11.glPushMatrix();
        //Rotate and move the model into position
        GL11.glTranslated(x + .5f, y, z + 0.5f);
        EnumFacing front = RotatableBlock.getFront(tile.getWorld().getBlockState(tile.getPos())); //tile.getWorldObj().getBlockMetadata(tile.xCoord, tile.yCoord, tile.zCoord));
        GL11.glRotatef((front.getFrontOffsetX() == 1 ? 180 : 0) + front.getFrontOffsetZ() * 90f, 0, 1, 0);
        GL11.glTranslated(-.5f, 0f, -1.5f);


        if (multiBlockTile.isRunning()) {
            float progress = multiBlockTile.getTotalProgress(0) > 0
                    ? multiBlockTile.getProgress(0) / (float) multiBlockTile.getTotalProgress(0) : 0f;

            bindTexture(texture);
            model.renderOnly("Hull");

            GL11.glPushMatrix();
            GL11.glTranslatef(1.375f, 0.6875f, 0);
            GL11.glRotatef(-progress * 720, 0, 0, 1);
            model.renderOnly("Roller_1");
            GL11.glPopMatrix();

            GL11.glPushMatrix();
            GL11.glTranslatef(1.9375f, 0.6875f, 0f);
            GL11.glRotatef(-progress * 720, 0, 0, 1);
            model.renderOnly("Roller_2");
            GL11.glPopMatrix();

            GL11.glPushMatrix();
            GL11.glTranslatef(1.625f + 0.03125f, 1.125f, 0f);
            GL11.glRotatef(progress * 720, 0, 0, 1);
            model.renderOnly("Roller_2");
            GL11.glPopMatrix();

            // The feed/outfeed tables top out at model y = 0.90 and the lower rollers at y = 0.9315;
            // a flat sheet at y = 0.935 rests on both and spans x ~[0.26, 3.06] across the nip and z [2.75, 4.25]
            // inside the roller bay (between the end frames), so it is visible instead of buried inside rollers.
            ItemStack workpiece = ItemStack.EMPTY;
            if (progress < 0.65F) {
                List<ItemStack> inputs = multiBlockTile.getInputs();
                if (inputs != null) {
                    for (ItemStack stack : inputs) {
                        if (stack != null && !stack.isEmpty()) {
                            workpiece = stack;
                            break;
                        }
                    }
                }
            } else {
                List<ItemStack> outputs = multiBlockTile.getOutputs();
                if (outputs != null) {
                    for (ItemStack stack : outputs) {
                        if (stack != null && !stack.isEmpty()) {
                            workpiece = stack;
                            break;
                        }
                    }
                }
            }
            if (!workpiece.isEmpty()) {
                GlStateManager.pushMatrix();
                GlStateManager.translate(1.65625D, 0.935D, 3.5D);
                GlStateManager.rotate(90.0F, 1.0F, 0.0F, 0.0F);
                GlStateManager.scale(5.6F, 3.0F, 1.0F);
                RenderHelper.renderItem(multiBlockTile, workpiece, Minecraft.getMinecraft().getRenderItem());
                GlStateManager.popMatrix();
                GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            }

        } else {
            bindTexture(texture);
            model.renderOnly("Hull");

            GL11.glPushMatrix();
            GL11.glTranslatef(1.375f, 0.6875f, 0);
            model.renderOnly("Roller_1");
            GL11.glPopMatrix();

            GL11.glPushMatrix();
            GL11.glTranslatef(1.9375f, 0.6875f, 0f);
            model.renderOnly("Roller_2");
            GL11.glPopMatrix();

            GL11.glPushMatrix();
            GL11.glTranslatef(1.625f + 0.03125f, 1.125f, 0f);
            model.renderOnly("Roller_2");
            GL11.glPopMatrix();

        }
        GL11.glPopMatrix();
    }
}
