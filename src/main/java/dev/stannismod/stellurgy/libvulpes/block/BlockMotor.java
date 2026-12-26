package dev.stannismod.stellurgy.libvulpes.block;

import com.mojang.realmsclient.gui.ChatFormatting;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.api.ITimeModifier;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import java.util.List;

public class BlockMotor extends RotatableBlock implements ITimeModifier {
	
	float timeModifier;
	
	public BlockMotor(Material par2Material, float timeMultiplier) {
		super(par2Material);
		timeModifier = timeMultiplier;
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
	public float getTimeMult() {
		return timeModifier;
	}
	
	 @Override
	public boolean isOpaqueCube(IBlockState state) {
		return false;
	}
	 
	 @Override
	public void addInformation(@Nonnull ItemStack stack, World player,
							   List<String> tooltip, ITooltipFlag advanced) {
		super.addInformation(stack, player, tooltip, advanced);

		 tooltip.add(ChatFormatting.GRAY + LibVulpes.proxy.getLocalizedString("msg.libvulpes.motor.tooltip.machineSpeed") + " " + String.format("%.2f", 1/getTimeMult()));
	}
	
	@Override
	@Nonnull
	public ItemStack getPickBlock(IBlockState state, RayTraceResult target,
			World world, BlockPos pos, EntityPlayer player) {
		return super.getPickBlock(state.getBlock().getDefaultState(), target, world, pos, player);
	}
}
