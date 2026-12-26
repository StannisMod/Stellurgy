package dev.stannismod.stellurgy.damage.repair;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

import dev.stannismod.stellurgy.api.damage.IRepairBayPart;

/**
 * A repair bay frame: placed against a bay controller, or against another frame that is, it makes
 * that bay bigger. It holds nothing and is asked nothing; the controller counts it.
 */
public class BlockRepairBayPart extends Block implements IRepairBayPart {

    public BlockRepairBayPart() {
        super(Material.IRON);
        setHardness(3.0F);
        setResistance(10.0F);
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
}
