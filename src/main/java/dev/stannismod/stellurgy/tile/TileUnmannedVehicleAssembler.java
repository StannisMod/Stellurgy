package dev.stannismod.stellurgy.tile;

import dev.stannismod.stellurgy.api.*;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType;
import dev.stannismod.stellurgy.block.*;
import dev.stannismod.stellurgy.entity.EntityStationDeployedRocket;
import dev.stannismod.stellurgy.libvulpes.block.BlockFullyRotatable;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.network.PacketEntity;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition;
import dev.stannismod.stellurgy.libvulpes.util.ZUtils;
import dev.stannismod.stellurgy.network.PacketInvalidLocationNotify;
import dev.stannismod.stellurgy.util.StorageChunk;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

import javax.annotation.Nonnull;

public class TileUnmannedVehicleAssembler extends TileRocketAssemblingMachine {

    private final static int MAX_SIZE = 17, MAX_SIZE_Y = 17, MIN_SIZE = 3, MIN_SIZE_Y = 3;

    /**
     * Does not make sure the structure is complete, only gets max bounds!
     *
     * @param world the world
     * @param pos2  coords to evaluate from
     * @return AxisAlignedBB bounds of structure if valid  otherwise null
     */
    @Override
    public AxisAlignedBB getRocketPadBounds(World world, BlockPos pos2) {
        EnumFacing direction = RotatableBlock.getFront(world.getBlockState(pos2)).getOpposite();
        int xMin, zMin, xMax, zMax, yMax, yMin;
        int yCurrent = pos2.getY();
        int xCurrent = pos2.getX();
        int zCurrent = pos2.getZ();
        xMax = xMin = xCurrent;
        zMax = zMin = zCurrent;
        int xSize, zSize;

        yMax = ZUtils.getContinuousBlockLength(world, EnumFacing.UP, getPos().add(0, 1, 0), MAX_SIZE_Y, StellurgyBlocks.blockStructureTower);

        //Get min and maximum Z/X bounds
        if (direction.getFrontOffsetX() != 0) {
            xSize = ZUtils.getContinuousBlockLength(world, direction, pos2.add(0, yMax, 0), MAX_SIZE, StellurgyBlocks.blockStructureTower);
            zMin = ZUtils.getContinuousBlockLength(world, EnumFacing.NORTH, pos2.add(0, 0, -1), MAX_SIZE, StellurgyBlocks.blockStructureTower) + 1;
            zMax = ZUtils.getContinuousBlockLength(world, EnumFacing.SOUTH, pos2.add(0, 0, 1), MAX_SIZE - zMin, StellurgyBlocks.blockStructureTower);
            zSize = zMin + zMax;

            zMin = zCurrent - zMin + 1;
            zMax = zCurrent + zMax;

            if (direction.getFrontOffsetX() > 0) {
                xMax = xCurrent + xSize - 1;
                xMin++;
            }

            if (direction.getFrontOffsetX() < 0) {
                xMin = xCurrent - xSize + 1;
                xMax--;
            }
        } else {
            zSize = ZUtils.getContinuousBlockLength(world, direction, pos2.add(0, yMax, 0), MAX_SIZE, StellurgyBlocks.blockStructureTower);
            xMin = ZUtils.getContinuousBlockLength(world, EnumFacing.WEST, pos2.add(-1, 0, 0), MAX_SIZE, StellurgyBlocks.blockStructureTower) + 1;
            xMax = ZUtils.getContinuousBlockLength(world, EnumFacing.EAST, pos2.add(1, 0, 0), MAX_SIZE - xMin, StellurgyBlocks.blockStructureTower);
            xSize = xMin + xMax;

            xMin = xCurrent - xMin + 1;
            xMax = xCurrent + xMax;


            if (direction.getFrontOffsetZ() > 0) {
                zMax = zCurrent + zSize - 1;
                zMin++;
            }

            if (direction.getFrontOffsetZ() < 0) {
                zMin = zCurrent - zSize + 1;
                zMax--;
            }
        }

        //if tower does not meet criteria then reutrn null
        if (yMax < MIN_SIZE_Y || xSize < MIN_SIZE || zSize < MIN_SIZE) {
            return null;
        }

        return new AxisAlignedBB(xMin, yCurrent, zMin, xMax, yCurrent + yMax - 1, zMax);
    }

