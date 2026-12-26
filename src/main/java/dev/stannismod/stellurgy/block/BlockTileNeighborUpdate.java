package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.libvulpes.block.BlockTileComparatorOverride;
import dev.stannismod.stellurgy.libvulpes.util.IAdjBlockUpdate;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

public class BlockTileNeighborUpdate extends BlockTileComparatorOverride {

    /**
     * @param tileClass must extend IAdjBlockUpdate
     */
    public BlockTileNeighborUpdate(Class<? extends TileEntity> tileClass, int guiId) {
        super(tileClass, guiId);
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

    // redstone power uses neighbor change to update redstone power
    @Override
    public void neighborChanged(net.minecraft.block.state.IBlockState state,
                                net.minecraft.world.World world,
                                net.minecraft.util.math.BlockPos pos,
                                net.minecraft.block.Block blockIn,
                                net.minecraft.util.math.BlockPos fromPos) {
        super.neighborChanged(state, world, pos, blockIn, fromPos);
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof dev.stannismod.stellurgy.libvulpes.util.IAdjBlockUpdate) {
            ((dev.stannismod.stellurgy.libvulpes.util.IAdjBlockUpdate) te).onAdjacentBlockUpdated();
        }
    }


    @Override
    public void onNeighborChange(IBlockAccess world, BlockPos pos, BlockPos neighbor) {
        super.onNeighborChange(world, pos, neighbor);
        TileEntity tile = world.getTileEntity(pos);

        if (tile instanceof IAdjBlockUpdate)
            ((IAdjBlockUpdate) tile).onAdjacentBlockUpdated();
    }

}
