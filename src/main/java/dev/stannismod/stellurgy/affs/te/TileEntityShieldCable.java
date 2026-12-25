package dev.stannismod.stellurgy.affs.te;

import dev.stannismod.stellurgy.affs.block.BlockFieldGenerator;
import dev.stannismod.stellurgy.affs.block.BlockShieldCable;
import dev.stannismod.stellurgy.affs.config.ModConfig;
import dev.stannismod.stellurgy.affs.world.shield.ShieldCondition;
import dev.stannismod.stellurgy.affs.world.shield.ShieldNetworkManager;
import net.minecraft.block.state.IBlockState;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemCable;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;

import javax.annotation.Nullable;

public class TileEntityShieldCable extends TileEntity implements ITickable, ISubsystemCable {

    private static final int CLIENT_SYNC_BASE_INTERVAL_TICKS = 20;
    private static final int CLIENT_SYNC_JITTER_TICKS = 10;
    private int clientSyncCountdown = -1;
    private boolean clientSyncQueued = false;

    private boolean componentConnected = false;
    private int componentStatus = 0;
    private int componentCableCount = 0;
    private int componentSourceCount = 0;
    private int componentSinkCount = 0;
    private int componentSourceAvailable = 0;
    private int componentSinkRequested = 0;
    private int componentCableCapacity = 0;
    private int componentDeliveredFlow = 0;
    private int componentSaturatedCables = 0;
    private int componentBottleneckUtilizationPermille = 0;
    private int componentAnchorX = 0;
    private int componentAnchorY = 0;
    private int componentAnchorZ = 0;
    private int componentBottleneckX = 0;
    private int componentBottleneckY = 0;
    private int componentBottleneckZ = 0;

