package dev.stannismod.stellurgy.client.render;

import dev.stannismod.stellurgy.client.render.variable.VariableCompositionRenderBridge;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Draws the active variable composition detail sockets and connector struts of a hyperdrive
 * generator's coil build. The controller's own block model stays in the chunk model as the chassis;
 * when no valid active revision exists for this tile this renderer draws nothing and the real coil
 * blocks and controller model remain untouched.
 */
@SideOnly(Side.CLIENT)
public class RendererHyperdriveComposition extends TileEntitySpecialRenderer<TileEntity> {

    @Override
    public void render(TileEntity tile, double x, double y, double z, float partialTicks,
                       int destroyStage, float alpha) {
        VariableCompositionRenderBridge.renderBank(tile, x, y, z);
    }
}
