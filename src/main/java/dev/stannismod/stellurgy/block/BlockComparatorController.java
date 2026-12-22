package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.libvulpes.block.BlockTile;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * The differential comparator's controller block: the front of the instrument faces its
 * reference arm along {@code FACING}. A right-click inserts a held measurement carrier into the
 * carrier slot, or takes the slotted carrier back out (sneak-click or empty hand). There is no
 * GUI on this block — its live readout is carried by its tile state and the carrier's tooltip.
 */
public class BlockComparatorController extends BlockTile {

    public BlockComparatorController() {
        super(TileComparatorController.class, 0);
        this.setDefaultState(this.blockState.getBaseState()
                .withProperty(FACING, EnumFacing.NORTH).withProperty(STATE, false));
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.getHorizontal(meta & 3))
                .withProperty(STATE, (meta & 8) != 0);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex() | (state.getValue(STATE) ? 8 : 0);
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state,
                                    EntityPlayer player, EnumHand hand, EnumFacing facing,
                                    float hitX, float hitY, float hitZ) {
        if (world.isRemote) {
            return true;
        }
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof TileComparatorController)) {
            return false;
        }
        ItemStack held = player.getHeldItem(hand);
        return ((TileComparatorController) tile).handlePlayerUse(player, hand, held);
    }
}
