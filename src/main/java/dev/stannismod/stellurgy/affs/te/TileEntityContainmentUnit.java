package dev.stannismod.stellurgy.affs.te;

import dev.stannismod.stellurgy.affs.block.BlockContainmentUnit;
import dev.stannismod.stellurgy.affs.config.ModConfig;
import dev.stannismod.stellurgy.api.propulsion.ContainmentDraw;
import dev.stannismod.stellurgy.block.BlockPlasmaTorchMotor;
import dev.stannismod.stellurgy.block.PlasmaChamber;
import dev.stannismod.stellurgy.subsystem.heat.WasteHeat;
import dev.stannismod.stellurgy.api.capability.CapabilityHeatEmitter;
import dev.stannismod.stellurgy.api.capability.IHeatEmitter;
import dev.stannismod.stellurgy.tile.TilePlasmaTorchPart;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.EnergyStorage;
import org.apache.logging.log4j.LogManager;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;

/**
 * The containment unit's runtime: a store, a draw, and the failure ladder that reads both (C32).
 * Everything chamber-level — the field surface it covers, the wall's loading, whether the chamber's
 * wall holds at all — is read from the throat's tile, which owns the construction estimate's cache;
 * this tile owns only what is its own: the FE it converts, the store the wall lives on, and the
 * rung the store puts it on.
 *
 * <p>The unit never joins a network of any kind. It is a component: FE arrives through its
 * capability, the wall's heat leaves through its waste-heat capability from beside whatever loop
 * touches it, and its state leaves only as gauges on the client and chat at the crew.</p>
 */
public class TileEntityContainmentUnit extends TileEntity implements ITickable, IHeatEmitter {

    /**
     * How many wall blocks one load-time walk will cross looking for this chamber's throat. The
     * wall is connected by construction; a walk that crosses this many has left any chamber this
     * unit belongs to.
     */
    private static final int THROAT_WALK_LIMIT = 128;

    /** The wall's own FE intake: one tick of conversion, no hoarding. */
    private final EnergyStorage feStore = new EnergyStorage(Math.max(1, ModConfig.containmentFeBuffer));
    /** The wall's life: shield energy, converted from FE 1:1, spent on maintenance and recovery. */
    private double seStore;
    /** Whether THIS unit's wall is up. One failed unit breaches the chamber's wall. */
    private boolean wallUp;
    /** The throat this unit's chamber opens through; bound by the throat's scan, or by its own walk. */
    @Nullable
    private BlockPos throatPos;
    /** The store on the previous tick, for the falling-store warning cause. */
    private double lastSeStore;
    /** When the current warning condition started, in world ticks; negative when none is held. */
    private long warningSince = -1;
    /** Whether the unit is on the warning rung this tick — the GUI's and the chat's one answer. */
    private boolean warningRung;

    private final WasteHeat wasteHeat = new WasteHeat();
    private int syncCountdown = 20;
    /** The wall state as last replicated; a transition syncs immediately, gauges every twenty ticks. */
    private boolean lastSyncedWallUp;
    // Gauges, replicated for the client GUI.
    private double loadingFraction;
    private double storeCapacity;
    private double drawLastTick;
    private int feConvertedLastTick;