    @Override
    public void update() {
        if (world == null || world.isRemote) {
            return;
        }
        queueClientSync();
        tickClientSync();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager.of(world).register(this);
            SubsystemNetworkManager.of(world).markDirty(ShieldNetworkManager.DOMAIN, world);
            if (dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem.LOG != null) {
                dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem.LOG.info("[ShieldNetwork] load cable at {} dim={}", pos, world.provider.getDimension());
            }
        }
    }

    @Override
    public void invalidate() {
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager.of(world).unregister(this);
            SubsystemNetworkManager.of(world).markDirty(ShieldNetworkManager.DOMAIN, world);
            if (dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem.LOG != null) {
                dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem.LOG.info("[ShieldNetwork] invalidate cable at {} dim={}", pos, world.provider.getDimension());
            }
        }
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager.of(world).unregister(this);
            SubsystemNetworkManager.of(world).markDirty(ShieldNetworkManager.DOMAIN, world);
            if (dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem.LOG != null) {
                dev.stannismod.stellurgy.affs.AdvancedForceFieldSystem.LOG.info("[ShieldNetwork] chunk unload cable at {} dim={}", pos, world.provider.getDimension());
            }
        }
        super.onChunkUnload();
    }

    @Override
    public SubsystemNetworkDomain getNetworkDomain() {
        return ShieldNetworkManager.DOMAIN;
    }

    @Override
    public BlockPos getNodePos() {
        return pos;
    }

    @Override
    public net.minecraft.world.World getNodeWorld() {
        return world;
    }

    @Override
    public int getThroughputPerTick() {
        // Transport is meant to be the limiter of LAST resort: the tier-0 base sits well above one
        // emitter's recharge base, and scaling both by the same tier step keeps that ratio at every tier
        // while a higher-tier trunk carries more. Scaled by condition too: a shot-up line carries less.
        return ShieldCondition.derate(world, pos, ratedThroughputPerTick());
    }

    /** Undamaged transport rating at this cable's block tier, in shield energy per tick. */
    private int ratedThroughputPerTick() {
        return ShieldCondition.scaledByTier(ModConfig.cableThroughputPerTick, getTier(),
                ModConfig.emitterThroughputTierStep);
    }

    private int getTier() {
        if (world == null) {
            return 0;
        }
        IBlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof BlockShieldCable) {
            int tier = state.getValue(BlockShieldCable.TIER);
            return Math.max(0, Math.min(BlockFieldGenerator.TIER_COUNT - 1, tier));
        }
        return 0;
    }

    @Override
    public void addTransferred(int amount) {
        // The cable tracks throughput through network statistics, not local accumulation.
    }

    /**
     * The network's report, as the shared primitive delivers it. A cable is the block a player looks
     * at to ask "why is this network not keeping up", so it mirrors the whole component readout.
     * <p>
     * The readout is unpacked into fields here rather than kept as the state object: these values
     * are what goes over the wire and into NBT, and the client half of this tile has no network to
     * read, only the fields it was sent.
     */
    @Override
    public void onNetworkStats(SubsystemNetworkState state) {
        BlockPos safeAnchor = state.getRoot() == null ? BlockPos.ORIGIN : state.getRoot();
        BlockPos safeBottleneck = state.getBottleneck() == null ? BlockPos.ORIGIN : state.getBottleneck();
        boolean changed = componentConnected != state.isConnected()
                || componentStatus != state.getStatus()
                || componentCableCount != state.getCableCount()
                || componentSourceCount != state.getSourceCount()
                || componentSinkCount != state.getSinkCount()
                || componentSourceAvailable != state.getSourceAvailable()
                || componentSinkRequested != state.getSinkRequested()
                || componentCableCapacity != state.getCableCapacity()
                || componentDeliveredFlow != state.getDeliveredFlow()
                || componentSaturatedCables != state.getSaturatedCables()
                || componentBottleneckUtilizationPermille != state.getBottleneckUtilizationPermille()
                || componentAnchorX != safeAnchor.getX()
                || componentAnchorY != safeAnchor.getY()
                || componentAnchorZ != safeAnchor.getZ()
                || componentBottleneckX != safeBottleneck.getX()
                || componentBottleneckY != safeBottleneck.getY()
                || componentBottleneckZ != safeBottleneck.getZ();

        componentConnected = state.isConnected();
        componentStatus = state.getStatus();
        componentCableCount = state.getCableCount();
        componentSourceCount = state.getSourceCount();
        componentSinkCount = state.getSinkCount();
        componentSourceAvailable = state.getSourceAvailable();
        componentSinkRequested = state.getSinkRequested();
        componentCableCapacity = state.getCableCapacity();
        componentDeliveredFlow = state.getDeliveredFlow();
        componentSaturatedCables = state.getSaturatedCables();
        componentBottleneckUtilizationPermille = state.getBottleneckUtilizationPermille();
        componentAnchorX = safeAnchor.getX();
        componentAnchorY = safeAnchor.getY();
        componentAnchorZ = safeAnchor.getZ();
        componentBottleneckX = safeBottleneck.getX();
        componentBottleneckY = safeBottleneck.getY();
        componentBottleneckZ = safeBottleneck.getZ();

        if (changed) {
            markDirty();
            queueClientSync();
        }
    }

    public String getNetworkStatusText() {
        switch (componentStatus) {
            case 1:
                return "disconnected";
            case 2:
                return "source-limited";
            case 3:
                return "sink-limited";
            case 4:
                return "cable-limited";
            case 5:
                return "balanced";
            default:
                return componentConnected ? "unknown" : "disconnected";
        }
    }

    public String getComponentAnchorString() {
        return componentAnchorX + ", " + componentAnchorY + ", " + componentAnchorZ;
    }

    public int getComponentCableCount() {
        return componentCableCount;
    }

    public int getComponentSourceCount() {
        return componentSourceCount;
    }

    public int getComponentSinkCount() {
        return componentSinkCount;
    }

    public int getComponentSourceAvailable() {
        return componentSourceAvailable;
    }

    public int getComponentSinkRequested() {
        return componentSinkRequested;
    }

    public int getComponentCableCapacity() {
        return componentCableCapacity;
    }

    public int getComponentDeliveredFlow() {
        return componentDeliveredFlow;
    }

    public int getComponentSaturatedCables() {
        return componentSaturatedCables;
    }

    public String getBottleneckCableString() {
        return componentBottleneckX + ", " + componentBottleneckY + ", " + componentBottleneckZ;
    }

    public String getBottleneckUtilizationText() {
        return (componentBottleneckUtilizationPermille / 10.0D) + "%";
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        super.writeToNBT(compound);
        compound.setBoolean("componentConnected", componentConnected);
        compound.setInteger("componentStatus", componentStatus);
        compound.setInteger("componentCableCount", componentCableCount);
        compound.setInteger("componentSourceCount", componentSourceCount);
        compound.setInteger("componentSinkCount", componentSinkCount);
        compound.setInteger("componentSourceAvailable", componentSourceAvailable);
        compound.setInteger("componentSinkRequested", componentSinkRequested);
        compound.setInteger("componentCableCapacity", componentCableCapacity);
        compound.setInteger("componentDeliveredFlow", componentDeliveredFlow);
        compound.setInteger("componentSaturatedCables", componentSaturatedCables);
        compound.setInteger("componentBottleneckUtilizationPermille", componentBottleneckUtilizationPermille);
        compound.setInteger("componentAnchorX", componentAnchorX);
        compound.setInteger("componentAnchorY", componentAnchorY);
        compound.setInteger("componentAnchorZ", componentAnchorZ);
        compound.setInteger("componentBottleneckX", componentBottleneckX);
        compound.setInteger("componentBottleneckY", componentBottleneckY);
        compound.setInteger("componentBottleneckZ", componentBottleneckZ);
        return compound;
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        super.readFromNBT(compound);
        componentConnected = compound.getBoolean("componentConnected");
        componentStatus = compound.getInteger("componentStatus");
        componentCableCount = compound.getInteger("componentCableCount");
        componentSourceCount = compound.getInteger("componentSourceCount");
        componentSinkCount = compound.getInteger("componentSinkCount");
        componentSourceAvailable = compound.getInteger("componentSourceAvailable");
        componentSinkRequested = compound.getInteger("componentSinkRequested");
        componentCableCapacity = compound.getInteger("componentCableCapacity");
        componentDeliveredFlow = compound.getInteger("componentDeliveredFlow");
        componentSaturatedCables = compound.getInteger("componentSaturatedCables");
        componentBottleneckUtilizationPermille = compound.getInteger("componentBottleneckUtilizationPermille");
        componentAnchorX = compound.getInteger("componentAnchorX");
        componentAnchorY = compound.getInteger("componentAnchorY");
        componentAnchorZ = compound.getInteger("componentAnchorZ");
        componentBottleneckX = compound.getInteger("componentBottleneckX");
        componentBottleneckY = compound.getInteger("componentBottleneckY");
        componentBottleneckZ = compound.getInteger("componentBottleneckZ");
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return writeToNBT(new NBTTagCompound());
    }

    @Nullable
    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        readFromNBT(pkt.getNbtCompound());
    }

    private void syncToClient() {
        if (world == null || world.isRemote) {
            return;
        }
        world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
    }

    private void queueClientSync() {
        if (world == null || world.isRemote) {
            return;
        }
        if (!clientSyncQueued) {
            clientSyncQueued = true;
            clientSyncCountdown = CLIENT_SYNC_BASE_INTERVAL_TICKS - 1 + world.rand.nextInt(CLIENT_SYNC_JITTER_TICKS + 1);
        }
    }

    private void tickClientSync() {
        if (world == null || world.isRemote || !clientSyncQueued) {
            return;
        }
        if (clientSyncCountdown > 0) {
            clientSyncCountdown--;
            return;
        }
        syncToClient();
        clientSyncQueued = false;
        clientSyncCountdown = -1;
    }
}
