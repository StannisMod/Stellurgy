package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.environment.ComparatorModel;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.space.BlockDelta;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SpaceSlotPool;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import net.minecraft.command.ICommandSender;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Probe verbs for the differential comparator instrument (`comparator-info`, `comparator-bodies`
 * READ; `comparator-config` ARRANGE; the carrier slot itself uses the standard `hatch fill` and
 * `hatch read` IInventory verbs). None of them calls
 * the response law or runs a measurement: measurement happens only through the controller's own
 * powered ticking integration windows. Dispatched from {@code machine} when the subcommand starts
 * with {@code comparator-}.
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
        out.put("magneticFieldPresent", preview.magneticFieldPresent);
        out.put("tAxialS2", finite(preview.tAxialS2));
        out.put("tidalMagnitudeS2", finite(preview.tidalMagnitudeS2));
        out.put("pullMagnitudeMS2", finite(preview.pullMagnitudeMS2));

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
        out.put("magneticFieldPresent", false);
        out.put("tAxialS2", null);
        out.put("tidalMagnitudeS2", null);
        out.put("pullMagnitudeMS2", null);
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
                    } else {
                        sendError(sender, "mode must be manual or plan");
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
