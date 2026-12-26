package dev.stannismod.stellurgy.client.render;

import dev.stannismod.stellurgy.client.render.variable.VariableCompositionRenderBridge;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Draws the active variable composition detail sockets of a jump capacitor's cell/heat-sink build.
 * The controller's own block model stays in the chunk model as the chassis; when no valid active
 * revision exists for this tile this renderer draws nothing and the real member cubes remain drawn.
 */
@SideOnly(Side.CLIENT)
public class RendererJumpCapacitorComposition extends TileEntitySpecialRenderer<TileEntity> {

    @Override
    public void render(TileEntity tile, double x, double y, double z, float partialTicks,
                       int destroyStage, float alpha) {
        VariableCompositionRenderBridge.renderBank(tile, x, y, z);
    }
}
