package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.AtmosphereDensity;
import dev.stannismod.stellurgy.api.IRocketNuclearCore;
import dev.stannismod.stellurgy.api.capability.CapabilityWear;
import dev.stannismod.stellurgy.api.capability.IPartWear;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType;
import dev.stannismod.stellurgy.api.propulsion.EngineDesign;
import dev.stannismod.stellurgy.api.propulsion.EngineRegime;
import dev.stannismod.stellurgy.api.propulsion.NuclearThermal;
import dev.stannismod.stellurgy.libvulpes.block.BlockFullyRotatable;
import dev.stannismod.stellurgy.ship.control.Actuator;
import dev.stannismod.stellurgy.ship.control.ActuatorId;
import dev.stannismod.stellurgy.ship.control.ChemicalMotor;
import dev.stannismod.stellurgy.ship.control.Propellant;
import dev.stannismod.stellurgy.ship.control.PropellantDemand;
import dev.stannismod.stellurgy.util.WeightEngine;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the world tells a motor's {@link ChemicalMotor}: where its nozzle points, whether it still
 * works, which propellants could feed it, the power of the core stack behind a nuclear nozzle, and
 * the pressure of the air it fires into (C10 STAT-31, STAT-36, STAT-37).
 *
 * <p>The nozzle is where the motor is DRAWN pointing — read from its actual state, which follows the
 * tank it is fed from — so the push a pilot gets is the push the model on screen shows. Two motor families
 * share this and do not share a superclass, which is the only reason it is a helper and not an
 * inherited method.</p>
 */
final class ChemicalMotorActuators {

    private ChemicalMotorActuators() {}

    /** A chemical motor feeding from {@code role}: one regime per propellant the table can burn. */
    static void add(World world, BlockPos pos, IBlockState state, EngineDesign design, FuelType role,
                    List<Actuator> out) {
        WeightEngine table = Stellurgy.weights();
        Map<Propellant, EngineRegime> regimes = new LinkedHashMap<>();
        if (role == FuelType.LIQUID_BIPROPELLANT) {
            for (Fluid fuel : FuelRegistry.instance.getFluids(FuelType.LIQUID_BIPROPELLANT)) {
                for (Fluid ox : FuelRegistry.instance.getFluids(FuelType.LIQUID_OXIDIZER)) {
                    table.pairOf(fuel, ox).ifPresent(pair -> regimes.put(
                            Propellant.pair(fuel.getName(), ox.getName(), pair.mixtureRatio),
                            design.regimeFor(pair.exhaustVelocity)));
                }
            }
        } else {
            for (Fluid fluid : FuelRegistry.instance.getFluids(role)) {
                table.monopropellantExhaustVelocityOf(fluid)
                        .ifPresent(ve -> regimes.put(Propellant.of(fluid.getName()), design.regimeFor(ve)));
            }
        }
        emit(world, pos, state, regimes, 0, out);
    }

    /**
     * A nuclear nozzle: fed the power of the contiguous column of cores behind it, at the stack's
     * temperature, one regime per working fluid the table gives a molar mass.
     */
    static void addNuclear(World world, BlockPos pos, IBlockState state, EngineDesign design,
                           List<Actuator> out) {
        EnumFacing nozzle = facing(world, pos, state);
        double power = 0;
        double temperatureSum = 0;
        int cores = 0;
        BlockPos at = pos.offset(nozzle.getOpposite());
        Block block;
        while ((block = world.getBlockState(at).getBlock()) instanceof IRocketNuclearCore) {
            IRocketNuclearCore core = (IRocketNuclearCore) block;
            power += core.getThermalPower(world, at);
            temperatureSum += core.getCoreTemperature(world, at);
            cores++;
            at = at.offset(nozzle.getOpposite());
        }
        Map<Propellant, EngineRegime> regimes = new LinkedHashMap<>();
        if (cores > 0) {
            double temperature = temperatureSum / cores;
            WeightEngine table = Stellurgy.weights();
            for (Fluid fluid : FuelRegistry.instance.getFluids(FuelType.NUCLEAR_WORKING_FLUID)) {
                table.molarMassOf(fluid).ifPresent(m -> regimes.put(Propellant.of(fluid.getName()),
                        design.regimeFor(NuclearThermal.exhaustVelocity(temperature, m))));
            }
        }
        emit(world, pos, state, regimes, power, out);
    }

    private static void emit(World world, BlockPos pos, IBlockState state, Map<Propellant, EngineRegime> regimes,
                             double power, List<Actuator> out) {
        Vec3i d = facing(world, pos, state).getDirectionVec();
        out.add(ChemicalMotor.fromPropellants(pos.getX(), pos.getY(), pos.getZ(), d.getX(), d.getY(), d.getZ(),
                regimes, power, AtmosphereDensity.pascals(world)));
    }

    /**
     * A plasma torch: a divertor whose regimes' mass flows the chamber's containment caps, fed
     * {@code powerWatts} — the tap stand-in is the core column behind its throat, read by the
     * motor's own tile. The caller has already gated this on the chamber's wall holding: no wall,
     * no plasma, and no actuator at all.
     */
    static void addPlasmaTorch(World world, BlockPos pos, IBlockState state, EngineDesign design,
                               String plasmaFluid, double powerWatts, List<Actuator> out) {
        if (!working(world, pos)) {
            return;
        }
        EnumFacing nozzle = facing(world, pos, state);
        List<EngineRegime> regimes = design.builtRegimes();
        Propellant propellant = Propellant.of(plasmaFluid);
        double ambientPascals = AtmosphereDensity.pascals(world);
        Vector3d position = new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        Vec3i d = nozzle.getDirectionVec();
        Vector3d push = new Vector3d(-d.getX(), -d.getY(), -d.getZ());

        List<PropellantDemand> cruise = new ArrayList<>();
        List<PropellantDemand> boost = new ArrayList<>();
        for (int i = 0; i < regimes.size(); i++) {
            EngineRegime regime = regimes.get(i);
            double vacuum = regime.thrust(powerWatts);
            PropellantDemand demand = new PropellantDemand(propellant, vacuum, regime.exitArea(),
                    regime.massFlow(vacuum), regime.powerDrawn(vacuum));
            if (i == 0) {
                cruise.add(demand);
            } else {
                boost.add(demand);
            }
        }
        Actuator cruiseColumn = Actuator.reactionDrive(new ActuatorId(pos.getX(), pos.getY(), pos.getZ(), 0),
                position, push, cruise, ambientPascals);
        out.add(cruiseColumn);
        out.add(Actuator.boostOf(cruiseColumn, boost));
    }

    /**
     * Where the nozzle points as DRAWN. The motor model's nozzle points down unrotated, and its
     * blockstates turn it with an x-rotation of 90° for every horizontal facing (180° for up), which
     * lands the nozzle on the side OPPOSITE the facing (`facing=east` draws it pointing west, away from
     * a tank to the east). So the facing is the nozzle for up and down and its opposite sideways.
     */
    static EnumFacing facing(World world, BlockPos pos, IBlockState state) {
        EnumFacing facing = state.getBlock().getActualState(state, world, pos).getValue(BlockFullyRotatable.FACING);
        return facing.getAxis() == EnumFacing.Axis.Y ? facing : facing.getOpposite();
    }

    /** A motor worn to its last stage is broken and does not fire; anything short of that does. */
    static boolean working(World world, BlockPos pos) {
        TileEntity te = world.getTileEntity(pos);
        IPartWear wear = CapabilityWear.get(te);
        return wear == null || wear.getStage() < wear.getMaxStage();
    }
}
