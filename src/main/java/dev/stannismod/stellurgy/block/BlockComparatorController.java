package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.libvulpes.block.BlockTile;
import dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler;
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
 * reference arm along {@code FACING}. Right-clicks dock and retrieve the measurement carrier,
 * cycle the recording mode on an empty dock with an empty sneaking hand, switch power on an
 * empty dock with a non-carrier item in hand, send a local status readout to the player's
 * chat, and open the read-only console screen on the pure-read clicks (see
 * {@code TileComparatorController#handlePlayerUse}).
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
        TileComparatorController controller = (TileComparatorController) tile;
        boolean handled = controller.handlePlayerUse(player, hand, held);
        if (controller.consumeScreenRequest()) {
            player.openGui(Constants.modId, GuiHandler.guiId.MODULARNOINV.ordinal(), world,
                    pos.getX(), pos.getY(), pos.getZ());
        }
        return handled;
    }
}
