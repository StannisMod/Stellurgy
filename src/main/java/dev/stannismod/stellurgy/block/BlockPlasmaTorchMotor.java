package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.api.IRocketNuclearCore;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.propulsion.ContainmentEstimate;
import dev.stannismod.stellurgy.api.propulsion.EngineDesign;
import dev.stannismod.stellurgy.api.propulsion.NuclearThermal;
import dev.stannismod.stellurgy.client.TooltipInjector;
import dev.stannismod.stellurgy.affs.te.TileEntityContainmentUnit;
import dev.stannismod.stellurgy.tile.TilePlasmaTorchPart;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

/**
 * The plasma torch: a divertor whose throat opens into a plasma chamber its containment wall holds
 * (C32). Its exhaust velocities are fixed by the build — a working point, not a core temperature —
 * and its mass flow is capped by the density the chamber's wall allows, not by its structure: the
 * containment-capped family's first leg. What the ship can PAY still decides what it flies (C10
 * STAT-30): the power leg binds on any small reactor stack, and thrust is bought by stacking
 * reactors.
 */
public class BlockPlasmaTorchMotor extends BlockRocketMotor {

    /**
     * Effectively final, process lifetime: built once at class initialisation; every one of these is
     * an immutable plain number. The structural ceiling: 2× the advanced bipropellant motor's
     * 2 452 500 N, 10× the basic 490 500 N — the containment's structural dividend. Mostly inert
     * while the power leg binds; the ceiling an overdrive could chase.
     */
    public static final double F_MAX = 4_905_000;

    /**
     * The jet's share of the power, anchored on the nuclear nozzle's measured 0.753 (NERVA
     * XE-Prime). The complement is the radiated share the wall absorbs or scatters.
     */
    public static final double ETA = 0.75;

    /** K. The working point the torch runs its plasma at; fixes v_e through the corpus's own nuclear law. */
    public static final double WORKING_POINT_KELVIN = 5.0e5;

    /**
     * The boost regime's dilution: 15 parts cold hydrogen to one part tap plasma, by mass. The
     * mixture runs T/16, so v_e falls to a quarter and the total flow rises sixteen-fold: the same
     * plasma, thrown slower, with tank hydrogen riding it.
     */
    public static final int BOOST_DILUTION_PARTS = 15;

    /** m². The throat the plasma passes; trades against F_max. */
    public static final double THROAT_AREA = 0.2;

    /** kg. The plasma species' particle mass — ionized hydrogen is protons. */
    public static final double PROTON_MASS = 1.6726e-27;

    /**
     * W·m³ at T in eV: the NRL free-free coefficient the density cap is derived from. Real physics,
     * no game constant.
     */
    public static final double BREMSSTRAHLUNG_COEFFICIENT = 1.69e-38;

    /**
     * The share of the plasma's radiation the wall's program absorbs. In a sealed chamber,
     * scattering the radiation back overheats the source, so the program absorbs most of it and the
     * thermal problem lands on the ship's loop.
     */
    public static final double ABSORBED_FRACTION = 0.8;

    /** The fluid the torch's plasma is and its boost regime dilutes with, from the ship's tanks. */
    public static final String PLASMA_FLUID = "hydrogen";

    /** m/s, cruise: the corpus's own nuclear law at the working point, hydrogen. */
    private static final double V_CRUISE = NuclearThermal.exhaustVelocity(WORKING_POINT_KELVIN, 2.016);
    /** m/s, boost: the diluted regime runs a sixteenth of the working point's temperature. */
    private static final double V_BOOST = V_CRUISE / 4;
    /** m²: the nuclear motor's own sea-level fraction (1 859 of 2 279 kN), no new number. */
    private static final double A_EXIT = EngineDesign.bellExitArea(F_MAX, 1859.0 / 2279.0);
    /** The working point in electronvolts, the unit the free-free law takes its temperature in. */
    private static final double WORKING_POINT_EV = WORKING_POINT_KELVIN * 8.617333262e-5;

    public BlockPlasmaTorchMotor(Material mat) {
        super(mat);
    }

    /**
     * What the motor at {@code pos} is built as: the fixed parameter set with the mass flows THIS
     * motor's chamber allows. No chamber means no flow leg to state — a design with zero mass flow,
     * which gives nothing on any power.
     */
    @Override
    public EngineDesign getEngineDesign(World world, BlockPos pos) {
        return chamberDesign(world, pos);
    }

    @Override
    protected FuelRegistry.FuelType propellantRole() {
        return FuelRegistry.FuelType.NUCLEAR_WORKING_FLUID;
    }

    @Override
    public void addActuators(World world, BlockPos pos, IBlockState state,
                             List<dev.stannismod.stellurgy.ship.control.Actuator> out) {
        TileEntity te = world.getTileEntity(pos);
        if (!(te instanceof TilePlasmaTorchPart)) {
            return;
        }
        TilePlasmaTorchPart torch = (TilePlasmaTorchPart) te;
        torch.markScanDirty();
        if (!containmentHolds(world, pos)) {
            // No wall, no plasma: the burn does not continue on material tolerance, and there is
            // none at these temperatures. The torch's actuator is simply absent until the wall
            // re-raises and the survey comes round again — the same latency class every worn-out
            // device aboard dies in.
            return;
        }
        ChemicalMotorActuators.addPlasmaTorch(world, pos, state, chamberDesign(world, pos), PLASMA_FLUID,
                torch.tapPowerWatts(), out);
    }

