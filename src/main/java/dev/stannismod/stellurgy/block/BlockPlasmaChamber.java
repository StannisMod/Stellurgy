package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.tile.heat.TilePlasmaChamber;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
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

    public BlockPlasmaChamber() {
        super();
        setLightOpacity(0);
    }

    @Override
    public boolean isOpaqueCube(IBlockState state) {
        return false;
    }

    @Override
    public boolean isFullCube(IBlockState state) {
        return false;
    }

    @Override
    public boolean doesSideBlockRendering(IBlockState state, IBlockAccess worldIn, BlockPos pos, EnumFacing face) {
        return false;
    }

    @Override
    public boolean getUseNeighborBrightness(IBlockState state) {
        return true;
    }

    @Override
    public BlockFaceShape getBlockFaceShape(IBlockAccess worldIn, IBlockState state, BlockPos pos, EnumFacing face) {
        return BlockFaceShape.UNDEFINED;
    }


    @Override
    public TileEntity createTileEntity(@Nullable World world, @Nullable IBlockState state) {
        return new TilePlasmaChamber();
    }
}