    @Override
    public void assembleRocket() {

        if (bbCache == null || world.isRemote) return;

        // 1) Rescan like the parent (may update stats/status and tighten AABB)
        AxisAlignedBB rocketBB = scanRocket(world, getPos(), bbCache);
        if (status != ErrorCodes.SUCCESS || rocketBB == null) return;

        // 2) Remove replaceables **inside the tight box**
        removeReplaceableBlocks(rocketBB);

        // 3) Cut the world using the **tight** AABB 
        final StorageChunk storageChunk;
        try {
            storageChunk = StorageChunk.cutWorldBB(world, rocketBB);
        } catch (Throwable t) { // covers NegativeArraySizeException, etc.
            return;
        }

        // 4) Spawn the SD rocket, centered from the *rescanned* bbox
        final double cx = rocketBB.minX + (rocketBB.maxX - rocketBB.minX) / 2f + 0.5f;
        final double cz = rocketBB.minZ + (rocketBB.maxZ - rocketBB.minZ) / 2f + 0.5f;
        final double cy = this.getPos().getY();

        EntityStationDeployedRocket rocket =
                new EntityStationDeployedRocket(world, storageChunk, stats.copy(), cx, cy, cz);

        // Orientations for SD rockets
        rocket.forwardDirection = RotatableBlock.getFront(world.getBlockState(getPos())).getOpposite();
        rocket.launchDirection = EnumFacing.DOWN;

        // 5) Rotate *all* engine types to match forwardDirection (defensive: only if block supports FACING)
        for (int x = 0; x < storageChunk.getSizeX(); x++) {
            for (int y = 0; y < storageChunk.getSizeY(); y++) {
                for (int z = 0; z < storageChunk.getSizeZ(); z++) {
                    BlockPos bp = new BlockPos(x, y, z);
                    IBlockState st = storageChunk.getBlockState(bp);
                    Block b = st.getBlock();

                    boolean isEngine = (b instanceof BlockRocketMotor)
                                    || (b instanceof BlockBipropellantRocketMotor)
                                    || (b instanceof BlockNuclearRocketMotor);

                    if (isEngine && st.getPropertyKeys().contains(BlockFullyRotatable.FACING)) {
                        storageChunk.setBlockState(bp, st.withProperty(BlockFullyRotatable.FACING, rocket.forwardDirection));
                    }
                }
            }
        }

        // 6) Spawn + sync
        world.spawnEntity(rocket);
        NBTTagCompound nbt = new NBTTagCompound();
        rocket.writeToNBT(nbt);
        PacketHandler.sendToNearby(new PacketEntity(rocket, (byte) 0, nbt),
                rocket.world.provider.getDimension(), this.pos, 64);

        // Link existing infrastructure (same order as parent)
        for (IInfrastructure infrastructure : getConnectedInfrastructure()) {
            rocket.linkInfrastructure(infrastructure);
        }

        // 7) Directly stamp tile stats from the entity we just created
        rocket.recalculateStats();
        this.stats = rocket.stats.copy();

        // Now finish up — and DO NOT reset after this
        this.status = ErrorCodes.FINISHED;
        this.markDirty();
        world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);