    /**
     * The design this motor's chamber allows: the fixed parameter set, with each regime's mass flow
     * the chamber's density cap passes through the throat. A bigger chamber runs a denser plasma
     * and passes more; no chamber passes nothing.
     */
    public EngineDesign chamberDesign(World world, BlockPos pos) {
        PlasmaChamber chamber = PlasmaChamber.scan(world, pos);
        double cruiseFlow = 0;
        if (chamber != null && chamber.motorsInWall() == 1) {
            ContainmentEstimate estimate = chamber.estimate();
            double nMax = estimate.maxDensityPerCubicMetre(WORKING_POINT_EV, ABSORBED_FRACTION,
                    BREMSSTRAHLUNG_COEFFICIENT);
            cruiseFlow = ContainmentEstimate.throatMassFlowCap(nMax, PROTON_MASS, THROAT_AREA, V_CRUISE);
        }
        return EngineDesign.containmentCappedDivertor(F_MAX, ETA, V_CRUISE, V_BOOST, A_EXIT,
                cruiseFlow, cruiseFlow * (1 + BOOST_DILUTION_PARTS));
    }

    /**
     * Whether the motor at {@code pos} has a chamber whose containment holds: one throat, every unit
     * the coverage rule demands, and every one of those units' walls up. One failed unit breaches
     * the wall — a wall is a chain.
     */
    public boolean containmentHolds(World world, BlockPos pos) {
        PlasmaChamber chamber = PlasmaChamber.scan(world, pos);
        if (chamber == null || chamber.motorsInWall() != 1 || !chamber.estimate().isCovered()) {
            return false;
        }
        for (PlasmaChamber.UnitInWall unit : chamber.units()) {
            TileEntity te = world.getTileEntity(unit.pos());
            if (!(te instanceof TileEntityContainmentUnit) || !((TileEntityContainmentUnit) te).isWallUp()) {
                return false;
            }
        }
        return true;
    }

    /**
     * W the contiguous column of cores behind the motor at {@code pos} delivers now — the tap
     * stand-in read, the same walk a nuclear nozzle makes. A divertor's power is its core stack's;
     * the torch declares no power of its own (C10 STAT-30).
     */
    public static double tapColumnPower(World world, BlockPos pos) {
        EnumFacing nozzle = ChemicalMotorActuators.facing(world, pos, world.getBlockState(pos));
        double power = 0;
        BlockPos at = pos.offset(nozzle.getOpposite());
        net.minecraft.block.Block block;
        while ((block = world.getBlockState(at).getBlock()) instanceof IRocketNuclearCore) {
            power += ((IRocketNuclearCore) block).getThermalPower(world, at);
            at = at.offset(nozzle.getOpposite());
        }
        return power;
    }

    @Override
    public IBlockState getActualState(@Nonnull IBlockState state, IBlockAccess world, BlockPos pos) {
        // The throat's chamber side is where its core column stands; prefer core adjacency over tanks
        if (world.getBlockState(pos.up()).getBlock() instanceof IRocketNuclearCore)
            return state.withProperty(FACING, EnumFacing.DOWN);
        if (world.getBlockState(pos.down()).getBlock() instanceof IRocketNuclearCore)
            return state.withProperty(FACING, EnumFacing.UP);
        if (world.getBlockState(pos.east()).getBlock() instanceof IRocketNuclearCore)
            return state.withProperty(FACING, EnumFacing.EAST);
        if (world.getBlockState(pos.west()).getBlock() instanceof IRocketNuclearCore)
            return state.withProperty(FACING, EnumFacing.WEST);
        if (world.getBlockState(pos.south()).getBlock() instanceof IRocketNuclearCore)
            return state.withProperty(FACING, EnumFacing.SOUTH);
        if (world.getBlockState(pos.north()).getBlock() instanceof IRocketNuclearCore)
            return state.withProperty(FACING, EnumFacing.NORTH);
        return super.getActualState(state, world, pos);
    }

    @Override
    public void neighborChanged(IBlockState state, World worldIn, BlockPos pos, Block neighborBlock,
                                BlockPos neighborPos) {
        // A neighbour placed or broken can be the chamber's wall: the estimate is re-read on
        // structural change, and this is the signal a change happened here.
        TileEntity te = worldIn.getTileEntity(pos);
        if (te instanceof TilePlasmaTorchPart) {
            ((TilePlasmaTorchPart) te).markScanDirty();
        }
    }

    @Nullable
    @Override
    public TileEntity createTileEntity(final World worldIn, final IBlockState state) {
        return new TilePlasmaTorchPart(10, 4 * (float) dev.stannismod.stellurgy.api.StellurgyConfiguration
                .getCurrentConfig().increaseWearIntensityProb);
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, ITooltipFlag flag) {
        int insertAt = TooltipInjector.computeInsertIndex(tooltip, flag.isAdvanced());
        TooltipInjector.renderShiftAlt(stack, tooltip, "tooltip.stellurgy.plasmatorchmotor", insertAt);
    }
}
