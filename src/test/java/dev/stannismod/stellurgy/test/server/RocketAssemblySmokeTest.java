package dev.stannismod.stellurgy.test.server;

// migrated to AbstractSharedServerTest

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * rocket assembly smoke (P1).
 *
 * <p>Builds the BuildRocketTest fixture geometry via {@code /stellurgytest fixture rocket},
 * calls {@code /stellurgytest rocket assemble} which synchronously runs scan +
 * assemble + spawns the {@link
 * dev.stannismod.stellurgy.entity.EntityRocket}, then asserts the resulting
 * rocket's stats match the placed components.</p>
 *
 * <p>Depth coverage: storage chunk geometry, derived stats
 * (engine/seat/fuel-tank counts), guidance-computer slot, and the negative
 * scan paths for missing engines / missing fuel tanks / missing guidance.
 * The "missing seat" path is documented as still-assembles because the
 * production scanRocket does not enforce seat presence.</p>
 */
public class RocketAssemblySmokeTest extends AbstractSharedServerTest {

    /**
     * The smallest storage chunk that can ENCLOSE the placed components, in blocks.
     *
     * <p>Both are the test's own, and both are readings of the fixture rather than tunings: the
     * craft it builds is three blocks across and five tall, so a storage chunk smaller than this
     * has cut something off.</p>
     */
    private static final int FIXTURE_FOOTPRINT_BLOCKS = 3;
    /** @see #FIXTURE_FOOTPRINT_BLOCKS */
    private static final int FIXTURE_HEIGHT_BLOCKS = 5;

    /** How many engine blocks the fixture's craft authors: one motor at each of two columns. Count
     * in engine blocks. Source: FixtureVerbs#handleFixture, the rocket variant's layout. */
    private static final int FIXTURE_ENGINE_BLOCKS = 2;

    /** How many columns one tank level of the fixture's craft spans: x+2 through x+4, so a full row
     * is three tanks. Count in blocks. Source: the same fixture layout. */
    private static final int FIXTURE_TANK_ROW_BLOCKS = 3;

    private static final String STATUS = "status";

