package dev.stannismod.stellurgy.tile.multiblock.machine;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.environment.ComparatorModel;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.environment.EnvironmentSampler;
import dev.stannismod.stellurgy.environment.EventTriggerLaw;
import dev.stannismod.stellurgy.environment.LocalEnvironment;
import dev.stannismod.stellurgy.environment.Magnetotail;
import dev.stannismod.stellurgy.environment.MagnetotailPredicate;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.SaddlePredicate;
import dev.stannismod.stellurgy.environment.TailEventModel;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergy;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.cap.ForgePowerCapability;
import dev.stannismod.stellurgy.libvulpes.block.BlockTile;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.tile.TilePointer;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileInputHatch;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileOutputHatch;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleText;
import dev.stannismod.stellurgy.libvulpes.util.IAdjBlockUpdate;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import dev.stannismod.stellurgy.libvulpes.util.MultiBattery;
import dev.stannismod.stellurgy.libvulpes.util.UniversalBattery;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.satellite.SatelliteLife;
import dev.stannismod.stellurgy.space.BlockDelta;
import dev.stannismod.stellurgy.space.CellWorldMapper;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SpaceManager;
import dev.stannismod.stellurgy.space.SpaceSlotPool;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * The controller of the built differential comparator (the comparator instrument's `[BEH]`
 * mechanics live in its subsystem doc and contract C37).
 *
 * <p><b>Parametric geometry, real blocks.</b> The controller stands between two arm heads along
 * its horizontal {@code FACING}: the reference arm one block in front at {@code C + front}, the
 * measurement arm at {@code C - d*front} ({@code d >= 2}), with libVulpes structure blocks filling
 * every beam cell between the controller and the measurement arm. Formation checks the real
 * blocks in loaded chunks and never swaps a block for a placeholder or phantom; breaking any
 * beam block or an arm unforms the machine on its next check. Baseline is the measured world
 * separation of the two arm blocks in metres (WORLD blocks); reference-arm isolation is the
 * count of isolation blocks on the reference arm's face neighbours; dynamic range comes from
 * the base range plus range modules on the measurement arm's face neighbours.</p>
 *
 * <p><b>One window function for manual and plan.</b> A window integrates on consecutive powered,
 * formed, enabled ticks of the environment clock ({@code SpaceSubsystem.spaceClock()}, C16's one
 * space clock). Only single-step advances of that clock count: a standing clock charges nothing
 * and a clock jump re-anchors the window without crediting the skipped span. Its length is either
 * a fixed dwell in space ticks or the shortest whole-tick window reaching a target uncertainty;
 * a target at or below the systematic floor refuses with {@code TARGET_UNATTAINABLE} instead of
 * promising an infinite wait. On completion the window calls {@link ComparatorModel#read} once and
 * hands a recorded reading to the slotted {@link IMeasurementCarrier} only on {@code RECORDED};
 * refusals leave the carrier untouched and are reported in the window status. The plan mode runs
 * a declared cycle of controls through the SAME window step as manual mode and advances to the
 * next control only after a RECORDED window; manual mode never changes control on its own and
 * never advances the plan step.</p>
 *
 * <p><b>Reload and relocation safety.</b> In-progress window progress is never carried across a
 * load: {@link #readFromNBT} restarts integration from zero at the moment the world resumes, so
 * an unloaded interval is never credited as dwell and no sample can be duplicated. Consecutive
 * completed windows carry distinct space-clock end ticks, and {@code GRAVITY_GRADIENT} is a
 * STOCHASTIC quantity, so the carrier retains the whole series.</p>
 */
public class TileComparatorController extends TileMultiBlock
        implements ITickable, IUniversalEnergy, IAdjBlockUpdate, IInventory, IModularInventory {

    /**
     * How the controller chooses and bounds integration windows: a fixed manual control, a declared
     * control plan, or locally triggered windows armed from the site's own observed {@code |B|}.
     */
    public enum PlanMode {
        MANUAL, PLAN, TRIGGERED
    }

    public static final String NBT_CARRIER = "comparatorCarrier";
    public static final String NBT_ENABLED = "comparatorEnabled";
    public static final String NBT_PLAN_MODE = "comparatorPlanMode";
    public static final String NBT_DWELL_TICKS = "comparatorDwellTicks";
    public static final String NBT_TARGET_UNCERTAINTY = "comparatorTargetUncertainty";
    public static final String NBT_MANUAL_CONTROL = "comparatorManualControl";
    public static final String NBT_PLAN_CONTROLS = "comparatorPlanControls";
    public static final String NBT_PLAN_STEP = "comparatorPlanStep";
    public static final String NBT_STORED_FE = "comparatorStoredFe";
    public static final String NBT_LAST_WINDOW_STATUS = "comparatorLastWindowStatus";
    public static final String NBT_LAST_WINDOW_REASON = "comparatorLastWindowReason";
    public static final String NBT_LAST_WINDOW_OVERRANGE = "comparatorLastWindowOverrange";
    public static final String NBT_LAST_WINDOW_END_TICK = "comparatorLastWindowEndTick";
    public static final String NBT_LAST_RECORDED_VALUE = "comparatorLastRecordedValue";
    public static final String NBT_LAST_RECORDED_UNCERTAINTY = "comparatorLastRecordedUncertainty";
    public static final String NBT_LAST_RECORDED_SIGNAL = "comparatorLastRecordedSignal";
    public static final String NBT_LAST_RECORDED_TICK = "comparatorLastRecordedTick";
    public static final String NBT_RECORDS_WRITTEN = "comparatorRecordsWritten";
    public static final String NBT_INTEGRATION_TICKS = "comparatorIntegrationTicks";
    public static final String NBT_OVERRANGE_REFUSALS = "comparatorOverrangeRefusals";
    public static final String NBT_LAST_SYSTEMATIC_FLOOR = "comparatorLastSystematicFloor";
    public static final String NBT_LAST_WINDOW_RESIDUAL = "comparatorLastWindowResidual";
    /** Console-screen sync keys; {@code readFromNBT} resets the window figures after loading them,
     *  so what they carry never survives as credited progress. */
    public static final String NBT_OPERATING_STATUS = "comparatorOperatingStatus";
    public static final String NBT_WINDOW_ELAPSED = "comparatorWindowElapsed";
    public static final String NBT_PLANNED_WINDOW = "comparatorPlannedWindow";
    public static final String NBT_BASELINE_M = "comparatorBaselineM";
    public static final String NBT_MAX_FE = "comparatorMaxFe";

    /** Interval between background structure re-checks, in game ticks (one second at 20 TPS). */
    public static final int STRUCTURE_RECHECK_INTERVAL = 20;

    private final MultiBattery batteries = new MultiBattery();
    private final IItemHandler itemHandler = new InvWrapper(this);
    private final List<BlockPos> linkedHatches = new ArrayList<>();
    private final List<ControlConfiguration> planControls = new ArrayList<>(
            Arrays.asList(ControlConfiguration.NOMINAL, ControlConfiguration.FIELD_OFF));

    private ItemStack carrier = ItemStack.EMPTY;
    private boolean machineEnabled;
    private PlanMode planMode = PlanMode.MANUAL;
    private long dwellTicks;
    private double targetUncertaintyS2;
    private ControlConfiguration manualControl = ControlConfiguration.NOMINAL;
    private int planStep;

    /** Live operating state, recomputed on every server tick. */
    private String operatingStatus = "UNFORMED";
    /** Last completed integration window's outcome and flags. */
    private String lastWindowStatus = "";
    private String lastWindowReason = "";
    private boolean lastWindowOverrange;
    private long lastWindowEndTick = -1L;
    /** Last RECORDED reading's numbers — never overwritten by a refusal. */
    private double lastRecordedValue;
    private double lastRecordedUncertainty;
    private String lastRecordedSignal = ComparatorModel.SignalState.NO_READING.name();
    private long lastRecordedTick = -1L;
    private long recordsWritten;
    private long integrationTicksTotal;
    private long overrangeRefusals;
    private double lastSystematicFloorS2;
    private double lastWindowResidualS2 = Double.NaN;

    /** Transient last environment-clock tick integrated (Long.MIN_VALUE = window not anchored). */
    private long lastIntegratedSpaceTick = Long.MIN_VALUE;
    private long windowElapsedTicks;
    private long plannedWindowTicks;
    private int ticksSinceStructureCheck;
    private BlockPos referenceArmPos;
    private BlockPos measurementArmPos;
    private double baselineM;
    private int isolationUnits;
    private int rangeModules;

    /** Derived body environment, kept while its derivation inputs stand; a query reading time from its own tick argument. */
    @Nullable
    private transient PlanetEnvironment cachedBodyEnvironment;
    @Nullable
    private transient String cachedBodyEnvironmentKey;

    /** Forge Energy view over this tile's battery so survival generators can charge it (never persisted). */
    private final IEnergyStorage forgeEnergyStorage = new ForgePowerCapability(this);

    /** Transient local pre-trigger baseline samples (tesla); never saved to NBT and never replayed. */
    private transient final List<Double> triggerRing = new ArrayList<>();
    /** Space tick of the newest entry in {@link #triggerRing}, or Long.MIN_VALUE when empty. */
    private transient long lastRingSpaceTick = Long.MIN_VALUE;
    /** Whether a locally triggered window is currently open. */
    private transient boolean triggeredWindowRunning;
    /** Baseline mean {@code |B|} (tesla) measured from pre-trigger samples when this window armed. */
    private transient double triggerReferenceB;
    /** Space tick on which the open triggered window was anchored, or -1. */
    private transient long triggerStartSpaceTick = -1L;
    /** Space tick on which the last triggered window closed or aborted, or -1 (none since reset). */
    private transient long lastClosedSpaceTick = -1L;

    /** Transient slot-world hold state — never written into tile NBT (the Forge ticket carries its own). */
    private transient ForgeChunkManager.Ticket holdTicket;
    private transient GalacticCoord heldSlotCell;
    private transient String heldShipId;
    private transient boolean holdTicketWarned;
    private transient boolean holdSlotWarned;
    private transient final Set<ChunkPos> holdForcedChunks = new HashSet<>();
    /** Last chat readout line emitted by handlePlayerUse on the server (diagnostic/readback only). */
    private transient String lastReadoutLine = "";

    public TileComparatorController() {
        super();
        StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();
        this.dwellTicks = Math.max(1L, cfg.comparatorDefaultDwellTicks);
        this.batteries.addBattery(new UniversalBattery(cfg.comparatorBatteryCapacityRF));
    }

    // ── Structure: parametric, never placeholder-swapped ───────────────────────────

    @Override
    public void onLoad() {
        super.onLoad();
        if (world != null && !world.isRemote) {
            ticksSinceStructureCheck = 0;
        }
    }

    @Override
    public void onAdjacentBlockUpdated() {
        if (world != null && !world.isRemote) {
            attemptCompleteStructure(world.getBlockState(pos));
        }
    }

    /**
     * Checks the real blocks of the parametric build and updates formation, measured baseline,
     * isolation, range and linked hatches. Reuses {@link #isComplete()}'s libVulpes meaning while
     * replacing the fixed-template walk with a geometric one. Never alters a structure block.
     */
    @Override
    public boolean attemptCompleteStructure(IBlockState state) {
        if (world == null || world.isRemote) {
            return isComplete();
        }
        if (state == null || state.getBlock() != StellurgyBlocks.blockComparatorController) {
            setComplete(false);
            canRender = false;
            return false;
        }
        partChunkAbsent = false;
        EnumFacing front = getFrontDirection(state);
        BlockPos ref = pos.offset(front);
        StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();

        BlockPos meas = null;
        if (!world.isBlockLoaded(ref, false)) {
            partChunkAbsent = true;
        } else if (world.getBlockState(ref).getBlock() == StellurgyBlocks.blockComparatorArm) {
            EnumFacing back = front.getOpposite();
            int maxD = Math.max(2, cfg.comparatorMaxBaselineBlocks);
            boolean beamIntact = true;
            for (int d = 1; d <= maxD; d++) {
                BlockPos at = pos.offset(back, d);
                if (!world.isBlockLoaded(at, false)) {
                    partChunkAbsent = true;
                    beamIntact = false;
                    break;
                }
                Block block = world.getBlockState(at).getBlock();
                if (d >= 2 && block == StellurgyBlocks.blockComparatorArm) {
                    meas = at;
                    break;
                }
                if (block != LibVulpesBlocks.blockStructureBlock) {
                    beamIntact = false;
                    break;
                }
            }
        }

        if (partChunkAbsent) {
            // A chunk behind the arms is not in memory: formation is unknown, never declared broken.
            return isComplete();
        }

        boolean wasComplete = isComplete();
        BlockPos oldRef = referenceArmPos;
        BlockPos oldMeas = measurementArmPos;
        double oldBaseline = baselineM;
        int oldIsolation = isolationUnits;
        int oldRange = rangeModules;

        unlinkHatches();
        resetCache();

        if (meas == null) {
            setComplete(false);
            canRender = false;
            referenceArmPos = null;
            measurementArmPos = null;
            baselineM = 0d;
            isolationUnits = 0;
            rangeModules = 0;
        } else {
            referenceArmPos = ref;
            measurementArmPos = meas;
            baselineM = Math.sqrt(ref.distanceSq(meas));
            isolationUnits = countComponentNeighbours(ref, StellurgyBlocks.blockComparatorIsolation);
            rangeModules = countComponentNeighbours(meas, StellurgyBlocks.blockComparatorRange);
            setComplete(true);
            canRender = true;
            linkHatches();
        }

        if (wasComplete != isComplete() || oldBaseline != baselineM
                || oldIsolation != isolationUnits || oldRange != rangeModules
                || (oldRef == null ? referenceArmPos != null : !oldRef.equals(referenceArmPos))
                || (oldMeas == null ? measurementArmPos != null : !oldMeas.equals(measurementArmPos))) {
            resetWindowProgress();
            resetTriggerState();
        }

        boolean wantState = isComplete() && machineEnabled;
        if (state.getValue(BlockTile.STATE).booleanValue() != wantState) {
            world.setBlockState(pos, state.withProperty(BlockTile.STATE, wantState), 2);
        }
        markDirty();
        return isComplete();
    }

    /**
     * Blueprint / hologram requirements for a parametric instrument are stated for the baseline
     * currently standing (or the minimum baseline when unformed) — never a fixed template box.
     */
    @Override
    public Map<BlockPos, List<dev.stannismod.stellurgy.libvulpes.block.BlockMeta>> constructionRequirements(
            IBlockState controllerState) {
        Block selfBlock = StellurgyBlocks.blockComparatorController;
        if (controllerState == null || controllerState.getBlock() != selfBlock) {
            controllerState = selfBlock.getDefaultState().withProperty(RotatableBlock.FACING,
                    world != null ? world.getBlockState(pos).getValue(RotatableBlock.FACING) : EnumFacing.NORTH);
        }
        EnumFacing front = getFrontDirection(controllerState);
        Map<BlockPos, List<dev.stannismod.stellurgy.libvulpes.block.BlockMeta>> cells = new HashMap<>();
        BlockPos ref = pos.offset(front);
        cells.put(ref, Collections.singletonList(
                new dev.stannismod.stellurgy.libvulpes.block.BlockMeta(StellurgyBlocks.blockComparatorArm)));
        int d = 2;
        if (measurementArmPos != null) {
            int along = Math.abs(measurementArmPos.getX() - pos.getX())
                    + Math.abs(measurementArmPos.getY() - pos.getY())
                    + Math.abs(measurementArmPos.getZ() - pos.getZ());
            d = Math.max(2, along);
        }
        EnumFacing back = front.getOpposite();
        for (int k = 1; k < d; k++) {
            cells.put(pos.offset(back, k), Collections.singletonList(
                    new dev.stannismod.stellurgy.libvulpes.block.BlockMeta(LibVulpesBlocks.blockStructureBlock)));
        }
        BlockPos m = pos.offset(back, d);
        cells.put(m, Collections.singletonList(
                new dev.stannismod.stellurgy.libvulpes.block.BlockMeta(StellurgyBlocks.blockComparatorArm)));
        return cells;
    }

    @Override
    public void deconstructMultiBlock(World w, BlockPos destroyedPos, boolean blockBroken, IBlockState state) {
        releaseHold();
        unlinkHatches();
        resetCache();
        setComplete(false);
        canRender = false;
        referenceArmPos = null;
        measurementArmPos = null;
        baselineM = 0d;
        isolationUnits = 0;
        rangeModules = 0;
        resetWindowProgress();
        resetTriggerState();
        markDirty();
        if (!w.isRemote) {
            IBlockState now = w.getBlockState(pos);
            w.notifyBlockUpdate(pos, now, now, 3);
        }
    }

    @Override
    public void invalidate() {
        releaseHold();
        resetTriggerState();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        releaseHold();
        super.onChunkUnload();
    }

    private int countComponentNeighbours(BlockPos centre, Block component) {
        int count = 0;
        for (EnumFacing f : EnumFacing.values()) {
            BlockPos at = centre.offset(f);
            if (world.isBlockLoaded(at, false) && world.getBlockState(at).getBlock() == component) {
                count++;
            }
        }
        return count;
    }

    private void linkHatches() {
        for (EnumFacing f : EnumFacing.values()) {
            BlockPos at = pos.offset(f);
            if (!world.isBlockLoaded(at, false)) {
                continue;
            }
            TileEntity tile = world.getTileEntity(at);
            if (tile instanceof TileInputHatch || tile instanceof TileOutputHatch) {
                integrateTile(tile);
                linkedHatches.add(at);
            }
        }
    }

    private void unlinkHatches() {
        for (BlockPos at : linkedHatches) {
            if (!world.isBlockLoaded(at, false)) {
                continue;
            }
            TileEntity tile = world.getTileEntity(at);
            if (tile instanceof TilePointer) {
                TilePointer pointer = (TilePointer) tile;
                if (pointer.hasMaster() && pos.equals(pointer.getMasterPos())) {
                    pointer.setIncomplete();
                }
            }
        }
        linkedHatches.clear();
    }

    // ── Ticking and the one integration-window step ────────────────────────────────

    @Override
    public void update() {
        if (world == null || world.isRemote) {
            return;
        }
        // Ship discard deletes chunk storage without invalidating tiles still in tickableTileEntities.
        if (world.getBlockState(pos).getBlock() != StellurgyBlocks.blockComparatorController) {
            releaseHold();
            return;
        }
        if (ticksSinceStructureCheck <= 0 || (referenceArmPos == null && isComplete())) {
            ticksSinceStructureCheck = STRUCTURE_RECHECK_INTERVAL;
            attemptCompleteStructure(world.getBlockState(pos));
        } else {
            ticksSinceStructureCheck--;
        }

        long nowSpaceTick = SpaceSubsystem.spaceClock();
        StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();
        plannedWindowTicks = 0L;
        lastSystematicFloorS2 = 0d;

        if (!isComplete() || referenceArmPos == null || measurementArmPos == null || partChunkAbsent) {
            setOperatingStatus("UNFORMED");
            resetWindowProgress();
            resetTriggerState();
        } else if (!machineEnabled) {
            setOperatingStatus("DISABLED");
            resetWindowProgress();
            resetTriggerState();
        } else {
            ControlConfiguration control = currentWindowControl();
            if (control == ControlConfiguration.REVERSED_CURRENT || control == ControlConfiguration.DUMMY_LOAD) {
                setOperatingStatus("UNSUPPORTED_CONTROL");
                resetWindowProgress();
                resetTriggerState();
            } else if (getCarrier().isEmpty()) {
                setOperatingStatus("NO_CARRIER");
                resetWindowProgress();
                resetTriggerState();
            } else {
                int power = Math.max(1, cfg.comparatorPowerPerTickRF);
                if (batteries.getUniversalEnergyStored() < power) {
                    setOperatingStatus("NO_POWER");
                    resetWindowProgress();
                    resetTriggerState();
                } else if (planMode == PlanMode.TRIGGERED) {
                    triggeredPoweredTick(cfg, power, nowSpaceTick, control);
                } else {
                    integratePoweredTick(cfg, power, nowSpaceTick, control);
                }
            }
        }

        updateHold();
        pumpPorts();
        syncIfStateChanged();
    }

    private long lastSyncedOperatingHash = Long.MIN_VALUE;

    private void syncIfStateChanged() {
        long hash = 31L * operatingStatus.hashCode() + lastWindowStatus.hashCode();
        hash = 31L * hash + (lastWindowOverrange ? 1L : 0L);
        hash = 31L * hash + windowElapsedTicks;
        // Click-changed figures the console screen shows; they change outside update(), so the
        // hash must carry them or an open screen would keep the previous click's values.
        hash = 31L * hash + planMode.ordinal();
        hash = 31L * hash + (machineEnabled ? 1L : 0L);
        hash = 31L * hash + Double.doubleToLongBits(baselineM);
        if (hash != lastSyncedOperatingHash) {
            lastSyncedOperatingHash = hash;
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 3);
        }
    }

    private void setOperatingStatus(String status) {
        this.operatingStatus = status;
    }

    private void integratePoweredTick(StellurgyConfiguration cfg, int power, long nowSpaceTick,
                                      ControlConfiguration control) {
        SiteContext site = siteContext(nowSpaceTick);
        if (site == null) {
            setOperatingStatus("NO_ENVIRONMENT");
            resetWindowProgress();
            return;
        }

        long targetPlanned;
        double tAxial = axialOf(site.sampler.sample(site.positionM, nowSpaceTick), site.axisEnv);
        lastSystematicFloorS2 = ComparatorModel.systematicFloorS2(isolationUnits, tAxial,
                cfg.comparatorLeakFractionBase);
        if (targetUncertaintyS2 > 0d) {
            OptionalLong byTarget = ComparatorModel.windowTicksForTargetUncertainty(targetUncertaintyS2,
                    baselineM, isolationUnits, tAxial, cfg.comparatorLeakFractionBase,
                    AstronomicalBodyHelper.SECONDS_PER_TICK);
            if (!byTarget.isPresent()) {
                setOperatingStatus("TARGET_UNATTAINABLE");
                resetWindowProgress();
                return;
            }
            targetPlanned = byTarget.getAsLong();
        } else {
            targetPlanned = Math.max(1L, dwellTicks);
        }
        plannedWindowTicks = targetPlanned;

        if (lastIntegratedSpaceTick == Long.MIN_VALUE) {
            // Anchor only: no environment time has been observed yet, so nothing is charged.
            lastIntegratedSpaceTick = nowSpaceTick;
            windowElapsedTicks = 0L;
            setOperatingStatus("INTEGRATING");
            return;
        }
        long delta = nowSpaceTick - lastIntegratedSpaceTick;
        if (delta != 1L) {
            // A standing clock credits nothing and charges nothing; a clock jump, skip or reversal
            // breaks continuity of observation, so re-anchor at this tick without crediting the gap.
            if (delta != 0L) {
                lastIntegratedSpaceTick = nowSpaceTick;
                windowElapsedTicks = 0L;
            }
            setOperatingStatus("INTEGRATING");
            return;
        }
        batteries.extractEnergy(power, false);
        integrationTicksTotal++;
        lastIntegratedSpaceTick = nowSpaceTick;
        windowElapsedTicks++;

        if (windowElapsedTicks < targetPlanned) {
            setOperatingStatus("INTEGRATING");
            return;
        }
        finishWindow(site, windowElapsedTicks, nowSpaceTick, control, cfg);
    }

    /**
     * The one place an integrated window becomes (or refuses to become) a measurement. Manual
     * and plan operation both end here — a probe or a plan never calls the response law itself.
     */
    protected void finishWindow(SiteContext site, long windowTicks, long endSpaceTick,
                                ControlConfiguration control, StellurgyConfiguration cfg) {
        ComparatorModel.Outcome outcome = ComparatorModel.read(site.sampler, site.positionM, site.axisEnv,
                endSpaceTick, baselineM, isolationUnits, windowTicks,
                AstronomicalBodyHelper.SECONDS_PER_TICK, control, installedRangeLimitS2(cfg),
                cfg.comparatorLeakFractionBase, cfg.comparatorArmMassKg, ComparatorModel.ORIGIN_COMPARATOR);

        lastWindowEndTick = endSpaceTick;
        lastWindowStatus = outcome.status().name();
        lastWindowReason = outcome.reason();
        lastWindowOverrange = outcome.status() == ComparatorModel.Status.OVER_RANGE;
        lastWindowResidualS2 = outcome.residualS2();

        if (outcome.status() == ComparatorModel.Status.RECORDED) {
            ItemStack stack = getCarrier();
            if (!stack.isEmpty() && stack.getItem() instanceof IMeasurementCarrier) {
                IMeasurementCarrier holder = (IMeasurementCarrier) stack.getItem();
                MeasurementLog.Outcome written = holder.recordMeasurement(stack, outcome.record());
                if (written != MeasurementLog.Outcome.NO_IMPROVEMENT) {
                    recordsWritten++;
                }
                setInventorySlotContents(0, stack);
            }
            lastRecordedValue = outcome.record().value();
            lastRecordedUncertainty = outcome.record().uncertainty();
            lastRecordedSignal = outcome.signalState().name();
            lastRecordedTick = outcome.record().observedTick();
            if (planMode == PlanMode.PLAN && !planControls.isEmpty()) {
                // A plan advances on completed evidence only: a refused window leaves its control
                // standing, so a later recorded pass never pairs with a missing partner reading.
                planStep = Math.floorMod(planStep + 1, planControls.size());
            }
        } else if (lastWindowOverrange) {
            overrangeRefusals++;
        }

        resetWindowProgress();
        markDirty();
    }

    private static double axialOf(LocalEnvironment env, Vector3d axisEnv) {
        if (env == null || !env.gravity().isPresent()) {
            return 0d;
        }
        org.joml.Matrix3dc t = env.gravity().get().tidalTensor();
        Vector3d n = new Vector3d(axisEnv).normalize();
        return n.x() * n.x() * t.m00() + n.y() * n.y() * t.m11() + n.z() * n.z() * t.m22()
                + 2d * n.x() * n.y() * t.m01() + 2d * n.x() * n.z() * t.m02()
                + 2d * n.y() * n.z() * t.m12();
    }

    private void resetWindowProgress() {
        lastIntegratedSpaceTick = Long.MIN_VALUE;
        windowElapsedTicks = 0L;
        plannedWindowTicks = 0L;
    }

    private void clearTriggerRing() {
        triggerRing.clear();
        lastRingSpaceTick = Long.MIN_VALUE;
    }

    /** Drops all transient trigger state — never restores a saved ring, baseline or refractory clock. */
    private void resetTriggerState() {
        clearTriggerRing();
        triggeredWindowRunning = false;
        triggerReferenceB = 0d;
        triggerStartSpaceTick = -1L;
        lastClosedSpaceTick = -1L;
    }

    /** Physical local field magnitude |B| in tesla from one sample; an absent field is physically B = 0. */
    private static double localFieldMagnitudeT(LocalEnvironment env) {
        if (env == null || !env.magneticField().isPresent()) {
            return 0d;
        }
        return env.magneticField().get().length();
    }

    /**
     * TRIGGERED mode's powered step. It reads ONLY the site's own local magnetic field magnitude sampled
     * through {@link EnvironmentSampler} — never a schedule, an event id, {@code phi} or a predicate.
     * While watching ({@code WATCHING}), it maintains a finite ring of consecutive space-tick samples
     * and arms when the prior full ring's mean is exceeded by the current sample beyond the configured
     * fraction (and the refractory gap has elapsed). An open window uses the same single-tick continuity
     * and power-charge discipline as manual/plan, and closes either at {@code targetPlanned} or early on
     * local release ({@code |B|} back within half the trigger threshold of the trigger-time baseline mean),
     * integrating only the ticks actually observed.
     */
    private void triggeredPoweredTick(StellurgyConfiguration cfg, int power, long nowSpaceTick,
                                      ControlConfiguration control) {
        SiteContext site = siteContext(nowSpaceTick);
        if (site == null) {
            setOperatingStatus("NO_ENVIRONMENT");
            resetWindowProgress();
            resetTriggerState();
            return;
        }
        LocalEnvironment envNow = site.sampler.sample(site.positionM, nowSpaceTick);
        double tAxial = axialOf(envNow, site.axisEnv);
        lastSystematicFloorS2 = ComparatorModel.systematicFloorS2(isolationUnits, tAxial,
                cfg.comparatorLeakFractionBase);

        long targetPlanned;
        if (targetUncertaintyS2 > 0d) {
            OptionalLong byTarget = ComparatorModel.windowTicksForTargetUncertainty(targetUncertaintyS2,
                    baselineM, isolationUnits, tAxial, cfg.comparatorLeakFractionBase,
                    AstronomicalBodyHelper.SECONDS_PER_TICK);
            if (!byTarget.isPresent()) {
                setOperatingStatus("TARGET_UNATTAINABLE");
                resetWindowProgress();
                resetTriggerState();
                return;
            }
            targetPlanned = byTarget.getAsLong();
        } else {
            targetPlanned = Math.max(1L, dwellTicks);
        }

        double currentB = localFieldMagnitudeT(envNow);
        double releaseThreshold = EventTriggerLaw.releaseThresholdFor(cfg.comparatorTriggerRelativeThreshold);

        if (triggeredWindowRunning) {
            plannedWindowTicks = targetPlanned;
            if (lastIntegratedSpaceTick == Long.MIN_VALUE) {
                lastIntegratedSpaceTick = nowSpaceTick;
                windowElapsedTicks = 0L;
                setOperatingStatus("INTEGRATING");
                return;
            }
            long delta = nowSpaceTick - lastIntegratedSpaceTick;
            if (delta != 1L) {
                if (delta != 0L) {
                    lastIntegratedSpaceTick = nowSpaceTick;
                    windowElapsedTicks = 0L;
                }
                setOperatingStatus("INTEGRATING");
                return;
            }
            if (EventTriggerLaw.released(currentB, triggerReferenceB, releaseThreshold)) {
                if (windowElapsedTicks >= 1L) {
                    finishWindow(site, windowElapsedTicks, nowSpaceTick - 1L, control, cfg);
                } else {
                    // Released before any consecutive tick was integrated: nothing to record.
                    resetWindowProgress();
                }
                triggeredWindowRunning = false;
                lastClosedSpaceTick = nowSpaceTick;
                triggerReferenceB = 0d;
                triggerStartSpaceTick = -1L;
                clearTriggerRing();
                setOperatingStatus("WATCHING");
                return;
            }

            batteries.extractEnergy(power, false);
            integrationTicksTotal++;
            lastIntegratedSpaceTick = nowSpaceTick;
            windowElapsedTicks++;
            if (windowElapsedTicks < targetPlanned) {
                setOperatingStatus("INTEGRATING");
                return;
            }
            finishWindow(site, windowElapsedTicks, nowSpaceTick, control, cfg);
            triggeredWindowRunning = false;
            lastClosedSpaceTick = nowSpaceTick;
            triggerReferenceB = 0d;
            triggerStartSpaceTick = -1L;
            clearTriggerRing();
            setOperatingStatus("WATCHING");
            return;
        }

        plannedWindowTicks = 0L;
        List<Double> priorSamples = triggerRing.isEmpty()
                ? new ArrayList<Double>() : new ArrayList<>(triggerRing);
        if (lastRingSpaceTick == Long.MIN_VALUE || nowSpaceTick != lastRingSpaceTick + 1L) {
            // A clock jump or reload breaks observation continuity: pre-gap samples are not a baseline.
            triggerRing.clear();
            priorSamples.clear();
        }
        triggerRing.add(currentB);
        int ringCap = Math.max(1, cfg.comparatorTriggerRingTicks);
        while (triggerRing.size() > ringCap) {
            triggerRing.remove(0);
        }
        lastRingSpaceTick = nowSpaceTick;
        setOperatingStatus("WATCHING");

        if (priorSamples.size() < ringCap
                || !EventTriggerLaw.refractoryElapsed(nowSpaceTick, lastClosedSpaceTick,
                        cfg.comparatorTriggerRefractoryTicks)) {
            return;
        }
        if (EventTriggerLaw.shouldTrigger(priorSamples, ringCap, currentB,
                cfg.comparatorTriggerRelativeThreshold)) {
            triggeredWindowRunning = true;
            triggerReferenceB = EventTriggerLaw.referenceMean(priorSamples);
            triggerStartSpaceTick = nowSpaceTick;
            lastIntegratedSpaceTick = nowSpaceTick;
            windowElapsedTicks = 0L;
            clearTriggerRing();
            setOperatingStatus("INTEGRATING");
        }
    }

    /** Current control a window would run under — manual choice, or the plan's current step. */
    public ControlConfiguration currentWindowControl() {
        if (planMode == PlanMode.PLAN) {
            if (planControls.isEmpty()) {
                return manualControl;
            }
            return planControls.get(Math.floorMod(planStep, planControls.size()));
        }
        return manualControl;
    }

    /** Physical dynamic range limit of the installed build, s⁻². */
    public double installedRangeLimitS2(StellurgyConfiguration cfg) {
        return ComparatorModel.rangeLimitS2(rangeModules, cfg.comparatorBaseRangeS2,
                cfg.comparatorRangePerModuleS2);
    }

    /**
     * Exchange with adjacent libVulpes item hatches — standard item ports, never NBT teleporting.
     * An empty dock draws one carrier from an input hatch while formed and enabled; a docked stick
     * stays docked across windows so one stick collects a series, and is discharged into an empty
     * output-hatch slot once the controller is disabled or unformed (never mid-run).
     */
    private void pumpPorts() {
        if (carrier.isEmpty()) {
            if (!machineEnabled || !isComplete()) {
                return;
            }
            for (IInventory in : getItemInPorts()) {
                for (int i = 0; i < in.getSizeInventory() && carrier.isEmpty(); i++) {
                    ItemStack offered = in.getStackInSlot(i);
                    if (isItemValidForSlot(0, offered) && offered.getCount() >= 1) {
                        ItemStack pulled = in.decrStackSize(i, 1);
                        if (!pulled.isEmpty()) {
                            setInventorySlotContents(0, pulled);
                        }
                    }
                }
            }
            return;
        }
        if (machineEnabled && isComplete()) {
            return;
        }
        if (!carrierHasRaw(carrier)) {
            return;
        }
        for (IInventory out : getItemOutPorts()) {
            for (int i = 0; i < out.getSizeInventory(); i++) {
                if (out.getStackInSlot(i).isEmpty()) {
                    ItemStack moved = carrier;
                    carrier = ItemStack.EMPTY;
                    out.setInventorySlotContents(i, moved);
                    out.markDirty();
                    markDirty();
                    pumpPorts();
                    return;
                }
            }
        }
    }

    private static boolean carrierHasRaw(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IMeasurementCarrier)) {
            return false;
        }
        return !((IMeasurementCarrier) stack.getItem()).measurementsOf(stack)
                .samplesOf(dev.stannismod.stellurgy.measurement.HyperphysicsQuantities
                        .GRAVITY_GRADIENT.key()).isEmpty();
    }

    // ── Environment frame (space slot world → PlanetEnvironment's body-centred frame) ──

    /**
     * Resolves the environment sampler, the baseline midpoint in that sampler's frame (metres
     * from the primary body's centre, z along its spin axis — the convention of
     * {@code SatelliteLife.companionPositionM}), and the arm axis in that same frame. Null when
     * the world is not a bound space cell, the cell names no primary body with properties and an
     * environment, or its gravity family is absent — never a fallback to another world's body.
     */
    @Nullable
    public SiteContext siteContext(long tick) {
        if (referenceArmPos == null || measurementArmPos == null || world == null) {
            return null;
        }
        GalacticCoord cell = SpaceSlotPool.cellCoordFor(world.provider.getDimension());
        if (cell == null) {
            return null;
        }
        UniverseRegistry reg = UniverseRegistry.get(world.getMinecraftServer());
        if (reg == null) {
            return null;
        }
        SystemBody primary = primaryBodyOf(reg, cell);
        if (primary == null) {
            return null;
        }
        DimensionProperties props = DimensionManager.getInstance()
                .getDimensionPropertiesOrNull(primary.dimId());
        if (props == null) {
            return null;
        }
        Optional<PlanetEnvironment> env = planetEnvironmentOf(props, primary, reg);
        if (!env.isPresent()) {
            return null;
        }

        double[] refWorld = armWorldPoint(referenceArmPos);
        double[] measWorld = armWorldPoint(measurementArmPos);
        if (refWorld == null || measWorld == null) {
            return null;
        }
        double mx = (refWorld[0] + measWorld[0]) * 0.5d;
        double my = (refWorld[1] + measWorld[1]) * 0.5d;
        double mz = (refWorld[2] + measWorld[2]) * 0.5d;
        GalacticCoord coord = CellWorldMapper.coordOfPoseWithin(cell, mx, my, mz);
        BlockDelta apart = reg.absoluteOf(coord, tick).minus(primary.absoluteAt(tick));
        Vector3d positionM = new Vector3d(apart.dx(), -apart.dz(), apart.dy())
                .mul(AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);

        double wx = measWorld[0] - refWorld[0];
        double wy = measWorld[1] - refWorld[1];
        double wz = measWorld[2] - refWorld[2];
        Vector3d axisEnv = new Vector3d(wx, -wz, wy);
        if (axisEnv.lengthSquared() == 0d) {
            return null;
        }
        return new SiteContext(env.get()::sample, positionM, axisEnv);
    }

    /**
     * World-frame centre of an arm block: for a block standing on a VS ship, its SUBSPACE position mapped
     * through that ship's current transform (read from the registry, so it works while the ship is loaded
     * and asks no physics object); for an ordinary block, its block centre. Returns {@code null} when the
     * block claims a ship mapping that cannot be resolved — never falls back to raw subspace coordinates
     * masquerading as world coordinates.
     */
    @Nullable
    private double[] armWorldPoint(BlockPos armPos) {
        if (VSIntegration.shipIdOfBlock(world, armPos) != null) {
            return VSIntegration.getRegisteredSubspacePointWorldPosition(world, armPos,
                    armPos.getX() + 0.5d, armPos.getY() + 0.5d, armPos.getZ() + 0.5d);
        }
        return new double[]{armPos.getX() + 0.5d, armPos.getY() + 0.5d, armPos.getZ() + 0.5d};
    }

    /**
     * This tail site's event model (rate, duration quantum and schedule — for rate/probability readout
     * and test probes only, never consulted by the recording trigger), or {@code null} when the site has
     * no magnetotail model or no environment.
     */
    @Nullable
    public TailEventModel siteTailEventModel() {
        if (world == null || world.isRemote || !isComplete()) {
            return null;
        }
        Optional<PlanetEnvironment> env = environmentHere();
        if (env == null || !env.isPresent() || !env.get().magnetotailModel().isPresent()) {
            return null;
        }
        return env.get().magnetotailModel().get().events();
    }

    /** The primary body's {@link PlanetEnvironment} in this bound slot world, or null/empty when absent. */
    @Nullable
    private Optional<PlanetEnvironment> environmentHere() {
        GalacticCoord cell = SpaceSlotPool.cellCoordFor(world.provider.getDimension());
        if (cell == null) {
            return null;
        }
        UniverseRegistry reg = UniverseRegistry.get(world.getMinecraftServer());
        if (reg == null) {
            return null;
        }
        SystemBody primary = primaryBodyOf(reg, cell);
        if (primary == null) {
            return null;
        }
        DimensionProperties props = DimensionManager.getInstance()
                .getDimensionPropertiesOrNull(primary.dimId());
        if (props == null) {
            return null;
        }
        return planetEnvironmentOf(props, primary, reg);
    }

    private Optional<PlanetEnvironment> planetEnvironmentOf(DimensionProperties props, SystemBody primary,
                                                            UniverseRegistry reg) {
        // Derivation tabulates 256 dipole shells (~63 ms per call measured on JDK 8), while the derived
        // PlanetEnvironment reads every time-varying quantity through laws of the tick passed to sample().
        String inputs = primary.name() + "/" + props.getId() + "/" + primary.massEarths() + "/"
                + primary.radiusEarths() + "/" + props.solarDay().rotation().siderealTicks() + "/"
                + props.solarDay().rotation().angleAt(0L) + "/" + props.isGasGiant() + "/"
                + props.hasAtmosphere() + "/" + props.getSolarOrbitalDistance() + "/" + reg.worldSeed();
        if (cachedBodyEnvironment == null || !inputs.equals(cachedBodyEnvironmentKey)) {
            Optional<PlanetEnvironment> derived = SatelliteLife.bodyEnvironment(props, primary, reg);
            if (!derived.isPresent()) {
                return Optional.empty();
            }
            cachedBodyEnvironment = derived.get();
            cachedBodyEnvironmentKey = inputs;
        }
        return Optional.of(cachedBodyEnvironment);
    }

    /**
     * The cell's primary body: the most massive frame-defining body, else the most massive non-star.
     * The site frame is read relative to this body; also read by site-placement readouts, which must
     * name the same body the instrument itself would.
     */
    @Nullable
    public static SystemBody primaryBodyOf(UniverseRegistry reg, GalacticCoord cell) {
        SystemBody bestFraming = null;
        SystemBody bestMassive = null;
        for (SystemBody b : reg.bodiesAt(cell)) {
            if (b == null || !(b.massEarths() > 0d)) {
                continue;
            }
            if (b.definesFrame() && (bestFraming == null || b.massEarths() > bestFraming.massEarths())) {
                bestFraming = b;
            }
            if (b.kind() != SystemBodyKind.STAR
                    && (bestMassive == null || b.massEarths() > bestMassive.massEarths())) {
                bestMassive = b;
            }
        }
        return bestFraming != null ? bestFraming : bestMassive;
    }

    /** Immutable site view for the readout and future console — one fresh sample, never cached. */
    public static final class SiteContext {
        public final dev.stannismod.stellurgy.environment.EnvironmentSampler sampler;
        public final Vector3d positionM;
        public final Vector3d axisEnv;

        SiteContext(dev.stannismod.stellurgy.environment.EnvironmentSampler sampler,
                    Vector3d positionM, Vector3d axisEnv) {
            this.sampler = sampler;
            this.positionM = positionM;
            this.axisEnv = axisEnv;
        }
    }

    public static final class SitePreview {
        public final boolean available;
        public final boolean saddleQualifies;
        public final boolean tailPresent;
        /** Preview of the tail site predicate ({@link MagnetotailPredicate}); readout only, never gates recording. */
        public final boolean tailQualifies;
        public final boolean magneticFieldPresent;
        /** Local {@code |B|} at the baseline midpoint in tesla (0 where no field is present). */
        public final double localFieldT;
        public final double tAxialS2;
        public final double tidalMagnitudeS2;
        public final double pullMagnitudeMS2;

        private SitePreview(boolean available, boolean saddleQualifies, boolean tailPresent,
                            boolean tailQualifies, boolean magneticFieldPresent, double localFieldT,
                            double tAxialS2, double tidalMagnitudeS2, double pullMagnitudeMS2) {
            this.available = available;
            this.saddleQualifies = saddleQualifies;
            this.tailPresent = tailPresent;
            this.tailQualifies = tailQualifies;
            this.magneticFieldPresent = magneticFieldPresent;
            this.localFieldT = localFieldT;
            this.tAxialS2 = tAxialS2;
            this.tidalMagnitudeS2 = tidalMagnitudeS2;
            this.pullMagnitudeMS2 = pullMagnitudeMS2;
        }

        static SitePreview unavailable() {
            return new SitePreview(false, false, false, false, false, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN);
        }
    }

    /** Read-only one-sample preview of site conditions at the baseline midpoint now. */
    public SitePreview sitePreview() {
        if (world == null || world.isRemote || !isComplete()) {
            return SitePreview.unavailable();
        }
        long tick = SpaceSubsystem.spaceClock();
        SiteContext site = siteContext(tick);
        if (site == null) {
            return SitePreview.unavailable();
        }
        LocalEnvironment env = site.sampler.sample(site.positionM, tick);
        if (env == null || !env.gravity().isPresent()) {
            return SitePreview.unavailable();
        }
        double tAxial = axialOf(env, site.axisEnv);
        boolean tailQualifies = MagnetotailPredicate.qualifies(env, baselineM);
        return new SitePreview(true, SaddlePredicate.qualifies(env, baselineM),
                env.magnetotail().isPresent(), tailQualifies, env.magneticField().isPresent(),
                localFieldMagnitudeT(env),
                tAxial, env.gravity().get().tidalGradientMagnitude(),
                env.gravity().get().accelerationMagnitude());
    }

    // ── Slot-world / ship / chunk hold (active while enabled and formed in a bound slot world) ──

    /** Whether this controller currently holds a Forge chunk ticket. */
    public boolean isHoldChunkTicketActive() {
        return holdTicket != null;
    }

    /** Whether this controller currently holds a SpaceManager slot materialize refcount. */
    public boolean isHoldSlotRefActive() {
        return heldSlotCell != null;
    }

    /** Ship UUID held loaded by this controller, or {@code null} when not on a ship (or not holding). */
    @Nullable
    public String getHeldShipId() {
        return heldShipId;
    }

    /** Whether at least one of the three holds (ticket, slot refcount, ship load) is active. */
    public boolean isAnyHoldActive() {
        return holdTicket != null || heldSlotCell != null || heldShipId != null;
    }

    /**
     * Maintains the instrument's holds while it is enabled and formed in a bound slot world, and releases
     * every hold once that stops being true. Holds are:
     * <ul>
     *   <li>a Forge {@code Type.NORMAL} chunk ticket forcing the chunks of the controller and both arms,
     *       persisted through ticket {@code modData} (re-forced by {@code WorldEvents.ticketsLoaded} and
     *       adopted here from {@code ServerState});</li>
     *   <li>one {@code SpaceManager.materialize(cell)} occupant refcount on the cell, so LRU slot eviction
     *       cannot evict a cell this instrument is working in; and</li>
     *   <li>a VS ship load hold when the controller stands on a ship hull, so VS never unloads the hull
     *       (and its blocks) for lack of nearby players.</li>
     * </ul>
     * Failure to obtain a ticket or slot refcount (quota / pool exhausted) is announced in the log and
     * reflected in the hold booleans above — never silently reported as held.
     */
    private void updateHold() {
        if (world == null || world.isRemote) {
            return;
        }
        GalacticCoord cell = SpaceSlotPool.cellCoordFor(world.provider.getDimension());
        boolean wantHold = machineEnabled && isComplete() && referenceArmPos != null
                && measurementArmPos != null && cell != null;
        if (!wantHold) {
            releaseHold();
            return;
        }

        if (holdTicket == null) {
            ForgeChunkManager.Ticket ticket = null;
            try {
                ticket = Stellurgy.serverState().adoptRestoredComparatorHold(
                        world.provider.getDimension(), pos.getX(), pos.getY(), pos.getZ());
            } catch (IllegalStateException noServerState) {
                // Outside a running server no ticket is persisted either; fall through to a fresh request.
            }
            if (ticket == null) {
                ticket = ForgeChunkManager.requestTicket(Stellurgy.instance, world,
                        ForgeChunkManager.Type.NORMAL);
            }
            if (ticket == null) {
                if (!holdTicketWarned) {
                    holdTicketWarned = true;
                    Stellurgy.logger.warn("[COMPARATOR] chunk-hold ticket could not be allocated for controller at "
                            + "{} in dim {} (ticket quota exhausted): chunk hold is NOT active",
                            pos.toString(), world.provider.getDimension());
                }
            } else {
                holdTicket = ticket;
                holdTicketWarned = false;
            }
        }
        if (holdTicket != null) {
            forceHoldChunks(holdTicket, holdTicket.getModData());
        }

        if (heldSlotCell == null) {
            SpaceSubsystem space = Stellurgy.spaceSubsystem();
            if (space != null) {
                try {
                    space.manager.materialize(cell);
                    heldSlotCell = cell;
                    holdSlotWarned = false;
                } catch (SpaceManager.PoolExhaustedException poolFull) {
                    if (!holdSlotWarned) {
                        holdSlotWarned = true;
                        Stellurgy.logger.warn("[COMPARATOR] slot pool exhausted while taking materialize hold "
                                + "on cell {} for controller at {}: slot eviction protection is NOT active",
                                cell.cellKey(), pos.toString());
                    }
                }
            }
        }

        String shipId = VSIntegration.shipIdOfBlock(world, pos);
        if (shipId != null) {
            if (!shipId.equals(heldShipId)) {
                releaseShipHoldOnly();
                VSIntegration.setShipLoadHeld(world, shipId, true);
                heldShipId = shipId;
            }
        } else {
            releaseShipHoldOnly();
        }
    }

    /** Forces (idempotently, only chunks not already requested) the arm/controller chunk box and records it in modData. */
    private void forceHoldChunks(ForgeChunkManager.Ticket ticket, NBTTagCompound modData) {
        int minCx = pos.getX() >> 4;
        int maxCx = pos.getX() >> 4;
        int minCz = pos.getZ() >> 4;
        int maxCz = pos.getZ() >> 4;
        for (BlockPos p : new BlockPos[]{referenceArmPos, measurementArmPos}) {
            if (p == null) {
                continue;
            }
            minCx = Math.min(minCx, p.getX() >> 4);
            maxCx = Math.max(maxCx, p.getX() >> 4);
            minCz = Math.min(minCz, p.getZ() >> 4);
            maxCz = Math.max(maxCz, p.getZ() >> 4);
        }
        modData.setBoolean("comparatorHold", true);
        modData.setInteger("dim", world.provider.getDimension());
        modData.setInteger("x", pos.getX());
        modData.setInteger("y", pos.getY());
        modData.setInteger("z", pos.getZ());
        modData.setInteger("minCx", minCx);
        modData.setInteger("maxCx", maxCx);
        modData.setInteger("minCz", minCz);
        modData.setInteger("maxCz", maxCz);
        Set<ChunkPos> wanted = new HashSet<>();
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                ChunkPos cp = new ChunkPos(cx, cz);
                wanted.add(cp);
                if (holdForcedChunks.add(cp)) {
                    ForgeChunkManager.forceChunk(ticket, cp);
                }
            }
        }
        Iterator<ChunkPos> it = holdForcedChunks.iterator();
        while (it.hasNext()) {
            ChunkPos stale = it.next();
            if (!wanted.contains(stale)) {
                ForgeChunkManager.unforceChunk(ticket, stale);
                it.remove();
            }
        }
    }

    private void releaseShipHoldOnly() {
        if (heldShipId != null && world != null && !world.isRemote) {
            VSIntegration.setShipLoadHeld(world, heldShipId, false);
        }
        heldShipId = null;
    }

    /** Releases every hold this controller currently owns (idempotent, server side). */
    public void releaseHold() {
        if (world != null && !world.isRemote) {
            if (holdTicket == null) {
                try {
                    ForgeChunkManager.Ticket pending = Stellurgy.serverState().adoptRestoredComparatorHold(
                            world.provider.getDimension(), pos.getX(), pos.getY(), pos.getZ());
                    if (pending != null) {
                        ForgeChunkManager.releaseTicket(pending);
                    }
                } catch (IllegalStateException noServerState) {
                    // No server state: no pending restored ticket can be parked either.
                }
            }
            if (holdTicket != null) {
                ForgeChunkManager.releaseTicket(holdTicket);
            }
            if (heldSlotCell != null) {
                SpaceSubsystem space = Stellurgy.spaceSubsystem();
                if (space != null) {
                    space.manager.dematerialize(heldSlotCell);
                }
            }
        }
        holdTicket = null;
        heldSlotCell = null;
        holdForcedChunks.clear();
        releaseShipHoldOnly();
        holdTicketWarned = false;
        holdSlotWarned = false;
    }

    // ── Production setters and player use ──────────────────────────────────────────

    public boolean getMachineEnabled() {
        return machineEnabled;
    }

    /** Production toggle (GUI / IToggleableMachine / harness `machine set-enabled`). */
    public void setMachineEnabled(boolean enabled) {
        this.machineEnabled = enabled;
        if (!enabled) {
            resetWindowProgress();
            resetTriggerState();
            releaseHold();
        }
        if (world != null && !world.isRemote) {
            IBlockState state = world.getBlockState(pos);
            boolean want = isComplete() && enabled;
            if (state.getBlock() == StellurgyBlocks.blockComparatorController
                    && state.getValue(BlockTile.STATE).booleanValue() != want) {
                world.setBlockState(pos, state.withProperty(BlockTile.STATE, want), 2);
            }
        }
        markDirty();
    }

    public PlanMode getPlanMode() {
        return planMode;
    }

    public void setPlanMode(PlanMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("plan mode may not be null");
        }
        if (this.planMode != mode) {
            this.planMode = mode;
            resetWindowProgress();
            resetTriggerState();
        }
        markDirty();
    }

    public long getDwellTicks() {
        return dwellTicks;
    }

    public void setDwellTicks(long dwellTicks) {
        if (dwellTicks < 1L) {
            throw new IllegalArgumentException("integration dwell must be at least one space tick");
        }
        this.dwellTicks = dwellTicks;
        markDirty();
    }

    public double getTargetUncertaintyS2() {
        return targetUncertaintyS2;
    }

    /** Target fractional precision σ in s⁻²; 0 selects fixed-dwell integration. */
    public void setTargetUncertaintyS2(double targetUncertaintyS2) {
        if (!(targetUncertaintyS2 >= 0d) || Double.isNaN(targetUncertaintyS2)
                || Double.isInfinite(targetUncertaintyS2)) {
            throw new IllegalArgumentException("target uncertainty must be finite and non-negative");
        }
        this.targetUncertaintyS2 = targetUncertaintyS2;
        markDirty();
    }

    public ControlConfiguration getManualControl() {
        return manualControl;
    }

    public void setManualControl(ControlConfiguration control) {
        if (control == null) {
            throw new IllegalArgumentException("manual control may not be null");
        }
        this.manualControl = control;
        markDirty();
    }

    public List<ControlConfiguration> getPlanControls() {
        return Collections.unmodifiableList(new ArrayList<>(planControls));
    }

    public void setPlanControls(List<ControlConfiguration> controls) {
        if (controls == null || controls.isEmpty() || controls.contains(null)) {
            throw new IllegalArgumentException("a measurement plan needs at least one stated control");
        }
        this.planControls.clear();
        this.planControls.addAll(controls);
        this.planStep = 0;
        markDirty();
    }

    public int getPlanStep() {
        return planStep;
    }

    public ItemStack getCarrier() {
        return carrier;
    }

    /** Production carrier-slot writer — shared by player click, ports and item handler. */
    public void setCarrierStack(ItemStack stack) {
        setInventorySlotContents(0, stack == null ? ItemStack.EMPTY : stack.copy());
    }

    public String getOperatingStatus() {
        return operatingStatus;
    }

    public String getLastWindowStatus() {
        return lastWindowStatus;
    }

    public String getLastWindowReason() {
        return lastWindowReason;
    }

    public boolean isLastWindowOverrange() {
        return lastWindowOverrange;
    }

    public long getLastWindowEndTick() {
        return lastWindowEndTick;
    }

    public double getLastRecordedValue() {
        return lastRecordedValue;
    }

    public double getLastRecordedUncertainty() {
        return lastRecordedUncertainty;
    }

    public String getLastRecordedSignal() {
        return lastRecordedSignal;
    }

    public long getLastRecordedTick() {
        return lastRecordedTick;
    }

    public long getRecordsWritten() {
        return recordsWritten;
    }

    public long getIntegrationTicksTotal() {
        return integrationTicksTotal;
    }

    public long getOverrangeRefusals() {
        return overrangeRefusals;
    }

    public double getLastSystematicFloorS2() {
        return lastSystematicFloorS2;
    }

    public double getLastWindowResidualS2() {
        return lastWindowResidualS2;
    }

    public long getWindowElapsedTicks() {
        return windowElapsedTicks;
    }

    public long getPlannedWindowTicks() {
        return plannedWindowTicks;
    }

    public double getBaselineM() {
        return baselineM;
    }

    public int getIsolationUnits() {
        return isolationUnits;
    }

    public int getRangeModules() {
        return rangeModules;
    }

    public BlockPos getReferenceArmPos() {
        return referenceArmPos;
    }

    public BlockPos getMeasurementArmPos() {
        return measurementArmPos;
    }

    /**
     * Player use on the controller (never copies a carrier, never consumes anything but the one
     * inserted carrier):
     * <ul>
     *   <li>carrier in hand on an EMPTY dock: insert it (shrink 1 outside creative), {@code true};</li>
     *   <li>carrier in hand on an occupied dock: refuse, {@code false};</li>
     *   <li>occupied dock with sneak or empty hand (and carrier not held): take the slotted carrier
     *       into the player's inventory (spawning it beside the controller if full), {@code true};</li>
     *   <li>empty hand on an EMPTY dock, not sneaking: chat readout and a request for the console
     *       screen, {@code true};</li>
     *   <li>empty hand on an EMPTY dock, sneaking: cycle {@code MANUAL → PLAN → TRIGGERED → MANUAL}
     *       and send chat readout, {@code true} (dock unchanged);</li>
     *   <li>non-carrier item in hand on an EMPTY dock: toggle {@code machineEnabled} and send chat
     *       readout, {@code true}; on an occupied dock: send chat readout and request the console
     *       screen, {@code true} (leaves the docked stick untouched).</li>
     * </ul>
     * Every branch is reachable through vanilla {@code processRightClickBlock}: sneaking with an
     * EMPTY main-hand stack bypasses {@code doesSneakBypassUse} and reaches {@code onBlockActivated},
     * and non-sneaking always reaches it (non-carrier toggle uses a non-sneak click).
     */
    public boolean handlePlayerUse(EntityPlayer player, net.minecraft.util.EnumHand hand,
                                   ItemStack held) {
        if (world == null || world.isRemote || player == null) {
            return false;
        }
        boolean holdingCarrier = held != null && !held.isEmpty()
                && held.getItem() instanceof IMeasurementCarrier;
        if (holdingCarrier) {
            if (!carrier.isEmpty()) {
                return false;
            }
            ItemStack placed = held.copy();
            placed.setCount(1);
            setInventorySlotContents(0, placed);
            if (!player.isCreative()) {
                held.shrink(1);
            }
            return true;
        }
        boolean emptyHand = held == null || held.isEmpty();
        if (!carrier.isEmpty()) {
            if (player.isSneaking() || emptyHand) {
                ItemStack taken = carrier.copy();
                setInventorySlotContents(0, ItemStack.EMPTY);
                if (!player.addItemStackToInventory(taken)) {
                    InventoryHelper.spawnItemStack(world, pos.getX() + 0.5d, pos.getY() + 0.5d,
                            pos.getZ() + 0.5d, taken);
                }
                return true;
            }
            sendReadout(player);
            screenRequested = true;
            return true;
        }
        // Empty dock from here down.
        if (emptyHand) {
            if (player.isSneaking()) {
                setPlanMode(nextPlanMode(planMode));
            } else {
                screenRequested = true;
            }
            sendReadout(player);
            return true;
        }
        setMachineEnabled(!machineEnabled);
        sendReadout(player);
        return true;
    }

    private static PlanMode nextPlanMode(PlanMode mode) {
        switch (mode) {
            case MANUAL:
                return PlanMode.PLAN;
            case PLAN:
                return PlanMode.TRIGGERED;
            default:
                return PlanMode.MANUAL;
        }
    }

    // ── The console screen (read-only, opened by the pure-read click branches) ────────────────

    /** One-click request from a pure-read branch of {@link #handlePlayerUse}: the block answers it
     * by opening the console screen, which consumes it. Never persisted, never set by a branch
     * that writes. */
    private boolean screenRequested;

    private ModuleText screenStatusText;
    private ModuleText screenModeText;
    private ModuleText screenFeText;
    private ModuleText screenWindowText;
    private ModuleText screenRecordsText;
    private ModuleText screenLastRecordText;
    private ModuleText screenBaselineText;

    /** The figures the client's screen shows, carried by the network data; the server reads the
     * live battery instead. */
    private long displayStoredFe;
    private long displayMaxFe;

    /** The read-only console: text lines only, so the screen cannot write a record, dock a carrier
     * or change a setting. The placements are offsets the drawing code applies to the GUI's anchor
     * each frame; nothing about this screen is stored. */
    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = new ArrayList<>();
        modules.add(screenStatusText = new ModuleText(8, 15, "", 0x404040));
        modules.add(screenModeText = new ModuleText(8, 32, "", 0x404040));
        modules.add(screenFeText = new ModuleText(8, 49, "", 0x404040));
        modules.add(screenWindowText = new ModuleText(8, 66, "", 0x404040));
        modules.add(screenRecordsText = new ModuleText(8, 83, "", 0x404040));
        modules.add(screenLastRecordText = new ModuleText(8, 100, "", 0x404040));
        modules.add(screenBaselineText = new ModuleText(8, 117, "", 0x404040));
        updateScreenText();
        return modules;
    }

    @Override
    public String getModularInventoryName() {
        return "tile.comparatorController.name";
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer entity) {
        return MachineReach.reaches(entity, this);
    }

    /** Answers and clears the one-click screen request; only the pure-read branches set it. */
    public boolean consumeScreenRequest() {
        boolean wanted = screenRequested;
        screenRequested = false;
        return wanted;
    }

    /** Rewrites the console lines from this side's own copy of the operating figures: the server's
     * modules hold the live figures, the client's the ones the network data carried. */
    private void updateScreenText() {
        if (screenStatusText == null) {
            return;
        }
        long storedFe = world.isRemote ? displayStoredFe : batteries.getUniversalEnergyStored();
        long maxFe = world.isRemote ? displayMaxFe : getMaxEnergyStored();
        screenStatusText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.status")
                + ": " + operatingStatus);
        screenModeText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.mode")
                + ": " + planMode.name() + "  "
                + LibVulpes.proxy.getLocalizedString("msg.comparator.screen.power") + ": "
                + LibVulpes.proxy.getLocalizedString(
                        machineEnabled ? "msg.comparator.screen.on" : "msg.comparator.screen.off"));
        screenFeText.setText(String.format(Locale.ROOT, "FE: %d/%d", storedFe, maxFe));
        screenWindowText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.window")
                + String.format(Locale.ROOT, ": %d/%d", windowElapsedTicks, plannedWindowTicks));
        screenRecordsText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.records")
                + String.format(Locale.ROOT, ": %d", recordsWritten));
        if (lastRecordedTick >= 0L) {
            screenLastRecordText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.last")
                    + String.format(Locale.ROOT, ": %.3e\u00b1%.3e s^-2",
                    lastRecordedValue, lastRecordedUncertainty));
        } else {
            screenLastRecordText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.last")
                    + ": " + LibVulpes.proxy.getLocalizedString("msg.comparator.screen.last.none"));
        }
        screenBaselineText.setText(LibVulpes.proxy.getLocalizedString("msg.comparator.screen.baseline")
                + String.format(Locale.ROOT, ": %.2f m", baselineM));
    }

    @Override
    protected void writeNetworkData(NBTTagCompound nbt) {
        super.writeNetworkData(nbt);
        nbt.setBoolean(NBT_ENABLED, machineEnabled);
        nbt.setString(NBT_PLAN_MODE, planMode.name());
        nbt.setString(NBT_OPERATING_STATUS, operatingStatus);
        nbt.setLong(NBT_WINDOW_ELAPSED, windowElapsedTicks);
        nbt.setLong(NBT_PLANNED_WINDOW, plannedWindowTicks);
        nbt.setDouble(NBT_BASELINE_M, baselineM);
        nbt.setLong(NBT_RECORDS_WRITTEN, recordsWritten);
        nbt.setLong(NBT_LAST_RECORDED_TICK, lastRecordedTick);
        nbt.setDouble(NBT_LAST_RECORDED_VALUE, lastRecordedValue);
        nbt.setDouble(NBT_LAST_RECORDED_UNCERTAINTY, lastRecordedUncertainty);
        // The save path writes this key as an int tag (writeToNBT); the network-data write must
        // match it, or the update tag (which rides the full writeToNBT) and the update packet
        // disagree on the tag type and a reader of the other type sees 0.
        nbt.setInteger(NBT_STORED_FE, batteries.getUniversalEnergyStored());
        nbt.setLong(NBT_MAX_FE, getMaxEnergyStored());
    }

    @Override
    protected void readNetworkData(NBTTagCompound nbt) {
        super.readNetworkData(nbt);
        machineEnabled = nbt.getBoolean(NBT_ENABLED);
        planMode = parsePlanModeOr(nbt.getString(NBT_PLAN_MODE), PlanMode.MANUAL);
        operatingStatus = nbt.getString(NBT_OPERATING_STATUS);
        windowElapsedTicks = nbt.getLong(NBT_WINDOW_ELAPSED);
        plannedWindowTicks = nbt.getLong(NBT_PLANNED_WINDOW);
        baselineM = nbt.getDouble(NBT_BASELINE_M);
        recordsWritten = nbt.getLong(NBT_RECORDS_WRITTEN);
        lastRecordedTick = nbt.getLong(NBT_LAST_RECORDED_TICK);
        lastRecordedValue = nbt.getDouble(NBT_LAST_RECORDED_VALUE);
        lastRecordedUncertainty = nbt.getDouble(NBT_LAST_RECORDED_UNCERTAINTY);
        displayStoredFe = nbt.getInteger(NBT_STORED_FE);
        displayMaxFe = nbt.getLong(NBT_MAX_FE);
        updateScreenText();
    }

    /** Sends the instrument's own local readout to the player's chat on the server and keeps a readback copy. */
    private void sendReadout(EntityPlayer player) {
        StringBuilder line = new StringBuilder();
        line.append("Comparator [").append(operatingStatus).append("] mode=").append(planMode.name())
                .append(" enabled=").append(machineEnabled)
                .append(" powerFE=").append(getUniversalEnergyStored()).append('/').append(getMaxEnergyStored())
                .append(" baselineM=").append(String.format(Locale.ROOT, "%.2f", baselineM));
        if (lastRecordedTick >= 0L) {
            line.append(" lastRec=").append(String.format(Locale.ROOT, "%.3e", lastRecordedValue))
                    .append("±").append(String.format(Locale.ROOT, "%.3e", lastRecordedUncertainty))
                    .append(" s^-2 (").append(lastRecordedSignal).append(") dwellEnd=").append(lastRecordedTick);
        } else {
            line.append(" lastRec=none");
        }
        SitePreview preview = sitePreview();
        if (preview.available) {
            line.append(" tailPresent=").append(preview.tailPresent)
                    .append(" tailQualifies=").append(preview.tailQualifies)
                    .append(" localB_nT=").append(String.format(Locale.ROOT, "%.3f", preview.localFieldT * 1e9d));
            TailEventModel model = siteTailEventModel();
            if (model != null) {
                line.append(" tailRate_per_day=")
                        .append(String.format(Locale.ROOT, "%.3f", model.ratePerSecond() * 86_400d));
            }
        } else {
            line.append(" siteEnv=unavailable");
        }
        if (planMode == PlanMode.TRIGGERED) {
            StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();
            line.append(" trigRing=").append(triggerRing.size()).append('/')
                    .append(Math.max(1, cfg.comparatorTriggerRingTicks))
                    .append(" trigRunning=").append(triggeredWindowRunning);
        }
        String text = line.toString();
        lastReadoutLine = text;
        player.sendMessage(new TextComponentString(text));
    }

    /** The last chat readout line produced on this tile (empty before the first readout click). */
    public String getLastReadoutLine() {
        return lastReadoutLine;
    }

    public boolean isTriggeredWindowRunning() {
        return triggeredWindowRunning;
    }

    public double getTriggerReferenceB() {
        return triggerReferenceB;
    }

    public long getTriggerStartSpaceTick() {
        return triggerStartSpaceTick;
    }

    public int getTriggerRingSize() {
        return triggerRing.size();
    }

    public long getLastClosedSpaceTick() {
        return lastClosedSpaceTick;
    }

    // ── IInventory (one measurement-carrier slot) and capabilities ─────────────────

    @Override
    public boolean hasCapability(Capability<?> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY
                || capability == CapabilityEnergy.ENERGY) {
            return true;
        }
        return super.hasCapability(capability, facing);
    }

    @Override
    public <T> T getCapability(Capability<T> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(itemHandler);
        }
        if (capability == CapabilityEnergy.ENERGY) {
            return CapabilityEnergy.ENERGY.cast(forgeEnergyStorage);
        }
        return super.getCapability(capability, facing);
    }

    @Override
    public int getSizeInventory() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return carrier.isEmpty();
    }

    @Override
    @Nonnull
    public ItemStack getStackInSlot(int index) {
        return index == 0 ? carrier : ItemStack.EMPTY;
    }

    @Override
    @Nonnull
    public ItemStack decrStackSize(int index, int count) {
        if (index != 0 || carrier.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack out;
        if (carrier.getCount() <= count) {
            out = carrier;
            carrier = ItemStack.EMPTY;
        } else {
            out = carrier.splitStack(count);
        }
        markDirty();
        return out;
    }

    @Override
    @Nonnull
    public ItemStack removeStackFromSlot(int index) {
        if (index != 0) {
            return ItemStack.EMPTY;
        }
        ItemStack out = carrier;
        carrier = ItemStack.EMPTY;
        markDirty();
        return out;
    }

    @Override
    public void setInventorySlotContents(int index, @Nonnull ItemStack stack) {
        if (index != 0) {
            return;
        }
        if (stack.isEmpty()) {
            carrier = ItemStack.EMPTY;
        } else if (isItemValidForSlot(0, stack)) {
            carrier = stack;
            if (carrier.getCount() > getInventoryStackLimit()) {
                carrier.setCount(getInventoryStackLimit());
            }
        }
        markDirty();
    }

    @Override
    public String getName() {
        return "comparator";
    }

    @Override
    public boolean hasCustomName() {
        return false;
    }

    @Override
    public ITextComponent getDisplayName() {
        return new TextComponentTranslation("tile.comparatorController.name");
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public void markDirty() {
        if (world != null) {
            super.markDirty();
        }
    }

    @Override
    public boolean isUsableByPlayer(EntityPlayer player) {
        return player != null && world != null
                && player.getDistance(pos.getX() + 0.5d, pos.getY() + 0.5d, pos.getZ() + 0.5d) < 64d;
    }

    @Override
    public void openInventory(EntityPlayer playerIn) {
    }

    @Override
    public void closeInventory(EntityPlayer playerIn) {
    }

    @Override
    public boolean isItemValidForSlot(int index, @Nonnull ItemStack stack) {
        return index == 0 && stack != null && !stack.isEmpty()
                && stack.getItem() instanceof IMeasurementCarrier;
    }

    @Override
    public int getField(int id) {
        return 0;
    }

    @Override
    public void setField(int id, int value) {
    }

    @Override
    public int getFieldCount() {
        return 0;
    }

    @Override
    public void clear() {
        carrier = ItemStack.EMPTY;
        markDirty();
    }

    // ── IUniversalEnergy (internal battery, cable- and charger-compatible) ─────────

    @Override
    public int acceptEnergy(int maxReceive, boolean simulate) {
        int accepted = batteries.acceptEnergy(maxReceive, simulate);
        if (!simulate && accepted > 0) {
            markDirty();
        }
        return accepted;
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        int extracted = batteries.extractEnergy(maxExtract, simulate);
        if (!simulate && extracted > 0) {
            markDirty();
        }
        return extracted;
    }

    @Override
    public int getUniversalEnergyStored() {
        return batteries.getUniversalEnergyStored();
    }

    @Override
    public int getMaxEnergyStored() {
        return batteries.getMaxEnergyStored();
    }

    @Override
    public void setMaxEnergyStored(int max) {
        batteries.setMaxEnergyStored(max);
        markDirty();
    }

    @Override
    public void setEnergyStored(int amt) {
        batteries.setEnergyStored(amt);
        markDirty();
    }

    @Override
    public boolean canReceive() {
        return true;
    }

    @Override
    public boolean canExtract() {
        return true;
    }

    // ── Persistence (symmetric writeToNBT / readFromNBT) ───────────────────────────

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        if (!carrier.isEmpty()) {
            nbt.setTag(NBT_CARRIER, carrier.writeToNBT(new NBTTagCompound()));
        } else {
            nbt.removeTag(NBT_CARRIER);
        }
        nbt.setBoolean(NBT_ENABLED, machineEnabled);
        nbt.setString(NBT_PLAN_MODE, planMode.name());
        nbt.setLong(NBT_DWELL_TICKS, dwellTicks);
        nbt.setDouble(NBT_TARGET_UNCERTAINTY, targetUncertaintyS2);
        nbt.setString(NBT_MANUAL_CONTROL, manualControl.name());
        NBTTagList controlsTag = new NBTTagList();
        for (ControlConfiguration c : planControls) {
            controlsTag.appendTag(new net.minecraft.nbt.NBTTagString(c.name()));
        }
        nbt.setTag(NBT_PLAN_CONTROLS, controlsTag);
        nbt.setInteger(NBT_PLAN_STEP, planStep);
        nbt.setInteger(NBT_STORED_FE, batteries.getUniversalEnergyStored());
        nbt.setString(NBT_LAST_WINDOW_STATUS, lastWindowStatus);
        nbt.setString(NBT_LAST_WINDOW_REASON, lastWindowReason);
        nbt.setBoolean(NBT_LAST_WINDOW_OVERRANGE, lastWindowOverrange);
        nbt.setLong(NBT_LAST_WINDOW_END_TICK, lastWindowEndTick);
        nbt.setDouble(NBT_LAST_RECORDED_VALUE, lastRecordedValue);
        nbt.setDouble(NBT_LAST_RECORDED_UNCERTAINTY, lastRecordedUncertainty);
        nbt.setString(NBT_LAST_RECORDED_SIGNAL, lastRecordedSignal);
        nbt.setLong(NBT_LAST_RECORDED_TICK, lastRecordedTick);
        nbt.setLong(NBT_RECORDS_WRITTEN, recordsWritten);
        nbt.setLong(NBT_INTEGRATION_TICKS, integrationTicksTotal);
        nbt.setLong(NBT_OVERRANGE_REFUSALS, overrangeRefusals);
        nbt.setDouble(NBT_LAST_SYSTEMATIC_FLOOR, lastSystematicFloorS2);
        nbt.setDouble(NBT_LAST_WINDOW_RESIDUAL, lastWindowResidualS2);
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        carrier = nbt.hasKey(NBT_CARRIER)
                ? new ItemStack(nbt.getCompoundTag(NBT_CARRIER)) : ItemStack.EMPTY;
        machineEnabled = nbt.getBoolean(NBT_ENABLED);
        String mode = nbt.getString(NBT_PLAN_MODE);
        planMode = parsePlanModeOr(mode, PlanMode.MANUAL);
        StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();
        dwellTicks = nbt.hasKey(NBT_DWELL_TICKS)
                ? Math.max(1L, nbt.getLong(NBT_DWELL_TICKS))
                : Math.max(1L, cfg.comparatorDefaultDwellTicks);
        targetUncertaintyS2 = nbt.getDouble(NBT_TARGET_UNCERTAINTY);
        String mc = nbt.getString(NBT_MANUAL_CONTROL);
        manualControl = parseControlOr(mc, ControlConfiguration.NOMINAL);
        planControls.clear();
        NBTTagList controlsTag = nbt.getTagList(NBT_PLAN_CONTROLS, 8);
        for (int i = 0; i < controlsTag.tagCount(); i++) {
            planControls.add(parseControlOr(controlsTag.getStringTagAt(i), null));
        }
        planControls.removeAll(Collections.singleton(null));
        if (planControls.isEmpty()) {
            planControls.add(ControlConfiguration.NOMINAL);
            planControls.add(ControlConfiguration.FIELD_OFF);
        }
        planStep = nbt.getInteger(NBT_PLAN_STEP);
        batteries.clear();
        UniversalBattery battery = new UniversalBattery(cfg.comparatorBatteryCapacityRF);
        batteries.addBattery(battery);
        battery.setEnergyStored(nbt.getInteger(NBT_STORED_FE));
        lastWindowStatus = nbt.getString(NBT_LAST_WINDOW_STATUS);
        lastWindowReason = nbt.getString(NBT_LAST_WINDOW_REASON);
        lastWindowOverrange = nbt.getBoolean(NBT_LAST_WINDOW_OVERRANGE);
        lastWindowEndTick = nbt.getLong(NBT_LAST_WINDOW_END_TICK);
        lastRecordedValue = nbt.getDouble(NBT_LAST_RECORDED_VALUE);
        lastRecordedUncertainty = nbt.getDouble(NBT_LAST_RECORDED_UNCERTAINTY);
        String ls = nbt.getString(NBT_LAST_RECORDED_SIGNAL);
        lastRecordedSignal = ls.isEmpty() ? ComparatorModel.SignalState.NO_READING.name() : ls;
        lastRecordedTick = nbt.getLong(NBT_LAST_RECORDED_TICK);
        recordsWritten = nbt.getLong(NBT_RECORDS_WRITTEN);
        integrationTicksTotal = nbt.getLong(NBT_INTEGRATION_TICKS);
        overrangeRefusals = nbt.getLong(NBT_OVERRANGE_REFUSALS);
        lastSystematicFloorS2 = nbt.getDouble(NBT_LAST_SYSTEMATIC_FLOOR);
        lastWindowResidualS2 = nbt.hasKey(NBT_LAST_WINDOW_RESIDUAL)
                ? nbt.getDouble(NBT_LAST_WINDOW_RESIDUAL) : Double.NaN;

        // Never credit an unloaded interval as integration and never replay a saved window or trigger ring.
        resetWindowProgress();
        resetTriggerState();
        ticksSinceStructureCheck = 0;
    }

    private static PlanMode parsePlanModeOr(String name, PlanMode fallback) {
        if (name != null && !name.isEmpty()) {
            try {
                return PlanMode.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                // Fall through to the stated fallback (unknown disk value never crashes chunk load).
            }
        }
        return fallback;
    }

    private static ControlConfiguration parseControlOr(String name, ControlConfiguration fallback) {
        if (name != null && !name.isEmpty()) {
            try {
                return ControlConfiguration.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                // Fall through to the caller's stated fallback below.
            }
        }
        return fallback;
    }
}
