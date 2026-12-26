package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.libvulpes.block.multiblock.BlockMultiblockMachine;
import dev.stannismod.stellurgy.ship.driver.ShipControlStations;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import dev.stannismod.stellurgy.util.StorageChunk;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/** Physical autonomous control station; destruction is not relocation. */
public class BlockShipAiCore extends BlockMultiblockMachine {
    public BlockShipAiCore(int guiId) {
        super(TileShipAiCore.class, guiId);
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
    public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, pos, state, placer, stack);
        ShipControlStations.placed(world, pos, placer);
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        if (!world.isRemote && !StorageChunk.isRelocationInProgress(world)) {
            TileEntity tile = world.getTileEntity(pos);
            if (tile instanceof TileShipAiCore) {
                TileShipAiCore core = (TileShipAiCore) tile;
                TileAdvancedFlightComputer computer = core.computer();
                if (computer != null) {
                    boolean controlled = core.isOperational();
                    computer.controlStations().remove(pos);
                    if (controlled) computer.onControlStationLost();
                }
            }
        }
        super.breakBlock(world, pos, state);
    }
}