        // Rescan to immediately show fresh stats after build
        scanRocket(world, getPos(), bbCache);
    }



    @Override
    public AxisAlignedBB scanRocket(World world, BlockPos pos2, AxisAlignedBB bb) {
        // Always refresh local bounds first
        AxisAlignedBB fresh = getRocketPadBounds(world, getPos());
        if (fresh == null) {
            status = ErrorCodes.INCOMPLETESTRCUTURE; // upstream typo
            return null; // avoid using stale bb
        }
        bbCache = fresh;
        bb = fresh; // ensure loops below use the fresh bounds

        // fast-path: rocket entity already present?
        final AxisAlignedBB buffered = bb.grow(1.0e-4, 1.0e-4, 1.0e-4);
        java.util.List<EntityStationDeployedRocket> sdr =
            world.getEntitiesWithinAABB(EntityStationDeployedRocket.class, buffered);
        if (sdr.size() == 1) {
            EntityStationDeployedRocket r = sdr.get(0);
            r.recalculateStats();
            this.stats = r.stats.copy();
            this.status = ErrorCodes.ALREADY_ASSEMBLED;
            return null;
        }  
        dev.stannismod.stellurgy.util.RocketEngineTally engines = new dev.stannismod.stellurgy.util.RocketEngineTally();
        int fuelCapacityMonopropellant = 0;
        int fuelCapacityBipropellant = 0;
        int fuelCapacityOxidizer = 0;
        int fuelCapacityNuclearWorkingFluid = 0;
        float mass = 0f;

        stats.reset();

        int actualMinX = (int) bb.maxX,
            actualMinY = (int) bb.maxY,
            actualMinZ = (int) bb.maxZ,
            actualMaxX = (int) bb.minX,
            actualMaxY = (int) bb.minY,
            actualMaxZ = (int) bb.minZ;

        // tighten AABB to non-air
        for (int xCurr = (int) bb.minX; xCurr <= bb.maxX; xCurr++) {
            for (int zCurr = (int) bb.minZ; zCurr <= bb.maxZ; zCurr++) {
                for (int yCurr = (int) bb.minY; yCurr <= bb.maxY; yCurr++) {
                    BlockPos p = new BlockPos(xCurr, yCurr, zCurr);
                    if (!world.isAirBlock(p)) {
                        if (xCurr < actualMinX) actualMinX = xCurr;
                        if (yCurr < actualMinY) actualMinY = yCurr;
                        if (zCurr < actualMinZ) actualMinZ = zCurr;
                        if (xCurr > actualMaxX) actualMaxX = xCurr;
                        if (yCurr > actualMaxY) actualMaxY = yCurr;
                        if (zCurr > actualMaxZ) actualMaxZ = zCurr;
                    }
                }
            }
        }

        boolean invalidBlock = false;
        boolean foundFluidTank = false;
        boolean fluidInFuelTanks = false;
        int fluidCapacity = 0;
        java.util.List<BlockPos> torchMotors = new java.util.ArrayList<>();

        if (verifyScan(bb, world)) {
            for (int yCurr = (int) bb.minY; yCurr <= bb.maxY; yCurr++) {
                for (int xCurr = (int) bb.minX; xCurr <= bb.maxX; xCurr++) {
                    for (int zCurr = (int) bb.minZ; zCurr <= bb.maxZ; zCurr++) {

                        BlockPos currPos = new BlockPos(xCurr, yCurr, zCurr);
                        if (world.isAirBlock(currPos)) continue;

                        IBlockState state = world.getBlockState(currPos);
                        Block block = state.getBlock();

                        // blacklist guard
                        if (StellurgyConfiguration.getCurrentConfig().blackListRocketBlocks.contains(block)) {
                            if (!block.isReplaceable(world, currPos)) {
                                invalidBlock = true;
                                if (!world.isRemote) {
                                    PacketHandler.sendToNearby(
                                        new PacketInvalidLocationNotify(new HashedBlockPosition(xCurr, yCurr, zCurr)),
                                        world.provider.getDimension(), getPos(), 64
                                    );
                                }
                            }
                            continue;
                        }

                        if (StellurgyConfiguration.getCurrentConfig().advancedWeightSystem) {
                            mass += dev.stannismod.stellurgy.Stellurgy.weights().getWeight(world, currPos);
                        } else {
                            mass += 1f; // fallback: count blocks
                        }

                        // Engines + thrust/fuel use
                        if (block instanceof IRocketEngine) {
                            engines.addEngine(block, world, currPos, 1f);

                            // center engine location for UI/particles
                            final float halfX = (actualMaxX - actualMinX + 1) / 2f;
                            final float halfZ = (actualMaxZ - actualMinZ + 1) / 2f;

                            final float ex = (xCurr - actualMinX + 0.5f) - halfX;
                            final float ez = (zCurr - actualMinZ + 0.5f) - halfZ;
                            final float ey = (yCurr - actualMinY); // <- no +0.5 here

                            stats.addEngineLocation(ex, ey, ez);
                        }

                        if (block instanceof dev.stannismod.stellurgy.block.BlockPlasmaTorchMotor) {
                            torchMotors.add(currPos);
                        }

                        // Fuel tanks (family-specific capacities)
                        if (block instanceof IFuelTank) {
                            if (block instanceof BlockBipropellantFuelTank) {
                                fuelCapacityBipropellant += ((IFuelTank) block).getMaxFill(world, currPos, state) * StellurgyConfiguration.getCurrentConfig().fuelCapacityMultiplier;
                            } else if (block instanceof BlockOxidizerFuelTank) {
                                fuelCapacityOxidizer += ((IFuelTank) block).getMaxFill(world, currPos, state) * StellurgyConfiguration.getCurrentConfig().fuelCapacityMultiplier;
                            } else if (block instanceof BlockNuclearFuelTank) {
                                fuelCapacityNuclearWorkingFluid += ((IFuelTank) block).getMaxFill(world, currPos, state) * StellurgyConfiguration.getCurrentConfig().fuelCapacityMultiplier;
                            } else if (block instanceof BlockFuelTank) {
                                fuelCapacityMonopropellant += ((IFuelTank) block).getMaxFill(world, currPos, state) * StellurgyConfiguration.getCurrentConfig().fuelCapacityMultiplier;
                            }
                        }

                        // A station-deployed craft has no vertical stack requirement: every core counts.
                        if (block instanceof IRocketNuclearCore) {
                            engines.addCore((IRocketNuclearCore) block, world, currPos);
                        }

                        // Intakes
                        if (block instanceof IIntake) {
                            stats.setStatTag("intakePower",
                                (int) stats.getStatTag("intakePower") + ((IIntake) block).getIntakeAmt(state));
                        }

                        // Generic fluid capability presence + capacity
                        // A rocket fuel tank is the craft's propellant, sized into its stats above, not
                        // the cargo tank a harvest fills.
                        TileEntity tile = world.getTileEntity(currPos);
                        if (tile instanceof TileFuelTank && ((TileFuelTank) tile).contents() != null) {
                            fluidInFuelTanks = true;
                        }
                        if (tile != null && !(tile instanceof TileFuelTank)) {
                            IFluidHandler handler = tile.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
                            if (handler != null) {
                                for (IFluidTankProperties info : handler.getTankProperties()) {
                                    if (info == null) continue;
                                    if (!foundFluidTank && info.getCapacity() > 0) foundFluidTank = true;
                                    fluidCapacity += info.getCapacity();
                                }
                            }
                        }
                    }
                }
            }

            long thrustMonopropellant = engines.thrust(FuelType.LIQUID_MONOPROPELLANT);
            long thrustBipropellant = engines.thrust(FuelType.LIQUID_BIPROPELLANT);
            long thrustNuclear = engines.thrust(FuelType.NUCLEAR_WORKING_FLUID);

            stats.setFuelCapacity(FuelType.LIQUID_MONOPROPELLANT, fuelCapacityMonopropellant);
            stats.setFuelCapacity(FuelType.LIQUID_BIPROPELLANT,   fuelCapacityBipropellant);
            stats.setFuelCapacity(FuelType.LIQUID_OXIDIZER,       fuelCapacityOxidizer);
            stats.setFuelCapacity(FuelType.NUCLEAR_WORKING_FLUID, fuelCapacityNuclearWorkingFluid);

            engines.applyTo(stats);
            stats.setMass(mass);
            stats.setStatTag("liquidCapacity", fluidCapacity);

            // Cross-family checks
            int totalFuel    = fuelCapacityBipropellant + fuelCapacityNuclearWorkingFluid + fuelCapacityMonopropellant;

            if (invalidBlock) {
                status = ErrorCodes.INVALIDBLOCK;
            } else if (!torchMotors.isEmpty()) {
                // An unmanned vehicle flies on the classic model, which cannot price a
                // power-limited two-regime drive any more than a tier-1 rocket can. Refused by
                // name rather than flown on numbers nobody derived.
                status = ErrorCodes.PLASMATORCHNEEDSFLIGHTCOMPUTER;
            } else if (fluidInFuelTanks) {
                status = ErrorCodes.FLUIDINFUELTANKS;
            } else if (((fuelCapacityBipropellant > 0 && totalFuel > fuelCapacityBipropellant)
                    || (fuelCapacityMonopropellant > 0 && totalFuel > fuelCapacityMonopropellant)
                    || (fuelCapacityNuclearWorkingFluid > 0 && totalFuel > fuelCapacityNuclearWorkingFluid))
                    || engines.rolesWithThrust() > 1) {
                status = ErrorCodes.COMBINEDTHRUST;
            } else if (getThrust() <= 0 || !canLaunchFullFromHere()) {
                status = ErrorCodes.NOENGINES;
            } else if (((int) stats.getStatTag("intakePower")) <= 0) {
                status = ErrorCodes.NOINTAKE;
            } else if (!foundFluidTank) {
                status = ErrorCodes.NOTANK;
            } else if (thrustBipropellant > 0 && (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0)) {
                status = ErrorCodes.NOFUEL; // missing one of the required tanks
            } else if (thrustBipropellant > 0 && StellurgyConfiguration.getCurrentConfig().rocketRequireFuel
                    && TileRocketAssemblingMachine.unknownConfiguredPair() != null) {
                dev.stannismod.stellurgy.Stellurgy.logger.warn("[UnmannedVehicleAssembler] refused a bipropellant craft: weights.json has"
                        + " no propellantPairs row for " + TileRocketAssemblingMachine.unknownConfiguredPair());
                status = ErrorCodes.UNKNOWNPROPELLANTPAIR;
            } else if (thrustMonopropellant + thrustBipropellant + thrustNuclear > 0 && !hasEnoughFuelUnmanned()) {
                status = ErrorCodes.NOFUEL;
            } else {
                status = ErrorCodes.SUCCESS;
            }
        }

        // Normalize bounds to avoid inverted AABBs on edge cases
        double minX = Math.min(actualMinX, actualMaxX);
        double minY = Math.min(actualMinY, actualMaxY);
        double minZ = Math.min(actualMinZ, actualMaxZ);
        double maxX = Math.max(actualMinX, actualMaxX);
        double maxY = Math.max(actualMaxY, actualMinY);
        double maxZ = Math.max(actualMinZ, actualMaxZ);
        return new AxisAlignedBB(minX, minY, minZ, maxX, maxY, maxZ);
    }


    private boolean hasEnoughFuelUnmanned() {
        // Fuel not required means no fuel adequacy to judge.
        if (!dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().rocketRequireFuel) {
            return true;
        }
        // The ticks the full tanks sustain the rated thrust, by the drain law (C10 STAT-33); whether
        // they carry the SD flight's constant-acceleration climb to its switch distance is the pure
        // budget's question (MECH-RASM-03).
        StatsRocket full = stats.withTanksFull();
        double perTick = StatsRocket.ejectedMassPerTick(full.getThrust(), full.getExhaustVelocity().orElse(0));
        return dev.stannismod.stellurgy.api.propulsion.StationDeployedFuelBudget
                .reachesSwitchDistance(full.getUsablePropellantMass(), perTick);
    }

    @Override public void onLoad() { super.onLoad(); }

    @Override public void invalidate() { super.invalidate(); }

    @Override public void onChunkUnload() { super.onChunkUnload(); }
    
     
    @Override
    protected boolean verifyScan(AxisAlignedBB bb, World world) {
        return true;
    }

}