    @Override
    public void update() {
        if (world == null || world.isRemote) {
            return;
        }
        drawLastTick = 0;
        feConvertedLastTick = 0;

        TilePlasmaTorchPart throat = resolveThroat();
        int tier = tier();
        double tierFactor = 1 + ModConfig.emitterThroughputTierStep * tier;
        storeCapacity = ContainmentDraw.storeCapacity(ModConfig.containmentStorePerUnit, tierFactor);
        double conversion = ContainmentDraw.conversionPerTick(ModConfig.containmentConversionPerTick, tierFactor);
        double activation = ContainmentDraw.activationSe(storeCapacity, ModConfig.containmentActivationThreshold);
        loadingFraction = throat == null ? 0 : throat.chamberLoadingFraction();

        // The generator: FE to shield energy, 1:1, while a chamber owns this unit. An unbound unit
        // has no wall to feed and converts nothing.
        if (throat != null) {
            int wanted = (int) Math.min(conversion, Math.max(0, storeCapacity - seStore));
            int feTaken = feStore.extractEnergy(wanted, false);
            if (feTaken > 0) {
                seStore += feTaken;
                feConvertedLastTick = feTaken;
                wasteHeat.spend(feTaken);
            }
        }

        // The draw: maintenance for the wall's surface while THIS unit's own wall is up and bound to
        // a chamber — a breached chamber does not release a unit's own field, any more than a
        // generator's coil is free because the neighbours went dark — and recovery for the loading
        // the chamber's wall is absorbing, paid only while the chamber holds: with the wall breached
        // the incident share lands on the solid wall as heat, and the field program recoheres nothing.
        boolean chamberUp = throat != null && throat.isChamberWallUp();
        double maintenance = 0;
        double recovery = 0;
        if (throat != null && wallUp) {
            PlasmaChamber chamber = throat.chamber();
            maintenance = chamber == null ? 0 : ContainmentDraw.maintenancePerTickPerUnit(
                    chamber.fieldAreaSquareMetres(), chamber.units().size(),
                    ModConfig.containmentMaintenancePerSquareMetre);
        }
        if (chamberUp) {
            recovery = ContainmentDraw.recoveryPerTickPerUnit(loadingFraction,
                    ModConfig.containmentRecoveryPerUnit, tierFactor);
        }
        drawLastTick = maintenance + recovery;
        seStore = Math.max(0, seStore - drawLastTick);

        // The ladder. A raised wall holds until the store is empty; a fallen one re-raises only at
        // the activation energy — re-raising is a real refill, and the plasma must be re-lit after
        // it, which is the survey's cadence and not this tile's to hurry.
        boolean nowUp = ContainmentDraw.shouldHoldWall(seStore, activation, wallUp);
        if (wallUp && !nowUp) {
            reportToCrew("chat.affs.containment_lost");
            LogManager.getLogger().info("containment unit at {} lost its wall — chamber exposed", pos);
        }
        wallUp = nowUp;

        warnIfNeeded(throat);
        lastSeStore = seStore;

        if (--syncCountdown <= 0 || wallUp != lastSyncedWallUp) {
            syncCountdown = 20;
            lastSyncedWallUp = wallUp;
            syncToClient();
        }
    }

    private void warnIfNeeded(@Nullable TilePlasmaTorchPart throat) {
        if (throat == null) {
            warningSince = -1;
            warningRung = false;
            return;
        }
        warningRung = ContainmentDraw.isWarning(loadingFraction,
                ModConfig.containmentWarningLoadingFraction, seStore, storeCapacity,
                ModConfig.containmentWarningStoreFraction, seStore < lastSeStore);
        if (!warningRung) {
            warningSince = -1;
            return;
        }
        long now = world.getTotalWorldTime();
        if (warningSince < 0) {
            warningSince = now;
            return;
        }
        long held = now - warningSince;
        long interval = Math.max(1, ModConfig.containmentWarningIntervalTicks);
        if (held >= interval && held % interval == 0) {
            reportToCrew(loadingFraction > ModConfig.containmentWarningLoadingFraction
                    ? "chat.affs.containment_loading_warning" : "chat.affs.containment_store_warning");
        }
    }

    /** Say something at the crew within earshot of the unit — the control system argues, never refuses. */
    private void reportToCrew(String key) {
        AxisAlignedBB earshot = new AxisAlignedBB(pos).grow(32.0D);
        for (EntityPlayer player : world.getEntitiesWithinAABB(EntityPlayer.class, earshot)) {
            player.sendMessage(new TextComponentTranslation(key));
        }
    }

    @Nullable
    private TilePlasmaTorchPart resolveThroat() {
        if (throatPos == null) {
            findThroat();
        }
        if (throatPos == null) {
            return null;
        }
        TileEntity te = world.getTileEntity(throatPos);
        if (!(te instanceof TilePlasmaTorchPart)) {
            // The throat is gone; the memory of it dies with this read.
            throatPos = null;
            return null;
        }
        return (TilePlasmaTorchPart) te;
    }

