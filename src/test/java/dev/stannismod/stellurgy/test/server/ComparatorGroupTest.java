package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: the differential comparator's built-instrument mechanics cluster (C37's CMP-1..CMP-12).
 * No existing shared server group holds a differential-gradiometer multiblock, its parametric arm
 * geometry, its measurement-carrier dock, or its space-clock integration windows.
 *
 * <p>What this group does NOT see: the client input pipeline (mouse/keyboard events to packets); where a
 * server act is needed ({@code block activate} TRIGGER driving {@code Block#onBlockActivated} with a
 * player and an item) it uses the server's own block-use entry, and the client e2e over the full input
 * pipeline is owed by C37's CMP-25 station deployment/console path. Paths into a staged state that are
 * not the subject (placing the multiblock blocks and hatches, filling energy, dock placements other than
 * the click/intake subjects) are arranged by typed probe verbs on each scenario's OWN freshly minted
 * slot world, which is unloaded in {@code finally} so no sibling scenario shares its chunks, tickets or
 * FakePlayer inventory. The instrument's site environment is the real primary body's
 * {@code PlanetEnvironment} of a bound slot world; slots bound to a scratch store test the
 * NO_ENVIRONMENT refusal.</p>
 */
public class ComparatorGroupTest extends AbstractSharedServerTest {

    /** A constant: controller block registry id. */
    private static final String CONTROLLER_ID = "stellurgy:comparatorcontroller";
    /** A constant: arm block registry id. */
    private static final String ARM_ID = "stellurgy:comparatorarm";
    /** A constant: isolation block registry id. */
    private static final String ISO_ID = "stellurgy:comparatorisolation";
    /** A constant: range module block registry id. */
    private static final String RANGE_ID = "stellurgy:comparatorrange";
    /** A constant: libVulpes structure block registry id. */
    private static final String BEAM_ID = "libvulpes:structuremachine";
    /** A constant: libVulpes hatch block registry id. */
    private static final String HATCH_ID = "libvulpes:hatch";
    /** A constant: data stick carrier registry id (lowercased by ResourceLocation). */
    private static final String STICK_ID = "stellurgy:dataunit";
    /** A constant: memory crystal carrier registry id (lowercased by ResourceLocation). */
    private static final String CRYSTAL_ID = "stellurgy:memorycrystal";
    /** A constant: controller meta for horizontal SOUTH (horizontalIndex 0), STATE off. */
    private static final int META_SOUTH = 0;
    /** A constant: physical seconds per environment tick (C33 DIFF-4's 3.6 s). */
    private static final double SECONDS_PER_TICK = 3.6d;
    /** A constant: metres per chart block in the environment frame mapping. */
    private static final double METRES_PER_BLOCK = 250d;
    /** A constant: reference gradient ASD in s^-2 per sqrt(Hz) (CMP-13's 20 mE/sqrt(Hz)). */
    private static final double ASD_REFERENCE = 20e-12d;
    /** A constant: reference baseline in metres (CMP-13's 0.5 m). */
    private static final double REFERENCE_BASELINE_M = 0.5d;
    /** A constant: window-decided record type published by the test mixin. */
    private static final String TYPE_WINDOW = "comparator_window_decided";
    /** A constant: status-edge record type published by the test mixin. */
    private static final String TYPE_STATUS = "comparator_status";
    /** A constant: window-decision instrument name. */
    private static final String INST_WINDOW = "comparator_window_events";
    /** A constant: status-edge instrument name. */
    private static final String INST_STATUS = "comparator_status_events";
    /** A constant: handoff instrument name. */
    private static final String INST_HANDOFF = "comparator_handoff_events";
    /** A constant: handoff record type. */
    private static final String TYPE_HANDOFF = "comparator_record_handed";

    /** One scenario's freshly minted slot world and the chunk tickets it holds. */
    private static final class Slot {
        final int dim;
        final String cellKey;
        final String storeName;
        final List<String> chunks = new ArrayList<>();

        Slot(int dim, String cellKey, String storeName) {
            this.dim = dim;
            this.cellKey = cellKey;
            this.storeName = storeName;
        }
    }

    /** A placed build's coordinates, all on one horizontal Z line with controller meta SOUTH. */
    private static final class Placed {
        final Slot slot;
        final int cx, cy, cz, d;

        Placed(Slot slot, int cx, int cy, int cz, int d) {
            this.slot = slot;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.d = d;
        }
    }

    private Events events() {
        return new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
    }

    private static void requireArranged(String what, boolean condition) {
        ArrangementFailure.requireArranged(what, condition);
    }

    private Slot openScratchSlot(String label) throws Exception {
        int dim = arrange("stellurgytest space pool-register 1").requireOk().intArray("dims")[0];
        String store = "scratch_" + label;
        Slot slot = new Slot(dim, null, store);
        Reply load = arrange("stellurgytest space load " + dim + " " + store).requireOk();
        requireArranged("scratch slot world loaded", load.bool("present"));
        return slot;
    }

    /** Opens a fresh slot world bound to dimension 0's own planet cell in the galactic lattice. */
    private Slot openCellSlot() throws Exception {
        Reply ci = read("stellurgytest space cell-info 0 0 0 0").requireOk();
        String key = ci.textOr("dimCell", null);
        requireArranged("dimension 0's planet cell is in the galactic lattice",
                key != null && !key.contains("."));
        String[] parts = key.split("_");
        long sx = Long.parseLong(parts[0]);
        long sy = Long.parseLong(parts[1]);
        long sz = Long.parseLong(parts[2]);
        int dim = arrange("stellurgytest space pool-register 1").requireOk().intArray("dims")[0];
        Slot slot = new Slot(dim, key, key);
        Reply load = arrange("stellurgytest space load " + dim + " " + sx + " " + sy + " " + sz).requireOk();
        requireArranged("cell slot world loaded", load.bool("present"));
        requireArranged("cell slot bound to requested cell", key.equals(load.textOr("cellKey", null)));
        return slot;
    }

    private void releaseAllTickets(Slot slot) throws Exception {
        for (String key : new ArrayList<>(slot.chunks)) {
            String[] parts = key.split(" ");
            arrange("stellurgytest chunk release " + slot.dim + " " + parts[0] + " " + parts[1]).requireOk();
        }
        slot.chunks.clear();
    }

    private void closeSlot(Slot slot) throws Exception {
        releaseAllTickets(slot);
        arrange("stellurgytest space unload " + slot.dim).requireOk();
        // Unload saves the world into the shared store folder named by the binding; drop our folder so
        // the next scenario bound to the same cell never inherits its blocks or controller NBT.
        arrange("stellurgytest space delete-store " + slot.storeName).requireOk();
    }

    private void forceloadBox(Slot slot, int xMin, int zMin, int xMax, int zMax) throws Exception {
        for (int cx = xMin >> 4; cx <= (xMax >> 4); cx++) {
            for (int cz = zMin >> 4; cz <= (zMax >> 4); cz++) {
                String key = cx + " " + cz;
                if (!slot.chunks.contains(key)) {
                    arrange("stellurgytest chunk forceload " + slot.dim + " " + cx + " " + cz).requireOk();
                    slot.chunks.add(key);
                }
            }
        }
    }

    private void setBlock(Slot slot, int x, int y, int z, String id, int meta) throws Exception {
        Reply r = arrange("stellurgytest block setmeta " + slot.dim + " " + x + " " + y + " " + z
                + " " + id + " " + meta).requireOk();
        requireArranged("staged block " + id + " at " + x + "," + y + "," + z,
                id.equals(r.text("block")));
    }

    private void setAir(Slot slot, int x, int y, int z) throws Exception {
        arrange("stellurgytest block setmeta " + slot.dim + " " + x + " " + y + " " + z
                + " minecraft:air 0").requireOk();
    }

    private static int[] refFreeOffsets(int index) {
        // Five face offsets of the reference arm that do not point at the controller (0,0,-1).
        int[][] offsets = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}};
        return offsets[index];
    }

    private static int[] measFreeOffsets(int index) {
        // Five face offsets of the measurement arm that do not point along the beam (0,0,+1).
        int[][] offsets = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, -1}};
        return offsets[index];
    }

    private void placeIsolation(Slot slot, int cx, int cy, int cz, int fromInclusive, int toExclusive)
            throws Exception {
        int rz = cz + 1;
        for (int i = fromInclusive; i < toExclusive; i++) {
            int[] o = refFreeOffsets(i);
            setBlock(slot, cx + o[0], cy + o[1], rz + o[2], ISO_ID, 0);
        }
    }

    private void placeRangeModules(Slot slot, int measX, int measY, int measZ,
                                   int fromInclusive, int toExclusive) throws Exception {
        for (int i = fromInclusive; i < toExclusive; i++) {
            int[] o = measFreeOffsets(i);
            setBlock(slot, measX + o[0], measY + o[1], measZ + o[2], RANGE_ID, 0);
        }
    }

    /** Places controller, arms and beam on a SOUTH front line and checks formation once. */
    private Placed buildMachine(Slot slot, int cx, int cy, int cz, int d, int isoCount, int rangeCount)
            throws Exception {
        forceloadBox(slot, cx - 2, cz - d - 2, cx + 2, cz + 3);
        setBlock(slot, cx, cy, cz, CONTROLLER_ID, META_SOUTH);
        setBlock(slot, cx, cy, cz + 1, ARM_ID, 0);
        for (int k = 1; k < d; k++) {
            setBlock(slot, cx, cy, cz - k, BEAM_ID, 0);
        }
        setBlock(slot, cx, cy, cz - d, ARM_ID, 0);
        placeIsolation(slot, cx, cy, cz, 0, isoCount);
        placeRangeModules(slot, cx, cy, cz - d, 0, rangeCount);
        Reply checked = act("stellurgytest machine try-complete " + slot.dim + " " + cx + " " + cy + " " + cz)
                .requireOk();
        requireArranged("machine formed after try-complete", checked.bool("isComplete"));
        return new Placed(slot, cx, cy, cz, d);
    }

    /**
     * Places the d=2 build so its baseline midpoint sits at env offset (envPxMetres, 0, ~0) metres
     * from the cell's primary body along env X (perpendicular to the arm axis, which runs along
     * env Y for a SOUTH front). siteContext maps positionM to
     * ((round(mx) - lx)·250, -(round(mz) - lz)·250, (round(my) - ly)·250) with mx = cx + 0.5,
     * my = cy + 0.5, mz = cz for d=2.
     */
    private Placed placeAtPrimaryOffset(Slot slot, double envPxMetres, int isoCount, int rangeCount)
            throws Exception {
        Reply bodies = read("stellurgytest machine comparator-bodies " + slot.cellKey).requireOk();
        Reply primary = primaryBodyOf(bodies);
        long px = primary.longInteger("lx");
        long py = primary.longInteger("ly");
        long pz = primary.longInteger("lz");
        int cx = (int) (px + Math.round(envPxMetres / METRES_PER_BLOCK)) - 1;
        int cy = (int) Math.max(20L, Math.min(230L, py - 1L));
        int cz = (int) pz;
        Placed placed = buildMachine(slot, cx, cy, cz, 2, isoCount, rangeCount);
        Reply pi = info(slot, placed);
        requireArranged("placed cell site is formed", pi.bool("formed"));
        requireArranged("placed cell site has bound gravity environment", pi.bool("environmentAvailable"));
        return placed;
    }

    /** The same primary choice TileComparatorController#primaryBodyOf makes, from probe bodies. */
    private static Reply primaryBodyOf(Reply bodies) {
        Reply bestFraming = null;
        Reply bestMassive = null;
        for (Reply b : bodies.elements("bodies")) {
            double mass = b.number("massEarths");
            if (mass > 0d) {
                if (b.bool("definesFrame") && (bestFraming == null
                        || mass > bestFraming.number("massEarths"))) {
                    bestFraming = b;
                }
                if (!"STAR".equals(b.text("kind")) && (bestMassive == null
                        || mass > bestMassive.number("massEarths"))) {
                    bestMassive = b;
                }
            }
        }
        Reply chosen = bestFraming != null ? bestFraming : bestMassive;
        requireArranged("cell names a primary body with mass", chosen != null);
        return chosen;
    }

    private Reply info(Slot s, Placed p) throws Exception {
        return read("stellurgytest machine comparator-info " + s.dim + " " + p.cx + " " + p.cy + " " + p.cz)
                .requireOk();
    }

    private Reply config(Slot s, Placed p, String key, String value) throws Exception {
        return arrange("stellurgytest machine comparator-config " + s.dim + " " + p.cx + " " + p.cy + " "
                + p.cz + " " + key + " " + value).requireOk();
    }

    private void setEnabled(Slot s, Placed p, boolean enabled) throws Exception {
        arrange("stellurgytest machine set-enabled " + s.dim + " " + p.cx + " " + p.cy + " " + p.cz
                + " " + enabled).requireOk();
    }

    private void seedPower(Slot s, Placed p) throws Exception {
        long maxFe = info(s, p).longInteger("maxFe");
        requireArranged("controller battery capacity positive", maxFe > 0L);
        arrange("stellurgytest machine stored-energy " + s.dim + " " + p.cx + " " + p.cy + " " + p.cz
                + " " + maxFe).requireOk();
    }

    private void dockStick(Slot s, Placed p) throws Exception {
        arrange("stellurgytest hatch fill " + s.dim + " " + p.cx + " " + p.cy + " " + p.cz
                + " 0 " + STICK_ID + " 1 0").requireOk();
    }

    private String[] posFields(Slot s, Placed p) {
        return new String[]{"dim", String.valueOf(s.dim),
                "x", String.valueOf(p.cx), "y", String.valueOf(p.cy), "z", String.valueOf(p.cz)};
    }

    private static String[] appendFields(String[] base, String... extra) {
        String[] out = new String[base.length + extra.length];
        System.arraycopy(base, 0, out, 0, base.length);
        System.arraycopy(extra, 0, out, base.length, extra.length);
        return out;
    }

    private String blockNameAt(Slot s, int x, int y, int z) throws Exception {
        return read("stellurgytest block at " + s.dim + " " + x + " " + y + " " + z).text("block");
    }

    private static double conditionValue(Reply rawRecord, String key) {
        return rawRecord.elementWhereAll("conditions", "key", key).number("value");
    }

    private static String findWindowByRecordTick(List<String> windows, long recordTick) {
        String found = null;
        for (String w : windows) {
            long rt = (long) Events.number(w, "recordTick");
            if (rt == recordTick && found == null) {
                found = w;
            }
        }
        return found;
    }

    // ── CMP-1 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-1")
    @RedWitness(member = "TileComparatorController#attemptCompleteStructure",
            at = "baselineM = Math.sqrt(ref.distanceSq(meas));",
            replacedBy = "baselineM = 1d;",
            fails = "CMP1 measured baseline at d=2",
            on = "2026-12-22")
    public void formationIsParametricMeasuredAndNeverSwapsBlocks() throws Exception {
        Plot plot = plot();
        Slot slot = openScratchSlot("formation" + plot.originX + "_" + plot.originZ);
        Events ev = events();
        try {
            int cx = plot.originX + 20, cy = 120, cz = plot.originZ + 20;
            Placed p = buildMachine(slot, cx, cy, cz, 2, 2, 1);
            Reply formed = info(slot, p);
            assertTrue("CMP1 formed at d=2", formed.bool("formed"));
            assertEquals("CMP1 measured baseline at d=2", 3.0d, formed.number("baselineM"), 1e-9d);
            assertEquals("CMP1 isolation at ref faces", 2, formed.integer("isolationUnits"));
            assertEquals("CMP1 range modules at meas faces", 1, formed.integer("rangeModules"));
            assertEquals("CMP1 reference arm block stands at C+F", ARM_ID, blockNameAt(slot, cx, cy, cz + 1));

            // Re-space to d=5 (baseline 6 m) by editing real blocks only, add modules, recheck.
            setBlock(slot, cx, cy, cz - 2, BEAM_ID, 0);
            setBlock(slot, cx, cy, cz - 3, BEAM_ID, 0);
            setBlock(slot, cx, cy, cz - 4, BEAM_ID, 0);
            setBlock(slot, cx, cy, cz - 5, ARM_ID, 0);
            placeIsolation(slot, cx, cy, cz, 2, 4);
            placeRangeModules(slot, cx, cy, cz - 5, 0, 3);
            Reply retry = act("stellurgytest machine try-complete " + slot.dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            assertTrue("CMP1 try-complete after re-spacing formed", retry.bool("isComplete"));
            Reply reSpaced = info(slot, p);
            assertTrue("CMP1 formed at d=5", reSpaced.bool("formed"));
            assertEquals("CMP1 measured baseline at d=5", 6.0d, reSpaced.number("baselineM"), 1e-9d);
            assertEquals("CMP1 measured isolation after adding blocks", 4, reSpaced.integer("isolationUnits"));
            assertEquals("CMP1 measured range after adding modules", 3, reSpaced.integer("rangeModules"));
            assertEquals("CMP1 measurement arm at C-5F", ARM_ID, blockNameAt(slot, cx, cy, cz - 5));
            assertEquals("CMP1 beam cell stands as placed, never swapped", BEAM_ID,
                    blockNameAt(slot, cx, cy, cz - 3));
            assertEquals("CMP1 isolation block stands as placed", ISO_ID,
                    blockNameAt(slot, cx + refFreeOffsets(0)[0], cy + refFreeOffsets(0)[1],
                            cz + 1 + refFreeOffsets(0)[2]));
            assertEquals("CMP1 controller block never swapped", CONTROLLER_ID,
                    blockNameAt(slot, cx, cy, cz));

            long markBreak = ev.markInstrumented();
            setAir(slot, cx, cy, cz - 3);
            Reply broken = act("stellurgytest machine try-complete " + slot.dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            assertFalse("CMP1 broken beam makes try-complete return false", broken.bool("isComplete"));
            ev.awaitRecordWithFields(markBreak, TYPE_STATUS, "UNFORMED status edge after beam break",
                    2000, appendFields(posFields(slot, p), "status", "UNFORMED"));
            Events.assertInstrumentRan(ev.since(markBreak), INST_STATUS, "unformed status transition");
            Reply unformed = info(slot, p);
            assertFalse("CMP1 broken beam makes info formed false", unformed.bool("formed"));
            assertEquals("CMP1 unformed machine status", "UNFORMED", unformed.text("status"));
            assertEquals("CMP1 unformed baseline zeroed", 0.0d, unformed.number("baselineM"), 0d);
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-2 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-2")
    @RedWitness(member = "TileComparatorController#handlePlayerUse",
            at = "if (holdingCarrier) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP2 insert carrier into empty dock",
            on = "2026-12-22")
    public void playerClicksInsertAndRetrieveCarrierWithoutCopying() throws Exception {
        Plot plot = plot();
        Slot slot = openScratchSlot("clicks" + plot.originX + "_" + plot.originZ);
        try {
            Placed p = buildMachine(slot, plot.originX + 20, 120, plot.originZ + 20, 2, 0, 0);
            String base = "stellurgytest block activate " + slot.dim + " " + p.cx + " " + p.cy + " " + p.cz;

            Reply insert = act(base + " false " + STICK_ID).requireOk();
            assertTrue("CMP2 insert carrier into empty dock", insert.bool("handled"));
            assertEquals("CMP2 insert shrinks hand stack to zero", 0, insert.integer("heldCountAfter"));
            assertEquals("CMP2 insert leaves nothing extra in player inventory",
                    0, insert.integer("carriedTotalAfter"));
            Reply afterInsert = info(slot, p);
            assertTrue("CMP2 dock holds carrier after insert", afterInsert.bool("hasCarrier"));
            assertEquals("CMP2 dock holds the data stick", STICK_ID, afterInsert.text("carrierItem"));

            Reply second = act(base + " false " + CRYSTAL_ID).requireOk();
            assertFalse("CMP2 occupied dock refuses second carrier", second.bool("handled"));
            assertEquals("CMP2 refused insert does not consume held item", 1, second.integer("heldCountAfter"));
            assertEquals("CMP2 dock carrier unchanged by refused insert", STICK_ID,
                    info(slot, p).text("carrierItem"));

            Reply stoneClick = act(base + " false minecraft:stone").requireOk();
            assertFalse("CMP2 non-carrier right-click returns false", stoneClick.bool("handled"));
            assertTrue("CMP2 non-carrier click leaves carrier docked", info(slot, p).bool("hasCarrier"));

            Reply takeBack = act(base + " true empty").requireOk();
            assertTrue("CMP2 sneak-click retrieves docked carrier", takeBack.bool("handled"));
            assertEquals("CMP2 retrieved carrier now in player inventory",
                    1, takeBack.integer("carriedTotalAfter"));
            assertEquals("CMP2 retrieved item is the same data stick item", STICK_ID,
                    takeBack.text("carriedItemAfter"));
            Reply afterTake = info(slot, p);
            assertFalse("CMP2 dock empty after take-back", afterTake.bool("hasCarrier"));

            Reply emptyTake = act(base + " false empty").requireOk();
            assertFalse("CMP2 empty-hand click on empty dock returns false", emptyTake.bool("handled"));
            assertFalse("CMP2 empty dock stays empty", info(slot, p).bool("hasCarrier"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-3 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-3")
    @RedWitness(member = "TileComparatorController#pumpPorts",
            at = "if (!carrierHasRaw(carrier)) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "CMP3 disabled controller discharged stick",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> preIntake = Window.over(",
            why = "a disabled controller pulls nothing and publishes no intake record; the window's two "
                    + "reads judge that its dock never gains a carrier over the span")
    public void itemPortsIntakeAndDischargeOnDisableOnly() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 3);
            int inX = p.cx + 1, inY = p.cy, inZ = p.cz;
            int outX = p.cx - 1, outY = p.cy, outZ = p.cz;
            setBlock(slot, inX, inY, inZ, HATCH_ID, 0);
            setBlock(slot, outX, outY, outZ, HATCH_ID, 1);
            forceloadBox(slot, p.cx - 2, p.cz - 3, p.cx + 2, p.cz + 2);
            act("stellurgytest machine try-complete " + slot.dim + " " + p.cx + " " + p.cy + " " + p.cz)
                    .requireOk();
            requireArranged("formed with hatches linked", info(slot, p).bool("formed"));

            arrange("stellurgytest hatch fill " + slot.dim + " " + inX + " " + inY + " " + inZ
                    + " 0 " + STICK_ID + " 1 0").requireOk();
            Window<Reply> preIntake = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 6);
            assertEquals("CMP3 disabled dock gains nothing over window: " + preIntake, 0.0d,
                    preIntake.change(r -> r.bool("hasCarrier") ? 1.0d : 0.0d), 0.0d);
            assertFalse("CMP3 disabled controller does not intake from input hatch",
                    info(slot, p).bool("hasCarrier"));
            Reply inBefore = read("stellurgytest hatch read " + slot.dim + " " + inX + " " + inY + " " + inZ);
            assertEquals("CMP3 input hatch still holds its stick before enable", 1,
                    inBefore.element("slots", "item", STICK_ID).integer("count"));

            config(slot, p, "dwellticks", "3");
            config(slot, p, "control", "NOMINAL");
            seedPower(slot, p);
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);

            ev.awaitRecordWithFields(mark, TYPE_WINDOW, "first recorded window from hatch stick",
                    4000, appendFields(posFields(slot, p), "status", "RECORDED"));
            long markB = ev.mark();
            ev.awaitRecordWithFields(markB, TYPE_WINDOW, "later recorded window on same stick",
                    4000, appendFields(posFields(slot, p), "status", "RECORDED"));

            Reply whileRunning = info(slot, p);
            assertTrue("CMP3 stick stays docked across windows while enabled",
                    whileRunning.bool("hasCarrier"));
            int atLeastTwo = whileRunning.integer("heldRawCount");
            assertTrue("CMP3 docked stick accumulated at least two records", atLeastTwo >= 2);
            Reply inAfter = read("stellurgytest hatch read " + slot.dim + " " + inX + " " + inY + " " + inZ);
            assertEquals("CMP3 input hatch emptied by the intake (not copied)", 0,
                    inAfter.elements("slots").length);
            Events.assertInstrumentRan(ev.since(mark), INST_WINDOW, "comparator window decisions on docked stick");

            arrange("stellurgytest hatch fill " + slot.dim + " " + outX + " " + outY + " " + outZ
                    + " 0 minecraft:stone 1 0").requireOk();
            long markDisable = ev.mark();
            setEnabled(slot, p, false);
            Reply statusLink = Reply.of("status link",
                    ev.awaitRecordWithFields(markDisable, TYPE_STATUS, "DISABLED edge on disable",
                            3000, posFields(slot, p)));
            assertEquals("CMP3 disable status edge recorded", "DISABLED", statusLink.text("status"));
            Events.assertInstrumentRan(ev.since(markDisable), INST_STATUS, "disable status transition");

            Reply afterDisable = info(slot, p);
            assertFalse("CMP3 disabled controller discharged stick", afterDisable.bool("hasCarrier"));
            Reply outHatch = read("stellurgytest hatch read " + slot.dim + " " + outX + " " + outY + " " + outZ);
            Reply discharged = outHatch.element("slots", "item", STICK_ID);
            assertEquals("CMP3 discharged stick goes to first empty output slot past stone", 1,
                    discharged.integer("slot"));
            assertEquals("CMP3 discharged stack count is one", 1, discharged.integer("count"));
            assertTrue("CMP3 discharged stick kept every recorded gradient measurement",
                    discharged.integer("rawGradientCount") >= atLeastTwo);
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-4 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-4")
    @RedWitness(member = "TileComparatorController#finishWindow",
            at = "planStep = Math.floorMod(planStep + 1, planControls.size());",
            replacedBy = "planStep = 0;",
            fails = "CMP4 plan advances control on RECORDED",
            on = "2026-12-22")
    public void planAndManualRunOneWindowStepAndAdvanceOnlyOnRecords() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 3);
            requireArranged("site environment available", info(slot, p).bool("environmentAvailable"));
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "4");

            config(slot, p, "plancontrols", "FIELD_OFF,NOMINAL");
            config(slot, p, "mode", "plan");
            long rw0 = info(slot, p).longInteger("recordsWritten");
            long markPlan = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(markPlan, TYPE_WINDOW, "two plan windows recorded",
                    4000, appendFields(posFields(slot, p), "status", "RECORDED",
                            "recordsWritten", String.valueOf(rw0 + 2L)));
            setEnabled(slot, p, false);
            Reply infoPlan = info(slot, p);
            List<String> recordedPlanWindows = Events.recordsWhereAll(ev.since(markPlan, TYPE_WINDOW),
                    appendFields(posFields(slot, p), "status", "RECORDED"));
            assertTrue("CMP4 at least two plan windows recorded", recordedPlanWindows.size() >= 2);
            assertEquals("CMP4 first plan control is plan's step 0", "FIELD_OFF",
                    Events.text(recordedPlanWindows.get(0), "control"));
            assertEquals("CMP4 plan advances control on RECORDED", "NOMINAL",
                    Events.text(recordedPlanWindows.get(1), "control"));
            assertEquals("CMP4 third plan window would wrap only modulo plan size",
                    recordedPlanWindows.size() % 2, infoPlan.integer("planStep"));
            Events.assertInstrumentRan(ev.since(markPlan), INST_WINDOW, "plan windows ran");

            int stepAfterPlan = infoPlan.integer("planStep");
            config(slot, p, "control", "FIELD_OFF");
            config(slot, p, "mode", "manual");
            long rwBefore = info(slot, p).longInteger("recordsWritten");
            long markManual = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(markManual, TYPE_WINDOW, "two manual windows completed",
                    4000, appendFields(posFields(slot, p), "status", "RECORDED",
                            "recordsWritten", String.valueOf(rwBefore + 2L)));
            setEnabled(slot, p, false);
            Reply infoManual = info(slot, p);
            assertEquals("CMP4 manual mode keeps plan step", (long) stepAfterPlan,
                    infoManual.longInteger("planStep"));
            List<String> manualWindows = Events.recordsWhereAll(ev.since(markManual, TYPE_WINDOW),
                    appendFields(posFields(slot, p), "status", "RECORDED"));
            assertTrue("CMP4 at least two manual windows recorded", manualWindows.size() >= 2);
            for (String w : manualWindows) {
                assertEquals("CMP4 manual window runs manual control", "FIELD_OFF",
                        Events.text(w, "control"));
                assertEquals("CMP4 manual window runs same window step and configured dwell", 4L,
                        (long) Events.number(w, "windowTicks"));
            }
            Events.assertInstrumentRan(ev.since(markManual), INST_WINDOW, "manual windows ran same step");
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-5 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-5")
    @RedWitness(verdict = "target window uses solver length",
            member = "TileComparatorController#integratePoweredTick",
            at = "targetPlanned = byTarget.getAsLong();",
            replacedBy = "targetPlanned = Math.max(1L, dwellTicks);",
            fails = "CMP5 target window ticks",
            on = "2026-12-22")
    @RedWitness(verdict = "unreachable target refuses without integrating",
            member = "TileComparatorController#integratePoweredTick",
            at = "setOperatingStatus(\"TARGET_UNATTAINABLE\"); resetWindowProgress(); return;",
            replacedBy = "setOperatingStatus(\"INTEGRATING\"); resetWindowProgress(); return;",
            fails = "CMP5 unreachable target status",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wUnreach = Window.over(",
            why = "TARGET_UNATTAINABLE is a standing status that finishes no window and writes no record; "
                    + "the two reads judge that integration, charge and progress stay unmoved over the span")
    public void fixedDwellAndTargetUncertaintyChooseWindowLengthAndRefuseBelowFloor() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 5, 3);
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "6");
            config(slot, p, "targetuncertaintys2", "0");
            long markFixed = ev.markInstrumented();
            setEnabled(slot, p, true);
            Reply linkFixed = Reply.of("fixed window link",
                    ev.awaitRecordWithFields(markFixed, TYPE_WINDOW, "fixed dwell window completed",
                            3000, appendFields(posFields(slot, p), "status", "RECORDED")));
            setEnabled(slot, p, false);
            long fixedEnd = linkFixed.longInteger("endTick");
            Reply infoFixed = info(slot, p);
            assertEquals("CMP5 fixed dwell window status", "RECORDED", linkFixed.text("status"));
            assertEquals("CMP5 fixed dwell window ticks", 6L, linkFixed.longInteger("windowTicks"));
            Reply recFixed = infoFixed.elementWhereAll("rawRecords", "tick", String.valueOf(fixedEnd));
            Reply dwellCond = recFixed.elementWhereAll("conditions", "key", "dwell");
            assertEquals("CMP5 fixed dwell condition in seconds", 6d * SECONDS_PER_TICK,
                    dwellCond.number("value"), 1e-12d);
            assertEquals("CMP5 dwell condition exact uncertainty zero", 0.0d,
                    dwellCond.number("uncertainty"), 0d);

            // Target-length phase: from live preview tAxial, isolation and leak compute the floor and
            // choose a target placing the exact window at 9.5 ticks -> shortest whole window is 10.
            double baseline = infoFixed.number("baselineM");
            double iso = infoFixed.number("isolationUnits");
            double leak = infoFixed.number("leakFractionBase");
            double tAxial = Math.abs(infoFixed.number("tAxialS2"));
            double floor = (leak / (1d + iso)) * tAxial;
            requireArranged("systematic floor positive on site", floor > 0d && leak > 0d && tAxial > 0d);
            double asd = ASD_REFERENCE * (REFERENCE_BASELINE_M / baseline);
            double windowSExact = 9.5d * SECONDS_PER_TICK;
            double target = Math.sqrt(floor * floor + (asd * asd) / windowSExact);
            config(slot, p, "targetuncertaintys2", String.valueOf(target));
            long markTarget = ev.mark();
            setEnabled(slot, p, true);
            Reply linkTarget = Reply.of("target window link",
                    ev.awaitRecordWithFields(markTarget, TYPE_WINDOW, "target-driven window completed",
                            3000, appendFields(posFields(slot, p), "status", "RECORDED")));
            setEnabled(slot, p, false);
            long targetEnd = linkTarget.longInteger("endTick");
            Reply infoTarget = info(slot, p);
            assertEquals("CMP5 target window status", "RECORDED", linkTarget.text("status"));
            long targetWindowTicks = linkTarget.longInteger("windowTicks");
            assertEquals("CMP5 target window ticks", 10L, targetWindowTicks);
            Reply recTarget = infoTarget.elementWhereAll("rawRecords", "tick", String.valueOf(targetEnd));
            assertEquals("CMP5 target dwell matches actual window ticks",
                    targetWindowTicks * SECONDS_PER_TICK,
                    recTarget.elementWhereAll("conditions", "key", "dwell").number("value"), 1e-9d);
            assertTrue("CMP5 stated uncertainty reaches target: u=" + recTarget.number("uncertainty")
                    + " target=" + target,
                    recTarget.number("uncertainty") <= target * (1d + 1e-3d));
            Events.assertInstrumentRan(ev.since(markFixed), INST_WINDOW, "fixed and target windows");

            int recordsBeforeTarget = infoTarget.integer("heldRawCount");
            double floorLive = (leak / (1d + iso)) * Math.abs(infoTarget.number("tAxialS2"));
            requireArranged("live systematic floor positive for unreachable target", floorLive > 0d);
            config(slot, p, "targetuncertaintys2", String.valueOf(0.5d * floorLive));
            setEnabled(slot, p, true);
            Window<Reply> wUnreach = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 12);
            Reply unreach = info(slot, p);
            assertEquals("CMP5 unreachable target status", "TARGET_UNATTAINABLE", unreach.text("status"));
            assertEquals("CMP5 unreachable target resets elapsed progress", 0L,
                    unreach.longInteger("windowElapsedTicks"));
            assertEquals("CMP5 unreachable target integrates no ticks over window: " + wUnreach, 0.0d,
                    wUnreach.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP5 unreachable target draws no energy over window: " + wUnreach, 0.0d,
                    wUnreach.change(r -> r.longInteger("storedFe")), 0.0d);
            assertEquals("CMP5 unreachable target writes no record", recordsBeforeTarget,
                    unreach.integer("heldRawCount"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-6 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-6")
    @RedWitness(member = "TileComparatorController#update",
            at = "if (batteries.getUniversalEnergyStored() < power) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP6 no-power status during power cut",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wPre = Window.over(",
            why = "mid-window state before the power cut is reached by spending six ticks of integration; "
                    + "the two reads confirm progress is advancing and not yet at the 60-tick dwell")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wCut = Window.over(",
            why = "NO_POWER is a standing refusal that publishes no per-tick record; the two reads judge "
                    + "that neither integrationTicksTotal nor storedFe advances while unpowered")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wRun2 = Window.over(",
            why = "mid-window progress before the disable is reached by six powered ticks; the window "
                    + "confirms progress advances between its two reads")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wDis = Window.over(",
            why = "DISABLED is a standing state that publishes no per-tick record; the two reads judge "
                    + "that no integration or recording happens while disabled")
    public void powerLossAndDisableMidWindowDoNotCreditOfflineDwell() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 3);
            dockStick(slot, p);
            seedPower(slot, p);
            long maxFe = info(slot, p).longInteger("maxFe");
            config(slot, p, "dwellticks", "60");
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            Reply firstEdge = Reply.of("status link",
                    ev.awaitRecordWithFields(mark, TYPE_STATUS, "initial integrating status edge",
                            3000, appendFields(posFields(slot, p), "status", "INTEGRATING")));
            assertEquals("CMP6 status on enable with power is INTEGRATING", "INTEGRATING",
                    firstEdge.text("status"));
            Events.assertInstrumentRan(ev.since(mark), INST_STATUS, "initial integration status edge");

            Window<Reply> wPre = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 6);
            assertTrue("CMP6 mid-window progress advances over window: " + wPre,
                    wPre.change(r -> r.longInteger("windowElapsedTicks")) > 0.0d);
            Reply mid = info(slot, p);
            requireArranged("window still in flight before power cut (60-tick dwell)",
                    mid.longInteger("windowElapsedTicks") > 0L && mid.longInteger("windowElapsedTicks") < 45L);

            arrange("stellurgytest machine stored-energy " + slot.dim + " " + p.cx + " " + p.cy + " "
                    + p.cz + " 0").requireOk();
            Window<Reply> wCut = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 12);
            Reply cut = info(slot, p);
            assertEquals("CMP6 no-power status during power cut", "NO_POWER", cut.text("status"));
            assertEquals("CMP6 power loss clears window progress", 0L, cut.longInteger("windowElapsedTicks"));
            assertEquals("CMP6 unpowered ticks do not integrate over window: " + wCut, 0.0d,
                    wCut.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP6 unpowered ticks draw no energy over window: " + wCut, 0.0d,
                    wCut.change(r -> r.longInteger("storedFe")), 0.0d);

            long markRestore = ev.mark();
            arrange("stellurgytest machine stored-energy " + slot.dim + " " + p.cx + " " + p.cy + " "
                    + p.cz + " " + maxFe).requireOk();
            ev.awaitRecordWithFields(markRestore, TYPE_WINDOW, "window after power restore",
                    5000, appendFields(posFields(slot, p), "status", "RECORDED"));
            setEnabled(slot, p, false);
            List<String> afterRestore = Events.recordsWhereAll(ev.since(markRestore, TYPE_WINDOW),
                    appendFields(posFields(slot, p), "status", "RECORDED"));
            assertFalse("CMP6 window after restore recorded", afterRestore.isEmpty());
            assertEquals("CMP6 restored window integrates full dwell from scratch", 60L,
                    (long) Events.number(afterRestore.get(0), "windowTicks"));

            int recordsBeforeDisable = info(slot, p).integer("heldRawCount");
            setEnabled(slot, p, true);
            Window<Reply> wRun2 = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 6);
            requireArranged("mid-window progress before disable",
                    wRun2.change(r -> r.longInteger("windowElapsedTicks")) > 0.0d);
            setEnabled(slot, p, false);
            Window<Reply> wDis = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 10);
            Reply dis = info(slot, p);
            assertEquals("CMP6 disabled status", "DISABLED", dis.text("status"));
            assertEquals("CMP6 window progress zero while disabled", 0L, dis.longInteger("windowElapsedTicks"));
            assertEquals("CMP6 disabled controller adds no integration ticks over window: " + wDis, 0.0d,
                    wDis.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP6 disabled controller writes no records over window: " + wDis, 0.0d,
                    wDis.change(r -> r.integer("heldRawCount")), 0.0d);
            assertEquals("CMP6 disabled controller keeps prior record count",
                    recordsBeforeDisable, dis.integer("heldRawCount"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-7 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-7")
    @RedWitness(member = "ComparatorModel#read",
            at = "if (Math.abs(yPhi) > rangeLimitS2) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP7 first window overrange status",
            on = "2026-12-22")
    public void overRangeRefusesThenAddedRangeModulesRecordSameSite() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 4.0e7d, 0, 0);
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "3");
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            Reply linkOver = Reply.of("overrange link",
                    ev.awaitRecordWithFields(mark, TYPE_WINDOW, "first window decision at base range",
                            4000, posFields(slot, p)));
            setEnabled(slot, p, false);
            assertEquals("CMP7 first window overrange status", "OVER_RANGE", linkOver.text("status"));
            Reply info0 = info(slot, p);
            assertTrue("CMP7 overrange flag on controller", info0.bool("overrange"));
            assertEquals("CMP7 lastWindowStatus overrange", "OVER_RANGE", info0.text("lastWindowStatus"));
            assertTrue("CMP7 overrange refusal counter incremented",
                    info0.longInteger("overrangeRefusals") >= 1L);
            assertEquals("CMP7 overrange writes nothing to stick", 0, info0.integer("heldRawCount"));
            assertFalse("CMP7 last recorded value stays absent after overrange", info0.has("lastRecordedValue"));
            assertTrue("CMP7 carrier stays docked after overrange refusal", info0.bool("hasCarrier"));
            Events.assertInstrumentRan(ev.since(mark), INST_WINDOW, "overrange window decision");

            double residualAbs = Math.abs(info0.number("lastWindowResidualS2"));
            double base = info0.number("rangeLimitS2");
            double perModule = info0.number("rangePerModuleS2");
            requireArranged("site residual exceeds base range by margin", residualAbs > 20d * base);
            requireArranged("range per module positive", perModule > 0d);
            int needed = -1;
            for (int cand = 0; cand <= 5; cand++) {
                if (needed == -1 && base + cand * perModule > 1.2d * residualAbs) {
                    needed = cand;
                }
            }
            requireArranged("enough free faces for needed range modules", needed >= 1 && needed <= 5);
            requireArranged("one fewer module would still be over range",
                    base + (needed - 1) * perModule < residualAbs);

            placeRangeModules(slot, p.cx, p.cy, p.cz - p.d, 0, needed);
            act("stellurgytest machine try-complete " + slot.dim + " " + p.cx + " " + p.cy + " " + p.cz)
                    .requireOk();
            Reply withModules = info(slot, p);
            assertEquals("CMP7 range module count after placing modules", needed,
                    withModules.integer("rangeModules"));
            assertEquals("CMP7 range limit grew by per-module law", base + needed * perModule,
                    withModules.number("rangeLimitS2"), Math.abs(withModules.number("rangeLimitS2")) * 1e-9d);

            long markB = ev.mark();
            setEnabled(slot, p, true);
            Reply linkRecord = Reply.of("ranged link",
                    ev.awaitRecordWithFields(markB, TYPE_WINDOW, "window decision with added range",
                            4000, posFields(slot, p)));
            setEnabled(slot, p, false);
            assertEquals("CMP7 ranged window records at same site", "RECORDED", linkRecord.text("status"));
            Reply infoDone = info(slot, p);
            assertTrue("CMP7 stick now holds records from ranged site", infoDone.integer("heldRawCount") >= 1);
            assertFalse("CMP7 last window no longer overrange", infoDone.bool("overrange"));
            assertTrue("CMP7 overrange refusal count never reset",
                    infoDone.longInteger("overrangeRefusals") >= info0.longInteger("overrangeRefusals"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-8 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-8")
    @RedWitness(member = "TileComparatorController#update",
            at = "if (control == ControlConfiguration.REVERSED_CURRENT || control == ControlConfiguration.DUMMY_LOAD) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP8 unsupported control status",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wUnsup = Window.over(",
            why = "UNSUPPORTED_CONTROL is a standing refusal publishing no per-tick record; the two reads "
                    + "judge no integration and no energy draw across the span")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wDummy = Window.over(",
            why = "DUMMY_LOAD refusal is likewise a standing state without per-tick records; the two reads "
                    + "judge no integration and no energy draw across the span")
    public void unsupportedControlRefusesLiveWindowWithoutCharging() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 2);
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "30");
            config(slot, p, "control", "REVERSED_CURRENT");
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_STATUS, "status edge after enabling unsupported control",
                    3000, posFields(slot, p));
            Events.assertInstrumentRan(ev.since(mark), INST_STATUS, "unsupported control status edge");

            Window<Reply> wUnsup = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 10);
            Reply a1 = info(slot, p);
            assertEquals("CMP8 unsupported control status", "UNSUPPORTED_CONTROL", a1.text("status"));
            assertEquals("CMP8 unsupported control adds no integration ticks over window: " + wUnsup, 0.0d,
                    wUnsup.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP8 unsupported control draws no power over window: " + wUnsup, 0.0d,
                    wUnsup.change(r -> r.longInteger("storedFe")), 0.0d);
            assertEquals("CMP8 unsupported control resets progress", 0L, a1.longInteger("windowElapsedTicks"));
            assertEquals("CMP8 unsupported control writes no records", 0, a1.integer("heldRawCount"));
            assertTrue("CMP8 docked carrier untouched by unsupported control", a1.bool("hasCarrier"));

            setEnabled(slot, p, false);
            config(slot, p, "control", "DUMMY_LOAD");
            setEnabled(slot, p, true);
            Window<Reply> wDummy = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 10);
            Reply dummy = info(slot, p);
            assertEquals("CMP8 DUMMY_LOAD also refused as unsupported control",
                    "UNSUPPORTED_CONTROL", dummy.text("status"));
            assertEquals("CMP8 DUMMY_LOAD integrates no ticks over window: " + wDummy, 0.0d,
                    wDummy.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP8 DUMMY_LOAD draws no energy over window: " + wDummy, 0.0d,
                    wDummy.change(r -> r.longInteger("storedFe")), 0.0d);
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-9 ─────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-9")
    @RedWitness(member = "TileComparatorController#integratePoweredTick",
            at = "setOperatingStatus(\"NO_ENVIRONMENT\"); resetWindowProgress(); return;",
            replacedBy = "setOperatingStatus(\"INTEGRATING\"); resetWindowProgress(); return;",
            fails = "CMP9 no environment status",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wNoEnv = Window.over(",
            why = "NO_ENVIRONMENT is a standing refusal publishing no per-tick record; the two reads judge "
                    + "no integration and no energy draw across the span")
    public void unboundSlotWorldRefusesNoEnvironmentWithoutCharging() throws Exception {
        Plot plot = plot();
        Slot slot = openScratchSlot("noenv" + plot.originX + "_" + plot.originZ);
        Events ev = events();
        try {
            Placed p = buildMachine(slot, plot.originX + 20, 120, plot.originZ + 20, 2, 0, 2);
            Reply initial = info(slot, p);
            requireArranged("formed controller in scratch world", initial.bool("formed"));
            requireArranged("scratch slot has no environment", !initial.bool("environmentAvailable"));
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "5");

            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_STATUS, "status edge in unbound slot world",
                    3000, posFields(slot, p));
            Events.assertInstrumentRan(ev.since(mark), INST_STATUS, "unbound world status edge");

            Window<Reply> wNoEnv = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 12);
            Reply a1 = info(slot, p);
            assertEquals("CMP9 no environment status", "NO_ENVIRONMENT", a1.text("status"));
            assertEquals("CMP9 NO_ENVIRONMENT adds no integration ticks over window: " + wNoEnv, 0.0d,
                    wNoEnv.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP9 NO_ENVIRONMENT draws no power over window: " + wNoEnv, 0.0d,
                    wNoEnv.change(r -> r.longInteger("storedFe")), 0.0d);
            assertEquals("CMP9 NO_ENVIRONMENT resets progress", 0L, a1.longInteger("windowElapsedTicks"));
            assertEquals("CMP9 NO_ENVIRONMENT writes no records", 0, a1.integer("heldRawCount"));
            assertTrue("CMP9 carrier stays docked in NO_ENVIRONMENT", a1.bool("hasCarrier"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-10 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-10")
    @RedWitness(verdict = "window length handed to record dwell",
            member = "TileComparatorController#finishWindow",
            at = "endSpaceTick, baselineM, isolationUnits, windowTicks,",
            replacedBy = "endSpaceTick, baselineM, isolationUnits, 1L,",
            fails = "CMP10 dwell handed from window to record",
            on = "2026-12-22")
    @RedWitness(verdict = "record call reaches carrier",
            member = "TileComparatorController#finishWindow",
            at = "holder.recordMeasurement(stack, outcome.record());",
            replacedBy = "stack.getCount() < 0 ? holder.recordMeasurement(stack, outcome.record()) : MeasurementLog.Outcome.NO_IMPROVEMENT;",
            fails = "CMP10 stick retains series of at least three windows",
            on = "2026-12-22")
    public void windowHandoffMatchesStickSeries() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 2);
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "4");
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_WINDOW, "first series window completed",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            long m2 = ev.mark();
            ev.awaitRecordWithFields(m2, TYPE_WINDOW, "later series window completed",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            long m3 = ev.mark();
            ev.awaitRecordWithFields(m3, TYPE_WINDOW, "further series window completed",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            setEnabled(slot, p, false);

            Reply info = info(slot, p);
            List<String> handed = Events.recordsWhereAll(ev.since(mark, TYPE_HANDOFF),
                    posFields(slot, p));
            List<String> windows = Events.recordsWhereAll(ev.since(mark, TYPE_WINDOW),
                    appendFields(posFields(slot, p), "status", "RECORDED"));
            assertTrue("CMP10 stick retains series of at least three windows",
                    info.integer("heldRawCount") >= 3);
            assertTrue("CMP10 handoff observed at least three records", handed.size() >= 3);
            assertEquals("CMP10 every handed record is held on stick, none lost or duplicated",
                    windows.size(), handed.size());
            assertEquals("CMP10 stick holds exactly the windows' records",
                    windows.size(), info.integer("heldRawCount"));
            Events.assertInstrumentRan(ev.since(mark), INST_WINDOW, "window decisions alongside handoffs");
            Events.assertInstrumentRan(ev.since(mark), INST_HANDOFF, "carrier handoff observations");

            long previousObsTick = Long.MIN_VALUE;
            int checked = 0;
            for (String h : handed) {
                long obsTick = (long) Events.number(h, "observedTick");
                if (checked < 3) {
                    assertTrue("CMP10 observation ticks advance along the series", obsTick > previousObsTick);
                    previousObsTick = obsTick;
                }
                checked++;
                Reply stickRec = info.elementWhereAll("rawRecords", "tick", String.valueOf(obsTick));
                double handedValue = Events.number(h, "value");
                double handedUncertainty = Events.number(h, "uncertainty");
                assertEquals("CMP10 stick value equals handed value", handedValue,
                        stickRec.number("value"), Math.abs(handedValue) * 1e-12d);
                assertEquals("CMP10 stick uncertainty equals handed uncertainty", handedUncertainty,
                        stickRec.number("uncertainty"), Math.abs(handedUncertainty) * 1e-12d);
                assertEquals("CMP10 stick origin equals handed origin", Events.text(h, "origin"),
                        stickRec.text("origin"));
                assertEquals("CMP10 record kind RAW_READING on stick", "RAW_READING", stickRec.text("kind"));
                assertEquals("CMP10 quantity gravityGradient on stick", "gravityGradient",
                        stickRec.text("quantity"));

                String win = findWindowByRecordTick(windows, obsTick);
                assertTrue("CMP10 a completed window stands behind this stick record", win != null);
                long wTicks = (long) Events.number(win, "windowTicks");
                assertEquals("CMP10 dwell handed from window to record", wTicks * SECONDS_PER_TICK,
                        conditionValue(stickRec, "dwell"), wTicks * 1e-12d);
            }
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-11 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-11")
    @RedWitness(member = "TileComparatorController#readFromNBT",
            at = "carrier = nbt.hasKey(NBT_CARRIER) ? new ItemStack(nbt.getCompoundTag(NBT_CARRIER)) : ItemStack.EMPTY;",
            replacedBy = "carrier = ItemStack.EMPTY;",
            fails = "CMP11 docked carrier survives real chunk reload",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wIdle = Window.over(",
            why = "after reload the machine stands disabled and publishes no per-tick record; the two "
                    + "reads judge that the unloaded/reloaded gap added no integration ticks")
    public void chunkReloadKeepsStickRecordsAndNeverCreditsUnloadedDwell() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 1, 2);
            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "6");
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_WINDOW, "first pre-reload window",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            long m2 = ev.mark();
            ev.awaitRecordWithFields(m2, TYPE_WINDOW, "second pre-reload window",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            setEnabled(slot, p, false);
            Reply infoPre = info(slot, p);
            int nPre = infoPre.integer("heldRawCount");
            assertTrue("CMP11 at least two records before reload", nPre >= 2);
            Reply[] preRecords = infoPre.elements("rawRecords");
            long storedFePre = infoPre.longInteger("storedFe");
            long lastTickPre = infoPre.longInteger("lastRecordedTick");
            Events.assertInstrumentRan(ev.since(mark), INST_WINDOW, "pre-reload recorded windows");

            int ccx = p.cx >> 4, ccz = p.cz >> 4;
            releaseAllTickets(slot);
            Reply cyc = arrange("stellurgytest chunk cycle " + slot.dim + " " + ccx + " " + ccz).requireOk();
            requireArranged("controller chunk reloaded as a fresh instance from disk",
                    cyc.bool("reloaded") && !cyc.bool("sameInstance"));
            forceloadBox(slot, p.cx - 2, p.cz - p.d - 2, p.cx + 2, p.cz + 3);
            act("stellurgytest machine try-complete " + slot.dim + " " + p.cx + " " + p.cy + " " + p.cz)
                    .requireOk();

            Reply infoPost = info(slot, p);
            assertTrue("CMP11 docked carrier survives real chunk reload", infoPost.bool("hasCarrier"));
            assertEquals("CMP11 carrier record count survives reload", nPre, infoPost.integer("heldRawCount"));
            for (Reply pre : preRecords) {
                long t = pre.longInteger("tick");
                Reply now = infoPost.elementWhereAll("rawRecords", "tick", String.valueOf(t));
                assertEquals("CMP11 pre-reload record value preserved", pre.number("value"),
                        now.number("value"), 0.0d);
            }
            assertTrue("CMP11 structure re-forms after chunk reload", infoPost.bool("formed"));
            assertEquals("CMP11 internal battery energy round-trips", storedFePre,
                    infoPost.longInteger("storedFe"));
            assertEquals("CMP11 configured dwell round-trips", 6L, infoPost.longInteger("dwellTicks"));

            Window<Reply> wIdle = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 12);
            Reply idleAfter = info(slot, p);
            assertEquals("CMP11 idle interval adds no integration ticks over window: " + wIdle, 0.0d,
                    wIdle.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
            assertEquals("CMP11 window progress stays zero after reload until restart", 0L,
                    idleAfter.longInteger("windowElapsedTicks"));

            long markAfter = ev.mark();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(markAfter, TYPE_WINDOW, "first post-reload window",
                    4000, appendFields(posFields(slot, p), "status", "RECORDED"));
            setEnabled(slot, p, false);
            List<String> afterWindows = Events.recordsWhereAll(ev.since(markAfter, TYPE_WINDOW),
                    appendFields(posFields(slot, p), "status", "RECORDED"));
            assertFalse("CMP11 post-reload window observed", afterWindows.isEmpty());
            Reply wFirst = Reply.of("post-reload window", afterWindows.get(0));
            long endAfter = wFirst.longInteger("endTick");
            assertEquals("CMP11 post-reload window integrates full dwell from zero", 6L,
                    wFirst.longInteger("windowTicks"));
            assertTrue("CMP11 post-reload window ends after all pre-reload observations",
                    endAfter > lastTickPre);
            Reply infoAfter = info(slot, p);
            assertTrue("CMP11 series continues on same stick after reload",
                    infoAfter.integer("heldRawCount") > nPre);
            Reply newRec = infoAfter.elementWhereAll("rawRecords", "tick", String.valueOf(endAfter));
            assertEquals("CMP11 post-reload record origin comparator", "comparator", newRec.text("origin"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-12 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-12")
    @RedWitness(member = "TileComparatorController#finishWindow",
            at = "lastRecordedSignal = outcome.signalState().name();",
            replacedBy = "lastRecordedSignal = ComparatorModel.SignalState.NO_READING.name();",
            fails = "CMP12 readout signal state",
            on = "2026-12-22")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wRefused = Window.over(",
            why = "UNSUPPORTED_CONTROL is a standing refusal publishing no per-tick record; the window "
                    + "advances ticks while the readout fields are judged unchanged after it")
    public void readoutSignalFollowsRecordAndSurvivesRefusals() throws Exception {
        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 2);
            Reply initial = info(slot, p);
            assertEquals("CMP12 initial signal state NO_READING", "NO_READING",
                    initial.text("lastRecordedSignal"));
            assertFalse("CMP12 initial last recorded value absent", initial.has("lastRecordedValue"));

            dockStick(slot, p);
            seedPower(slot, p);
            config(slot, p, "dwellticks", "4");
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_WINDOW, "recorded window for readout signal",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            setEnabled(slot, p, false);
            Reply recorded = info(slot, p);
            Events.assertInstrumentRan(ev.since(mark), INST_WINDOW, "recorded window behind readout");

            long lastTick = recorded.longInteger("lastRecordedTick");
            assertTrue("CMP12 last recorded tick set after recording", lastTick >= 0L);
            Reply lastRec = recorded.elementWhereAll("rawRecords", "tick", String.valueOf(lastTick));
            double xG = conditionValue(lastRec, "X_g");
            double xE = conditionValue(lastRec, "X_e");
            double value = lastRec.number("value");
            double uncertainty = lastRec.number("uncertainty");
            String expectedSignal;
            if (xG == 0d && xE == 0d) {
                expectedSignal = "NO_APPLICABLE_SIGNAL";
            } else if (Math.abs(value) >= uncertainty) {
                expectedSignal = "MEASURED_VALUE";
            } else {
                expectedSignal = "BEYOND_INSTRUMENT_RESOLUTION";
            }
            assertEquals("CMP12 readout signal state", expectedSignal,
                    recorded.text("lastRecordedSignal"));
            assertEquals("CMP12 readout value equals stick record value", value,
                    recorded.number("lastRecordedValue"), Math.abs(value) * 1e-12d);
            assertEquals("CMP12 readout uncertainty equals stick record uncertainty", uncertainty,
                    recorded.number("lastRecordedUncertainty"), Math.abs(uncertainty) * 1e-12d);
            assertEquals("CMP12 readout tick equals stick record tick", lastTick,
                    recorded.longInteger("lastRecordedTick"));

            int rawBefore = recorded.integer("heldRawCount");
            config(slot, p, "control", "REVERSED_CURRENT");
            setEnabled(slot, p, true);
            Window<Reply> wRefused = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 15);
            Reply refused = info(slot, p);
            assertEquals("CMP12 refusal status active", "UNSUPPORTED_CONTROL", refused.text("status"));
            assertEquals("CMP12 refusal adds no stick records", rawBefore, refused.integer("heldRawCount"));
            assertEquals("CMP12 refusal leaves last recorded tick unchanged", lastTick,
                    refused.longInteger("lastRecordedTick"));
            assertEquals("CMP12 refusal leaves last recorded signal unchanged", expectedSignal,
                    refused.text("lastRecordedSignal"));
            assertEquals("CMP12 refusal leaves last recorded value unchanged", value,
                    refused.number("lastRecordedValue"), 0.0d);
            assertEquals("CMP12 refusal interval added no integration ticks: " + wRefused, 0.0d,
                    wRefused.change(r -> r.longInteger("integrationTicksTotal")), 0.0d);
        } finally {
            closeSlot(slot);
        }
    }
}
