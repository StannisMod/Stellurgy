package dev.stannismod.stellurgy.block;

import dev.stannismod.stellurgy.affs.block.BlockContainmentUnit;
import dev.stannismod.stellurgy.affs.config.ModConfig;
import dev.stannismod.stellurgy.api.propulsion.ContainmentEstimate;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One plasma chamber, as the world holds it: the enclosed interior a torch motor's throat opens
 * into, and the containment units standing in the wall around it. This is the construction
 * estimate's READ — a bounded flood fill from the motor's chamber-facing side, run at assembly and
 * on structural change and never per tick (C32).
 *
 * <p>The wall is the three blocks that carry the plasma-facing identity: the chamber block, the
 * containment unit, and the torch motor itself. Any enclosing GEOMETRY of them is legal — the
 * estimate prices the surface and the volume, never a shape. The interior is whatever the fill
 * reaches through non-wall blocks; the field surface is the count of interior-to-wall face
 * contacts, which is what the units' reach is billed against.</p>
 */
public final class PlasmaChamber {

    /**
     * The most interior blocks one scan will walk before answering "not enclosed". The bound exists
     * so an OPEN build terminates: a fill with no wall to stop it would walk the loaded world. A
     * chamber with more interior than this is beyond what this scan will price.
     */
    public static final int SCAN_INTERIOR_LIMIT = 4096;

    /** A containment unit the scan found in the wall, with the tier it was placed as. */
    public static final class UnitInWall {
        private final BlockPos pos;
        private final int tier;

        UnitInWall(BlockPos pos, int tier) {
            this.pos = pos;
            this.tier = tier;
        }

        public BlockPos pos() {
            return pos;
        }

        public int tier() {
            return tier;
        }
    }

    private final int interiorBlocks;
    private final int fieldAreaSquareMetres;
    private final List<UnitInWall> units;
    private final int motorsInWall;

    private PlasmaChamber(int interiorBlocks, int fieldAreaSquareMetres, List<UnitInWall> units, int motorsInWall) {
        this.interiorBlocks = interiorBlocks;
        this.fieldAreaSquareMetres = fieldAreaSquareMetres;
        this.units = Collections.unmodifiableList(units);
        this.motorsInWall = motorsInWall;
    }

    /**
     * The chamber the torch motor at {@code motorPos} opens into, or {@code null} when there is
     * none to price: nothing but wall behind the throat, or an interior the scan could not close.
     * The fill starts one block past the motor, on the side opposite the nozzle it is DRAWN
     * pointing — the side its core column stands on.
     */
    @Nullable
    public static PlasmaChamber scan(World world, BlockPos motorPos) {
        EnumFacing nozzle = ChemicalMotorActuators.facing(world, motorPos, world.getBlockState(motorPos));
        BlockPos start = motorPos.offset(nozzle.getOpposite());
        if (isWallMember(world.getBlockState(start).getBlock())) {
            return null;
        }

        int interior = 0;
        int fieldArea = 0;
        int motors = 1;
        Set<BlockPos> visited = new HashSet<>();
        Set<BlockPos> unitSeen = new HashSet<>();
        List<UnitInWall> units = new ArrayList<>();
        List<BlockPos> frontier = new ArrayList<>();
        frontier.add(start);
        visited.add(start);
        while (!frontier.isEmpty()) {
            if (interior > SCAN_INTERIOR_LIMIT) {
                return null;
            }
            BlockPos at = frontier.remove(frontier.size() - 1);
            interior++;
            for (EnumFacing side : EnumFacing.values()) {
                BlockPos neighbour = at.offset(side);
                Block block = world.getBlockState(neighbour).getBlock();
                if (!isWallMember(block)) {
                    if (visited.add(neighbour)) {
                        frontier.add(neighbour);
                    }
                    continue;
                }
                fieldArea++;
                if (block instanceof BlockContainmentUnit && unitSeen.add(neighbour)) {
                    IBlockState state = world.getBlockState(neighbour);
                    int tier = state.getPropertyKeys().contains(BlockContainmentUnit.TIER)
                            ? state.getValue(BlockContainmentUnit.TIER) : 0;
                    units.add(new UnitInWall(neighbour, tier));
                } else if (block instanceof BlockPlasmaTorchMotor && !neighbour.equals(motorPos)) {
                    motors++;
                }
            }
        }
        if (interior > SCAN_INTERIOR_LIMIT) {
            return null;
        }
        return new PlasmaChamber(interior, fieldArea, units, motors);
    }

    /** Whether a block is one of the chamber wall's own three members. */
    public static boolean isWallMember(Block block) {
        return block instanceof BlockPlasmaChamber
                || block instanceof BlockContainmentUnit
                || block instanceof BlockPlasmaTorchMotor;
    }

    /** m³, the enclosed interior — one block is one cubic metre. */
    public double volumeCubicMetres() {
        return interiorBlocks;
    }

    /** m², the inner boundary of the enclosed volume: interior-to-wall face contacts. */
    public double fieldAreaSquareMetres() {
        return fieldAreaSquareMetres;
    }

    /** The containment units the scan found facing the interior. */
    public List<UnitInWall> units() {
        return units;
    }

    /**
     * How many torch motors stand in this chamber's wall. The throat is the chamber's one opening;
     * a second motor is a second throat on one plasma volume, which the estimate cannot price —
     * the assembly is refused, and in flight neither motor is served.
     */
    public int motorsInWall() {
        return motorsInWall;
    }

    /**
     * This chamber as a containment estimate, at the machine's own knobs: each unit's tier factor
     * is the emitter tier law ({@code 1 + step·tier}) — the same law, the same step, as every other
     * emitter in the shield family.
     */
    public ContainmentEstimate estimate() {
        double[] factors = new double[units.size()];
        double step = ModConfig.emitterThroughputTierStep;
        for (int i = 0; i < units.size(); i++) {
            factors[i] = 1 + step * units.get(i).tier();
        }
        return ContainmentEstimate.of(fieldAreaSquareMetres, interiorBlocks,
                ModConfig.containmentCoveragePerUnit, ModConfig.containmentWallCapacityPerSquareMetre, factors);
    }
}