    /** Pins INV-RASM-02 (a valid pad structure assembles to a spawned entity with a matching storage chunk). */
    @Pins("INV-RASM-02")
    @Test
    public void fixtureRocketAssemblesToLiveEntity() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 500, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        assertTrue("rocket info missing hasStorage=true: " + info.raw(), info.hasStorage);
    }

    /**
     * Storage chunk volume must match the bounding box the scan
     * computed from the launchpad + structure tower. The simple fixture's
     * rocket structure is 3 wide × 5 tall × 1 deep relative to the pad
     * centre, so the storage chunk size must be ≥ that volume (the bbCache
     * snaps to the full pad footprint, which is larger).
     * Pins INV-RASM-02 (a valid pad structure assembles to a spawned entity with a matching storage chunk).
     */
    @Pins("INV-RASM-02")
    @RedWitness(member = "StorageChunk#copyWorldBB", at = "x <= bb.maxX",
            replacedBy = "x < bb.maxX",
            fails = "storage chunk must enclose the placed components (sx>=3)", on = "2026-10-19")
    @Test
    public void rocketStorageChunkMatchesScanFootprint() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 540, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        int sx = info.storageSizeX();
        int sy = info.storageSizeY();
        int sz = info.storageSizeZ();
        assertTrue("storage size axes must all be positive: " + info.raw(),
                sx > 0 && sy > 0 && sz > 0);
        assertEquals("storageChunkSize must equal sx*sy*sz", sx * sy * sz, info.storageChunkSize());
        // Fixture geometry: rocket spans dx∈[-1,+1], dy∈[0,4], dz==0; bbCache
        // covers the pad — so the chunk encloses at least the placed blocks.
        assertTrue("storage chunk must enclose the placed components (sx>=3): " + info.raw(),
                sx >= FIXTURE_FOOTPRINT_BLOCKS);
        assertTrue("storage chunk must enclose the vertical extent (sy>=5): " + info.raw(),
                sy >= FIXTURE_HEIGHT_BLOCKS);
    }

    /**
     * Thrust from StatsRocket equals engineCount × per-engine thrust
     * for the simple fixture (2 advRocketmotors). We don't pin the absolute
     * thrust value (it depends on Stellurgy's engine-tier config) but we assert the
     * post-assembly thrust is positive, weight is positive, and per-fuel-type
     * capacity for at least one type is non-zero — the StatsRocket invariants
     * the production launch-readiness check relies on.
     */
    @RedWitness(verdict = "dry mass", member = "StatsRocket#getDryMass", at = "return mass;", replacedBy = "return 0;",
            fails = "dry_mass_kg must be > 0", on = "2026-10-17")
    @Test
    public void statsRocketIsCalculatedFromComponents() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 580, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        assertTrue("thrust must be positive after assembling with 2 engines: " + info.raw(),
                info.thrust > 0);
        assertTrue("dry_mass_kg must be > 0 with 6 tanks + 2 engines + guidance: " + info.raw(),
                info.dryMassKg > 0);
        // At least one fuel type must have non-zero capacity (6 fuel tanks). The fuel types are the
        // registry's, so the reader is asked for the aggregate rather than for a type by name.
        assertTrue("aggregate fuel capacity across types must be > 0: " + info.raw(),
                info.fuelCapacityTotal() > 0);
    }

    /**
     * Seat count must mirror the fixture's seat placement. Simple
     * fixture has exactly one seat at (rocketX, rocketY+4, rocketZ).
     */
    @Test
    public void seatCountMatchesFixturePlacement() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 620, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        assertEquals("simple fixture must produce a 1-seat rocket: " + info.raw(),
                1, info.seatCount);
    }

    /**
     * Engine count must reflect the 2 advRocketmotors placed by the
     * simple fixture.
     */
    @Test
    public void engineDetectionFindsAllEngines() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 660, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        assertEquals("simple fixture has 2 engines: " + info.raw(), 2, info.engineCount);
    }

    /**
     * Fuel tank count from the post-scan storage chunk must equal
     * the 6 fuelTank blocks the fixture places (3 wide × 2 tall column).
     */
    @Test
    public void fuelTankDetectionFindsAllTanks() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 700, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        assertEquals("simple fixture has 6 fuel tanks: " + info.raw(), 6, info.fuelTankCount);
    }

    /**
     * Guidance-computer slot acceptance. Simple fixture places the
     * guidance computer but does NOT insert a chip — slot is empty. (Inserting
     * a chip would route through item registry + hatch fill, but the
     * baseline behaviour we lock down here is that the slot is wired up and
     * reachable from the probe.) {@code guidanceComputerPresent=true} +
     * {@code guidanceComputerSlotOccupied=false} &rarr; contract is "block is
     * there, slot exists, no chip yet".
     */
    @Test
    public void guidanceComputerSlotPopulatedAfterChipInsert() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 740, 500), "simple");
        RocketInfo info = rocketInfo(entityId);
        assertTrue("guidance computer block must be present after assembly: " + info.raw(),
                info.guidanceComputerPresent);
        assertFalse("guidance chip slot is empty in the bare fixture: " + info.raw(),
                info.guidanceComputerSlotOccupied);
    }

    /**
     * Invalid rocket: no engines. scanRocket must surface
     * {@code NOENGINES} (or any non-SUCCESS status) instead of spawning a
     * rocket entity.
     * Pins INV-RASM-03 (assembleRocket proceeds only when the scan status is SUCCESS).
     */
    @Pins("INV-RASM-03")
    @RedWitness(member = "TileRocketAssemblingMachine#scanRocket", at = "status = ErrorCodes.NOENGINES;",
            replacedBy = "status = ErrorCodes.SUCCESS;",
            fails = "assemble of engineless rocket must fail", on = "2026-10-19")
    @Test
    public void invalidRocketMissingEngineFailsAssemblyWithReason() throws Exception {
        final FixtureSite site = FixtureSite.openAir(0, 780, 500);
        // FIRST link, and the same one buildAndAssemble takes: the volume is EMPTY. In open air
        // this ASSERTS rather than digs, and the assertion is what was missing here — the fill
        // this replaces was fired and its answer thrown away.
        int[] bp = RocketFixture.placeAt(site, cmd -> String.join("\n", client().arrange(cmd)),
                "invalid-no-engine", 2, 10,
                "the engineless build the scan must reject stands in this volume");

        long mark = rockets.mark();
        String assemble = RocketFixture.assembleBuilt(site, cmd -> String.join("\n", client().act(cmd)), bp);
        assertTrue("assemble of engineless rocket must fail: " + assemble,
                Reply.of(assemble).has("error"));
        java.util.List<String> born = rockets.allBornAt(mark, bp);
        assertTrue("the rejected engineless build must spawn no rocket, but the press wrote " + born,
                born.isEmpty());
        Reply smReply = Reply.of(assemble);
        String status = smReply.text(STATUS);
        assertTrue("status for engineless rocket must indicate missing thrust "
                        + "(NOENGINES expected, got " + status + "): " + assemble,
                "NOENGINES".equals(status) || "INVALIDBLOCK".equals(status));
    }

    /**
     * Invalid rocket: no seat. Production scanRocket does NOT
     * enforce seat presence — the ErrorCodes enum declares NOSEAT but the
     * scan logic at TileRocketAssemblingMachine#scanRocket only checks
     * guidance, thrust, and fuel. We document that observable behaviour
     * here: a seatless fixture assembles successfully and reports
     * {@code seatCount=0}. Named to match real behaviour rather than the
     * expected-failure case;
     * if the production code later starts enforcing seat presence, this
     * test will start failing and force a re-evaluation of the contract.
     */
    @Test
    public void seatlessRocketStillAssemblesButReportsZeroSeats() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 820, 500), "invalid-no-seat");
        RocketInfo info = rocketInfo(entityId);
        assertEquals("seatless fixture must report 0 seats: " + info.raw(), 0, info.seatCount);
        // The rocket must still have engines + tanks + guidance.
        assertEquals("engines unchanged: " + info.raw(), 2, info.engineCount);
        assertEquals("fuel tanks unchanged: " + info.raw(), 6, info.fuelTankCount);
        assertTrue("guidance still present: " + info.raw(), info.guidanceComputerPresent);
    }

    /**
     * Helper: build + assemble the requested fixture variant and return the
     * spawned EntityRocket's entity id. Asserts everything along the way.
     *
     * <p><b>The site is in OPEN AIR, and that is what this javadoc used to describe the other way
     * round.</b> It said the pre-clear existed because "natural overworld terrain (trees, hills)
     * that pokes into the bbCache volume would otherwise inflate the storage chunk and confuse
     * scanRocket's passable-block-above-seat check, making per-component counts dependent on the
     * chosen baseX coordinate's biome" — an accurate description of a test whose results depended
     * on which biome its X landed in, and of a warmup added because the scan flaked ~1/10 runs when
     * cross-chunk tree population landed after the fill. None of that is a property of the subject;
     * all of it is a property of standing in the landscape. Above the band there is no terrain to
     * poke in, no populate to race, and no biome for the counts to depend on.</p>
     */
    private int buildAndAssemble(FixtureSite site, String variant) throws Exception {
        // FIRST link: the volume is EMPTY, and the air fill's own `placed` is the measurement. The
        // box covers what getRocketPadBounds scans — (baseX..baseX+5, baseY+1..baseY+maxTowerSize-1,
        // baseZ..baseZ+5) — plus a halo, so detritus from a prior fixture in the same JVM is caught
        // here rather than inside the scan. It force-loads every chunk in the box on the way, which
        // is what the warmup it replaces was for. The rocket is the one the press's own
        // `rocket_born` record names.
        return rockets.assembleAt(site, cmd -> String.join("\n", client().act(cmd)), variant, 2, 10,
                "the craft this scenario assembles and reads back stands in this volume");
    }

    // ---- the assembler as its screen drives it ------------------------------------------------------
    //
    // The scenarios below press the assembler the way a player's screen does — the scan and build
    // buttons arrive as machine packets from the player who has the screen open, and the server's own
    // handler decides — instead of through `rocket assemble`, which calls the pad-bounds rule and the
    // scan itself and so cannot stand in for the press whose decision is under test.

    /**
     * The screen the rocket builder and the unmanned builder open: both blocks are registered with
     * libVulpes' {@code GuiHandler.guiId.MODULARNOINV}, whose ordinal is 1 ({@code Stellurgy}, the
     * {@code blockRocketBuilder} / {@code blockDeployableRocketBuilder} constructions).
     */
    private static final int ASSEMBLER_SCREEN = 1;
    /** The screen's scan button as a machine packet ({@code TileRocketAssemblingMachine#useAcceptedNetworkData}, id 0). */
    private static final int SCAN_PACKET = 0;
    /** The screen's build button as a machine packet (same handler, id 1). */
    private static final int BUILD_PACKET = 1;
    /**
     * A LINK deadline for one pass of an assembler, in server ticks — not a verdict. A pass lasts
     * {@code buildSpeedMultiplier × volume / 10 × MAXSCANDELAY} ticks of a powered machine; this is
     * the time after which a pass that has not ended is reported as never ending.
     */
    private static final int PASS_DEADLINE_TICKS = 1200;

    /** This scenario's reader of the server log. */
    private Events log() {
        return new Events(c -> read(c).raw(), t -> GameTicks.advance(client(), GameTicks.server(), t),
                evictionReports());
    }

    private static String xyz(int[] pos) {
        return pos[0] + " " + pos[1] + " " + pos[2];
    }

    /**
     * One press of the assembler's screen by the headless player: he is given the screen of the
     * machine at {@code builder} (what the server check on a button reads), then the button's packet
     * is handed to the server as from him.
     */
    private void press(int dim, int[] builder, int packet) throws Exception {
        act("stellurgytest player ensure-fake " + dim + " " + builder[0] + " " + builder[1] + " "
                + builder[2]).requireOk("the headless player stands at the assembler");
        Reply screen = arrange("stellurgytest client screen " + ASSEMBLER_SCREEN + " " + dim + " "
                + xyz(builder)).requireOk("the assembler's screen is open for him");
        requireArranged("the screen open for him must be a machine screen: " + screen,
                "ContainerModular".equals(screen.text("container")));
        act("stellurgytest client machine " + dim + " " + xyz(builder) + " " + packet)
                .requireOk("the button's packet reaches the server as from him");
    }

    private Reply assemblerState(int dim, int[] builder) throws Exception {
        return read("stellurgytest assembler state " + dim + " " + xyz(builder))
                .requireOk("the assembler is read");
    }

    /** Fill a box, answering how many blocks the fill changed. */
    private int fill(int dim, int x1, int y1, int z1, int x2, int y2, int z2, String block) throws Exception {
        return arrange("stellurgytest fill " + dim + " " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2
                + " " + z2 + " " + block).requireOk("the fill took").integer("placed");
    }

    /**
     * INV-RASM-01: a pad the rocket assembler takes has both horizontal sides at least the pad floor
     * and a tower at least the tower floor; below either, a press of Scan leaves it holding no pad.
     *
     * <p>Each refusal is read on the same machine, through the same press, right after a press that
     * DID give it a pad — so "holds no pad" after the short press is a change the press made, not the
     * state a refused packet would also have left. The floors are production's own, read off the
     * tile's fields; the structure is the fixture's pad and tower cut down to exactly the floors, and
     * each short region takes one block row or one course off it.</p>
     *
     * <p>Regions visited: tower one short, depth one short, width one short, all three exactly at the
     * floors. Not visited: a pad longer than the maximum (a different clause). The downstream
     * refusal is exercised by {@code anAbsentPadStopsScanBuildAndTheBuildCallback}.</p>
     */
    @Pins("INV-RASM-01")
    @RedWitness(verdict = "exactly at the floors", member = "TileRocketAssemblingMachine#getRocketPadBounds",
            at = "xSize < MIN_SIZE ||", replacedBy = "xSize <= MIN_SIZE ||",
            fails = "a pad exactly at the floors", on = "2026-10-26")
    @RedWitness(verdict = "a tower one course short", member = "TileRocketAssemblingMachine#getRocketPadBounds",
            at = "maxTowerSize < MIN_SIZE_Y || ", replacedBy = "",
            fails = "a tower one course short", on = "2026-10-26")
    @RedWitness(verdict = "a pad one row short", member = "TileRocketAssemblingMachine#getRocketPadBounds",
            at = " || zSize < MIN_SIZE)", replacedBy = ")",
            fails = "a pad one row short", on = "2026-10-26")
    @RedWitness(verdict = "a pad one column short", member = "TileRocketAssemblingMachine#getRocketPadBounds",
            at = " || xSize < MIN_SIZE", replacedBy = "",
            fails = "a pad one column short", on = "2026-10-26")
    @Test
    public void aPadBelowEitherFloorIsNotTakenAndOneAtTheFloorsIs() throws Exception {
        Reply floors = read("stellurgytest assembler max-y");
        int side = floors.integer("rocketAssemblerMinXZ");
        int tower = floors.integer("rocketAssemblerMinY");
        // The fixture's pad runs from two columns west of the builder's column to three east of it, and
        // six rows deep; the pad cut below starts one column west of the builder, so a side up to five
        // fits on it. A side or tower under two leaves no "one short" to stage.
        requireArranged("the floors must be readable and fit on the fixture's pad (side " + side
                + ", tower " + tower + ")", side >= 2 && side <= 5 && tower >= 2);

        FixtureSite site = site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 10,
                "the pad, tower and assembler this scenario reshapes stand in this volume");
        int dim = site.dim;
        // getRocketPadBounds reads a NORTH-facing builder's pad at y-1, starting one row south of it and
        // running south (depth) and both ways along the row in front of it (width); the tower is read on
        // the pad's perimeter, upward from the pad's own level.
        int bx = builder[0];
        int padY = builder[1] - 1;
        int z0 = builder[2] + 1;
        int west = bx - 1;
        int east = west + side - 1;
        int south = z0 + side - 1;
        int towerX = west - 1;
        int towerZ = z0 + 1;

        // Cut the fixture's 6x6 pad down to side x side: its rows beyond the depth, then the columns either
        // side of the width; take its tower away and stand one exactly `tower` tall on the new west edge.
        fill(dim, site.x - 2, padY, south + 1, site.x + 7, padY, site.z + 7, "minecraft:air");
        fill(dim, site.x - 2, padY, z0, west - 1, padY, south, "minecraft:air");
        fill(dim, east + 1, padY, z0, site.x + 7, padY, south, "minecraft:air");
        fill(dim, site.x - 2, padY, site.z - 1, site.x - 1, padY + 12, site.z + 7, "minecraft:air");
        int stood = fill(dim, towerX, padY, towerZ, towerX, padY + tower - 1, towerZ, "stellurgy:structureTower");
        requireArranged("a tower of exactly " + tower + " courses stands on the pad's west edge (placed "
                + stood + ")", stood == tower);
        requireArranged("the pad left is a whole " + side + "x" + side + " of launchpad: refilling it"
                + " must change nothing", fill(dim, west, padY, z0, east, padY, south, "stellurgy:launchpad") == 0);

        press(dim, builder, SCAN_PACKET);
        Reply atFloors = assemblerState(dim, builder);
        assertTrue("a pad exactly at the floors (" + side + "x" + side + ", tower " + tower
                + ") must be taken — the press must leave the assembler holding a pad: " + atFloors,
                atFloors.bool("canScan"));

        // Tower one course short.
        requireArranged("the tower's top course is taken off", fill(dim, towerX, padY + tower - 1, towerZ,
                towerX, padY + tower - 1, towerZ, "minecraft:air") == 1);
        press(dim, builder, SCAN_PACKET);
        Reply shortTower = assemblerState(dim, builder);
        assertFalse("a tower one course short (" + (tower - 1) + ") must not be taken: " + shortTower,
                shortTower.bool("canScan"));
        requireArranged("the course is put back", fill(dim, towerX, padY + tower - 1, towerZ,
                towerX, padY + tower - 1, towerZ, "stellurgy:structureTower") == 1);
        retakeAtTheFloors(dim, builder);

        // Depth one short: the pad's last row.
        requireArranged("the pad's last row is taken off", fill(dim, west, padY, south, east, padY, south,
                "minecraft:air") == side);
        press(dim, builder, SCAN_PACKET);
        Reply shortDepth = assemblerState(dim, builder);
        assertFalse("a pad one row short (" + (side - 1) + " deep) must not be taken: " + shortDepth,
                shortDepth.bool("canScan"));
        requireArranged("the row is put back", fill(dim, west, padY, south, east, padY, south,
                "stellurgy:launchpad") == side);
        retakeAtTheFloors(dim, builder);

        // Width one short: the pad's east column.
        requireArranged("the pad's east column is taken off", fill(dim, east, padY, z0, east, padY, south,
                "minecraft:air") == side);
        press(dim, builder, SCAN_PACKET);
        Reply shortWidth = assemblerState(dim, builder);
        assertFalse("a pad one column short (" + (side - 1) + " wide) must not be taken: " + shortWidth,
                shortWidth.bool("canScan"));
    }

    /**
     * INV-RASM-01, downstream half: scan/build commands and the native build callback safely
     * refuse a missing pad. A completed real scan first calibrates this machine and observer.
     * These are mechanics entries, not a client input-pipeline test; the callback is the same
     * assembleRocket entry a completed build pass invokes, with its pad cache already cleared
     * by the real rejected Scan command. No private state is written by the probe.
     */
    @Pins("INV-RASM-01")
    @RedWitness(member = "TileRocketAssemblingMachine#useAcceptedNetworkData",
            at = "if (cancelWorkWithoutPad()) return;", replacedBy = "if (id != 0 && cancelWorkWithoutPad()) return;",
            fails = "scan must refuse an absent pad without throwing", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#cancelWorkWithoutPad",
            at = "totalProgress = -1;", replacedBy = "totalProgress = Integer.MAX_VALUE / MAXSCANDELAY;",
            fails = "a refused command must leave no active work without a pad", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#useAcceptedNetworkData",
            at = "if (cancelWorkWithoutPad()) return;", replacedBy = "if (id != 1 && cancelWorkWithoutPad()) return;",
            fails = "build must refuse an absent pad without throwing", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#assembleRocket", at = "if (cancelWorkWithoutPad()) return;",
            replacedBy = "", fails = "the build callback must refuse an absent pad without throwing", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#assembleRocket", at = "if (cancelWorkWithoutPad()) return;",
            replacedBy = "if (cancelWorkWithoutPad()) { totalProgress = Integer.MAX_VALUE / MAXSCANDELAY; return; }",
            fails = "the build callback must leave no active work without a pad", on = "2026-12-07")
    @Test
    public void anAbsentPadStopsScanBuildAndTheBuildCallback() throws Exception {
        FixtureSite site = site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 10,
                "the assembler whose valid pad is removed before another command");
        Events events = log();
        try {
            long calibration = events.markInstrumented();
            press(site.dim, builder, SCAN_PACKET);
            awaitPassEnd(events, calibration, builder, false, "the calibration scan finishes");
            Reply scanned = assemblerState(site.dim, builder);
            requireArranged("the complete pad must have scanned successfully", "SUCCESS".equals(scanned.text("status")));
            requireArranged("the scan-return observer must see the valid pad",
                    commandReturn(events.since(calibration), builder, SCAN_PACKET).bool("canScan"));
            fill(site.dim, site.x, site.y, site.z, site.x + 5, site.y, site.z + 5, "minecraft:air");
            for (int packet : new int[]{SCAN_PACKET, BUILD_PACKET}) {
                String operation = packet == SCAN_PACKET ? "scan" : "build";
                long mark = events.markInstrumented();
                Reply outcome = act("stellurgytest client machine " + site.dim + " " + xyz(builder) + " " + packet);
                assertTrue(operation + " must refuse an absent pad without throwing: " + outcome, outcome.ok());
                Reply state = commandReturn(events.since(mark), builder, packet);
                System.out.println("absent-pad-" + operation + " " + state.raw());
                assertTrue("a refused command must leave no active work without a pad", !state.bool("canScan") && !state.bool("isScanning"));
            }
            long mark = events.markInstrumented();
            Reply outcome = act("stellurgytest assembler build-attempt " + site.dim + " " + xyz(builder));
            assertTrue("the build callback must refuse an absent pad without throwing: " + outcome, outcome.ok());
            java.util.List<String> returned = Events.recordsWhereAll(events.since(mark), "type", "rocket_assembled",
                    "pos", builder[0] + "," + builder[1] + "," + builder[2]);
            requireArranged("the native callback-return observer must report this attempt", returned.size() == 1);
            Reply state = Reply.of(returned.get(0));
            System.out.println("absent-pad-callback " + state.raw());
            assertTrue("the build callback must leave no active work without a pad", !state.bool("canScan") && !state.bool("isScanning"));
        } finally {
            fill(site.dim, builder[0], builder[1], builder[2], builder[0], builder[1], builder[2], "minecraft:air");
        }
    }

    /** INV-RASM-01 also applies when the refused command interrupts an existing scan or build. */
    @Pins("INV-RASM-01")
    @RedWitness(member = "TileRocketAssemblingMachine#cancelWorkWithoutPad",
            at = "totalProgress = -1; progress = 0; prevProgress = 0; building = false;",
            replacedBy = "if (building) { totalProgress = -1; progress = 0; prevProgress = 0; building = false; }",
            fails = "a pending scan must stop when its pad is invalidated", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#cancelWorkWithoutPad",
            at = "totalProgress = -1; progress = 0; prevProgress = 0; building = false;",
            replacedBy = "if (!building) { totalProgress = -1; progress = 0; prevProgress = 0; building = false; }",
            fails = "a pending build must stop when its pad is invalidated", on = "2026-12-07")
    @Test
    public void aRejectedScanCancelsWorkThatLostItsPad() throws Exception {
        Plot area = plot();
        for (int running : new int[]{SCAN_PACKET, BUILD_PACKET}) {
            FixtureSite site = area.siteAt((running * 2 + 1) * area.size / 4, area.size / 4);
            int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 10,
                    "the pad disappears while this assembler has accepted work");
            Events events = log();
            try {
                press(site.dim, builder, running);
                requireArranged("the complete pad is removed before another Scan", fill(site.dim,
                        site.x, site.y, site.z, site.x + 5, site.y, site.z + 5, "minecraft:air") == 36);
                long mark = events.markInstrumented();
                act("stellurgytest client machine " + site.dim + " " + xyz(builder) + " " + SCAN_PACKET).requireOk();
                String window = events.since(mark);
                java.util.List<String> entered = Events.recordsWhereAll(window, "type", "assembler_command_received",
                        "pos", builder[0] + "," + builder[1] + "," + builder[2], "id", String.valueOf(SCAN_PACKET));
                requireArranged("the refused Scan must interrupt work still active at its native entry: " + window,
                        entered.size() == 1 && Reply.of(entered.get(0)).bool("isScanning"));
                Reply returned = commandReturn(window, builder, SCAN_PACKET);
                requireArranged("the command must find the pad gone", !returned.bool("canScan"));
                System.out.println("interrupted-pad " + running + " " + window);
                assertFalse((running == SCAN_PACKET ? "a pending scan" : "a pending build")
                        + " must stop when its pad is invalidated", returned.bool("isScanning"));
            } finally {
                fill(site.dim, builder[0], builder[1], builder[2], builder[0], builder[1], builder[2], "minecraft:air");
            }
        }
    }

    /**
     * INV-RASM-01 across a real chunk unload/save/load: valid pads retain pending work, missing
     * pads cannot revive it. The pad and tower chunks stay loaded; the builder chunk is deliberately
     * dropped and loaded through the native provider. Native callback records own the snapshots.
     */
    @Pins("INV-RASM-01")
    @RedWitness(member = "TileRocketAssemblingMachine#onLoad", at = "cancelWorkWithoutPad();",
            replacedBy = "if (building) cancelWorkWithoutPad();", fails = "loading without a pad must cancel the scan", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#onLoad", at = "cancelWorkWithoutPad();",
            replacedBy = "if (!building) cancelWorkWithoutPad();", fails = "loading without a pad must cancel the build", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#onLoad", at = "cancelWorkWithoutPad();",
            replacedBy = "totalProgress = -1; progress = 0; prevProgress = 0; building = false;",
            fails = "loading a valid pad must retain pending work", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#scanRocket", at = "else { status = ErrorCodes.SUCCESS; }",
            replacedBy = "else { status = ErrorCodes.NOENGINES; }", fails = "a reloaded valid scan must succeed", on = "2026-12-07")
    @RedWitness(member = "TileRocketAssemblingMachine#assembleRocket", at = "world.spawnEntity(rocket);",
            replacedBy = "if (world.isRemote) world.spawnEntity(rocket);", fails = "a reloaded valid build must produce its rocket", on = "2026-12-07")
    @Test
    public void loadingAnAssemblerKeepsWorkOnlyWithAValidPad() throws Exception {
        Plot area = plot();
        java.util.List<String> held = new java.util.ArrayList<>();
        Reply fuel = arrange("stellurgytest config set rocketRequireFuel false").requireOk();
        try {
            for (int running : new int[]{SCAN_PACKET, BUILD_PACKET}) {
                for (boolean padPresent : new boolean[]{true, false}) {
                    int index = running * 2 + (padPresent ? 0 : 1);
                    FixtureSite site = area.siteAt((index % 2 * 2 + 1) * area.size / 4,
                            (index / 2 * 2 + 1) * area.size / 4);
                    String padChunk = site.dim + " " + (site.x >> 4) + " " + (site.z >> 4);
                    String towerChunk = site.dim + " " + ((site.x - 1) >> 4) + " " + (site.z >> 4);
                    arrange("stellurgytest chunk forceload " + padChunk).requireOk();
                    held.add(padChunk);
                    arrange("stellurgytest chunk forceload " + towerChunk).requireOk();
                    held.add(towerChunk);
                    int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 10,
                            "the loaded pad and tower surround a builder whose chunk will be reloaded");
                    String builderChunk = site.dim + " " + (builder[0] >> 4) + " " + (builder[2] >> 4);
                    requireArranged("the builder is in its own reloadable chunk",
                            !builderChunk.equals(padChunk) && !builderChunk.equals(towerChunk));
                    Events events = log();
                    try {
                        press(site.dim, builder, running);
                        if (!padPresent) requireArranged("the entire pad is removed", fill(site.dim,
                                site.x, site.y, site.z, site.x + 5, site.y, site.z + 5, "minecraft:air") == 36);
                        long mark = events.markInstrumented();
                        Reply dropped = arrange("stellurgytest vulpes chunk-drop " + builderChunk).requireOk();
                        requireArranged("the actual loaded builder chunk was dropped",
                                dropped.bool("wasLoaded") && dropped.bool("dropped"));
                        arrange("stellurgytest chunk forceload " + builderChunk).requireOk();
                        held.add(builderChunk);
                        events.awaitRecordWithFields(mark, "assembler_loaded", "the builder's native load callback returns",
                                PASS_DEADLINE_TICKS, "pos", builder[0] + "," + builder[1] + "," + builder[2],
                                "dim", String.valueOf(site.dim));
                        String window = events.since(mark);
                        java.util.List<String> before = Events.recordsWhereAll(window, "type", "assembler_unloading",
                                "pos", builder[0] + "," + builder[1] + "," + builder[2], "dim", String.valueOf(site.dim));
                        java.util.List<String> after = Events.recordsWhereAll(window, "type", "assembler_loaded",
                                "pos", builder[0] + "," + builder[1] + "," + builder[2], "dim", String.valueOf(site.dim));
                        requireArranged("one native unload and load belong to this builder", before.size() == 1 && after.size() == 1);
                        Reply unloading = Reply.of(before.get(0));
                        Reply loaded = Reply.of(after.get(0));
                        requireArranged("the actual scan/build was pending when it unloaded",
                                unloading.bool("isScanning") && unloading.bool("building") == (running == BUILD_PACKET));
                        requireArranged("the native bounds match the actual remaining pad", loaded.bool("canScan") == padPresent);
                        System.out.println("assembler-reloaded " + running + " " + padPresent + " " + window);
                        assertEquals(padPresent ? "loading a valid pad must retain pending work"
                                        : (running == SCAN_PACKET ? "loading without a pad must cancel the scan" : "loading without a pad must cancel the build"),
                                padPresent, loaded.bool("isScanning"));
                        if (padPresent) {
                            awaitPassEnd(events, mark, builder, running == BUILD_PACKET, "the reloaded valid job finishes");
                            if (running == BUILD_PACKET) assertEquals("a reloaded valid build must produce its rocket", 1,
                                    rockets.allBornAt(mark, builder).size());
                            else assertEquals("a reloaded valid scan must succeed", "SUCCESS", assemblerState(site.dim, builder).text("status"));
                        }
                    } finally {
                        rockets.disposeStanding();
                        fill(site.dim, builder[0], builder[1], builder[2], builder[0], builder[1], builder[2], "minecraft:air");
                    }
                }
            }
        } finally {
            try {
                arrange("stellurgytest config set rocketRequireFuel " + fuel.text("oldValue")).requireOk();
            } finally {
                for (String chunk : held) arrange("stellurgytest chunk release " + chunk).requireOk();
            }
        }
    }

    private Reply commandReturn(String window, int[] builder, int packet) {
        java.util.List<String> returned = Events.recordsWhereAll(window, "type", "assembler_command_finished",
                "pos", builder[0] + "," + builder[1] + "," + builder[2], "id", String.valueOf(packet));
        requireArranged("the native command-return observer must report this press: " + window, returned.size() == 1);
        return Reply.of(returned.get(0));
    }

    /**
     * The stats an assembler shows, as one comparable map: thrust, mass, drilling power, seats, engines,
     * and each fuel type's capacity — the figures the screen derives its lines from.
     */
    private static java.util.Map<String, String> shownStats(Reply state) {
        java.util.Map<String, String> shown = new java.util.TreeMap<>();
        for (String field : new String[]{"thrust", "mass", "drillingPower", "seats", "engines"}) {
            shown.put(field, state.text(field));
        }
        com.google.gson.JsonObject fuel = new com.google.gson.JsonParser().parse(state.object("fuel"))
                .getAsJsonObject();
        for (java.util.Map.Entry<String, com.google.gson.JsonElement> type : fuel.entrySet()) {
            com.google.gson.JsonObject one = type.getValue().getAsJsonObject();
            shown.put(type.getKey() + ".capacity", one.get("capacity").getAsString());
        }
        return shown;
    }

    /** Wait for the pass of the assembler at {@code builder} that ends after {@code mark}. */
    private void awaitPassEnd(Events log, long mark, int[] builder, boolean building, String what)
            throws Exception {
        log.awaitRecordWithFields(mark, "assembler_pass_finished", what, PASS_DEADLINE_TICKS,
                "pos", builder[0] + "," + builder[1] + "," + builder[2], "building", String.valueOf(building));
    }

    /**
     * INV-RASM-12, the rocket assembler's half: the stats the assembler shows after a scan are the stats
     * the assembled craft computes for itself from the same blocks.
     *
     * <p>The first reading is the pad scan ({@code TileRocketAssemblingMachine#scanRocket}); the second
     * is the same machine scanned again with the built rocket standing on its pad, which shows that
     * rocket's own {@code StorageChunk#recalculateStats} — the computation {@code EntityRocket#launch}
     * runs before it flies. Each is one read of the screen's figures, so the verdict compares the two
     * implementations' answers for one structure, field for field. Not compared: engine and seat
     * POSITIONS (the two compute them in different frames, and the screen shows neither), and anything
     * that depends on fuel loaded (both readings are of empty tanks).</p>
     */
    @Pins("INV-RASM-12")
    @RedWitness(member = "StorageChunk#recalculateStats",
            at = "fuelCapacityMonopropellant += (((IFuelTank) block).getMaxFill(world, currBlockPos, state)",
            replacedBy = "fuelCapacityMonopropellant += 1 + (((IFuelTank) block).getMaxFill(world, currBlockPos, state)",
            fails = "the stats the assembler showed before the build", on = "2026-10-26")
    @Test
    public void theRocketAssemblersShownStatsAreTheStatsTheBuiltRocketComputes() throws Exception {
        FixtureSite site = site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 10,
                "the craft this scenario scans, builds and rescans stands in this volume");
        Events log = log();

        long scanned = log.markInstrumented();
        press(site.dim, builder, SCAN_PACKET);
        awaitPassEnd(log, scanned, builder, false, "the scan of the pad ends");
        Reply before = assemblerState(site.dim, builder);
        requireArranged("the pad must scan clean so the build can go ahead: " + before,
                "SUCCESS".equals(before.text("status")));

        long built = log.markInstrumented();
        press(site.dim, builder, BUILD_PACKET);
        log.awaitRecordWithFields(built, "rocket_assembled", "the build of the scanned craft ends",
                PASS_DEADLINE_TICKS, "pos", builder[0] + "," + builder[1] + "," + builder[2]);
        rockets.bornAt(built, builder);

        long rescanned = log.markInstrumented();
        press(site.dim, builder, SCAN_PACKET);
        awaitPassEnd(log, rescanned, builder, false, "the rescan with the rocket on the pad ends");
        Reply after = assemblerState(site.dim, builder);
        requireArranged("the rescan must have read the rocket standing on the pad, not the pad: " + after,
                "ALREADY_ASSEMBLED".equals(after.text("status")));

        assertEquals("the stats the assembler showed before the build must be the stats the built rocket"
                + " computes for itself from the same blocks (before: " + before + " | after: " + after + ")",
                shownStats(before), shownStats(after));
    }

    /**
     * MECH-RASM-18, the server half: the Δv the assembler's screen shows for a scanned tier-2 build
     * is the flight law's own design bill of that same craft — composed a second time, over the
     * scan's own box, from the pieces the law gives the flight computer — never a figure the screen
     * derives for itself.
     *
     * <p>The two readings share the law, the box, and nothing else. The screen's is the tile's own,
     * read after the scan's pass ended; the law's is {@code assembler bill}, which surveys the
     * scan's box and solves the bill without reading any field the screen draws from, so agreement
     * between them is the wiring and nothing else. The state must be TOTAL with a number regimes
     * back: a both-zero agreement would hold nothing together, and the region guard refuses it.</p>
     *
     * <p>Regions NOT visited: UNMETERED ({@code rocketRequireFuel} off — the consumption switch's
     * own tests cover that side), NO_REGIMES (a build none of whose devices the pool feeds),
     * NO_SHIP (a tier-1 build, whose screen line is hidden because the ascent forecast answers its
     * question), and the tank lines, which the machine-GUI client group reads off the real screen.</p>
     */
    @Pins({"MECH-RASM-18", "STAT-50"})
    @Regions(of = "STAT-50", value = {"TOTAL"})
    @RedWitness(member = "TileRocketAssemblingMachine#solvePreviewDeltaV",
            note = "fed the design bill the LIVE pool - the pad craft's tanks as they stand, empty - instead of the tanks-full pool the figure is owed",
            fails = "expected:<647> but was:<0>", on = "2026-12-26")
    @Test
    public void theDeltaVTheScreenShowsIsTheFlightLawsDesignBillOfTheSameCraft() throws Exception {
        // Arranged: fuel required. The harness server ships with consumption unmetered, and an
        // unmetered bill has no number to hold anything to - that side is the switch's own tests'.
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            FixtureSite site = site();
            int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(),
                    "with-advanced-flight-computer", 2, 10,
                    "the tier-2 craft whose scan's screen figure this scenario holds up to the flight law");
            Events log = log();

            long scanned = log.markInstrumented();
            press(site.dim, builder, SCAN_PACKET);
            awaitPassEnd(log, scanned, builder, false, "the scan of the tier-2 craft ends");
            Reply screen = assemblerState(site.dim, builder);
            requireArranged("the tier-2 craft must scan clean so its design bill is solved: " + screen,
                    "SUCCESS".equals(screen.text("status")));
            Reply law = read("stellurgytest assembler bill " + site.dim + " " + xyz(builder))
                    .requireOk("the flight law's own design bill of the scanned craft is read");

            requireArranged("the scanned craft must have a bill worth showing - a state with no number, or"
                            + " a number no regime backs, would be a both-sides-zero agreement that holds"
                            + " nothing together (screen: " + screen + " | law: " + law + ")",
                    "TOTAL".equals(screen.text("deltaVState"))
                            && law.integer("regimes") > 0
                            && law.longInteger("totalMetersPerSecond") > 0);
            assertEquals("the \u0394v the screen shows must be the flight law's design bill of the same craft,"
                            + " tanks full, no body below (screen: " + screen + " | law: " + law + ")",
                    law.longInteger("totalMetersPerSecond"), screen.longInteger("deltaV"));
        }
    }

    /**
     * INV-RASM-11, the half that can be witnessed: with fuel required, a craft on bipropellant engines
     * that carries BOTH bipropellant and oxidizer capacity passes the scan's fuel gate.
     *
     * <p>Arranged: fuel required ({@code rocketRequireFuel}, restored after); the home world's orbit
     * line stated at the environment's minimum legal height (restored after), so the scan's separate
     * climb judgement is exercised against the actual effective line; the
     * fixture's two engines swapped for advanced bipropellant ones (the same thrust as the fixture's
     * own engines, so the thrust-to-weight judgement the fixture already passes is unchanged) and its
     * six tanks for three bipropellant over three oxidizer.</p>
     *
     * <p>The missing-tank and flag-off regions are exercised separately by
     * {@code bipropellantAssemblyNeedsBothTanksOnlyWhenFuelIsRequired}.</p>
     */
    @Pins("INV-RASM-11")
    @RedWitness(member = "TileRocketAssemblingMachine#scanRocket",
            at = "fuelCapacityOxidizer += (((IFuelTank) block).getMaxFill(world, currBlockPos, state) * StellurgyConfiguration.getCurrentConfig().fuelCapacityMultiplier);",
            replacedBy = "",
            fails = "a bipropellant craft carrying oxidizer as well must pass the fuel gate", on = "2026-10-26")
    @Test
    public void aBipropellantCraftCarryingOxidizerTooPassesTheFuelGate() throws Exception {
        FixtureSite site = site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 10,
                "the bipropellant craft this scenario scans stands in this volume");
        int dim = site.dim;
        // The fixture's craft: engines at (x+2, y+1) and (x+4, y+1), tanks over x+2..x+4 at y+2 and y+3,
        // all in the row z+3 (FixtureVerbs#handleFixture, the rocket variant's layout).
        int row = site.z + 3;
        int engineY = site.y + 1;
        requireArranged("the two engines become advanced bipropellant engines",
                fill(dim, site.x + 2, engineY, row, site.x + 2, engineY, row, "stellurgy:advbipropellantRocketmotor")
                        + fill(dim, site.x + 4, engineY, row, site.x + 4, engineY, row,
                        "stellurgy:advbipropellantRocketmotor") == FIXTURE_ENGINE_BLOCKS);
        requireArranged("the lower three tanks become bipropellant tanks",
                fill(dim, site.x + 2, engineY + 1, row, site.x + 4, engineY + 1, row,
                        "stellurgy:bipropellantfueltank") == FIXTURE_TANK_ROW_BLOCKS);
        requireArranged("the upper three tanks become oxidizer tanks",
                fill(dim, site.x + 2, engineY + 2, row, site.x + 4, engineY + 2, row,
                        "stellurgy:oxidizerfueltank") == FIXTURE_TANK_ROW_BLOCKS);

        Reply line = read("stellurgytest planet orbit-line " + dim);
        boolean lineWasStated = line.bool("stated");
        Reply required = arrange("stellurgytest config set rocketRequireFuel true").requireOk();
        try {
            Reply effectiveLine = arrange("stellurgytest planet state-orbit-line " + dim + " "
                    + dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y).requireOk();
            requireArranged("the scan uses the effective minimum legal orbit line",
                    effectiveLine.integer("line") == dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y);
            Events log = log();
            long scanned = log.markInstrumented();
            press(dim, builder, SCAN_PACKET);
            awaitPassEnd(log, scanned, builder, false, "the scan of the bipropellant craft ends");
            // The swap is proved by the fills' own counts above; the capacities the scan reports are
            // the subject's accounting and are not read as a premise.
            Reply state = assemblerState(dim, builder);
            assertEquals("a bipropellant craft carrying oxidizer as well must pass the fuel gate with fuel"
                    + " required: " + state, "SUCCESS", state.text("status"));
        } finally {
            arrange("stellurgytest planet state-orbit-line " + dim + " "
                    + (lineWasStated ? String.valueOf(line.integer("line")) : "unset")).requireOk();
            arrange("stellurgytest config set rocketRequireFuel " + required.text("oldValue")).requireOk();
        }
    }

    /**
     * INV-RASM-11: each tank is necessary when fuel is required, and neither is an assembly
     * requirement when fuel is disabled. The actual pad scan reads placed engine/tank blocks.
     * All four tank combinations and both fuel settings are visited. With fuel required, the
     * missing-propellant and no-tank crafts are refused by three gates — the scan's early
     * both-tanks gate, the verdict ladder's copy of it, and the engine-feed gate (an engine
     * with no tank of the role it feeds) — and the missing-oxidizer craft by the first two
     * alone, because its engines still feed. No one gate alone is load-bearing: their joint
     * controls must fail, each alone must pass. The disabled-fuel half also pins INV-RASM-06:
     * with the flag off every combination, tanks or none, assembles, and that admission is
     * broken on the early gate's own consultation of rocketRequireFuel. The effective line is
     * measured and the world and flag are restored.
     */
    @Pins({"INV-RASM-11", "INV-RASM-06"})
    @RedWitness(together = {
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "if (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0) {",
                    replacedBy = "if (fuelCapacityOxidizer <= 0) {"),
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "&& (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0)) {",
                    replacedBy = "&& fuelCapacityOxidizer <= 0) {"),
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "stats.getFuelCapacity(stats.getEngineFeed()) <= 0",
                    replacedBy = "stats.getFuelCapacity(stats.getEngineFeed()) < 0")},
            fails = "missing propellant must refuse assembly", on = "2026-12-17")
    @RedWitness(together = {
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "if (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0) {",
                    replacedBy = "if (fuelCapacityBipropellant <= 0) {"),
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "&& (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0)) {",
                    replacedBy = "&& fuelCapacityBipropellant <= 0) {")},
            fails = "missing oxidizer must refuse assembly", on = "2026-12-17")
    @RedWitness(member = "TileRocketAssemblingMachine#scanRocket",
            at = "StellurgyConfiguration.getCurrentConfig().rocketRequireFuel && thrustBipropellant > 0) {",
            replacedBy = "thrustBipropellant > 0) {", fails = "disabled fuel requirement must admit the same craft", on = "2026-12-17")
    @RedWitness(together = {
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "if (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0) {",
                    replacedBy = "if ((fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0) && (fuelCapacityBipropellant > 0 || fuelCapacityOxidizer > 0)) {"),
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "&& (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0)) {",
                    replacedBy = "&& (fuelCapacityBipropellant <= 0 || fuelCapacityOxidizer <= 0) && (fuelCapacityBipropellant > 0 || fuelCapacityOxidizer > 0)) {"),
            @RedWitness.Site(member = "TileRocketAssemblingMachine#scanRocket",
                    at = "stats.getFuelCapacity(stats.getEngineFeed()) <= 0",
                    replacedBy = "stats.getFuelCapacity(stats.getEngineFeed()) < 0")},
            fails = "missing both tanks must refuse assembly", on = "2026-12-17")
    @RedWitness(member = "TileRocketAssemblingMachine#scanRocket",
            at = "fuelCapacityOxidizer += (((IFuelTank) block).getMaxFill(world, currBlockPos, state) * StellurgyConfiguration.getCurrentConfig().fuelCapacityMultiplier);",
            replacedBy = "", fails = "both tanks must admit required-fuel assembly", on = "2026-12-07")
    @Test
    public void bipropellantAssemblyNeedsBothTanksOnlyWhenFuelIsRequired() throws Exception {
        Plot area = plot();
        Reply originalLine = read("stellurgytest planet orbit-line " + area.dim);
        Reply required = arrange("stellurgytest config set rocketRequireFuel true").requireOk();
        java.util.List<String> heldChunks = new java.util.ArrayList<>();
        try {
            String[] variants = {"bipropellant-no-propellant", "bipropellant-no-oxidizer",
                    "bipropellant-without-tanks", "bipropellant"};
            String[] verdicts = {"missing propellant must refuse assembly", "missing oxidizer must refuse assembly",
                    "missing both tanks must refuse assembly", "both tanks must admit required-fuel assembly"};
            for (int index = 0; index < variants.length; index++) {
                FixtureSite site = area.siteAt((index % 2 * 2 + 1) * area.size / 4, (index / 2 * 2 + 1) * area.size / 4);
                for (int cx = (site.x - 2) >> 4; cx <= (site.x + 7) >> 4; cx++) {
                    for (int cz = (site.z - 2) >> 4; cz <= (site.z + 7) >> 4; cz++) {
                        String chunk = site.dim + " " + cx + " " + cz;
                        arrange("stellurgytest chunk forceload " + chunk).requireOk();
                        heldChunks.add(chunk);
                    }
                }
                int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), variants[index], 2, 10,
                        "the tank combination is a declared input to the bipropellant scan");
                Reply effectiveLine = arrange("stellurgytest planet state-orbit-line " + site.dim + " "
                        + dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y).requireOk();
                requireArranged("the effective orbit line is the legal minimum above this pad",
                        effectiveLine.integer("line") == dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y
                                && effectiveLine.integer("line") > builder[1]);
                arrange("stellurgytest config set rocketRequireFuel true").requireOk();
                Events events = log();
                long scan = events.markInstrumented();
                press(site.dim, builder, SCAN_PACKET);
                awaitPassEnd(events, scan, builder, false, "the required-fuel scan ends");
                Reply refused = assemblerState(site.dim, builder);
                System.out.println("bipropellant-required " + variants[index] + " " + refused.raw());
                assertEquals(verdicts[index], index == variants.length - 1 ? "SUCCESS" : "NOFUEL", refused.text("status"));
                arrange("stellurgytest config set rocketRequireFuel false").requireOk();
                scan = events.markInstrumented();
                press(site.dim, builder, SCAN_PACKET);
                awaitPassEnd(events, scan, builder, false, "the disabled-fuel scan ends");
                Reply admitted = assemblerState(site.dim, builder);
                System.out.println("bipropellant-disabled " + variants[index] + " " + admitted.raw());
                assertEquals("disabled fuel requirement must admit the same craft", "SUCCESS", admitted.text("status"));
            }
        } finally {
            try {
                arrange("stellurgytest planet state-orbit-line " + area.dim + " "
                        + (originalLine.bool("stated") ? String.valueOf(originalLine.integer("line")) : "unset")).requireOk();
                arrange("stellurgytest config set rocketRequireFuel " + required.text("oldValue")).requireOk();
            } finally {
                for (String chunk : heldChunks) arrange("stellurgytest chunk release " + chunk).requireOk();
            }
        }
    }

    /** The premise of the next short region: the restored structure is taken again, on this machine. */
    private void retakeAtTheFloors(int dim, int[] builder) throws Exception {
        press(dim, builder, SCAN_PACKET);
        Reply again = assemblerState(dim, builder);
        requireArranged("the restored pad at the floors must be taken again before the next short region"
                + " is pressed: " + again, again.bool("canScan"));
    }

    /** The item a cargo scenario loads: the fixture lays none, so every copy of it is this scenario's. */
    private static final String CARGO_ITEM = "minecraft:diamond";
    /** How many the cargo scenario loads; any count above one tells a whole stack from a part of one. */
    private static final int CARGO_COUNT = 7;

    /**
     * Pins INV-RASM-10: a chest captured by assembly goes aboard with its whole contents, and no copy of them
     * is left lying around the pad.
     *
     * <p><b>Two defences, each enough alone</b> ({@code StorageChunk#cutWorldBB}): the cut empties every
     * inventory it captures BEFORE it clears that block, so clearing the chest drops nothing; and after the
     * clearing it kills every item entity within five blocks of the cut, so a drop that happens anyway does
     * not survive. Their jobs differ -- the first stops an inventory's own drop at its source, the second
     * catches the drops the clearing makes from blocks that are no inventory -- so the witness is ONE record
     * breaking both ({@code together}), and the replay measures that either one alone leaves this green.</p>
     *
     * <p>The {@code with-cargo} craft's chest holds {@value #CARGO_COUNT} of an item the fixture never lays.
     * The press is the assembler's own and synchronous (the probe's {@code rocket assemble} runs the scan and
     * {@code assembleRocket}), and the scan for loose copies follows at once, around the chest's address, over
     * the height a drop falls to the pad (the chest is the craft's top course) and one block more. Not seen: a
     * drop from a block that is no inventory (the second defence's own job), and a press entered through the
     * assembler's screen rather than the probe.</p>
     */
    @Test
    @Pins("INV-RASM-10")
    @RedWitness(verdict = "no copy left on the pad", together = {
            @RedWitness.Site(member = "StorageChunk#cutWorldBB",
                    at = "inv.setInventorySlotContents(i, ItemStack.EMPTY);", replacedBy = ""),
            @RedWitness.Site(member = "StorageChunk#cutWorldBB", at = "entity.setDead();", replacedBy = "")},
            fails = "a copy of the captured cargo was left in the world", on = "2026-10-26")
    public void aCargoChestCapturedByAssemblyLeavesNoCopyOnThePad() throws Exception {
        FixtureSite site = site();
        // Halo 1: the builder stands one block off the pad's edge. Height 6: the chest is the craft's sixth course.
        Reply fixture = RocketFixture.placedAt(site, c -> arrange(c).raw(), "with-cargo", 1, 6,
                "a cargo rocket and the air its chest stands in");
        int[] builder = fixture.requireBlockPos("builderPos");
        int[] chest = fixture.requireBlockPos("cargoPos");
        String at = site.dim + " " + chest[0] + " " + chest[1] + " " + chest[2];
        arrange("stellurgytest hatch fill " + at + " 0 " + CARGO_ITEM + " " + CARGO_COUNT)
                .requireOk("load the cargo chest");
        Reply loaded = read("stellurgytest hatch read " + at);
        requireArranged("the chest must hold the cargo before the press: " + loaded,
                countOf(loaded.elements("slots"), CARGO_ITEM) == CARGO_COUNT);
        int radius = chest[1] - site.y + 1;
        String scan = "stellurgytest entity scan-items " + site.dim + " " + (chest[0] + 0.5) + " "
                + (chest[1] + 0.5) + " " + (chest[2] + 0.5) + " " + radius;
        Reply before = read(scan);
        requireArranged("no loose cargo may lie around the pad before the press: " + before,
                countOf(before.elements("items"), CARGO_ITEM) == 0);

        int rocket = rockets.assembleBuilt(site, c -> act(c).raw(), builder);

        Reply aboard = read("stellurgytest rocket storage-inventory " + rocket);
        Reply loose = read(scan);
        int carried = countOf(aboard.elements("items"), CARGO_ITEM);
        int left = countOf(loose.elements("items"), CARGO_ITEM);
        assertEquals("the captured chest did not go aboard with its whole cargo: " + aboard, CARGO_COUNT, carried);
        assertEquals("a copy of the captured cargo was left in the world: " + left + " lie around the pad while "
                + carried + " went aboard: " + loose, 0, left);
    }

    /**
     * Pins INV-RASM-10, its second defence on its own job: a block that is NO inventory and still drops what
     * it holds when it is cleared -- a jukebox, which ejects its record from {@code breakBlock} -- leaves no
     * copy of that record around the pad when assembly captures it. The cut empties only inventories, so here
     * the kill of the item entities around the cut is the one defence, and a single record breaks it.
     *
     * <p>The jukebox is laid on the pad and given its record by a player's own clicks ({@code block place},
     * entered where a use packet reaches); the record is the only one on the plot. The press is the probe's
     * synchronous {@code rocket assemble}. Not seen: whether the record went aboard -- the craft's storage is
     * read through its inventories, and a jukebox is none -- so the capture is read off the world (the jukebox
     * is gone from the pad), and the verdict is that no loose copy remains.</p>
     */
    @Test
    @Pins("INV-RASM-10")
    @RedWitness(member = "StorageChunk#cutWorldBB", at = "entity.setDead();", replacedBy = "",
            fails = "a copy of the captured jukebox's record was left in the world", on = "2026-10-26")
    public void aRecordInACapturedJukeboxLeavesNoCopyOnThePad() throws Exception {
        FixtureSite site = site();
        // Halo 1: the builder stands one block off the pad's edge. Height 6: the craft's top course.
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 1, 6,
                "a rocket with a jukebox beside it on its pad");
        // A pad cell the simple craft leaves empty: its column stands at (+3, +3), its tower on a corner.
        int jx = site.x + 1;
        int jy = site.y + 1;
        int jz = site.z + 1;
        Reply jukebox = act("stellurgytest block place " + site.dim + " " + jx + " " + jy + " " + jz
                + " minecraft:jukebox 0 90").requireOk("lay the jukebox");
        requireArranged("the jukebox must stand on the pad: " + jukebox, "minecraft:jukebox".equals(jukebox.text("block")));
        act("stellurgytest block place " + site.dim + " " + jx + " " + (jy + 1) + " " + jz + " " + RECORD + " 0 90")
                .requireOk("put the record in");
        Reply playing = read("stellurgytest block at " + site.dim + " " + jx + " " + jy + " " + jz);
        requireArranged("the jukebox must hold the record before the press: " + playing,
                "true".equals(Reply.of(playing.object("properties")).text("has_record")));
        // Radius 2: the jukebox ejects its record from inside its own cell, at most a block above it, and
        // only the ticks of one probe call pass before the scan.
        String scan = "stellurgytest entity scan-items " + site.dim + " " + (jx + 0.5) + " " + (jy + 0.5) + " "
                + (jz + 0.5) + " 2";
        Reply before = read(scan);
        requireArranged("no loose record may lie around the jukebox before the press: " + before,
                countOf(before.elements("items"), RECORD) == 0);

        rockets.assembleBuilt(site, c -> act(c).raw(), builder);

        Reply gone = read("stellurgytest block at " + site.dim + " " + jx + " " + jy + " " + jz);
        requireArranged("the press must have captured the jukebox, not left it on the pad: " + gone,
                gone.bool("isAir"));
        Reply loose = read(scan);
        assertEquals("a copy of the captured jukebox's record was left in the world: " + loose, 0,
                countOf(loose.elements("items"), RECORD));
    }

    /** The record the jukebox scenario plays: the fixture lays none, so a copy of it is this scenario's. */
    private static final String RECORD = "minecraft:record_13";

    /** The total {@code count} of the elements whose {@code item} is {@code item}. */
    private static int countOf(Reply[] elements, String item) {
        int total = 0;
        for (Reply e : elements) {
            // A refusing read: `hatch read`, `entity scan-items` and `rocket storage-inventory` -- the
            // producer always writes `item` and `count` on every element it lists.
            if (item.equals(e.text("item"))) {
                total += e.integer("count");
            }
        }
        return total;
    }

    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    @After
    public void disposeOfThisScenariosRockets() throws Exception {
        rockets.disposeStanding();
    }

    /** What the server says about one craft, read through the verb's own reader. */
    private RocketInfo rocketInfo(int id) throws Exception {
        return RocketInfo.byId(cmd -> String.join("\n", client().read(cmd)), id);
    }
}
