package dev.stannismod.stellurgy.tile.multiblock.machine;

import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.inventory.modules.ModuleRecipeStatus;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleLiquidIndicator;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleProgress;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileFluidHatch;
import dev.stannismod.stellurgy.tile.heat.TileWasteHeatMachine;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.capability.IFluidHandler;
import dev.stannismod.stellurgy.util.AudioRegistry;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;

public class TileRollingMachine extends TileWasteHeatMachine {

    /** Effectively final, process lifetime: built once at class initialisation. */
    public static final Object[][][] structure = new Object[][][]{
            {{Blocks.AIR, Blocks.AIR, Blocks.AIR, Blocks.AIR, Blocks.AIR},
                    {LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock},
                    {LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, "blockSteel", LibVulpesBlocks.blockStructureBlock}},

            {{'P', 'c', 'I', Blocks.AIR, Blocks.AIR},
                    {LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.motors, LibVulpesBlocks.motors, "blockSteel", LibVulpesBlocks.blockStructureBlock},
                    {LibVulpesBlocks.blockStructureBlock, 'L', 'O', "blockSteel", LibVulpesBlocks.blockStructureBlock}}
    };

    @Override
    public Object[][][] getStructure() {
        return structure;
    }

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = super.getModules(ID, player);

        modules.add(new ModuleProgress(70, 20, 0, TextureResources.rollingMachineProgressBar, this));
        modules.add(new ModuleRecipeStatus(178, 0, this, true));
        modules.add(new ModuleLiquidIndicator(188, 92, liquidTankForGui()));
        return modules;
    }

    /** Server reads the live input hatch's tank; the client mirror tank belongs to this screen only. */
    private IFluidHandler liquidTankForGui() {
        int mirrorCapacity = (int) (16000 * TileFluidHatch.capacityMultiplier);
        if (world != null && world.isRemote)
            return new FluidTank(mirrorCapacity);
        if (!fluidInPorts.isEmpty())
            return fluidInPorts.get(0);
        return new FluidTank(mirrorCapacity);
    }


    @Override
    public SoundEvent getSound() {
        return AudioRegistry.rollingMachine;
    }

    @Override
    public int getSoundDuration() {
        return 30;
    }

    @Override
    public boolean shouldHideBlock(World world, BlockPos pos, IBlockState tile) {
        return true;
    }

    @Override
    public String getMachineName() {
        return StellurgyBlocks.blockRollingMachine.getLocalizedName();
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {

        return new AxisAlignedBB(pos.add(-4, -4, -4), pos.add(4, 4, 4));
    }

}
