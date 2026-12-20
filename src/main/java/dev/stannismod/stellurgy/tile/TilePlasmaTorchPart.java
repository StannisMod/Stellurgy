package dev.stannismod.stellurgy.tile;

import dev.stannismod.stellurgy.api.capability.CapabilityHeatEmitter;
import dev.stannismod.stellurgy.api.capability.IHeatEmitter;
import dev.stannismod.stellurgy.affs.block.BlockContainmentUnit;
import dev.stannismod.stellurgy.affs.te.TileEntityContainmentUnit;
import dev.stannismod.stellurgy.block.BlockPlasmaTorchMotor;
import dev.stannismod.stellurgy.block.PlasmaChamber;
import dev.stannismod.stellurgy.tile.TilePlasmaTorchPart;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.capabilities.Capability;
import org.apache.logging.log4j.LogManager;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Random;

/**
 * The plasma torch's own tile: the throat's memory of its chamber. It owns the construction
 * estimate's cache — re-scanned on load, on a neighbour change, and at every survey, never per
 * tick — and answers, from that cache, the three things everything else asks of a torch motor:
 * the tap power its core column delivers, whether the chamber's wall holds, and the loading the
 * chamber is under.
 *
 * <p>It is also the chamber's heat source. The wall's absorbed share of the plasma's radiation —
 * and, after a collapse, the whole incident share the wall no longer intercepts — accrues here as
 * pending heat a coolant loop picks up from beside the wall, exactly as every other machine's
 * waste heat is picked up (C12; no new heat-connection kind). The load runs whenever the throat
 * has a chamber and a hot column behind it: the stand-in for "the torch is burning", which no
 * world-side signal expresses today — the flight model holds the burn, and the world holds the
 * feed.</p>
 */
public class TilePlasmaTorchPart extends TileBrokenPart implements IHeatEmitter, ITickable {

    /** How many ticks of un-collected radiation the buffer keeps before the rest is simply lost. */
    private static final int HEAT_BUFFER_TICKS = 20;

    /** The chamber this throat opens into; null until a scan finds one. Derived, never persisted. */
    @Nullable
    private PlasmaChamber chamber;
    private boolean scanDirty = true;
    /** W the core column delivered on the last tick. */
    private double tapPower;
    /** The chamber's wall state as of the last tick: every unit up and coverage satisfied. */
    private boolean chamberWallUp;
    /** Heat a loop has not yet collected. */
    private int pendingHeat;

    public TilePlasmaTorchPart() {
        super();
    }

    public TilePlasmaTorchPart(int stage, int maxStage, float transitionProb, Random rand) {
        super(stage, maxStage, transitionProb, rand);
    }

    public TilePlasmaTorchPart(int maxStage, float transitionProb, Random rand) {
        super(maxStage, transitionProb, rand);
    }

    public TilePlasmaTorchPart(int maxStage, float transitionProb) {
        super(maxStage, transitionProb);
    }

    /** The next survey or neighbour change re-reads the chamber before anything else asks for it. */
    public void markScanDirty() {
        scanDirty = true;
    }

    @Override
    public void update() {
        // No super call: a TileWearable is not tickable — wear steps come from elsewhere — so this
        // tile's own tick is only the chamber's read and its radiation load.
        if (world == null || world.isRemote) {
            return;
        }
        if (scanDirty) {
            rescan();
        }

        tapPower = BlockPlasmaTorchMotor.tapColumnPower(world, pos);
        chamberWallUp = aggregateWallState();
        accrueRadiationLoad();
    }

    private void rescan() {
        scanDirty = false;
        chamber = PlasmaChamber.scan(world, pos);
        if (chamber == null) {
            return;
        }
        // Tell each unit the scan found where its throat is, so the unit can read the chamber's
        // state without a walk of its own. A unit placed after the last scan finds its motor the
        // same way, from the other end, on its own load.
        for (PlasmaChamber.UnitInWall unit : chamber.units()) {
            TileEntity te = world.getTileEntity(unit.pos());
            if (te instanceof TileEntityContainmentUnit) {
                ((TileEntityContainmentUnit) te).bindThroat(pos);
            }
        }
    }

