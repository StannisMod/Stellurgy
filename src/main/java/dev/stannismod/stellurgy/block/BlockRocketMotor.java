package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.api.IRocketEngine;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.propulsion.EngineDesign;
import dev.stannismod.stellurgy.client.TooltipInjector;
import dev.stannismod.stellurgy.libvulpes.block.BlockFullyRotatable;
import dev.stannismod.stellurgy.tile.TileBrokenPart;
import dev.stannismod.stellurgy.util.IBrokenPartBlock;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.NonNullList;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

public class BlockRocketMotor extends BlockFullyRotatable
        implements IRocketEngine, IBrokenPartBlock, dev.stannismod.stellurgy.api.IShipActuatorBlock {

    @Override
    public void addActuators(World world, BlockPos pos, IBlockState state,
                             List<dev.stannismod.stellurgy.ship.control.Actuator> out) {
        ChemicalMotorActuators.add(world, pos, state, getEngineDesign(world, pos), propellantRole(), out);
    }

    /** The tank role this motor feeds from. */
    protected FuelRegistry.FuelType propellantRole() {
        return FuelRegistry.FuelType.LIQUID_MONOPROPELLANT;
    }

    @Override
    public boolean isWorking(World world, BlockPos pos, IBlockState state) {
        return ChemicalMotorActuators.working(world, pos);
    }

    public BlockRocketMotor(Material mat) {
        super(mat);
        this.setDefaultState(this.getDefaultState().withProperty(FACING, EnumFacing.DOWN));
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

    public IBlockState getActualState(@Nonnull IBlockState state, IBlockAccess world, BlockPos pos) {
        if (world.getBlockState(pos.add(0, 1, 0)).getBlock() instanceof BlockFuelTank) {
            return state.withProperty(FACING, EnumFacing.DOWN);
        }
        if (world.getBlockState(pos.add(0, -1, 0)).getBlock() instanceof BlockFuelTank) {
            return state.withProperty(FACING, EnumFacing.UP);
        }
        if (world.getBlockState(pos.add(1, 0, 0)).getBlock() instanceof BlockFuelTank) {
            return state.withProperty(FACING, EnumFacing.EAST);
        }
        if (world.getBlockState(pos.add(-1, 0, 0)).getBlock() instanceof BlockFuelTank) {
            return state.withProperty(FACING, EnumFacing.WEST);
        }
        if (world.getBlockState(pos.add(0, 0, 1)).getBlock() instanceof BlockFuelTank) {
            return state.withProperty(FACING, EnumFacing.SOUTH);
        }
        if (world.getBlockState(pos.add(0, 0, -1)).getBlock() instanceof BlockFuelTank) {
            return state.withProperty(FACING, EnumFacing.NORTH);
        }
        return super.getActualState(state, world, pos);
    }

    /**
     * Effectively final, process lifetime: built once at class initialisation; an {@link EngineDesign} is immutable. 490 500 N rated (a hundred ordinary blocks at
     * one gee, C10 STAT-6). A catalytic monopropellant's exhaust velocity is set by the decomposition
     * chemistry, not by chamber pressure, so it reaches its row's figure whole. Its bell is a
     * sea-level booster's: Merlin 1D, 845 kN at sea level against 914 kN in vacuum.
     */
    private static final EngineDesign DESIGN = EngineDesign.chemical(490_500, 1.0, 845.0 / 914.0);

    @Override
    public EngineDesign getEngineDesign(World world, BlockPos pos) {
        return DESIGN;
    }

    @Override
    public boolean isOpaqueCube(@Nonnull IBlockState state) {
        return false;
    }

    @Override
    public boolean isBlockNormalCube(@Nonnull final IBlockState state) {
        return false;
    }

    @Override
    public EnumBlockRenderType getRenderType(final IBlockState state) {
        return EnumBlockRenderType.INVISIBLE;
    }

    @Override
    public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, @Nonnull ItemStack stack) {
        world.setBlockState(pos, state.withProperty(FACING, EnumFacing.DOWN));

        TileEntity te = world.getTileEntity(pos);
        ((TileBrokenPart) te).setStage(stack.getItemDamage());
    }

//    @Override
//    public boolean onBlockActivated(final World worldIn, final BlockPos pos, final IBlockState state, final EntityPlayer playerIn, final EnumHand hand, final EnumFacing facing, final float hitX, final float hitY, final float hitZ) {
//        if (!worldIn.isRemote) {
//            TileEntity te = worldIn.getTileEntity(pos);
//            ((TileBrokenPart) te).transition();
//        }
//        return super.onBlockActivated(worldIn, pos, state, playerIn, hand, facing, hitX, hitY, hitZ);
//    }

    @Override
    public void harvestBlock(final World world, final EntityPlayer player, final BlockPos pos, final IBlockState state, @Nullable final TileEntity te, final ItemStack stack) {
        if (!world.isRemote && !player.isCreative()) {
            TileBrokenPart tile = (TileBrokenPart) te;

            ItemStack drop = getDropItem(state, world, tile);

            world.spawnEntity(new EntityItem(world, pos.getX(), pos.getY(), pos.getZ(), drop));
        }

        super.harvestBlock(world, player, pos, state, te, stack);
    }

    public IBlockState getStateFromMeta(int meta) {
        if (meta > 5) {
            return this.getDefaultState();
        }
        return super.getStateFromMeta(meta);
    }

    @Override
    public void getDrops(final NonNullList<ItemStack> drops, final IBlockAccess world, final BlockPos pos, final IBlockState state, final int fortune) {
        // no drops here
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Nullable
    @Override
    public TileEntity createTileEntity(final World worldIn, final IBlockState state) {
        return new TileBrokenPart(10, 2 * (float) StellurgyConfiguration.getCurrentConfig().increaseWearIntensityProb);
    }

    @Override
    public ItemStack getDropItem(final IBlockState state, final World world, final @Nullable TileBrokenPart te) {
        ItemStack drop = new ItemStack(this.getItemDropped(state, world.rand, 0));
        if (te != null) {
            drop.setItemDamage(te.getStage());
        }
        return drop;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, ITooltipFlag flag) {
        int insertAt = TooltipInjector.computeInsertIndex(tooltip, flag.isAdvanced());
        TooltipInjector.renderShiftAlt(stack, tooltip, "tooltip.stellurgy.monopropmotor", insertAt);
    }
}
