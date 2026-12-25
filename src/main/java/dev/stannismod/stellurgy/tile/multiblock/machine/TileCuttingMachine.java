package dev.stannismod.stellurgy.tile.multiblock.machine;

import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.inventory.modules.ModuleRecipeStatus;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleProgress;
import dev.stannismod.stellurgy.tile.heat.TileWasteHeatMachine;
import dev.stannismod.stellurgy.util.AudioRegistry;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;

public class TileCuttingMachine extends TileWasteHeatMachine implements IModularInventory {

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Object[][][] structure = new Object[][][]{
            {{'I', 'c', 'O'},
                    {LibVulpesBlocks.motors, StellurgyBlocks.blockSawBlade, 'P'}}};

    @Override
    public Object[][][] getStructure() {
        return structure;
    }

    @Override
    public void update() {
        super.update();

        if (isRunning() && world.getTotalWorldTime() % 10 == 0) {
            EnumFacing back = RotatableBlock.getFront(world.getBlockState(pos)).getOpposite();

            float xCoord = this.getPos().getX() + (0.5f * back.getFrontOffsetX());
            float zCoord = this.getPos().getZ() + (0.5f * back.getFrontOffsetZ());

            for (EntityLivingBase entity : world.getEntitiesWithinAABB(EntityLivingBase.class, new AxisAlignedBB(xCoord, this.getPos().getY() + 1, zCoord, xCoord + 1, this.getPos().getY() + 1.5f, zCoord + 1))) {
                entity.attackEntityFrom(DamageSource.CACTUS, 1f);
            }
        }
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return new AxisAlignedBB(pos.add(-2, -2, -2), pos.add(2, 2, 2));
    }

    @Override
    public boolean shouldHideBlock(World world, BlockPos pos2, IBlockState tile) {
        return true;
    }

    @Override
    public SoundEvent getSound() {
        return AudioRegistry.cuttingMachine;
    }

    @Override
    public String getMachineName() {
        return StellurgyBlocks.blockCuttingMachine.getLocalizedName();
    }


    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = super.getModules(ID, player);
        modules.add(new ModuleProgress(80, 20, 0, TextureResources.cuttingMachineProgressBar, this));
        // The saw bench's structure has no 'L' liquid hatch and its recipes take no fluid.
        modules.add(new ModuleRecipeStatus(178, 0, this, false));

        return modules;
    }

}