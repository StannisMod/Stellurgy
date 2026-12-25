package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.environment.ComparatorModel;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.environment.LocalEnvironment;
import dev.stannismod.stellurgy.environment.Magnetotail;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.TailEventModel;
import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.satellite.SatelliteLife;
import dev.stannismod.stellurgy.space.BlockDelta;
import dev.stannismod.stellurgy.space.CellWorldMapper;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SpaceSlotPool;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.command.ICommandSender;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Probe verbs for the differential comparator instrument (`comparator-info`, `comparator-bodies`,
 * `comparator-tailpose`, `comparator-fieldsample` READ; `comparator-config` ARRANGE, accepting
 * `manual`, `plan` and `triggered`
 * modes; the carrier slot itself uses the standard `hatch fill` and `hatch read` IInventory verbs).
 * None of them calls the response law or runs a measurement: measurement happens only through the
 * controller's own powered ticking integration windows. Dispatched from {@code machine} when the
 * subcommand starts with {@code comparator-}.
 */
final class ComparatorVerbs {

    private ComparatorVerbs() {
    }

    static void handle(MinecraftServer server, ICommandSender sender, String[] args) {
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "comparator-info":
                if (args.length != 5) {
                    sendError(sender, "usage: machine comparator-info <dim> <x> <y> <z>");
                    return;
                }
                handleInfo(server, sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE),
                        ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                        ProbeShared.parseIntOr(args[4], 0));
                return;
            case "comparator-bodies":
                if (args.length != 2) {
                    sendError(sender, "usage: machine comparator-bodies <cellKey>");
                    return;
                }
                handleBodies(server, sender, args[1]);
                return;
            case "comparator-tailpose":
                if (args.length != 4) {
                    sendError(sender, "usage: machine comparator-tailpose <cellKey> <alongFraction> <verticalBlocks>");
                    return;
                }
                handleTailPose(server, sender, args[1],
                        ProbeShared.parseDoubleOr(args[2], Double.NaN),
                        ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE));
                return;
            case "comparator-fieldsample":
                if (args.length < 5 || args.length > 7) {
                    sendError(sender, "usage: machine comparator-fieldsample <dim> <x> <y> <z>"
                            + " [tickOffset [sampleCount]]");
                    return;
                }
                handleFieldSample(server, sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE),
                        ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                        ProbeShared.parseIntOr(args[4], 0),
                        args.length >= 6 ? ProbeShared.parseIntOr(args[5], 0) : 0,
                        args.length >= 7 ? ProbeShared.parseIntOr(args[6], 1) : 1);
                return;
            case "comparator-config":
                if (args.length != 7) {
                    sendError(sender, "usage: machine comparator-config <dim> <x> <y> <z> <key> <value>");
                    return;
                }
                handleConfig(server, sender, args);
                return;
            default:
                sendError(sender, "unknown comparator verb " + args[0]);
        }
    }

    private static void handleInfo(MinecraftServer server, ICommandSender sender,
                                   int dim, int x, int y, int z) {
        Map<String, Object> out = baseInfoMap(dim, x, y, z);
        World world = server.getWorld(dim);
        BlockPos pos = new BlockPos(x, y, z);
        TileEntity tile = world == null ? null : world.getTileEntity(pos);
        if (!(tile instanceof TileComparatorController)) {
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        TileComparatorController c = (TileComparatorController) tile;
        StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();

        out.put("present", true);
        out.put("formed", c.isComplete());
        out.put("enabled", c.getMachineEnabled());
        out.put("baselineM", c.getBaselineM());
        out.put("isolationUnits", c.getIsolationUnits());
        out.put("rangeModules", c.getRangeModules());
        out.put("rangeLimitS2", c.installedRangeLimitS2(cfg));
        out.put("baseRangeS2", cfg.comparatorBaseRangeS2);
        out.put("rangePerModuleS2", cfg.comparatorRangePerModuleS2);
        out.put("storedFe", c.getUniversalEnergyStored());
        out.put("maxFe", c.getMaxEnergyStored());
        out.put("powerPerTickRF", cfg.comparatorPowerPerTickRF);

        out.put("planMode", c.getPlanMode().name());
        out.put("dwellTicks", c.getDwellTicks());
        out.put("targetUncertaintyS2", c.getTargetUncertaintyS2());
        out.put("manualControl", c.getManualControl().name());
        out.put("planControls", controlNames(c.getPlanControls()));
        out.put("planStep", c.getPlanStep());
        out.put("control", c.currentWindowControl().name());

        out.put("status", c.getOperatingStatus());
        out.put("lastWindowStatus", c.getLastWindowStatus());
        out.put("lastWindowReason", c.getLastWindowReason());
        out.put("overrange", c.isLastWindowOverrange());
        out.put("lastWindowEndTick", c.getLastWindowEndTick());
        out.put("windowElapsedTicks", c.getWindowElapsedTicks());
        out.put("plannedWindowTicks", c.getPlannedWindowTicks());
        out.put("systematicFloorS2", c.getLastSystematicFloorS2());
        out.put("lastWindowResidualS2", finite(c.getLastWindowResidualS2()));
        out.put("leakFractionBase", cfg.comparatorLeakFractionBase);
        out.put("armMassKg", cfg.comparatorArmMassKg);

        out.put("lastRecordedValue", c.getLastRecordedTick() >= 0L ? finite(c.getLastRecordedValue()) : null);
        out.put("lastRecordedUncertainty",
                c.getLastRecordedTick() >= 0L ? finite(c.getLastRecordedUncertainty()) : null);
        out.put("lastRecordedSignal", c.getLastRecordedSignal());
        out.put("lastRecordedTick", c.getLastRecordedTick());
        out.put("recordsWritten", c.getRecordsWritten());
        out.put("integrationTicksTotal", c.getIntegrationTicksTotal());
        out.put("overrangeRefusals", c.getOverrangeRefusals());

        ItemStack carrier = c.getCarrier();
        out.put("hasCarrier", !carrier.isEmpty());
        out.put("carrierItem", carrier.isEmpty() || carrier.getItem().getRegistryName() == null
                ? null : carrier.getItem().getRegistryName().toString());
        int heldRecords = 0;
        List<Map<String, Object>> rawRecords = new ArrayList<>();
        if (!carrier.isEmpty() && carrier.getItem() instanceof IMeasurementCarrier) {
            MeasurementLog log = ((IMeasurementCarrier) carrier.getItem()).measurementsOf(carrier);
            heldRecords = log.size();
            for (MeasurementRecord r : log.samplesOf(HyperphysicsQuantities.GRAVITY_GRADIENT.key())) {
                Map<String, Object> rm = new LinkedHashMap<>();
                rm.put("quantity", r.quantity().key());
                rm.put("unit", r.quantity().unit());
                rm.put("kind", r.kind().name());
                rm.put("value", finite(r.value()));
                rm.put("uncertainty", finite(r.uncertainty()));
                rm.put("tick", r.observedTick());
                rm.put("origin", r.origin());
                List<Map<String, Object>> conds = new ArrayList<>();
                for (MeasurementCondition mc : r.conditions()) {
                    Map<String, Object> cm = new LinkedHashMap<>();
                    cm.put("key", mc.key());
                    cm.put("unit", mc.unit());
                    cm.put("value", mc.value().isPresent() ? finite(mc.value().getAsDouble()) : null);
                    cm.put("uncertainty", mc.uncertainty().isPresent()
                            ? finite(mc.uncertainty().getAsDouble()) : null);
                    conds.add(cm);
                }
                rm.put("conditions", conds);
                rawRecords.add(rm);
            }
        }
        out.put("heldRecords", heldRecords);
        out.put("heldRawCount", rawRecords.size());
        out.put("rawRecords", rawRecords);

        TileComparatorController.SitePreview preview = c.sitePreview();
        out.put("environmentAvailable", preview.available);
        out.put("saddleQualifies", preview.saddleQualifies);
        out.put("tailPresent", preview.tailPresent);
        out.put("tailQualifies", preview.tailQualifies);
        out.put("magneticFieldPresent", preview.magneticFieldPresent);
        out.put("localFieldT", preview.available ? finite(preview.localFieldT) : null);
        out.put("tAxialS2", finite(preview.tAxialS2));
        out.put("tidalMagnitudeS2", finite(preview.tidalMagnitudeS2));
        out.put("pullMagnitudeMS2", finite(preview.pullMagnitudeMS2));

        out.put("spaceTick", SpaceSubsystem.spaceClock());
        out.put("holdActive", c.isAnyHoldActive());
        out.put("holdChunkTicket", c.isHoldChunkTicketActive());
        out.put("holdSlotRef", c.isHoldSlotRefActive());
        out.put("holdShipLoad", c.getHeldShipId() != null);
        out.put("holdShipId", c.getHeldShipId());
        out.put("triggerRingSize", c.getTriggerRingSize());
        out.put("triggeredWindowRunning", c.isTriggeredWindowRunning());
        out.put("triggerReferenceB", c.isTriggeredWindowRunning() ? finite(c.getTriggerReferenceB()) : null);
        out.put("triggerStartSpaceTick", c.getTriggerStartSpaceTick());
        out.put("lastClosedSpaceTick", c.getLastClosedSpaceTick());
        out.put("readout", c.getLastReadoutLine());

        dev.stannismod.stellurgy.environment.TailEventModel model = c.siteTailEventModel();
        out.put("tailEventSeed", model != null ? Long.valueOf(model.seed()) : null);
        out.put("tailEventRatePerSecond", model != null ? finite(model.ratePerSecond()) : null);
        out.put("tailEventDurationS", model != null ? finite(model.durationS()) : null);
        out.put("tailEventSecondsPerTick", model != null ? finite(model.secondsPerTick()) : null);

        ProbeShared.send(sender, ProbeShared.jsonMap(out));
    }

    /** Every key comparator-info can return, filled with an honest absent/default value. */
    private static Map<String, Object> baseInfoMap(int dim, int x, int y, int z) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("present", false);
        out.put("dim", dim);
        out.put("x", x);
        out.put("y", y);
        out.put("z", z);
        out.put("formed", false);
        out.put("enabled", false);
        out.put("baselineM", 0d);
        out.put("isolationUnits", 0);
        out.put("rangeModules", 0);
        out.put("rangeLimitS2", 0d);
        out.put("baseRangeS2", 0d);
        out.put("rangePerModuleS2", 0d);
        out.put("storedFe", 0);
        out.put("maxFe", 0);
        out.put("powerPerTickRF", 0);
        out.put("planMode", TileComparatorController.PlanMode.MANUAL.name());
        out.put("dwellTicks", 0L);
        out.put("targetUncertaintyS2", 0d);
        out.put("manualControl", ControlConfiguration.NOMINAL.name());
        out.put("planControls", new ArrayList<String>());
        out.put("planStep", 0);
        out.put("control", ControlConfiguration.NOMINAL.name());
        out.put("status", "ABSENT");
        out.put("lastWindowStatus", "");
        out.put("lastWindowReason", "");
        out.put("overrange", false);
        out.put("lastWindowEndTick", -1L);
        out.put("windowElapsedTicks", 0L);
        out.put("plannedWindowTicks", 0L);
        out.put("systematicFloorS2", 0d);
        out.put("lastWindowResidualS2", null);
        out.put("leakFractionBase", 0d);
        out.put("armMassKg", 0d);
        out.put("lastRecordedValue", null);
        out.put("lastRecordedUncertainty", null);
        out.put("lastRecordedSignal", ComparatorModel.SignalState.NO_READING.name());
        out.put("lastRecordedTick", -1L);
        out.put("recordsWritten", 0L);
        out.put("integrationTicksTotal", 0L);
        out.put("overrangeRefusals", 0L);
        out.put("hasCarrier", false);
        out.put("carrierItem", null);
        out.put("heldRecords", 0);
        out.put("heldRawCount", 0);
        out.put("rawRecords", new ArrayList<Map<String, Object>>());
        out.put("environmentAvailable", false);
        out.put("saddleQualifies", false);
        out.put("tailPresent", false);
        out.put("tailQualifies", false);
        out.put("magneticFieldPresent", false);
        out.put("localFieldT", null);
        out.put("tAxialS2", null);
        out.put("tidalMagnitudeS2", null);
        out.put("pullMagnitudeMS2", null);
        out.put("spaceTick", 0L);
        out.put("holdActive", false);
        out.put("holdChunkTicket", false);
        out.put("holdSlotRef", false);
        out.put("holdShipLoad", false);
        out.put("holdShipId", null);
        out.put("triggerRingSize", 0);
        out.put("triggeredWindowRunning", false);
        out.put("triggerReferenceB", null);
        out.put("triggerStartSpaceTick", -1L);
        out.put("lastClosedSpaceTick", -1L);
        out.put("readout", "");
        out.put("tailEventSeed", null);
        out.put("tailEventRatePerSecond", null);
        out.put("tailEventDurationS", null);
        out.put("tailEventSecondsPerTick", null);
        return out;
    }

    private static void handleBodies(MinecraftServer server, ICommandSender sender, String key) {
        GalacticCoord cell = GalacticCoord.fromCellKey(key);
        UniverseRegistry reg = UniverseRegistry.get(server);
        if (cell == null || reg == null) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("error", cell == null ? "malformed cell key" : "universe registry unavailable");
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        long tick = SpaceSubsystem.spaceClock();
        List<Map<String, Object>> bodies = new ArrayList<>();
        for (SystemBody b : reg.bodiesAt(cell)) {
            if (b == null) {
                continue;
            }
            BlockDelta local = reg.positionInCell(cell, b.absoluteAt(tick), tick);
            Map<String, Object> bm = new LinkedHashMap<>();
            bm.put("dim", b.dimId());
            bm.put("kind", b.kind().name());
            bm.put("massEarths", b.massEarths());
            bm.put("radiusEarths", b.radiusEarths());
            bm.put("definesFrame", b.definesFrame());
            bm.put("cellKey", b.name().cellKey());
            bm.put("lx", local.dx());
            bm.put("ly", local.dy());
            bm.put("lz", local.dz());
            bodies.add(bm);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("cellKey", cell.cellKey());
        out.put("sx", cell.sectorX());
        out.put("sy", cell.sectorY());
        out.put("sz", cell.sectorZ());
        out.put("tick", tick);
        out.put("bodies", bodies);
        ProbeShared.send(sender, ProbeShared.jsonMap(out));
    }

    private static void handleConfig(MinecraftServer server, ICommandSender sender, String[] args) {
        World world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                ProbeShared.parseIntOr(args[4], 0)));
        if (!(tile instanceof TileComparatorController)) {
            sendError(sender, "no comparator controller at this address");
            return;
        }
        TileComparatorController c = (TileComparatorController) tile;
        String key = args[5].toLowerCase(Locale.ROOT);
        String value = args[6];
        try {
            switch (key) {
                case "mode":
                    if ("manual".equalsIgnoreCase(value)) {
                        c.setPlanMode(TileComparatorController.PlanMode.MANUAL);
                    } else if ("plan".equalsIgnoreCase(value)) {
                        c.setPlanMode(TileComparatorController.PlanMode.PLAN);
                    } else if ("triggered".equalsIgnoreCase(value)) {
                        c.setPlanMode(TileComparatorController.PlanMode.TRIGGERED);
                    } else {
                        sendError(sender, "mode must be manual, plan or triggered");
                        return;
                    }
                    break;
                case "dwellticks":
                    c.setDwellTicks(Long.parseLong(value));
                    break;
                case "targetuncertaintys2":
                    c.setTargetUncertaintyS2(Double.parseDouble(value));
                    break;
                case "control":
                    c.setManualControl(ControlConfiguration.valueOf(value.toUpperCase(Locale.ROOT)));
                    break;
                case "plancontrols": {
                    String[] parts = value.split(",");
                    List<ControlConfiguration> list = new ArrayList<>();
                    for (String part : parts) {
                        if (!part.trim().isEmpty()) {
                            list.add(ControlConfiguration.valueOf(part.trim().toUpperCase(Locale.ROOT)));
                        }
                    }
                    c.setPlanControls(list);
                    break;
                }
                case "enabled":
                    c.setMachineEnabled(Boolean.parseBoolean(value));
                    break;
                default:
                    sendError(sender, "unknown comparator config key " + args[5]);
                    return;
            }
        } catch (IllegalArgumentException bad) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("error", "refused config value");
            out.put("detail", bad.getMessage());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("mode", c.getPlanMode().name());
        out.put("dwellTicks", c.getDwellTicks());
        out.put("targetUncertaintyS2", c.getTargetUncertaintyS2());
        out.put("control", c.getManualControl().name());
        out.put("enabled", c.getMachineEnabled());
        ProbeShared.send(sender, ProbeShared.jsonMap(out));
    }

    /**
     * {@code machine comparator-tailpose <cellKey> <alongFraction> <verticalBlocks>} — where a
     * comparator build's arm MIDPOINT must stand in the cell's slot world for its site to sit in the
     * primary body's magnetotail: {@code nose + alongFraction·length} metres down the tail axis the
     * tail itself reads (anti-sunward at the current tick), offset {@code verticalBlocks} world
     * blocks up from the body's chart position. The reply carries the quantized world position the
     * build's d=2 midpoint rounds to, the env position it realizes through the same chart mapping
     * the controller's own site read uses (round-tripped and checked), and the observations a
     * trigger scenario states its sensitivity from: the site's local field at a quiet tick and one
     * ring window later, at an event's peak, and the tail's event-model parameters. Pure
     * computation — nothing is placed, enabled or written; the site predicate is the built machine's
     * own readout, with the build's measured baseline. When the pose's world Y falls outside the
     * buildable band the mirrored offset ({@code -verticalBlocks}, same sheet distance on the other
     * side) is tried; both outside is an error, never a saturation.
     */
    private static void handleTailPose(MinecraftServer server, ICommandSender sender, String key,
                                       double alongFraction, int verticalBlocks) {
        if (!(alongFraction >= 0d && alongFraction <= 1d)) {
            sendError(sender, "alongFraction must lie within [0, 1]");
            return;
        }
        GalacticCoord cell = GalacticCoord.fromCellKey(key);
        UniverseRegistry reg = UniverseRegistry.get(server);
        if (cell == null || reg == null) {
            sendError(sender, cell == null ? "malformed cell key" : "universe registry unavailable");
            return;
        }
        long tick = SpaceSubsystem.spaceClock();
        SystemBody primary = TileComparatorController.primaryBodyOf(reg, cell);
        DimensionProperties props = primary == null ? null
                : DimensionManager.getInstance().getDimensionPropertiesOrNull(primary.dimId());
        if (primary == null || props == null) {
            sendError(sender, "cell names no primary body with properties");
            return;
        }
        Optional<PlanetEnvironment> envOpt = SatelliteLife.bodyEnvironment(props, primary, reg);
        if (!envOpt.isPresent()) {
            sendError(sender, "primary body derives no environment");
            return;
        }
        PlanetEnvironment env = envOpt.get();
        Optional<Magnetotail> tailOpt = env.magnetotailModel();
        if (!tailOpt.isPresent()) {
            sendError(sender, "primary body has no magnetotail model");
            return;
        }
        Magnetotail tail = tailOpt.get();
        SystemBody star = SatelliteLife.dominantStarOf(reg, primary);
        if (star == null) {
            sendError(sender, "system names no star for the tail axis");
            return;
        }
        Vector3d sunward = new Vector3d(SatelliteLife.companionPositionM(primary, star, tick));
        double starDistance = sunward.length();
        if (!(starDistance > 0d)) {
            sendError(sender, "star position law answers no direction at this tick");
            return;
        }
        Vector3d tailAxisEnv = sunward.div(starDistance).negate();
        double metresPerBlock = AstronomicalBodyHelper.METRES_PER_CHART_BLOCK;
        BlockDelta primaryLocal = reg.positionInCell(cell, primary.absoluteAt(tick), tick);
        double nosePlus = tail.noseM() + alongFraction * tail.lengthM();

        // The vertical offset lands on the world Y of the pose; the mirror keeps the same sheet
        // distance on the other side of the current sheet, where tanh's sign flip leaves |B|'s
        // profile the same.
        double directY = primaryLocal.dy()
                + (tailAxisEnv.z * nosePlus) / metresPerBlock + verticalBlocks;
        boolean mirrored = Math.round(directY) < 6L || Math.round(directY) > 246L;
        int effectiveVertical = mirrored ? -verticalBlocks : verticalBlocks;
        Vector3d requested = new Vector3d(tailAxisEnv).mul(nosePlus);
        requested.z += effectiveVertical * metresPerBlock;
        double wx = primaryLocal.dx() + requested.x / metresPerBlock;
        double wy = primaryLocal.dy() + requested.z / metresPerBlock;
        double wz = primaryLocal.dz() - requested.y / metresPerBlock;
        long qy = Math.round(wy);
        if (qy < 6L || qy > 246L) {
            sendError(sender, "tail pose leaves the buildable band at world Y " + qy);
            return;
        }
        GalacticCoord coord = CellWorldMapper.coordOfPoseWithin(cell, wx, wy, wz);
        BlockDelta apart = reg.absoluteOf(coord, tick).minus(primary.absoluteAt(tick));
        Vector3d positionM = new Vector3d(apart.dx(), -apart.dz(), apart.dy())
                .mul(metresPerBlock);
        if (positionM.distance(requested) > 300d) {
            sendError(sender, "pose round-trip mismatch by " + positionM.distance(requested) + " m");
            return;
        }

        TailEventModel events = tail.events();
        long q = events.durationTicks();
        int ring = Math.max(1, StellurgyConfiguration.getCurrentConfig().comparatorTriggerRingTicks);
        long quietTick = -1L;
        for (long t = tick; t <= tick + q + ring + 10L; t++) {
            if (!events.eventLiveAt(t) && !events.eventLiveAt(t + ring)) {
                quietTick = t;
                break;
            }
        }
        if (quietTick < 0L) {
            sendError(sender, "no event-free ring window near the current tick");
            return;
        }
        LocalEnvironment quiet = env.sample(positionM, quietTick);
        double quietFieldT = fieldMagnitudeT(quiet);
        double quietAfterRingFieldT = fieldMagnitudeT(env.sample(positionM, quietTick + ring));
        List<Long> starts = events.eventStartsBetween(tick + 50L, tick + 5L * q + 50L);
        Long previewStart = starts.isEmpty() ? null : starts.get(0);
        Double peakFieldT = null;
        Long peakTick = null;
        if (previewStart != null) {
            peakTick = previewStart + q / 2L;
            peakFieldT = fieldMagnitudeT(env.sample(positionM, peakTick));
        }
        // The quiet AFTER the previewed event: a trigger calibration needs to know whether the field
        // comes back, because the release compares the live field against the trigger-time baseline.
        Double quietAfterEventFieldT = null;
        if (previewStart != null && !events.eventLiveAt(previewStart + q + ring)) {
            quietAfterEventFieldT = fieldMagnitudeT(env.sample(positionM, previewStart + q + ring));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("cellKey", cell.cellKey());
        out.put("tick", tick);
        out.put("alongFraction", alongFraction);
        out.put("verticalBlocks", effectiveVertical);
        out.put("mirrored", mirrored);
        out.put("primaryDim", primary.dimId());
        out.put("primaryKind", primary.kind().name());
        out.put("noseM", finite(tail.noseM()));
        out.put("lengthM", finite(tail.lengthM()));
        out.put("wx", finite(wx));
        out.put("wy", finite(wy));
        out.put("wz", finite(wz));
        out.put("qx", Long.valueOf(Math.round(wx)));
        out.put("qy", Long.valueOf(Math.round(wy)));
        out.put("qz", Long.valueOf(Math.round(wz)));
        out.put("lx", primaryLocal.dx());
        out.put("ly", primaryLocal.dy());
        out.put("lz", primaryLocal.dz());
        out.put("ex", finite(positionM.x));
        out.put("ey", finite(positionM.y));
        out.put("ez", finite(positionM.z));
        out.put("tailPresent", quiet.magnetotail().isPresent());
        out.put("magneticFieldPresent", quiet.magneticField().isPresent());
        out.put("localFieldT", finite(quietFieldT));
        out.put("densityPerCm3", quiet.magnetotail().isPresent()
                ? finite(quiet.magnetotail().get().plasmaDensityPerCm3()) : null);
        out.put("variability", quiet.magnetotail().isPresent()
                ? finite(quiet.magnetotail().get().fieldVariability()) : null);
        out.put("quietTick", quietTick);
        out.put("quietFieldT", finite(quietFieldT));
        out.put("quietFieldTAfterRing", finite(quietAfterRingFieldT));
        out.put("previewEventStart", previewStart);
        out.put("peakTick", peakTick);
        out.put("peakFieldT", previewStart == null ? null : finite(peakFieldT));
        out.put("quietFieldTAfterEvent", quietAfterEventFieldT == null ? null
                : finite(quietAfterEventFieldT));
        out.put("tailEventSeed", events.seed());
        out.put("tailEventRatePerSecond", finite(events.ratePerSecond()));
        out.put("tailEventDurationS", finite(events.durationS()));
        out.put("tailEventSecondsPerTick", finite(events.secondsPerTick()));
        out.put("durationTicks", q);
        ProbeShared.send(sender, ProbeShared.jsonMap(out));
    }

    /**
     * {@code machine comparator-fieldsample <dim> <x> <y> <z> [tickOffset [sampleCount]]} — the local
     * field the cell's primary environment answers at one world block position, sampled at the space
     * clock plus the offset for {@code sampleCount} consecutive ticks (the environment is a pure
     * function of the tick, so a future offset is the same sample the machine will read when that
     * tick arrives, and a past offset is the sample it would have read). The position mapping is the
     * machine's own site mapping — block centre through {@link CellWorldMapper#coordOfPoseWithin},
     * re-derived at every sampled tick — so a calibration measured here reads the exact per-tick
     * series a standing machine at those coordinates feeds its trigger ring: the same ticks, the
     * same primary-relative positions. Answers the magnitude in tesla, whether a field and a tail
     * answer there at all, the absolute tick of the first sample, and the per-tick
     * {@code samples} array of {@code tick} and {@code fieldT} pairs. Pure read: nothing ticks and
     * no response law runs.
     */
    private static void handleFieldSample(MinecraftServer server, ICommandSender sender, int dim,
                                          int x, int y, int z, int tickOffset, int sampleCount) {
        World world = server.getWorld(dim);
        if (world == null) {
            sendError(sender, "world not loaded");
            return;
        }
        GalacticCoord cell = SpaceSlotPool.cellCoordFor(dim);
        UniverseRegistry reg = UniverseRegistry.get(server);
        if (cell == null || reg == null) {
            sendError(sender, cell == null ? "the dimension is no cell slot world"
                    : "universe registry unavailable");
            return;
        }
        SystemBody primary = TileComparatorController.primaryBodyOf(reg, cell);
        DimensionProperties props = primary == null ? null
                : DimensionManager.getInstance().getDimensionPropertiesOrNull(primary.dimId());
        if (primary == null || props == null) {
            sendError(sender, "cell names no primary body with properties");
            return;
        }
        Optional<PlanetEnvironment> envOpt = SatelliteLife.bodyEnvironment(props, primary, reg);
        if (!envOpt.isPresent()) {
            sendError(sender, "primary body derives no environment");
            return;
        }
        PlanetEnvironment env = envOpt.get();
        GalacticCoord coord = CellWorldMapper.coordOfPoseWithin(cell,
                x + 0.5d, y + 0.5d, z + 0.5d);
        int count = Math.max(1, sampleCount);
        long firstTick = SpaceSubsystem.spaceClock() + tickOffset;
        List<Map<String, Object>> samples = new ArrayList<>(count);
        double firstFieldT = 0d;
        boolean magneticFieldPresent = false;
        boolean tailPresent = false;
        for (int i = 0; i < count; i++) {
            long tick = firstTick + i;
            BlockDelta apart = reg.absoluteOf(coord, tick).minus(primary.absoluteAt(tick));
            Vector3d positionM = new Vector3d(apart.dx(), -apart.dz(), apart.dy())
                    .mul(AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);
            LocalEnvironment sampled = env.sample(positionM, tick);
            double fieldT = fieldMagnitudeT(sampled);
            if (i == 0) {
                firstFieldT = fieldT;
                magneticFieldPresent = sampled.magneticField().isPresent();
                tailPresent = sampled.magnetotail().isPresent();
            }
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("tick", tick);
            s.put("fieldT", finite(fieldT));
            samples.add(s);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("cellKey", cell.cellKey());
        out.put("tick", firstTick);
        out.put("fieldT", finite(firstFieldT));
        out.put("magneticFieldPresent", magneticFieldPresent);
        out.put("tailPresent", tailPresent);
        out.put("samples", samples);
        ProbeShared.send(sender, ProbeShared.jsonMap(out));
    }

    /** |B| in tesla of one sample; an absent field member is physically B = 0, as the controller reads it. */
    private static double fieldMagnitudeT(LocalEnvironment env) {
        if (env == null || !env.magneticField().isPresent()) {
            return 0d;
        }
        return env.magneticField().get().length();
    }

    private static List<String> controlNames(List<ControlConfiguration> controls) {
        List<String> names = new ArrayList<>();
        for (ControlConfiguration c : controls) {
            names.add(c.name());
        }
        return names;
    }

    private static Object finite(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? null : v;
    }

    private static void sendError(ICommandSender sender, String message) {
        ProbeShared.send(sender, "{\"error\":\"" + ProbeShared.escapeJson(message) + "\"}");
    }
}