    /**
     * Walk the wall this unit stands in, once, looking for the chamber's throat. A unit placed
     * after the throat's last scan binds itself by announcing where it is: the throat re-scans on
     * the next tick and the estimate includes it from then on.
     */
    private void findThroat() {
        Set<BlockPos> seen = new HashSet<>();
        seen.add(pos);
        java.util.ArrayList<BlockPos> frontier = new java.util.ArrayList<>();
        frontier.add(pos);
        while (!frontier.isEmpty() && seen.size() < THROAT_WALK_LIMIT) {
            BlockPos at = frontier.remove(frontier.size() - 1);
            for (net.minecraft.util.EnumFacing side : net.minecraft.util.EnumFacing.values()) {
                BlockPos next = at.offset(side);
                if (!seen.add(next)) {
                    continue;
                }
                if (world.getBlockState(next).getBlock() instanceof BlockPlasmaTorchMotor) {
                    throatPos = next;
                    TileEntity te = world.getTileEntity(next);
                    if (te instanceof TilePlasmaTorchPart) {
                        ((TilePlasmaTorchPart) te).markScanDirty();
                    }
                    return;
                }
                if (PlasmaChamber.isWallMember(world.getBlockState(next).getBlock())) {
                    frontier.add(next);
                }
            }
        }
    }

    /** The throat's scan found this unit in its chamber's wall. */
    public void bindThroat(BlockPos throat) {
        this.throatPos = throat;
    }

    /** Whether this unit's wall is up — the fact the throat's aggregation reads. */
    public boolean isWallUp() {
        return wallUp;
    }

    private int tier() {
        IBlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof BlockContainmentUnit && state.getPropertyKeys()
                .contains(BlockContainmentUnit.TIER)) {
            return state.getValue(BlockContainmentUnit.TIER);
        }
        return 0;
    }

    public double getStoreSe() {
        return seStore;
    }

    public double getStoreCapacitySe() {
        return storeCapacity;
    }

    public double getLoadingFraction() {
        return loadingFraction;
    }

    public double getDrawLastTick() {
        return drawLastTick;
    }

    public int getFeConvertedLastTick() {
        return feConvertedLastTick;
    }

    /** Whether the unit is on the warning rung — the one answer both the chat and the GUI read. */
    public boolean isOnWarningRung() {
        return warningRung;
    }

    @Override
    public int getPendingHeat() {
        return wasteHeat.getPendingHeat();
    }

    @Override
    public int takeHeat(int amount) {
        return wasteHeat.takeHeat(amount);
    }

    @SuppressWarnings("unchecked")
    @Override
    public boolean hasCapability(@Nonnull Capability<?> capability, @Nullable net.minecraft.util.EnumFacing facing) {
        if (capability == CapabilityEnergy.ENERGY || capability == CapabilityHeatEmitter.HEAT_EMITTER) {
            return true;
        }
        return super.hasCapability(capability, facing);
    }

    @Nullable
    @Override
    public <T> T getCapability(@Nonnull Capability<T> capability, @Nullable net.minecraft.util.EnumFacing facing) {
        if (capability == CapabilityEnergy.ENERGY) {
            return (T) feStore;
        }
        if (capability == CapabilityHeatEmitter.HEAT_EMITTER) {
            return (T) this;
        }
        return super.getCapability(capability, facing);
    }

    @Nonnull
    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        super.writeToNBT(compound);
        compound.setDouble("seStore", seStore);
        compound.setBoolean("wallUp", wallUp);
        // Replicated, not merely saved: this tag is also the client's update tag, and the gauges are
        // what the GUI reads.
        compound.setDouble("gaugeLoading", loadingFraction);
        compound.setDouble("gaugeCapacity", storeCapacity);
        compound.setDouble("gaugeDraw", drawLastTick);
        compound.setInteger("gaugeFe", feConvertedLastTick);
        compound.setBoolean("gaugeWarning", warningRung);
        return compound;
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        super.readFromNBT(compound);
        seStore = Math.max(0, compound.getDouble("seStore"));
        wallUp = compound.getBoolean("wallUp");
        loadingFraction = Math.max(0, compound.getDouble("gaugeLoading"));
        storeCapacity = Math.max(0, compound.getDouble("gaugeCapacity"));
        drawLastTick = Math.max(0, compound.getDouble("gaugeDraw"));
        feConvertedLastTick = Math.max(0, compound.getInteger("gaugeFe"));
        warningRung = compound.getBoolean("gaugeWarning");
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return writeToNBT(new NBTTagCompound());
    }

    @Override
    public void handleUpdateTag(NBTTagCompound tag) {
        readFromNBT(tag);
    }

    @Nullable
    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        handleUpdateTag(pkt.getNbtCompound());
    }

    private void syncToClient() {
        markDirty();
        IBlockState state = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, state, state, 2);
    }
}
