package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.environment.TailEventModel;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.OwnShip;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ServerWindow;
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
    /** A constant: the dwell cap the release leg's window must close before — sized to outlast
     * half the no-tail site's spin-driven field oscillation, the return the release waits for. */
    private static final long RELEASE_DWELL_TICKS = 24000L;
    /** A constant: how long the release leg may wait for its arm and its close, in ticks — one
     * full spin-driven oscillation of the site's field plus the ring, the refractory and margin. */
    private static final int RELEASE_BUDGET = 30000;
    /** A constant: window-decision instrument name. */
    private static final String INST_WINDOW = "comparator_window_events";
    /** A constant: status-edge instrument name. */
    private static final String INST_STATUS = "comparator_status_events";
    /** A constant: handoff instrument name. */
    private static final String INST_HANDOFF = "comparator_handoff_events";
    /** A constant: handoff record type. */
    private static final String TYPE_HANDOFF = "comparator_record_handed";
    /** A constant: server ticks spent after DESTROYED before reading post-discard edges and block state.
     * Exceeds the structure-recheck interval plus the extra tick its {@code <= 0} test-before-decrement
     * costs (21 ticks at interval 20), so the surviving recheck unforms an air-block controller and flips
     * its status to UNFORMED inside the dose on EVERY starting phase of the recheck counter. */
    private static final int AFTER_DISCARD_TICKS = 30;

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

    /**
     * The d=2 machine at 1e8 m from the cell's primary, PERPENDICULAR to the primary's tail axis in
     * the world's XZ plane (the axis read off one tail pose probe's horizontal offset): never inside
     * the tail — its projection on the axis sits near zero, well short of the nose — yet standing in
     * the dipole's field, whose spin-driven relative variation does not scale with distance. That is
     * the near-planet site's geometry without its gradient, which no module count spans: at 2R the
     * residual stands ~100x over a two-module limit, at 1e8 m it sits far under it. The perpendicular
     * keeps world Y at the primary's own height, so the buildable-band clamp is the only vertical
     * adjustment.
     */
    private Placed placeNoTailFieldSite(Slot slot, int isoCount, int rangeCount) throws Exception {
        // The pose probe is read for the tail AXIS alone (any answering pose carries it); which
        // vertical it answers at is irrelevant to the perpendicular laid from that axis. The sweep
        // runs the fractions deep-to-shallow because the axis is along-independent while a deep
        // pose can leave the buildable band where a shallow one lands in it.
        StringBuilder trail = new StringBuilder();
        Reply pose = firstTailPose(slot, new double[]{0.85d, 0.5d, 0.2d, 0.05d, 0.0d},
                new int[]{0, 20, -20, 40, -40}, trail);
        requireArranged("a tail pose probe must answer the axis the no-tail field site is laid"
                + " perpendicular to — tried:" + trail, pose != null);
        long px = pose.longInteger("lx");
        long py = pose.longInteger("ly");
        long pz = pose.longInteger("lz");
        double ax = pose.number("wx") - px;
        double az = pose.number("wz") - pz;
        double horizontal = Math.sqrt(ax * ax + az * az);
        requireArranged("the tail axis must rise off the world XZ plane far enough to aim a"
                + " perpendicular at: " + pose, horizontal > 1.0d);
        double blocks = 1.0e8d / METRES_PER_BLOCK;
        int cx = (int) (px + Math.round(az / horizontal * blocks)) - 1;
        int cy = (int) Math.max(20L, Math.min(230L, py - 1L));
        int cz = (int) (pz + Math.round(-ax / horizontal * blocks));
        Placed placed = buildMachine(slot, cx, cy, cz, 2, isoCount, rangeCount);
        Reply pi = info(slot, placed);
        requireArranged("the no-tail field site is formed", pi.bool("formed"));
        requireArranged("the no-tail field site has a bound gravity environment",
                pi.bool("environmentAvailable"));
        requireArranged("the no-tail field site sits in the dipole's field outside the tail",
                pi.bool("magneticFieldPresent") && !pi.bool("tailPresent"));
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
            fails = "CMP2 insert shrinks hand stack to zero",
            on = "2026-12-24")
    @RedWitness(member = "TileComparatorController#handlePlayerUse",
            note = "answered the occupied dock's non-carrier read click with the pre-screen false"
                    + " instead of asking for the console screen",
            fails = "CMP2 non-carrier right-click on an occupied dock answers true and asks for"
                    + " the console screen",
            on = "2026-12-26")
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
            assertTrue("CMP2 non-carrier right-click on an occupied dock answers true and asks for"
                    + " the console screen", stoneClick.bool("handled"));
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
            assertTrue("CMP2 empty-hand click on empty dock answers true and asks for the console"
                    + " screen", emptyTake.bool("handled"));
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

    // ── CMP-2: the empty dock's own click grammar ────────────────────────────────

    /**
     * The empty dock's click grammar, the legs the insert/retrieve test does not reach: an empty hand
     * reads the readout out loud and asks for the console screen ({@code true}); a sneaking empty hand
     * cycles the plan mode {@code MANUAL → PLAN → TRIGGERED → MANUAL} and answers {@code true}; a
     * non-carrier item toggles {@code machineEnabled} and answers {@code true}; and once a carrier IS
     * docked, a non-carrier item reads out and asks for the console screen ({@code true}, carrier
     * untouched) while a sneaking empty hand retrieves it ({@code true}, dock emptied). Nothing is
     * copied to or from the stick in any of these legs.
     *
     * <p>Contract: fails if {@code handlePlayerUse} stops deciding these branches — the witness pins
     * the mode cycle to the sneaking branch, so hard-pinning the mode reddens the cycle legs. Every
     * verdict is read from the machine's own state ({@code comparator-info}'s {@code planMode},
     * {@code enabled}, {@code hasCarrier}, {@code readout}) — the chat line itself, not a fake
     * player's chat log. One pass, no waits: each click's answer is the verb's own reply.</p>
     */
    @Test
    @Pins("CMP-2")
    @RedWitness(member = "TileComparatorController#handlePlayerUse",
            at = "setPlanMode(nextPlanMode(planMode));",
            replacedBy = "setPlanMode(PlanMode.MANUAL);",
            fails = "CMP2 sneak click on empty dock cycles plan mode",
            on = "2026-12-23")
    @RedWitness(member = "TileComparatorController#handlePlayerUse",
            note = "answered the empty dock's pure-read click with the pre-screen false instead of"
                    + " asking for the console screen",
            fails = "CMP2 empty-hand click on empty dock answers the readout and asks for the console screen",
            on = "2026-12-26")
    public void emptyDockClicksReadOutCycleModeAndTogglePower() throws Exception {
        Plot plot = plot();
        Slot slot = openScratchSlot("emptydock" + plot.originX + "_" + plot.originZ);
        try {
            Placed p = buildMachine(slot, plot.originX + 20, 120, plot.originZ + 20, 2, 0, 0);
            String base = "stellurgytest block activate " + slot.dim + " " + p.cx + " " + p.cy + " " + p.cz;

            Reply spoken = act(base + " false empty").requireOk();
            assertTrue("CMP2 empty-hand click on empty dock answers the readout and asks for the"
                    + " console screen", spoken.bool("handled"));
            assertFalse("CMP2 empty-hand click on empty dock leaves the dock empty",
                    info(slot, p).bool("hasCarrier"));
            assertTrue("CMP2 the readout names the instrument",
                    info(slot, p).text("readout").startsWith("Comparator ["));

            for (String expected : new String[]{"PLAN", "TRIGGERED", "MANUAL"}) {
                Reply cycle = act(base + " true empty").requireOk();
                assertTrue("CMP2 sneak click on empty dock cycles plan mode", cycle.bool("handled"));
                assertEquals("CMP2 sneak click on empty dock cycles plan mode", expected,
                        info(slot, p).text("planMode"));
            }
            assertTrue("CMP2 the readout the cycle click sent names the mode it cycled to",
                    info(slot, p).text("readout").contains("mode=MANUAL"));

            Reply powerOn = act(base + " false minecraft:stone").requireOk();
            assertTrue("CMP2 non-carrier click on empty dock toggles power", powerOn.bool("handled"));
            assertTrue("CMP2 non-carrier click on empty dock switches power on",
                    info(slot, p).bool("enabled"));
            Reply powerOff = act(base + " false minecraft:stone").requireOk();
            assertTrue("CMP2 non-carrier click on empty dock toggles power", powerOff.bool("handled"));
            assertFalse("CMP2 a second non-carrier click switches power back off",
                    info(slot, p).bool("enabled"));

            Reply insert = act(base + " false " + STICK_ID).requireOk();
            assertTrue("CMP2 carrier click on empty dock docks the stick", insert.bool("handled"));
            assertTrue("CMP2 carrier click on empty dock docks the stick",
                    info(slot, p).bool("hasCarrier"));

            Reply occupied = act(base + " false minecraft:stone").requireOk();
            assertTrue("CMP2 non-carrier click on occupied dock reads out and asks for the console"
                    + " screen", occupied.bool("handled"));
            assertTrue("CMP2 non-carrier click on occupied dock leaves the carrier docked",
                    info(slot, p).bool("hasCarrier"));

            Reply taken = act(base + " true empty").requireOk();
            assertTrue("CMP2 sneaking empty hand retrieves the docked carrier", taken.bool("handled"));
            assertFalse("CMP2 sneaking empty hand empties the dock", info(slot, p).bool("hasCarrier"));
        } finally {
            closeSlot(slot);
        }
    }

    // ── CMP-25: holds, survival power, recipes ───────────────────────────────────

    /**
     * The deployment holds: while a formed, complete controller stands enabled in a bound slot world
     * it holds its own operation — a chunk ticket over its build's chunks and a cell occupant
     * reference no LRU eviction can skip — and lets every hold go when disabled or unformed,
     * re-acquiring them on re-enable. The machine's own ticket is independent of the probe's
     * forceload tickets: dropping every probe ticket leaves the holds standing.
     *
     * <p>Contract: fails if {@code updateHold} stops wanting the hold exactly while the machine is
     * enabled and complete — the witness hard-pins the want false, so both the held assertions and
     * the release assertions redden. The unform leg breaks one beam block and re-runs the structure
     * check through the production path; a machine on plain ground never holds a ship, which is the
     * e2e's leg. Holds appear on the machine's own next {@code update()} tick after the enable —
     * observed as a change over a short window, never a poll.</p>
     */
    @Test
    @Pins("CMP-25")
    @RedWitness(member = "TileComparatorController#updateHold",
            at = "boolean wantHold = machineEnabled && isComplete() && referenceArmPos != null",
            replacedBy = "boolean wantHold = Boolean.FALSE && machineEnabled && isComplete()"
                    + " && referenceArmPos != null",
            fails = "CMP25 an enabled complete comparator holds its own operation",
            on = "2026-12-23")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wHoldOn = Window.over(",
            why = "the hold is acquired on the machine's own next update tick after the enable; the"
                    + " window's two reads judge that it appeared, with no poll between them")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wHoldBack = Window.over(",
            why = "re-enabling re-acquires the holds on the next update tick; the window's two reads"
                    + " judge the re-acquisition")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wHoldGone = Window.over(",
            why = "unforming releases the holds on the next update tick after the structure check;"
                    + " the window's two reads judge the release")
    public void enabledComparatorHoldsChunksAndSlotRefAndReleasesOnDisableOrUnform() throws Exception {
        Slot slot = openCellSlot();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 2);
            Reply idle = info(slot, p);
            requireArranged("a freshly built machine starts disabled", !idle.bool("enabled"));
            assertFalse("CMP25 an enabled complete comparator holds its own operation — a disabled"
                    + " machine holds nothing", idle.bool("holdActive"));

            Window<Reply> wHoldOn = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> {
                        setEnabled(slot, p, true);
                        GameTicks.advance(client(), GameTicks.server(), t);
                    }, 10);
            assertTrue("CMP25 an enabled complete comparator holds its own operation — the hold"
                            + " never appeared over the window: " + wHoldOn,
                    wHoldOn.change(r -> r.bool("holdActive") ? 1L : 0L) > 0.0d);
            Reply held = info(slot, p);
            assertTrue("CMP25 an enabled complete comparator holds its own operation — the hold is"
                    + " active: " + held, held.bool("holdActive"));
            assertTrue("CMP25 an enabled complete comparator holds its own operation — the chunk"
                    + " ticket is held: " + held, held.bool("holdChunkTicket"));
            assertTrue("CMP25 an enabled complete comparator holds its own operation — the cell"
                    + " occupant reference is held: " + held, held.bool("holdSlotRef"));
            assertFalse("CMP25 a machine on plain ground holds no ship", held.bool("holdShipLoad"));

            releaseAllTickets(slot);
            Reply ownTicket = info(slot, p);
            assertTrue("CMP25 an enabled complete comparator holds its own operation — the holds"
                            + " survive the probe's own tickets going away: " + ownTicket,
                    ownTicket.bool("holdActive") && ownTicket.bool("holdChunkTicket")
                            && ownTicket.bool("holdSlotRef"));
            forceloadBox(slot, p.cx - 2, p.cz - p.d - 2, p.cx + 2, p.cz + 3);

            setEnabled(slot, p, false);
            Reply released = info(slot, p);
            assertFalse("CMP25 disabling the machine releases every hold", released.bool("holdActive")
                    || released.bool("holdChunkTicket") || released.bool("holdSlotRef"));

            Window<Reply> wHoldBack = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> {
                        setEnabled(slot, p, true);
                        GameTicks.advance(client(), GameTicks.server(), t);
                    }, 10);
            assertTrue("CMP25 re-enabling re-acquires the holds: " + wHoldBack,
                    wHoldBack.change(r -> r.bool("holdActive") ? 1L : 0L) > 0.0d);

            setAir(slot, p.cx, p.cy, p.cz - 1);
            Reply broken = act("stellurgytest machine try-complete " + slot.dim + " " + p.cx + " "
                    + p.cy + " " + p.cz).requireOk();
            requireArranged("breaking the beam must unform the machine on the structure check",
                    !broken.bool("isComplete"));
            Window<Reply> wHoldGone = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 10);
            Reply unformed = info(slot, p);
            assertFalse("CMP25 an unformed build is not formed", unformed.bool("formed"));
            assertFalse("CMP25 an unformed build holds nothing even while enabled: " + wHoldGone,
                    unformed.bool("holdActive") || unformed.bool("holdChunkTicket")
                            || unformed.bool("holdSlotRef"));
        } finally {
            closeSlot(slot);
        }
    }

    /**
     * Survival deployment is craftable and runs on generator power: every comparator component —
     * controller, arm, isolation, range — has a registered shaped recipe with a positive output
     * count, and a coal generator placed against a running controller, with no other source anywhere,
     * feeds its battery through the energy capability and the machine records a window on that power
     * alone.
     *
     * <p>Contract: fails if the energy capability stops being exposed — the witness pins the ENERGY
     * arm of {@code hasCapability}, which the generator's own {@code transmitPower} asks before every
     * push, so breaking it starves the machine back to {@code NO_POWER} and no window ever records —
     * or if any component's recipe stops registering. The battery is read empty before the generator
     * is fed (an arrangement fact, not a verdict), and the RECORDED window is awaited on the
     * instrument's own record, so the power that window ran on can only have come through the
     * capability the generator pushes.</p>
     */
    @Test
    @Pins("CMP-25")
    @RedWitness(member = "TileComparatorController#hasCapability",
            at = "|| capability == CapabilityEnergy.ENERGY) {",
            replacedBy = "|| Boolean.FALSE) {",
            fails = "CMP25 a coal generator feeds a running controller through the energy capability",
            on = "2026-12-23")
    public void survivalComparatorRecipesAndCoalGeneratorPowerWork() throws Exception {
        for (String component : new String[]{CONTROLLER_ID, ARM_ID, ISO_ID, RANGE_ID}) {
            Reply census = read("stellurgytest registry recipes " + component + " 0");
            assertTrue("CMP25 every comparator component is craftable — the " + component
                    + " census probe errored: " + census, census.ok());
            assertTrue("CMP25 every comparator component is craftable — " + component + " has "
                            + census.integerOr("recipes", -1) + " recipe(s), a shaped one with a"
                            + " positive output expected: " + census,
                    census.integerOr("recipes", -1) >= 1 && census.integerOr("shapedRecipes", -1) >= 1
                            && census.integerOr("outputCount", -1) >= 1);
            Reply lookup = read("stellurgytest registry lookup " + component);
            assertTrue("CMP25 every comparator component is craftable — " + component
                    + " is not craftable: " + lookup, lookup.ok() && lookup.bool("craftable"));
        }

        Slot slot = openCellSlot();
        Events ev = events();
        try {
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 2);
            requireArranged("a freshly built machine starts with an empty battery",
                    info(slot, p).longInteger("storedFe") == 0L);

            // libVulpes RotatableBlock answers meta 0 back as 2 (its NORTH round-trip); the producer
            // pushes every face, so the generator's facing is not a power choice here.
            setBlock(slot, p.cx + 1, p.cy, p.cz, "libvulpes:coalgenerator", 2);
            arrange("stellurgytest hatch fill " + slot.dim + " " + (p.cx + 1) + " " + p.cy + " "
                    + p.cz + " 0 minecraft:coal 4 0").requireOk();
            config(slot, p, "dwellticks", "6");
            config(slot, p, "targetuncertaintys2", "0");
            dockStick(slot, p);

            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_WINDOW,
                    "CMP25 a coal generator feeds a running controller through the energy capability",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            Reply fed = info(slot, p);
            assertTrue("CMP25 a coal generator feeds a running controller through the energy"
                            + " capability — the battery was empty before the generator ran and holds "
                            + fed.longInteger("storedFe") + " FE now: " + fed,
                    fed.longInteger("storedFe") > 0L);
            assertTrue("CMP25 a coal generator feeds a running controller through the energy"
                            + " capability — the window recorded on that power alone",
                    fed.integer("heldRawCount") >= 1 && fed.integer("recordsWritten") >= 1);
        } finally {
            closeSlot(slot);
        }
    }

    /**
     * {@code INV-MBM-34}: a controller tile left valid and ticking at a position whose block was cut
     * to {@code air} never acts on that cut cell. The orphan precondition is staged explicitly: an
     * open window suppresses only that position's tile removal while {@code block setmeta} writes
     * {@code air}, then closes before any observation tick, so the observation dose itself runs on
     * production alone with the tile still in {@code tickableTileEntities}. Regions not visited
     * here: a crossing cut that removes the controller while pasting it into another world (e2e's
     * domain), and a teardown triggered by manual mining.
     */
    @Test
    @Pins("INV-MBM-34")
    @RedWitness(member = "TileComparatorController#update",
            at = "if (world.getBlockState(pos).getBlock() != StellurgyBlocks.blockComparatorController) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-MBM-34 discarded hull leaves no controller acting on a cut position",
            on = "2026-12-24")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), AFTER_DISCARD_TICKS);",
            why = "AFTER_DISCARD_TICKS is a fixed dose of server ticks after the cut window has closed;"
                    + " a controller tile left valid in tickableTileEntities on the air cell gets those"
                    + " production-only ticks to act in, and the verdict reads status edges and block"
                    + " state after the dose")
    public void discardedHullLeavesNoControllerActingOnTheCutPosition() throws Exception {
        final String fails = "INV-MBM-34 discarded hull leaves no controller acting on a cut position";
        Events ev = events();
        FixtureSite site = site();
        int cx = site.x + 4, cy = site.y + 2, cz = site.z + 4;
        arrange("stellurgytest fill " + site.dim + " " + (cx - 2) + " " + (cy - 1) + " " + (cz - 3)
                + " " + (cx + 2) + " " + cy + " " + (cz + 2) + " minecraft:air 0").requireOk();
        arrange("stellurgytest fill " + site.dim + " " + (cx - 2) + " " + (cy - 1) + " " + (cz - 3)
                + " " + (cx + 2) + " " + (cy - 1) + " " + (cz + 2)
                + " minecraft:iron_block 0").requireOk();
        for (int[] at : new int[][]{{cx, cy, cz, META_SOUTH}, {cx, cy, cz + 1, 0},
                {cx, cy, cz - 1, 0}, {cx, cy, cz - 2, 0}}) {
            String id = at[2] == cz ? CONTROLLER_ID
                    : (at[2] == cz + 1 || at[2] == cz - 2) ? ARM_ID : BEAM_ID;
            arrange("stellurgytest block setmeta " + site.dim + " " + at[0] + " " + at[1] + " "
                    + at[2] + " " + id + " " + at[3]).requireOk();
        }
        arrange("stellurgytest fill " + site.dim + " " + (cx + 1) + " " + cy + " " + (cz + 1) + " "
                + (cx + 1) + " " + cy + " " + (cz + 1) + " stellurgy:advancedflightcomputer 0").requireOk();
        arrange("stellurgytest fill " + site.dim + " " + (cx + 1) + " " + cy + " " + (cz - 1) + " "
                + (cx + 1) + " " + cy + " " + (cz - 1) + " stellurgy:pilotseat 0").requireOk();

        long buildMark = ev.mark();
        String durable = null;
        int cutDim = site.dim, cutCx = cx >> 4, cutCz = cz >> 4;
        boolean forceloaded = false;
        try {
            Reply built = arrange("stellurgytest craft-built " + site.dim + " "
                    + (cx - 2) + " " + (cy - 1) + " " + (cz - 3) + " "
                    + (cx + 2) + " " + cy + " " + (cz + 2))
                    .requireOk("assemble hand-built hull carrying the controller");
            durable = built.text("queued");
            String named = ev.awaitRecordWithFields(buildMark, "ship_lifecycle",
                    "assembled comparator hull named", 400, "durable", durable, "edge", "named");
            int dim = (int) Events.number(named, "dim");
            cutDim = dim;

            Reply survey = read("stellurgytest craft-reading " + dim + " " + durable);
            requireArranged("hull block survey available: " + survey, survey.bool("surveyAvailable"));
            int[] cp = null;
            for (String row : survey.objectArray("equipment")) {
                Reply item = Reply.of(row);
                if (CONTROLLER_ID.equals(item.text("block"))) {
                    requireArranged("exactly one controller on the built hull", cp == null);
                    cp = item.blockPos("position");
                }
            }
            requireArranged("controller tile found in the hull's own block survey", cp != null);

            Reply before = read("stellurgytest machine comparator-info " + dim + " "
                    + cp[0] + " " + cp[1] + " " + cp[2]).requireOk();
            requireArranged("controller formed on the hull before the cut: " + before,
                    before.bool("formed") && !"UNFORMED".equals(before.text("status")));

            final int pcx = cp[0] >> 4, pcz = cp[2] >> 4;
            cutCx = pcx;
            cutCz = pcz;
            arrange("stellurgytest chunk forceload " + dim + " " + pcx + " " + pcz)
                    .requireOk("keep the cut controller chunk ticking");
            forceloaded = true;

            long cutMark = ev.markInstrumented();
            ServerWindow orphan = ServerWindow.open(c -> read(c).raw(),
                    "dev.stannismod.stellurgy.test.trace.OrphanTileCutWindow",
                    dim, cp[0], cp[1], cp[2]);
            try {
                arrange("stellurgytest block setmeta " + dim + " " + cp[0] + " " + cp[1] + " "
                        + cp[2] + " minecraft:air 0").requireOk("cut the controller block to air");
            } finally {
                orphan.close();
            }

            List<String> cuts = Events.records(ev.since(cutMark, "orphan_tile_cut"));
            requireArranged("exactly one orphan cut window summary, got " + cuts.size(), cuts.size() == 1);
            String cutSummary = cuts.get(0);
            requireArranged("tile removal was suppressed at the cut position: " + cutSummary,
                    Events.number(cutSummary, "suppressed") >= 1);
            requireArranged("controller tile still present and valid after the cut: " + cutSummary,
                    Boolean.parseBoolean(Events.text(cutSummary, "tilePresent")));
            requireArranged("controller tile still in tickableTileEntities after the cut: " + cutSummary,
                    Boolean.parseBoolean(Events.text(cutSummary, "ticking")));
            Reply cutCell = read("stellurgytest block at " + dim + " "
                    + cp[0] + " " + cp[1] + " " + cp[2]);
            requireArranged("cut cell already reads air before observation ticks: " + cutCell,
                    "minecraft:air".equals(cutCell.text("block")));
            requireArranged("cut chunk loaded for observation ticks",
                    read("stellurgytest chunk loaded " + dim + " " + pcx + " " + pcz).bool("loaded"));

            GameTicks.advance(client(), GameTicks.server(), AFTER_DISCARD_TICKS);
            List<String> unformedEdges = Events.recordsWhereAll(ev.since(cutMark, TYPE_STATUS),
                    "dim", String.valueOf(dim), "x", String.valueOf(cp[0]),
                    "y", String.valueOf(cp[1]), "z", String.valueOf(cp[2]),
                    "status", "UNFORMED");
            assertTrue(fails + " - status edges from a cut controller position: " + unformedEdges,
                    unformedEdges.isEmpty());
            Reply standing = read("stellurgytest block at " + dim + " "
                    + cp[0] + " " + cp[1] + " " + cp[2]);
            assertEquals(fails + " - cut cell stays air", "minecraft:air", standing.text("block"));
        } finally {
            try {
                if (durable != null) {
                    OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), ev, buildMark, durable);
                }
            } finally {
                if (forceloaded) {
                    arrange("stellurgytest chunk release " + cutDim + " " + cutCx + " " + cutCz).requireOk();
                }
            }
        }
    }

    // ── CMP-27 / CMP-11 / CMP-12: TRIGGERED mode ─────────────────────────────────

    /** One calibrated magnetotail site: the built machine, its event and the law's numbers. */
    private static final class TailSite {
        final Placed machine;
        final long eventStart;
        final long durationTicks;
        final int ringTicks;
        final double thresholdF;

        TailSite(Placed machine, long eventStart, long durationTicks, int ringTicks, double thresholdF) {
            this.machine = machine;
            this.eventStart = eventStart;
            this.durationTicks = durationTicks;
            this.ringTicks = ringTicks;
            this.thresholdF = thresholdF;
        }
    }

    /**
     * The real unload/reload recipe: drop every probe ticket, cycle the controller's own chunk from
     * disk as a fresh tile instance, re-forceload the build's box and re-run the structure check
     * through the production path. Valid for a machine standing DISABLED (or unheld): an enabled
     * controller's own hold forces its chunks, so use
     * {@link #reloadMachineFromDiskThroughWorldSave} for one that stays running.
     */
    private void reloadMachineFromDisk(Slot slot, Placed p) throws Exception {
        releaseAllTickets(slot);
        Reply cyc = arrange("stellurgytest chunk cycle " + slot.dim + " " + (p.cx >> 4) + " "
                + (p.cz >> 4)).requireOk();
        requireArranged("the controller's chunk must reload as a fresh instance from disk",
                cyc.bool("reloaded") && !cyc.bool("sameInstance"));
        forceloadBox(slot, p.cx - 2, p.cz - p.d - 2, p.cx + 2, p.cz + 3);
        Reply reformed = act("stellurgytest machine try-complete " + slot.dim + " " + p.cx + " "
                + p.cy + " " + p.cz).requireOk();
        requireArranged("the machine must re-form after the reload", reformed.bool("isComplete"));
    }

    /**
     * The real save/reload recipe for a machine that stays ENABLED: its own hold forces the chunks
     * of the controller and its arms, and Forge's unload law drops every forced chunk from the
     * unload queue, so no chunk of an operating controller can ever unload — the reload an
     * operating machine actually experiences is its WORLD's. The slot world is saved to its store,
     * dropped, and reconstructed from the same store bound to the same cell, so every tile comes
     * back as a fresh instance from disk (the machine's own blocks survive nowhere else) while the
     * tile's holds are released on the unload through the production path and re-taken after it.
     */
    private void reloadMachineFromDiskThroughWorldSave(Slot slot, Placed p) throws Exception {
        releaseAllTickets(slot);
        String[] parts = slot.cellKey.split("_");
        arrange("stellurgytest space unload " + slot.dim).requireOk();
        Reply back = arrange("stellurgytest space load " + slot.dim + " " + parts[0] + " "
                + parts[1] + " " + parts[2]).requireOk();
        requireArranged("the slot world must come back from its store after the save/reload",
                back.bool("present") && slot.cellKey.equals(back.textOr("cellKey", null)));
        forceloadBox(slot, p.cx - 2, p.cz - p.d - 2, p.cx + 2, p.cz + 3);
        Reply reformed = act("stellurgytest machine try-complete " + slot.dim + " " + p.cx + " "
                + p.cy + " " + p.cz).requireOk();
        requireArranged("the machine must re-form after the world reload", reformed.bool("isComplete"));
    }

    /**
     * The first tail pose probe that answers ok, scanning along-fractions deep-to-shallow against
     * the verticals, naming every refusal in the trail. The tail's axis, its event model and its
     * preview numbers are along-independent — only where a POSE lands depends on the fraction — so
     * a caller that needs the axis or the model may take the first answering probe at any
     * fraction, and a caller that needs the machine IN the tail still finds one: every fraction
     * past the nose lies inside the tail cylinder, while the pose's world Y carries the tail
     * axis's out-of-plane component times the nose-plus distance — at 0.85 that term is over two
     * million blocks and a thousandth of orbital tilt leaves the buildable band, at 0.2 it is three
     * times smaller, so the shallower fractions answer where the deep ones refuse.
     */
    private Reply firstTailPose(Slot slot, double[] alongs, int[] verticals, StringBuilder trail)
            throws Exception {
        Reply pose = sweepTailPoses(slot, alongs, verticals, trail);
        if (pose != null) {
            return pose;
        }
        // The one refusal time heals: "no event-free ring window" names the CLOCK's neighbourhood,
        // not the pose — the event schedule is position-independent, so every pose refuses
        // together while the clock sits in a congested stretch of it. Step past the stretch
        // (twice the verb's own q+ring+10 search horizon at this cell's Earth-like q~1000) and
        // sweep again; every other refusal is a property of the pose itself, and repeating the
        // sweep buys nothing.
        if (trail.indexOf("no event-free ring window") >= 0) {
            long clock = read("stellurgytest space clock").requireOk().longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clock + 2500L)).requireOk();
            trail.append(" clock-stepped +2500;");
            return sweepTailPoses(slot, alongs, verticals, trail);
        }
        return null;
    }

    private Reply sweepTailPoses(Slot slot, double[] alongs, int[] verticals, StringBuilder trail)
            throws Exception {
        for (double along : alongs) {
            for (int vertical : verticals) {
                Reply pose = read("stellurgytest machine comparator-tailpose " + slot.cellKey
                        + " " + along + " " + vertical);
                if (pose.boolOr("ok", false)) {
                    trail.append(" a").append(along).append("/v").append(vertical).append(":ok;");
                    return pose;
                }
                trail.append(" a").append(along).append("/v").append(vertical).append(':')
                        .append(pose.reported("error")).append(';');
            }
        }
        return null;
    }

    /**
     * Parks the space clock just before an isolated upcoming tail event and answers it. The event
     * model is the cell's own (seed, rate, duration quantum, seconds per tick — position-independent,
     * read off one pose probe); the start chosen is the first one with no other start within one
     * duration on either side, so the window the event opens is closed by the field's release and
     * never by a neighbour's rise. The clock is parked 150 ticks before that start, which puts the
     * start inside every pose probe's preview window.
     */
    private long parkClockBeforeIsolatedTailEvent(Slot slot) throws Exception {
        StringBuilder trail = new StringBuilder();
        Reply params = firstTailPose(slot, new double[]{0.85d, 0.5d, 0.2d, 0.05d, 0.0d},
                new int[]{0, 20, -20}, trail);
        requireArranged("at least one tail pose probe must answer its model parameters — tried:"
                + trail, params != null);
        long tick = params.longInteger("tick");
        TailEventModel model = TailEventModel.of(params.longInteger("tailEventSeed"),
                params.number("tailEventRatePerSecond"), params.number("tailEventDurationS"),
                params.number("tailEventSecondsPerTick"));
        long q = model.durationTicks();
        List<Long> starts = model.eventStartsBetween(tick + 200L, tick + 200L + 400L * q);
        for (Long s : starts) {
            List<Long> near = model.eventStartsBetween(s - q, s + 2L * q);
            if (near.size() == 1 && near.get(0).longValue() == s.longValue()) {
                arrange("stellurgytest space set-clock " + (s - 150L)).requireOk();
                return s;
            }
        }
        requireArranged("the cell's tail event schedule must offer an isolated start within 400"
                + " durations of the current tick", false);
        return -1L; // unreachable: requireArranged above throws
    }

    /**
     * Builds the d=2 machine on the first magnetotail pose whose own field the trigger law can arm
     * on, at the clock parked just before {@code eventStart}. A pose qualifies when the tail and
     * its field are present at the pose, the machine forms with its environment there, and the
     * threshold measured on THE MACHINE'S OWN sampled field — half the largest deviation that
     * field makes against its own trailing ring across the parked lead and the event's rise — is
     * positive, so the arm crosses it by construction inside the window the machine will actually
     * run in. The pose probe's preview numbers are NOT the calibration: the probe answers at a
     * fixed primary-relative position, while the machine's site is carried by the orbital sweep —
     * measured 2026-12-23, a pose whose preview promised a clean rise armed nothing because the
     * sweep had carried the machine's own field past it, so what qualifies a pose is the per-tick
     * series the machine itself will feed its ring. Poses that do not answer {@code ok}, whose
     * machine stands out of the tail, or whose field stands still, are skipped, not failed: the
     * arrangement is a pose that qualifies, not any particular one.
     */
    private TailSite calibrateTailSite(Slot slot, long eventStart) throws Exception {
        int ring = read("stellurgytest config get comparatorTriggerRingTicks").requireOk()
                .integer("value");
        requireArranged("the trigger ring config must be positive", ring >= 1);
        String tried = "";
        for (double along : new double[]{0.85d, 0.5d, 0.2d}) {
            for (int vertical : new int[]{0, 20, -20, 40, -40, 60, -60, 80, -80, 100, -100}) {
                Reply pose = read("stellurgytest machine comparator-tailpose " + slot.cellKey
                        + " " + along + " " + vertical);
                tried += " a" + along + "/v" + vertical + ":"
                        + (pose.boolOr("ok", false) ? "ok" : pose.reported("error")) + ";";
                if (!pose.boolOr("ok", false)) {
                    continue;
                }
                if (!pose.bool("tailPresent") || !pose.bool("magneticFieldPresent")) {
                    continue;
                }
                long q = pose.longInteger("durationTicks");
                int cx = (int) (pose.longInteger("qx") - 1L);
                int cy = (int) (pose.longInteger("qy") - 1L);
                int cz = (int) pose.longInteger("qz");
                Placed machine = buildMachine(slot, cx, cy, cz, 2, 1, 2);
                Reply pi = info(slot, machine);
                requireArranged("the calibrated tail machine must stand formed with its environment",
                        pi.bool("formed") && pi.bool("environmentAvailable"));
                if (!pi.bool("tailPresent") || !pi.bool("magneticFieldPresent")) {
                    // The sweep may have carried this machine out of the tail between the pose and the
                    // build; the pose stays a tail pose, and the next vertical is a better machine.
                    tried += " a" + along + "/v" + vertical + ":machine-out-of-tail;";
                    continue;
                }
                double f = machineTruthThresholdF(slot, machine, eventStart, q, ring);
                tried += " a" + along + "/v" + vertical + ":machF=" + f + ";";
                if (!(f > 0d)) {
                    continue;
                }
                return new TailSite(machine, eventStart, q, ring, f);
            }
        }
        requireArranged("no magnetotail pose arms a window the trigger law can close"
                + " — tried:" + tried, false);
        return null; // unreachable: requireArranged above throws
    }

    /**
     * The trigger threshold this machine's own field can arm on, measured on the field the machine
     * itself will read: one span of consecutive per-tick samples taken through the machine's own
     * site mapping, covering the parked lead before the isolated event plus the event's rise, read
     * from the pure environment model at explicit ticks so the read costs no game time. The arm
     * fires when the current sample deviates from the mean of its trailing ring by the configured
     * fraction, so the fraction answers half the largest such deviation the span makes over the
     * ticks the machine can actually arm on — from its ring filling to the rise's half — and the
     * arm therefore crosses it at or before the deviation's own peak. A field that stands still,
     * or a sample that carries no field at all, answers 0 and disqualifies the pose.
     */
    private double machineTruthThresholdF(Slot slot, Placed machine, long eventStart, long q,
                                          int ring) throws Exception {
        Reply anchor = read("stellurgytest machine comparator-fieldsample " + slot.dim + " "
                + machine.cx + " " + machine.cy + " " + machine.cz + " 0 1");
        if (!anchor.boolOr("ok", false)) {
            return 0d;
        }
        long now = anchor.longInteger("tick");
        long spanStart = eventStart - 80L;
        long spanEnd = eventStart + q / 2L + 40L;
        int offset = (int) Math.max(-100_000L, spanStart - now);
        int count = (int) Math.min(100_000L, spanEnd - spanStart + 1L);
        if (count < ring + 10) {
            return 0d;
        }
        Reply span = read("stellurgytest machine comparator-fieldsample " + slot.dim + " "
                + machine.cx + " " + machine.cy + " " + machine.cz + " " + offset + " " + count);
        if (!span.boolOr("ok", false)) {
            return 0d;
        }
        Reply[] samples = span.elements("samples");
        if (samples.length < ring + 10) {
            return 0d;
        }
        double[] fields = new double[samples.length];
        long[] ticks = new long[samples.length];
        for (int i = 0; i < samples.length; i++) {
            ticks[i] = samples[i].longInteger("tick");
            double fieldT = samples[i].numberOr("fieldT", Double.NaN);
            if (!(fieldT > 0d)) {
                return 0d;
            }
            fields[i] = fieldT;
        }
        double maxDeviation = 0d;
        for (int i = ring; i < samples.length; i++) {
            if (ticks[i] < eventStart - 20L || ticks[i] > eventStart + q / 2L) {
                continue;
            }
            double mean = 0d;
            for (int j = i - ring; j < i; j++) {
                mean += fields[j];
            }
            mean /= ring;
            double deviation = Math.abs(fields[i] - mean) / mean;
            if (deviation > maxDeviation) {
                maxDeviation = deviation;
            }
        }
        return maxDeviation / 2d;
    }

    /**
     * TRIGGERED mode records a window on the local field's own rise, and a real reload keeps the
     * machine, its records and its settings while discarding every transient the trigger owns. The
     * machine stands on a magnetotail pose whose own sampled field the trigger law can arm on, with
     * the global threshold set to half the largest ring deviation that field makes across the
     * parked lead and the isolated event's rise, so the arm crosses it by construction; the space
     * clock is parked just before that event. The magnetotail's field does
     * not come back — the orbital sweep carries the sheet past a fixed site within one event
     * duration, a measured post-event drift of whole hundreds of percent — so the window closes at
     * its cap there and this leg claims the RECORD, not the close's kind. The machine stays ENABLED
     * across a real world save/reload — the slot world saved to its store and reconstructed from
     * it, the reload an operating machine actually experiences, because its own hold forces its
     * chunks and no chunk of it can ever unload: the plan mode and the stick's records
     * survive, and the trigger's own state comes back unset. Then a second machine on a no-tail
     * site whose preview flags answer "no tail" still records from its own local field with the
     * threshold set low enough that the field's own spin-driven rise arms it: the site predicate
     * never gates the window. That same spin-driven oscillation is the one field that RETURNS
     * through its baseline, so it carries the release branch's proof: with the threshold
     * recalibrated to the oscillation's own slope the window opens on the rise and closes under
     * its cap only through the field's return.
     *
     * <p>Contract: fails if the release stops closing the window (the witness pins the release
     * branch, so the oscillation's window runs to its dwell cap and the recorded tick count hits
     * it) or if the trigger state survives the reload. The threshold and the power draw are saved
     * globals restored in {@code finally}; the clock is parked forward before the machine is built
     * and left where the legs put it, the slot closing around it.</p>
     */
    @Test
    @Pins({"CMP-27", "CMP-12"})
    @RedWitness(member = "TileComparatorController#triggeredPoweredTick",
            at = "if (EventTriggerLaw.released(currentB, triggerReferenceB, releaseThreshold)) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP27 the field's release closes the triggered window",
            on = "2026-12-23")
    public void triggeredModeRecordsFromLocalFieldAndReloadsCleanly() throws Exception {
        Slot slot = openCellSlot();
        double savedF = 0d;
        boolean changedF = false;
        // An int config field, saved and restored as an int: the config verb parses "20.0" as a
        // double and refuses it on an int field, so the restore must not format a double here.
        int savedPower = 0;
        boolean changedPower = false;
        try {
            Events ev = events();
            long eventStart = parkClockBeforeIsolatedTailEvent(slot);
            TailSite site = calibrateTailSite(slot, eventStart);
            Placed p = site.machine;
            savedF = read("stellurgytest config get comparatorTriggerRelativeThreshold").requireOk()
                    .number("value");
            arrange("stellurgytest config set comparatorTriggerRelativeThreshold "
                    + site.thresholdF).requireOk();
            changedF = true;

            config(slot, p, "mode", "triggered");
            // The cap is derived, not the literal it was: a window may only be PROVEN release-closed
            // against the cap it was actually configured to, and an event whose duration approaches
            // the old literal made the proof vacuous. It leaves the release room to land inside two
            // durations plus a lead, and the battery room to outlast it (the seed fills it to maxFe).
            long batteryTicks = info(slot, p).longInteger("maxFe") / Math.max(1L,
                    read("stellurgytest config get comparatorPowerPerTickRF").requireOk()
                            .integer("value"));
            long dwellCap = Math.min(2L * site.durationTicks + 600L, batteryTicks - 200L);
            requireArranged("the dwell cap must leave the window room to close on release and the"
                    + " battery room to outlast it", dwellCap >= 600L);
            config(slot, p, "dwellticks", String.valueOf(dwellCap));
            config(slot, p, "targetuncertaintys2", "0");
            dockStick(slot, p);
            seedPower(slot, p);

            arrange("stellurgytest space set-clock " + (site.eventStart - 40L)).requireOk();
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            String window = ev.awaitRecordWithFields(mark, TYPE_WINDOW,
                    "CMP27 the local field's rise opens the triggered window and the record stands",
                    (int) (4L * (site.durationTicks + 600L)),
                    appendFields(posFields(slot, p), "status", "RECORDED"));
            long ticks = (long) Events.number(window, "windowTicks");
            assertTrue("CMP27 the local field's rise opens the triggered window — the window ran "
                    + ticks + " ticks against the configured cap " + dwellCap
                    + ", and a window a real rise opened integrates at least one tick of it",
                    ticks > 0L);
            assertEquals("CMP27 a triggered window never advances the plan", 0,
                    info(slot, p).integer("planStep"));
            int records = info(slot, p).integer("heldRawCount");
            requireArranged("the recorded window must have written its record", records >= 1);

            reloadMachineFromDiskThroughWorldSave(slot, p);
            Reply reloaded = info(slot, p);
            assertEquals("CMP27 the plan mode round-trips through NBT while enabled", "TRIGGERED",
                    reloaded.text("planMode"));
            assertFalse("CMP27 no window is running after the reload",
                    reloaded.bool("triggeredWindowRunning"));
            assertEquals("CMP27 the trigger's start tick is unset after the reload", -1L,
                    reloaded.longInteger("triggerStartSpaceTick"));
            assertEquals("CMP27 the refractory clock restarts with no closed window after the reload",
                    -1L, reloaded.longInteger("lastClosedSpaceTick"));
            assertEquals("CMP27 window progress restarts from zero after the reload", 0L,
                    reloaded.longInteger("windowElapsedTicks"));
            assertTrue("CMP27 the ring comes back short — a persisted ring would answer full: "
                    + reloaded, reloaded.integer("triggerRingSize") < site.ringTicks);
            assertEquals("CMP27 the stick keeps its records across the reload", records,
                    reloaded.integer("heldRawCount"));
            setEnabled(slot, p, false);

            // CMP-12: a site whose preview flags answer "no tail" still records from its own local
            // field — the predicate never gates the window.
            Placed near = placeNoTailFieldSite(slot, 0, 2);
            requireArranged("the near site must stand apart from the tail machine",
                    Math.abs(near.cx - p.cx) >= 16 || Math.abs(near.cz - p.cz) >= 16);
            Reply nearInfo = info(slot, near);
            requireArranged("the near site must sit outside the tail but inside the magnetic field",
                    !nearInfo.bool("tailPresent") && !nearInfo.bool("tailQualifies")
                            && nearInfo.bool("magneticFieldPresent")
                            && nearInfo.bool("environmentAvailable"));
            arrange("stellurgytest config set comparatorTriggerRelativeThreshold 1.0e-6").requireOk();
            config(slot, near, "mode", "triggered");
            config(slot, near, "dwellticks", "20");
            config(slot, near, "targetuncertaintys2", "0");
            dockStick(slot, near);
            seedPower(slot, near);
            long nearMark = ev.markInstrumented();
            setEnabled(slot, near, true);
            ev.awaitRecordWithFields(nearMark, TYPE_WINDOW,
                    "CMP27 a machine whose site answers no-tail still records its own local field",
                    5000, appendFields(posFields(slot, near), "status", "RECORDED"));
            Reply recorded = info(slot, near);
            assertFalse("CMP27 a machine whose site answers no-tail still records its own local"
                    + " field — the site predicate stays false while the record stands",
                    recorded.bool("tailQualifies"));
            assertTrue("CMP27 a machine whose site answers no-tail still records its own local"
                    + " field", recorded.integer("recordsWritten") >= 1);
            setEnabled(slot, near, false);

            // CMP-27's release branch: the no-tail site's field is the dipole's own, carried round
            // by the primary's spin — it rises and returns through every level each turn, where the
            // magnetotail's orbital sweep only carries a fixed site away. The threshold is set to a
            // third of the steepest ring-to-ring change the probe samples: the ring mean lags the
            // current sample by half a ring's change on a steady slope, so the arm fires mid-rise,
            // and the release's half-threshold band is crossed for a third of a ring on the way
            // back. With the power draw lowered to 1 RF/tick the battery outlasts the cap, so the
            // window can only end under it through the release.
            savedPower = read("stellurgytest config get comparatorPowerPerTickRF").requireOk()
                    .integer("value");
            arrange("stellurgytest config set comparatorPowerPerTickRF 1").requireOk();
            changedPower = true;
            double ringChange = 0d;
            long sampleTick = 0L;
            for (int attempt = 0; attempt < 3 && !(ringChange > 0d); attempt++) {
                double previous = -1d;
                for (int step = 0; step <= 16; step++) {
                    Reply sample = read("stellurgytest machine comparator-fieldsample " + slot.dim
                            + " " + near.cx + " " + near.cy + " " + near.cz
                            + " " + step * site.ringTicks);
                    requireArranged("the field sample probe must answer the no-tail site's own"
                            + " field: " + sample, sample.boolOr("ok", false)
                            && sample.bool("magneticFieldPresent"));
                    double field = sample.number("fieldT");
                    requireArranged("the sampled field magnitude must be positive: " + sample,
                            field > 0d);
                    sampleTick = sample.longInteger("tick");
                    if (previous > 0d) {
                        ringChange = Math.max(ringChange,
                                Math.abs(field - previous) / Math.min(previous, field));
                    }
                    previous = field;
                }
                if (!(ringChange > 0d)) {
                    // The samples landed in an extremum's flat zone; step the phase forward and
                    // read the oscillation where it actually moves.
                    arrange("stellurgytest space set-clock " + (sampleTick + 400L)).requireOk();
                }
            }
            requireArranged("the no-tail site's field must move at all across the sampled horizon"
                    + " — a release window needs a rise to arm on and a return to close on",
                    ringChange > 0d);
            arrange("stellurgytest config set comparatorTriggerRelativeThreshold "
                    + (ringChange / 3d)).requireOk();
            config(slot, near, "dwellticks", String.valueOf(RELEASE_DWELL_TICKS));
            long releaseMark = ev.markInstrumented();
            setEnabled(slot, near, true);
            String releaseWindow = ev.awaitRecordWithFields(releaseMark, TYPE_WINDOW,
                    "CMP27 the field's release closes the triggered window",
                    RELEASE_BUDGET, appendFields(posFields(slot, near), "status", "RECORDED"));
            long releaseTicks = (long) Events.number(releaseWindow, "windowTicks");
            assertTrue("CMP27 the field's release closes the triggered window — it ran "
                    + releaseTicks + " ticks against the cap " + RELEASE_DWELL_TICKS
                    + " with the threshold set to a third of the ring change " + ringChange
                    + ", and a window that ends before its cap has been released, not capped",
                    releaseTicks > 10L && releaseTicks < RELEASE_DWELL_TICKS);
            setEnabled(slot, near, false);
        } finally {
            if (changedPower) {
                arrange("stellurgytest config set comparatorPowerPerTickRF " + savedPower)
                        .requireOk();
            }
            if (changedF) {
                arrange("stellurgytest config set comparatorTriggerRelativeThreshold " + savedF)
                        .requireOk();
            }
            closeSlot(slot);
        }
    }

    /**
     * The triggered window's cap and refractory, on a near-planet site whose local field the lowest
     * threshold arms immediately: a window opened with a dwell cap of 30 records EXACTLY 30 ticks
     * (the release threshold sits far below the field's own spin-driven drift, so only the cap can
     * close it); within the refractory after that close no second window opens while the ring stands
     * full and watching; and with the target uncertainty set below the site's systematic floor the
     * machine refuses TARGET_UNATTAINABLE every tick, never opens a window, never writes another
     * record and resets its trigger state, until the target is restored.
     *
     * <p>Contract: fails if the cap close stops recording the cap (the witness hands the closer one
     * tick more than it integrated) or if the refractory stops holding the re-arm back after a close
     * (the witness deletes the refractory from the gate, so the always-armed site opens a second
     * window inside the observation window and writes its record). Both legs observe over windows of
     * two reads whose assertions name both ends; the unreachable-target leg's refusal is per-tick,
     * so its window only needs to outlast one update tick. The refractory leg runs with a 20-tick ring
     * for its duration: every close clears the ring, so a refractory shorter than a ring refill of the
     * default 150-tick ring elapses before the ring is full again and never holds anything on its own.</p>
     */
    @Test
    @Pins("CMP-27")
    @RedWitness(verdict = "a cap-closed window must record exactly its cap",
            member = "TileComparatorController#triggeredPoweredTick",
            at = "finishWindow(site, windowElapsedTicks, nowSpaceTick, control, cfg);\n"
                    + "            triggeredWindowRunning = false;",
            replacedBy = "finishWindow(site, windowElapsedTicks + 1L, nowSpaceTick, control, cfg);\n"
                    + "            triggeredWindowRunning = false;",
            fails = "CMP27 the triggered window closes at its planned cap",
            on = "2026-12-23")
    @RedWitness(verdict = "the refractory must hold the re-arm back after a close",
            member = "TileComparatorController#triggeredPoweredTick",
            at = "if (priorSamples.size() < ringCap\n"
                    + "                || !EventTriggerLaw.refractoryElapsed(nowSpaceTick, lastClosedSpaceTick,\n"
                    + "                        cfg.comparatorTriggerRefractoryTicks)) {",
            replacedBy = "if (priorSamples.size() < ringCap\n"
                    + "                || Boolean.FALSE) {",
            fails = "CMP27 the refractory holds the re-arm after a close",
            on = "2026-12-23")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wRefractory = Window.over(",
            why = "the refractory leg's window ends several ticks before the live refractory elapses"
                    + " since the last close and outlasts refilling the 20-tick ring plus closing one"
                    + " 30-tick window; the window's two reads judge that no record was written across it")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wUnreachable = Window.over(",
            why = "the unreachable-target refusal is per-tick; the window's two reads judge that no"
                    + " record was written and the refusal stands at its end")
    public void triggeredWindowClosesAtTargetCapAndHonorsRefractory() throws Exception {
        Slot slot = openCellSlot();
        double savedF = 0d;
        boolean changedF = false;
        int savedRing = 0;
        boolean changedRing = false;
        try {
            Events ev = events();
            savedRing = read("stellurgytest config get comparatorTriggerRingTicks")
                    .requireOk().integer("value");
            arrange("stellurgytest config set comparatorTriggerRingTicks 20").requireOk();
            changedRing = true;
            int refractory = read("stellurgytest config get comparatorTriggerRefractoryTicks")
                    .requireOk().integer("value");
            requireArranged("the refractory leg times against the configured refractory, which must"
                            + " outlast refilling the 20-tick ring (21 ticks) plus the 30-tick second window",
                    refractory >= 90);

            Placed p = placeNoTailFieldSite(slot, 0, 2);
            Reply site = info(slot, p);
            requireArranged("the near site must sit outside the tail but inside the magnetic field",
                    !site.bool("tailPresent") && site.bool("magneticFieldPresent")
                            && site.bool("environmentAvailable"));
            savedF = read("stellurgytest config get comparatorTriggerRelativeThreshold").requireOk()
                    .number("value");
            arrange("stellurgytest config set comparatorTriggerRelativeThreshold 1.0e-6").requireOk();
            changedF = true;

            config(slot, p, "mode", "triggered");
            config(slot, p, "dwellticks", "30");
            config(slot, p, "targetuncertaintys2", "0");
            dockStick(slot, p);
            seedPower(slot, p);

            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            String first = ev.awaitRecordWithFields(mark, TYPE_WINDOW,
                    "CMP27 the triggered window closes at its planned cap",
                    2000, appendFields(posFields(slot, p), "status", "RECORDED"));
            assertEquals("CMP27 the triggered window closes at its planned cap — the record states "
                            + Events.number(first, "windowTicks") + " ticks, the cap 30 expected",
                    30d, Events.number(first, "windowTicks"), 0.0d);
            Reply closed = info(slot, p);
            long closedAt = closed.longInteger("lastClosedSpaceTick");
            int written = closed.integer("recordsWritten");
            long gapLeft = refractory - (closed.longInteger("spaceTick") - closedAt);
            int refractorySpan = (int) Math.min(Integer.MAX_VALUE, gapLeft - 8L);
            requireArranged("the refractory still holds for an observation window longer than"
                            + " refilling the 20-tick ring and closing one 30-tick window: refractory="
                            + refractory + " gapLeft=" + gapLeft,
                    refractorySpan > 56);

            Window<Reply> wRefractory = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), refractorySpan);
            Reply afterGap = info(slot, p);
            assertEquals("CMP27 the refractory holds the re-arm after a close — a second window"
                            + " recorded inside the refractory: " + wRefractory,
                    0.0d, wRefractory.change(r -> r.integer("recordsWritten")), 0.0d);
            assertEquals("CMP27 the refractory holds the re-arm after a close — the closed tick moved",
                    written, afterGap.integer("recordsWritten"));
            assertEquals("CMP27 the refractory holds the re-arm after a close — the closed tick moved",
                    closedAt, afterGap.longInteger("lastClosedSpaceTick"));
            assertTrue("CMP27 the machine kept watching over the gap — its ring stands full",
                    afterGap.integer("triggerRingSize") > 0);

            config(slot, p, "targetuncertaintys2", "1e-30");
            Window<Reply> wUnreachable = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), 30);
            Reply refused = info(slot, p);
            assertEquals("CMP27 an unreachable target refuses TARGET_UNATTAINABLE",
                    "TARGET_UNATTAINABLE", refused.text("status"));
            assertEquals("CMP27 an unreachable target writes no record: " + wUnreachable,
                    0.0d, wUnreachable.change(r -> r.integer("recordsWritten")), 0.0d);
            assertFalse("CMP27 an unreachable target never opens a window",
                    refused.bool("triggeredWindowRunning"));
            assertEquals("CMP27 an unreachable target resets window progress", 0L,
                    refused.longInteger("windowElapsedTicks"));
            assertEquals("CMP27 an unreachable target resets the trigger state with it", 0,
                    refused.integer("triggerRingSize"));
        } finally {
            if (changedF) {
                arrange("stellurgytest config set comparatorTriggerRelativeThreshold " + savedF)
                        .requireOk();
            }
            if (changedRing) {
                arrange("stellurgytest config set comparatorTriggerRingTicks " + savedRing)
                        .requireOk();
            }
            closeSlot(slot);
        }
    }

    /**
     * The plan mode round-trips through NBT for every mode a player can leave the machine in:
     * MANUAL, PLAN and TRIGGERED each survive a real chunk unload and reload from disk — with the
     * trigger's transient state never written at all: no window running, no start tick, no closed
     * tick, an empty ring, window progress at zero — while the machine stays disabled throughout, so
     * nothing can refill the ring between the reload and the read.
     *
     * <p>Contract: fails if {@code readFromNBT} stops restoring the saved mode — the witness pins
     * every reload to MANUAL, so the PLAN and TRIGGERED rounds redden. One reload per mode, each the
     * real recipe: probe tickets dropped, the controller's chunk cycled from disk as a fresh
     * instance, the structure re-completed through the production path.</p>
     */
    @Test
    @Pins({"CMP-11", "CMP-27"})
    @RedWitness(member = "TileComparatorController#readFromNBT",
            at = "planMode = parsePlanModeOr(mode, PlanMode.MANUAL);",
            replacedBy = "planMode = PlanMode.MANUAL;",
            fails = "CMP11 the plan mode round-trips through NBT",
            on = "2026-12-23")
    public void triggeredModeAndPlanModeRoundTripThroughNbt() throws Exception {
        Plot plot = plot();
        Slot slot = openScratchSlot("modert" + plot.originX + "_" + plot.originZ);
        try {
            Placed p = buildMachine(slot, plot.originX + 20, 120, plot.originZ + 20, 2, 0, 0);
            for (String mode : new String[]{"manual", "plan", "triggered"}) {
                config(slot, p, "mode", mode);
                String expected = mode.toUpperCase(java.util.Locale.ROOT);
                assertEquals("CMP11 the plan mode round-trips through NBT — the config did not take",
                        expected, info(slot, p).text("planMode"));

                reloadMachineFromDisk(slot, p);
                Reply reloaded = info(slot, p);
                assertEquals("CMP11 the plan mode round-trips through NBT", expected,
                        reloaded.text("planMode"));
                assertFalse("CMP11 no window is running after the reload",
                        reloaded.bool("triggeredWindowRunning"));
                assertEquals("CMP11 the trigger's start tick is unset after the reload", -1L,
                        reloaded.longInteger("triggerStartSpaceTick"));
                assertEquals("CMP11 the refractory clock restarts with no closed window", -1L,
                        reloaded.longInteger("lastClosedSpaceTick"));
                assertEquals("CMP11 window progress restarts from zero at load", 0L,
                        reloaded.longInteger("windowElapsedTicks"));
                assertEquals("CMP11 the ring is never written to NBT", 0,
                        reloaded.integer("triggerRingSize"));
            }
        } finally {
            closeSlot(slot);
        }
    }

    /**
     * A TRIGGERED controller that is only watching never overwrites the last record: after one
     * manual window has set all four last-recorded fields, the machine switches to TRIGGERED at the
     * default relative threshold and watches a smooth far-field site for longer than a full ring —
     * no window opens, no record is written, and the last recorded value, uncertainty, tick, signal
     * and the stick's raw count all stand exactly where the manual window left them.
     *
     * <p>Contract: fails if the arm gate stops requiring the deviation — the witness arms on a full
     * ring alone, opening a window while only watching. Watching is judged both by the status-edge
     * stream (a window opening from WATCHING publishes INTEGRATING at the moment it arms, whether or
     * not a zero-elapsed window later releases before recording) and by the last-recorded fields
     * across one window that outlasts a full ring fill. The threshold is calibrated above the site's
     * own measured future ring deviation with a half margin and restored after the leg, so healthy
     * code provably never arms on this site while the leg watches.</p>
     */
    @Test
    @Pins({"CMP-12", "CMP-27"})
    @RedWitness(member = "TileComparatorController#triggeredPoweredTick",
            at = "if (EventTriggerLaw.shouldTrigger(priorSamples, ringCap, currentB,\n"
                    + "                cfg.comparatorTriggerRelativeThreshold)) {",
            replacedBy = "if (priorSamples.size() >= ringCap) {",
            fails = "CMP27 a watching trigger never overwrites the last record",
            on = "2026-12-23")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> wWatch = Window.over(",
            why = "the watching span outlasts a full ring fill of the configured"
                    + " comparatorTriggerRingTicks plus room for an unearned arm to fire; the window's"
                    + " change and the status records since before enabling judge that no window ran")
    public void triggeredWatchingNeverOverwritesTheLastRecord() throws Exception {
        Slot slot = openCellSlot();
        double savedF = 0d;
        boolean changedF = false;
        try {
            Events ev = events();
            Placed p = placeAtPrimaryOffset(slot, 1.0e8d, 0, 2);
            requireArranged("the far-field site must sit in a magnetic field",
                    info(slot, p).bool("magneticFieldPresent"));

            config(slot, p, "dwellticks", "4");
            config(slot, p, "targetuncertaintys2", "0");
            dockStick(slot, p);
            seedPower(slot, p);
            long mark = ev.markInstrumented();
            setEnabled(slot, p, true);
            ev.awaitRecordWithFields(mark, TYPE_WINDOW, "the manual window that sets the readout",
                    3000, appendFields(posFields(slot, p), "status", "RECORDED"));
            setEnabled(slot, p, false);
            Reply recorded = info(slot, p);
            double value = recorded.number("lastRecordedValue");
            double uncertainty = recorded.number("lastRecordedUncertainty");
            long lastTick = recorded.longInteger("lastRecordedTick");
            String signal = recorded.text("lastRecordedSignal");
            int raw = recorded.integer("heldRawCount");
            requireArranged("the manual window must have set the last record", lastTick >= 0L);

            int ringCap = read("stellurgytest config get comparatorTriggerRingTicks")
                    .requireOk().integer("value");
            int seriesCount = 4 * ringCap + 600;
            Reply future = read("stellurgytest machine comparator-fieldsample " + slot.dim + " "
                    + p.cx + " " + p.cy + " " + p.cz + " 1 " + seriesCount).requireOk();
            Reply[] samples = future.elements("samples");
            requireArranged("the field-span probe must answer the site's future field series: "
                            + future.textOr("error", ""),
                    samples != null && samples.length >= seriesCount);
            double[] b = new double[samples.length];
            for (int i = 0; i < samples.length; i++) {
                b[i] = samples[i].numberOr("fieldT", Double.NaN);
                requireArranged("every field sample of the watching site must be positive and finite",
                        b[i] > 0d && !Double.isNaN(b[i]) && !Double.isInfinite(b[i]));
            }
            double maxDeviation = 0d;
            for (int i = ringCap; i < b.length; i++) {
                double sum = 0d;
                for (int j = i - ringCap; j < i; j++) {
                    sum += b[j];
                }
                double mean = sum / ringCap;
                maxDeviation = Math.max(maxDeviation, Math.abs(b[i] - mean) / mean);
            }
            double quietF = Math.max(1.0e-5d, maxDeviation * 1.5d);
            requireArranged("the far-field site must be quiet enough for a positive threshold inside"
                            + " the config's 0..1 range to exceed every future ring deviation:"
                            + " maxDeviation=" + maxDeviation + " quietF=" + quietF,
                    quietF > maxDeviation && quietF <= 0.8d);

            savedF = read("stellurgytest config get comparatorTriggerRelativeThreshold").requireOk()
                    .number("value");
            arrange("stellurgytest config set comparatorTriggerRelativeThreshold " + quietF).requireOk();
            changedF = true;
            config(slot, p, "mode", "triggered");
            long watchMark = ev.markInstrumented();
            setEnabled(slot, p, true);
            Window<Reply> wWatch = Window.over(() -> info(slot, p), client(), GameTicks.server(),
                    t -> GameTicks.advance(client(), GameTicks.server(), t), ringCap + 60);
            List<String> opened = Events.recordsWhereAll(ev.since(watchMark, TYPE_STATUS),
                    appendFields(posFields(slot, p), "status", "INTEGRATING"));
            Reply watching = info(slot, p);
            assertTrue("CMP27 a watching trigger never overwrites the last record — a window opened"
                            + " on ring fill alone without the deviation: " + opened,
                    opened.isEmpty());
            assertEquals("CMP27 a watching trigger never overwrites the last record — a window"
                            + " recorded while only watching: " + wWatch,
                    0.0d, wWatch.change(r -> r.integer("recordsWritten")), 0.0d);
            assertEquals("CMP27 a watching trigger never overwrites the last record", raw,
                    watching.integer("heldRawCount"));
            assertEquals("CMP27 a watching trigger never overwrites the last record", value,
                    watching.number("lastRecordedValue"), 0.0d);
            assertEquals("CMP27 a watching trigger never overwrites the last record", uncertainty,
                    watching.number("lastRecordedUncertainty"), 0.0d);
            assertEquals("CMP27 a watching trigger never overwrites the last record", lastTick,
                    watching.longInteger("lastRecordedTick"));
            assertEquals("CMP27 a watching trigger never overwrites the last record", signal,
                    watching.text("lastRecordedSignal"));
            assertEquals("CMP27 a watching trigger never opens a window", 0L,
                    watching.longInteger("windowElapsedTicks"));
            assertEquals("CMP27 the ring filled while watching — the machine is alive, not stalled",
                    ringCap, watching.integer("triggerRingSize"));
        } finally {
            if (changedF) {
                arrange("stellurgytest config set comparatorTriggerRelativeThreshold " + savedF)
                        .requireOk();
            }
            closeSlot(slot);
        }
    }
}
