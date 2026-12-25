package dev.stannismod.stellurgy.client.render.multiblocks;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.ModelResourceLoader;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

public class RenderTerraformerAtm extends TileEntitySpecialRenderer {

    WavefrontObject model;

    ResourceLocation texture = new ResourceLocation("stellurgy:textures/models/terraformeratm.png");

    public RenderTerraformerAtm() {
        model = ModelResourceLoader.load(new ResourceLocation("stellurgy:models/terraformerAtm.obj"));
    }

    @Override
    public boolean isGlobalRenderer(TileEntity te) {
        return true;
    }
    @Override
    public void render(TileEntity tile, double x,
                       double y, double z, float f, int damage, float a) {
        TileMultiBlock multiBlockTile = (TileMultiBlock) tile;

        if (!multiBlockTile.canRender())
            return;

        GL11.glPushMatrix();

        //Initial setup

        //Rotate and move the model into position
        GL11.glTranslated(x + 0.5, y, z + 0.5);
        EnumFacing front = RotatableBlock.getFront(tile.getWorld().getBlockState(tile.getPos())); //tile.getWorldObj().getBlockMetadata(tile.xCoord, tile.yCoord, tile.zCoord));
        GL11.glRotatef((front.getFrontOffsetX() == 1 ? 180 : 0) + front.getFrontOffsetZ() * 90f, 0, 1, 0);
        GL11.glTranslated(1f, 0, 0f);
        bindTexture(texture);
        model.renderOnly("Fan");
        model.renderOnly("Body");
        model.renderOnly("DarkBody");
        model.renderOnly("Floor");

        //Baked a light map, make tubes smooth
        GlStateManager.disableLighting();
        model.renderOnly("Tubes");

        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 196, 196);
        model.renderOnly("BlueRing");
        GlStateManager.enableLighting();

        GL11.glPopMatrix();
    }
}