    private boolean aggregateWallState() {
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
     * The radiation the chamber's wall takes, this tick. With the wall up the driven resonator
     * intercepts the absorbed share; with it down the incident share loads the solid wall directly
     * — the collapse's own cost, and the reason the ladder's earlier rungs exist. One heat unit is
     * a kilojoule, and rates are per second, so a watt is a thousandth of a heat unit per tick of
     * twenty.
     */
    private void accrueRadiationLoad() {
        if (chamber == null || chamber.motorsInWall() != 1 || !(tapPower > 0)) {
            return;
        }
        double radiatedShare = 1 - BlockPlasmaTorchMotor.ETA;
        double share = chamberWallUp ? BlockPlasmaTorchMotor.ABSORBED_FRACTION * radiatedShare : radiatedShare;
        long heatPerSecond = (long) (share * tapPower / 1000L);
        long made = heatPerSecond / 20L;
        long cap = Math.max(1, made * HEAT_BUFFER_TICKS);
        if (pendingHeat < cap) {
            pendingHeat = (int) Math.min(cap, pendingHeat + made);
        }
    }

    /** W the tap stand-in read: the core column behind this throat, as of the last tick. */
    public double tapPowerWatts() {
        return tapPower;
    }

    /** Whether every unit in this chamber's wall holds and the coverage rule is satisfied. */
    public boolean isChamberWallUp() {
        return chamberWallUp;
    }

    /** The chamber this throat cached, or {@code null} when the last scan found none to price. */
    @Nullable
    public PlasmaChamber chamber() {
        return chamber;
    }

    /**
     * The chamber's wall loading as a fraction of its {@code w_cap}: the ABSORBED share while the
     * wall holds, the whole INCIDENT share once it does not — the gauge climbs at a collapse
     * because that is what the structure is now taking.
     */
    public double chamberLoadingFraction() {
        if (chamber == null || chamber.motorsInWall() != 1 || chamber.fieldAreaSquareMetres() <= 0) {
            return 0;
        }
        double wallCapacity = chamber.estimate().wallCapacityWattsPerSquareMetre();
        if (!(wallCapacity > 0) || !(tapPower > 0)) {
            return 0;
        }
        double radiatedShare = 1 - BlockPlasmaTorchMotor.ETA;
        double share = chamberWallUp ? BlockPlasmaTorchMotor.ABSORBED_FRACTION * radiatedShare : radiatedShare;
        return share * tapPower / chamber.fieldAreaSquareMetres() / wallCapacity;
    }

    /** m² of field surface per unit, for the maintenance draw the units split between them. */
    public double maintenanceAreaPerUnit() {
        if (chamber == null || chamber.units().isEmpty()) {
            return 0;
        }
        return chamber.fieldAreaSquareMetres() / chamber.units().size();
    }

    @Override
    public int getPendingHeat() {
        return pendingHeat;
    }

    @Override
    public int takeHeat(int amount) {
        int taken = Math.max(0, Math.min(amount, pendingHeat));
        pendingHeat -= taken;
        return taken;
    }

    @SuppressWarnings("unchecked")
    @Override
    public boolean hasCapability(@Nonnull Capability<?> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityHeatEmitter.HEAT_EMITTER) {
            return true;
        }
        return super.hasCapability(capability, facing);
    }

    @Nullable
    @Override
    public <T> T getCapability(@Nonnull Capability<T> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityHeatEmitter.HEAT_EMITTER) {
            return (T) this;
        }
        return super.getCapability(capability, facing);
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        super.readFromNBT(compound);
        // Nothing of the chamber survives a reload as data, because all of it survives as blocks:
        // the scan re-reads the world on load.
        scanDirty = true;
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        super.writeToNBT(compound);
        if (pendingHeat > 0) {
            LogManager.getLogger().debug("plasma torch at {} held {} uncollected heat on save", pos, pendingHeat);
        }
        return compound;
    }
}
