package dev.stannismod.stellurgy.client.render.variable;

import dev.stannismod.stellurgy.tile.weapon.TileTurret;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * Render-thread entry points for TESRs drawing active variable compositions. Returns true only when
 * a whole active valid revision was drawn for that controller; returns false with no GL state left
 * changed so the caller's own fallback path draws unchanged.
 */
public final class VariableCompositionRenderBridge {

    private VariableCompositionRenderBridge() {
    }

    public static boolean renderTurret(TileTurret turret, double x, double y, double z) {
        if (turret == null) {
            return false;
        }
        World world = turret.getWorld();
        if (world == null || !world.isRemote) {
            return false;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.existingPart(world);
        if (part == null) {
            return false;
        }
        return part.drawTurret(turret, x, y, z);
    }

    public static boolean renderBank(TileEntity tile, double x, double y, double z) {
        if (tile == null || tile.getWorld() == null || !tile.getWorld().isRemote) {
            return false;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.existingPart(tile.getWorld());
        if (part == null) {
            return false;
        }
        return part.drawBank(tile, x, y, z);
    }
}
