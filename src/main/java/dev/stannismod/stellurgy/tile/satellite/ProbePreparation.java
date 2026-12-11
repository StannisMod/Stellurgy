package dev.stannismod.stellurgy.tile.satellite;

import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.block.BlockSmallPlatePress;
import dev.stannismod.stellurgy.recipe.ProductionRecipeQuery;
import dev.stannismod.stellurgy.satellite.RadiationWear;
import dev.stannismod.stellurgy.satellite.SatelliteAccrual;
import dev.stannismod.stellurgy.satellite.SatelliteAssembly;
import dev.stannismod.stellurgy.satellite.SatelliteLife;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.tile.multiblock.machine.*;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** One dated server-side view of supplied hardware and a selected static production declaration. */
public final class ProbePreparation {
    private ProbePreparation() { }

    public static NBTTagCompound capture(TileSatelliteBuilder builder, ItemStack chassis,
                                         TileSatelliteBuilder.Readiness readiness, EntityPlayer viewer,
                                         ItemStack requested, int selectedRecipe) {
        NBTTagCompound snapshot = new NBTTagCompound();
        snapshot.setLong("capturedTick", SpaceSubsystem.spaceClock());
        snapshot.setString("readiness", readiness.name());
        snapshot.setTag("requested", requested.writeToNBT(new NBTTagCompound()));
        if (chassis.getItem() instanceof dev.stannismod.stellurgy.item.ItemSatellite) {
            snapshot.setTag("chassis", chassis.writeToNBT(new NBTTagCompound()));
            NBTTagList parts = new NBTTagList();
            int occupied = 0;
            float shieldMass = 0f;
            boolean shielded = false;
            for (int slot = 0; slot <= SatelliteAssembly.LAST_PART_SLOT; slot++) {
                ItemStack part = builder.getStackInSlot(slot);
                if (part.isEmpty()) continue;
                NBTTagCompound entry = new NBTTagCompound();
                entry.setInteger("slot", slot);
                entry.setTag("stack", part.writeToNBT(new NBTTagCompound()));
                entry.setBoolean("functioning", SatelliteLife.works(part));
                parts.appendTag(entry);
                if (slot > 0) occupied++;
                SatelliteProperties property = SatelliteRegistry.getSatelliteProperty(part);
                if (property != null && SatelliteProperties.Property.SHIELD.isOfType(property.getPropertyFlag())) {
                    shielded = true;
                    shieldMass += dev.stannismod.stellurgy.Stellurgy.weights().getWeight(part);
                }
            }
            snapshot.setTag("parts", parts);
            snapshot.setInteger("occupiedModules", occupied);
            snapshot.setBoolean("shielded", shielded);
            snapshot.setFloat("shieldMassKg", shieldMass);
            snapshot.setDouble("protonFactor", shielded ? RadiationWear.SHIELD_PROTON_FACTOR : 1d);
            snapshot.setDouble("electronFactor", shielded ? RadiationWear.SHIELD_ELECTRON_FACTOR : 1d);
            SatelliteProperties primary = SatelliteRegistry.getSatelliteProperty(builder.getStackInSlot(0));
            String type = primary == null ? null : primary.getSatelliteType();
            SatelliteProperties hardware = SatelliteAssembly.assembledPropertiesOf(builder, type, chassis);
            snapshot.setFloat("massKg", hardware.getWeight());
            snapshot.setInteger("generationFePerTick", hardware.getPowerGeneration());
            snapshot.setInteger("storageFe", hardware.getPowerStorage());
            snapshot.setInteger("dataCapacity", hardware.getMaxDataStorage());
            SatelliteBase function = type == null ? null : SatelliteRegistry.getNewSatellite(type);
            if (function != null) {
                snapshot.setDouble("workingDrawFePerTick", SatelliteAccrual.UPKEEP_PER_TICK + function.payload().drawPerTick());
            }
        }
        ProductionRecipeQuery.Result matches = ProductionRecipeQuery.fromRegisteredTables().find(requested);
        snapshot.setInteger("matches", matches.processes.size());
        snapshot.setInteger("unindexed", matches.unindexedDeclarations);
        if (!matches.processes.isEmpty()) {
            int selected = Math.floorMod(selectedRecipe, matches.processes.size());
            ProductionRecipeQuery.Process process = matches.processes.get(selected);
            ItemStack controller = controller(process.machineType());
            NBTTagCompound recipe = process.snapshot(requested, viewer.inventory, controller);
            snapshot.setInteger("selectedRecipe", selected);
            snapshot.setTag("recipe", recipe);
        }
        return snapshot;
    }

    private static ItemStack controller(Class<?> type) {
        Block block = null;
        if (type == TilePrecisionAssembler.class) block = StellurgyBlocks.blockPrecisionAssembler;
        else if (type == TileRollingMachine.class) block = StellurgyBlocks.blockRollingMachine;
        else if (type == TileCuttingMachine.class) block = StellurgyBlocks.blockCuttingMachine;
        else if (type == TileLathe.class) block = StellurgyBlocks.blockLathe;
        else if (type == TileCrystallizer.class) block = StellurgyBlocks.blockCrystallizer;
        else if (type == TileElectrolyser.class) block = StellurgyBlocks.blockElectrolyser;
        else if (type == TileElectricArcFurnace.class) block = StellurgyBlocks.blockArcFurnace;
        else if (type == TileChemicalReactor.class) block = StellurgyBlocks.blockChemicalReactor;
        else if (type == TileCentrifuge.class) block = StellurgyBlocks.blockCentrifuge;
        else if (type == TilePrecisionLaserEtcher.class) block = StellurgyBlocks.blockPrecisionLaserEngraver;
        else if (type == BlockSmallPlatePress.class) block = StellurgyBlocks.blockPlatePress;
        return block == null || block == Blocks.AIR ? ItemStack.EMPTY : new ItemStack(block);
    }
}
