package dev.stannismod.stellurgy.affs.block;

import dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem;
import dev.stannismod.stellurgy.affs.item.ItemBlockContainmentUnit;
import dev.stannismod.stellurgy.affs.te.TileEntityContainmentUnit;
import net.minecraft.block.Block;
import net.minecraft.block.ITileEntityProvider;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.block.properties.PropertyInteger;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.EnumHand;
import net.minecraft.util.NonNullList;
import net.minecraft.world.World;

import javax.annotation.Nullable;

/**
 * The energy-containment unit: emitters, generator and accumulator of the shield line folded into
 * one machine, sitting IN the wall of the chamber it contains (C32). A component, not a station —
 * it never joins a shield network, runs no cables and reads no access code. Its wall is priced by
 * construction estimate at assembly and on structural change; at runtime it is a store, a draw and
 * three gauges.
 */
public class BlockContainmentUnit extends Block implements ITileEntityProvider, IHasItemBlock {

    public static final int TIER_COUNT = 4;
    /** Effectively final, process lifetime: built once at class initialisation. */
    public static final PropertyInteger TIER = PropertyInteger.create("tier", 0, TIER_COUNT - 1);

    public BlockContainmentUnit(final String name, final Material material) {
        super(material);
        this.setUnlocalizedName(name);
        this.setRegistryName(AdvancedForceFieldSystem.MODID, name);
        this.setCreativeTab(dev.stannismod.stellurgy.Stellurgy.instance.affs.tabAffs);
        this.setHardness(3.0F);
        this.setResistance(6.0F);
        this.setSoundType(SoundType.METAL);
        this.setDefaultState(this.blockState.getBaseState().withProperty(TIER, 0));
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
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Nullable
    @Override
    public TileEntity createNewTileEntity(World worldIn, int meta) {
        return new TileEntityContainmentUnit();
    }

    @Override
    public boolean onBlockActivated(World worldIn, BlockPos pos, IBlockState state, EntityPlayer playerIn,
                                     EnumHand hand, EnumFacing facing, float hitX, float hitY, float hitZ) {
        if (!worldIn.isRemote) {
            AdvancedForceFieldSystem.openAffsGui(playerIn, AdvancedForceFieldSystem.GUI_CONTAINMENT_UNIT,
                    worldIn, pos.getX(), pos.getY(), pos.getZ());
        }
        return true;
    }

    @Override
    public EnumBlockRenderType getRenderType(IBlockState state) {
        return EnumBlockRenderType.MODEL;
    }

    @Override
    public void getSubBlocks(net.minecraft.creativetab.CreativeTabs itemIn, NonNullList<ItemStack> items) {
        Item item = Item.getItemFromBlock(this);
        for (int tier = 0; tier < TIER_COUNT; tier++) {
            items.add(new ItemStack(item, 1, tier));
        }
    }

    @Override
    public Item createItemBlock() {
        return new ItemBlockContainmentUnit(this);
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, TIER);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(TIER, clampTier(meta));
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(TIER);
    }

    @Override
    public int damageDropped(IBlockState state) {
        return getMetaFromState(state);
    }

    private static int clampTier(int tier) {
        return Math.max(0, Math.min(TIER_COUNT - 1, tier));
    }
}
