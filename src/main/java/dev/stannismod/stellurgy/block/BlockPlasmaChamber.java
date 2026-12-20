package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.tile.heat.TilePlasmaChamber;
import net.minecraft.block.state.IBlockState;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import javax.annotation.Nullable;

/**
 * One block of a plasma chamber's wall: the plasma-facing structure the containment field shields
 * and, once the field is gone, the structure the radiation cooks. It is a coolant-loop member like
 * a pipe — thermal mass and a transport limit, nothing you do to one block — so a loop that
 * reaches the wall anywhere holds the whole wall's temperature, and the melting rung reaches the
 * wall through the loop it is already a member of.
 */
public class BlockPlasmaChamber extends BlockHeatLoop {

    @Override
    public TileEntity createTileEntity(@Nullable World world, @Nullable IBlockState state) {
        return new TilePlasmaChamber();
    }
}
