package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * machine-domain smoke suite.
 *
 * <p>Consolidates 8 single-method smoke classes that each previously spawned
 * their own dedicated-server JVM (boot cost ~12 s × 8 ≈ 96 s wall) into a
 * single class scoped under {@link AbstractSharedServerTest} (one boot for
 * the whole suite).</p>
 *
 * <p>Method names are preserved verbatim from the original classes so failure
 * messages remain grep-able against historical CI output. Each method's
 * preamble comment names its source class.</p>
 *
 * <h2>Consolidated from</h2>
 * <ul>
 *   <li>{@code MultiMachineControllerSmokeTest} &rarr; {@link #allMachineControllersPlaceTickAndHaveRecipes()}</li>
 *   <li>{@code MultiblockValidationSmokeTest}  &rarr; {@link #cuttingMachineMultiblockValidatesAndInvalidates()}</li>
 *   <li>{@code EnergySystemsSmokeTest}         &rarr; {@link #solarPanelAccumulatesEnergyOverTicks()}</li>
 *   <li>{@code SealedRoomOxygenVentTest}       &rarr; {@link #sealedRoomBecomesBreathableThenLeaks()}</li>
 *   <li>{@code SuitVacuumSubsystemSmokeTest}   &rarr; {@link #suitItemsAndEnchantAreWiredUp()}</li>
 *   <li>{@code SpecialInfrastructureSmokeTest} &rarr; {@link #allSpecialBlocksPlaceAndTickWithoutException()}</li>
 *   <li>{@code MicrowaveReceiverSmokeTest}     &rarr; {@link #multiblockValidatesAndTicksWithoutCrash()}</li>
 *   <li>{@code BlackHoleGeneratorSmokeTest}    &rarr; {@link #controllerWithoutStructureTicksWithoutCrash()}</li>
 * </ul>
 *
 * <h2>State-leak audit</h2>
 *
 * <p>The shared-harness contract (see {@link AbstractSharedServerTest})
 * forbids state leaks between methods. Audit per method:</p>
 * <ul>
 *   <li><b>Position isolation</b>: each method uses a unique base-coordinate
 *       patch (see method-level comments). Patches do not overlap.</li>
 *   <li><b>Atmosphere density</b>: only
 *       {@link #suitItemsAndEnchantAreWiredUp()} mutates it, and restores
 *       in {@code finally}.</li>
 *   <li><b>Time / weather</b>: {@link #solarPanelAccumulatesEnergyOverTicks()}
 *       sets {@code day} + {@code clear} (intentional, doesn't restore — both
 *       are friendly state for every other method in this suite).</li>
 * </ul>
 */
public class MachineDomainSmokeTest extends AbstractSharedServerTest {

    /** The cells a 3x3x3 fill covers. Not a threshold: the arrangement's own geometry. */
    private static final int FILL_3X3X3_VOLUME = 27;

    /**
     * The smallest blob a sealed interior may report.
     *
     * <p>The TEST'S OWN: the sealed room's own interior is this many cells, so a blob below it has
     * leaked out of the volume the test built.</p>
     */
    private static final int SEALED_INTERIOR_CELLS = 18;

    // ── Shared regex patterns ─────────────────────────────────────────────

    private static final String TICKED = "ticked";
    private static final String MULTIBLOCK_SAWBLADE_POS = "sawBladePos";
    private static final String VENT_SEALED = "isSealed";
    private static final String VENT_BLOB_SIZE = "blobSize";
    private static final String VENT_FLUID_AMT = "fluidAmount";
    private static final String VENT_BREATHABLE = "breathable";
    private static final String PLANET_DENSITY = "atmosphereDensity";

    // ── Machine block-id -> expected Tile* short class name ─

    /** Machine block id &rarr; expected Tile* class short name. */
    private final Map<String, String> machineTiles = new LinkedHashMap<>();
    {
        machineTiles.put("stellurgy:rollingMachine",             "TileRollingMachine");
        machineTiles.put("stellurgy:lathe",                      "TileLathe");
        machineTiles.put("stellurgy:crystallizer",               "TileCrystallizer");
        machineTiles.put("stellurgy:electrolyser",               "TileElectrolyser");
        machineTiles.put("stellurgy:chemicalReactor",            "TileChemicalReactor");
        machineTiles.put("stellurgy:centrifuge",                 "TileCentrifuge");
        machineTiles.put("stellurgy:arcfurnace",                 "TileElectricArcFurnace");
        machineTiles.put("stellurgy:precisionassemblingmachine", "TilePrecisionAssembler");
        machineTiles.put("stellurgy:precisionlaseretcher",       "TilePrecisionLaserEtcher");
    }

    // ─────────────────────────────────────────────────────────────────────
    // From MultiMachineControllerSmokeTest
    // Position patch: x=2100..2140 step 5, y=64, z=2100
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Controller-level recipe-machine smoke for all 9 non-cutting Stellurgy
     * multiblock controllers: place + tile-class assert + bare try-complete
     * (false) + force-tick + recipe-summary presence.
     */
    @Test
    public void allMachineControllersPlaceTickAndHaveRecipes() throws Exception {
        // recipes-summary baseline.
        String summary = join(client().read("stellurgytest machine recipes-summary"));
        assertTrue("recipes-summary errored: " + summary,
                !Reply.of(summary).has("error"));

        // Layout: a row of machines in the open-air band, x=2100..2140 step 5. The Y was a
        // hard-coded 64 until 2026-09-14, described here as "flat stone" — which is a claim about
        // the pinned seed that nothing checked, and every machine below is placed, ticked and read
        // back without ever asking what is under it.
        int y = FixtureSite.OPEN_AIR_Y;
        int z = 2100;
        int xOff = 2100;

        StringBuilder failures = new StringBuilder();
        int idx = 0;
        for (Map.Entry<String, String> e : machineTiles.entrySet()) {
            String blockId = e.getKey();
            String tileClass = e.getValue();
            int x = xOff + idx * 5;
            idx++;

            String place = join(client().arrange(
                    "stellurgytest place 0 " + x + " " + y + " " + z + " " + blockId));
            // absence is the answer: this suite RECORDS a verdict per block rather
            // than ending on the first one, so a probe that answered nothing is one
            // failed row and not a dead run.
            if (!Reply.of(place).boolOr("placed", false)) {
                failures.append(blockId).append("=PLACE_FAILED(").append(place).append(");\n");
                continue;
            }

            // The table above holds SIMPLE names and the probe reports QUALIFIED ones, so this
            // used to be a substring test — satisfied by `TileBeaconAdvanced` where `TileBeacon`
            // was meant, and by the name appearing in an error message about something else.
            MachineInfo info = MachineInfo.of(join(client().read(
                    "stellurgytest machine info 0 " + x + " " + y + " " + z)));
            if (!info.isTile(tileClass)) {
                failures.append(blockId).append("=WRONG_TILE_CLASS(expected ")
                        .append(tileClass).append("; got: ").append(info).append(");\n");
                continue;
            }

            String tryComplete = join(client().act(
                    "stellurgytest machine try-complete 0 " + x + " " + y + " " + z));
            // absence is the answer: this suite RECORDS a verdict per block rather
            // than ending on the first one, so a probe that answered nothing is one
            // failed row and not a dead run.
            if (!(!Reply.of(tryComplete).boolOr("isComplete", true))) {
                failures.append(blockId).append("=BARE_TRY_COMPLETE_NOT_FALSE(")
                        .append(tryComplete).append(");\n");
                continue;
            }

            String tick = join(client().act(
                    "stellurgytest tile force-tick 0 " + x + " " + y + " " + z + " 20"));
            if (!Reply.of(tick).ok()) {
                failures.append(blockId).append("=TICK_FAILED(").append(tick).append(");\n");
                continue;
            }
            Reply tmReply = Reply.of(tick);
            if (!tmReply.has(TICKED) || Integer.parseInt(tmReply.text(TICKED)) != 20) {
                failures.append(blockId).append("=INCOMPLETE_TICK(").append(tick).append(");\n");
                continue;
            }

            MachineInfo postInfo = MachineInfo.of(join(client().read(
                    "stellurgytest machine info 0 " + x + " " + y + " " + z)));
            if (!postInfo.isTile(tileClass)) {
                failures.append(blockId).append("=POST_TICK_TILE_LOST(")
                        .append(postInfo).append(");\n");
                continue;
            }

            if (!Reply.of("stellurgytest machine recipes-summary", summary).has(tileClass)) {
                failures.append(blockId).append("=NOT_IN_RECIPE_SUMMARY;\n");
                continue;
            }
        }
        assertEquals("machine smoke failures:\n" + failures, "", failures.toString());
    }

    // ─────────────────────────────────────────────────────────────────────
    // From MultiblockValidationSmokeTest
    // Position patch: cutting fixture at x/z 300; probe sanity at x/z 200..212. Every Y here is the
    // open-air band — nothing in this method stands on ground, and until 2026-09-14 they were the
    // hard-coded 64 and 100 that put them wherever the seed's landscape happened to be.
    // ─────────────────────────────────────────────────────────────────────

    @Test
    public void cuttingMachineMultiblockValidatesAndInvalidates() throws Exception {
        final int probeY = FixtureSite.OPEN_AIR_Y;
        // Step 0 — fixture-builder primitives still healthy.
        String emptyInfo = join(client().read("stellurgytest machine info 0 200 " + probeY + " 200"));
        assertTrue("empty position machine info wrong: " + emptyInfo,
                "no tile entity".equals(Reply.of(emptyInfo).text("error")));
        String fill = join(client().arrange(
                "stellurgytest fill 0 210 " + probeY + " 210 212 " + (probeY + 2) + " 212 minecraft:stone"));
        assertTrue("fill 3x3x3 stone failed: " + fill,
                Reply.of(fill).ok() && (Reply.of(fill).integer("volume") == FILL_3X3X3_VOLUME));

        // Step 1 — build the multiblock fixture. Its Y is the band: a cutting multiblock is
        // validated by its own STRUCTURE, so it wants nothing under it.
        final FixtureSite site = FixtureSite.openAir(0, 300, 300);
        int cx = site.x, cy = site.y, cz = site.z;
        String fixture = join(client().arrange(
                "stellurgytest fixture machine cutting 0 " + cx + " " + cy + " " + cz));
        assertTrue("fixture machine cutting failed: " + fixture,
                Reply.of(fixture).ok());

        int[] sawBlade = Reply.of("stellurgytest fixture multiblock", fixture)
                .blockPos(MULTIBLOCK_SAWBLADE_POS);
        assertTrue("could not parse sawBladePos: " + fixture, sawBlade != null);
        int sx = sawBlade[0], sy = sawBlade[1], sz = sawBlade[2];

        // Step 2 — try-complete on the controller -> isComplete=true.
        String complete = join(client().act(
                "stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz));
        assertTrue("try-complete errored: " + complete, Reply.of(complete).ok());
        assertTrue("structure didn't validate (isComplete=false): " + complete,
                Reply.of(complete).bool("isComplete"));

        // Step 3 — break the sawblade -> re-validate -> isComplete=false.
        String breakBlock = join(client().arrange(
                "stellurgytest place 0 " + sx + " " + sy + " " + sz + " minecraft:air"));
        assertTrue("could not replace sawBlade with air: " + breakBlock,
                Reply.of(breakBlock).ok());

        String broken = join(client().act(
                "stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz));
        assertTrue("try-complete errored after break: " + broken, Reply.of(broken).ok());
        assertTrue("structure stayed complete after sawBlade removal — validator broken: " + broken,
                (!Reply.of(broken).bool("isComplete")));

        // Step 4 — restore the sawblade -> re-validate -> isComplete=true again.
        String restore = join(client().arrange(
                "stellurgytest place 0 " + sx + " " + sy + " " + sz + " stellurgy:sawBlade"));
        assertTrue("could not restore sawBlade: " + restore,
                Reply.of(restore).bool("placed"));

        String recomplete = join(client().act(
                "stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz));
        assertTrue("validator failed to re-detect a restored structure: " + recomplete,
                Reply.of(recomplete).bool("isComplete"));
    }

    // ─────────────────────────────────────────────────────────────────────
    // From EnergySystemsSmokeTest
    // Position patch: battery at x/z 1000, solar panel at x/z 1100, both in the open-air band.
    // Friendly globals: time=day, weather=clear. Not restored (no test in this
    // suite depends on natural time/weather).
    // ─────────────────────────────────────────────────────────────────────

    @Test
    public void solarPanelAccumulatesEnergyOverTicks() throws Exception {
        // The band, not terrain. Both Ys were hard-coded (64 and 100) until 2026-09-14, and the
        // SOLAR one is the reason this is not cosmetic: a panel's generation branch asks whether it
        // can see the sky, and a fixed Y over generated terrain answers that question with the seed.
        // The battery's Y never mattered and moves with it so the two stay one decision.
        final int siteY = FixtureSite.OPEN_AIR_Y;
        // 1. Empty-pos NPE guard. LEFT RAW: the subject of this line IS the error shape, which
        // `EnergyStore` refuses — and refuses precisely so the readings below cannot be satisfied
        // by a block that is not there.
        String empty = join(client().read("stellurgytest energy stored 0 1000 " + siteY + " 1000"));
        assertEquals("expected 'no tile entity' on empty pos: " + empty,
                "no tile entity", Reply.of(empty).error());

        // 2. libVulpes creative battery — Forge-energy capability presence (optional).
        String placeBattery = join(client().arrange(
                "stellurgytest place 0 1000 " + siteY + " 1000 libvulpes:creativepowerbattery"));
        // absence is the answer: this suite RECORDS a verdict per block rather
        // than ending on the first one, so a probe that answered nothing is one
        // failed row and not a dead run.
        if (Reply.of(placeBattery).boolOr("placed", false)) {
            EnergyStore bat = energy(1000, siteY, 1000)
                    .requireEnergy("creative battery missing IEnergyStorage");
            assertTrue("creative battery has zero capacity: " + bat.raw(), bat.capacity() > 0L);
        }

        // 3. Solar panel real generation.
        client().arrange("time set day");
        client().arrange("weather clear 100000");
        String placeSolar = join(client().arrange(
                "stellurgytest place 0 1100 " + siteY + " 1100 stellurgy:solarGenerator"));
        assertTrue("could not place solarGenerator: " + placeSolar,
                Reply.of(placeSolar).bool("placed"));

        EnergyStore s0 = energy(1100, siteY, 1100)
                .requireEnergy("solarGenerator missing IEnergyStorage");
        long initial = s0.stored();

        String tick = join(client().act(
                "stellurgytest tile force-tick 0 1100 " + siteY + " 1100 100"));
        assertTrue("force-tick failed: " + tick, Reply.of(tick).ok());

        EnergyStore s1 = energy(1100, siteY, 1100);
        long after = s1.stored();
        assertTrue("solarGenerator did not accumulate energy: initial=" + initial
                        + " after-100-ticks=" + after + " response=" + s1.raw(),
                after > initial);
    }

    // ─────────────────────────────────────────────────────────────────────
    // From SealedRoomOxygenVentTest
    // Position patch: 5×5×4 room centred at x/z 1500, in the open-air band. Vent at floor.
    // ─────────────────────────────────────────────────────────────────────

    @Test
    public void sealedRoomBecomesBreathableThenLeaks() throws Exception {
        // The room is BUILT here, floor walls and roof, so it needs no ground — and standing it in
        // the band is what makes "sealed" a property of what this scenario built rather than of
        // whatever the seed left touching it. The Y was a hard-coded 64 until 2026-09-14.
        final FixtureSite site = FixtureSite.openAir(0, 1500, 1500);
        int bx = site.x, by = site.y, bz = site.z;

        ok(client().arrange("stellurgytest fill 0 " + (bx - 2) + " " + (by - 1) + " " + (bz - 2)
                + " " + (bx + 2) + " " + by + " " + (bz + 2) + " minecraft:stone"));

        for (int yy = by + 1; yy <= by + 2; yy++) {
            ok(client().arrange("stellurgytest fill 0 " + (bx - 2) + " " + yy + " " + (bz - 2)
                    + " " + (bx + 2) + " " + yy + " " + (bz + 2) + " minecraft:stone"));
            ok(client().arrange("stellurgytest fill 0 " + (bx - 1) + " " + yy + " " + (bz - 1)
                    + " " + (bx + 1) + " " + yy + " " + (bz + 1) + " minecraft:air"));
        }

        ok(client().arrange("stellurgytest fill 0 " + (bx - 2) + " " + (by + 3) + " " + (bz - 2)
                + " " + (bx + 2) + " " + (by + 3) + " " + (bz + 2) + " minecraft:stone"));

        String place = join(client().arrange(
                "stellurgytest place 0 " + bx + " " + by + " " + bz + " stellurgy:oxygenVent"));
        assertTrue("vent did not place: " + place, Reply.of(place).bool("placed"));

        String preTick = join(client().read(
                "stellurgytest vent info 0 " + bx + " " + by + " " + bz));
        assertTrue("probe must recognise the vent tile: " + preTick,
                Reply.of(preTick).bool("isVent"));

        String fluidFill = join(client().arrange(
                "stellurgytest fluid inject 0 " + bx + " " + by + " " + bz + " oxygen 16000"));
        assertTrue("oxygen fill failed: " + fluidFill, Reply.of(fluidFill).ok());

        String energyFill = join(client().arrange(
                "stellurgytest energy inject 0 " + bx + " " + by + " " + bz + " 1000000"));
        assertTrue("energy fill failed: " + energyFill, Reply.of(energyFill).ok());

        String fueled = join(client().read(
                "stellurgytest vent info 0 " + bx + " " + by + " " + bz));
        assertTrue("vent should report fluid after inject: " + fueled,
                Reply.of(fueled).has(VENT_FLUID_AMT)
                        && Integer.parseInt(matchOrFail(VENT_FLUID_AMT, fueled)) > 0);

        client().act("stellurgytest tile force-tick 0 " + bx + " " + by + " " + bz + " 1");

        String reseal = join(client().arrange(
                "stellurgytest vent reseal 0 " + bx + " " + by + " " + bz));
        assertTrue("vent reseal probe failed: " + reseal,
                Reply.of(reseal).ok());

        client().act("stellurgytest tile force-tick 0 " + bx + " " + by + " " + bz + " 5");

        String sealed = join(client().read(
                "stellurgytest vent info 0 " + bx + " " + by + " " + bz));
        assertEquals("vent must be sealed after reseal+tick: " + sealed,
                "true", matchOrFail(VENT_SEALED, sealed));
        int sealedBlobSize = Integer.parseInt(matchOrFail(VENT_BLOB_SIZE, sealed));
        assertTrue("vent blob must include the interior (>=18): " + sealed,
                sealedBlobSize >= SEALED_INTERIOR_CELLS);

        String atm = join(client().read(
                "stellurgytest atmosphere get 0 " + bx + " " + (by + 1) + " " + bz));
        assertEquals("interior must be breathable when sealed: " + atm,
                "true", matchOrFail(VENT_BREATHABLE, atm));

        // Break one wall — blob must react.
        ok(client().arrange("stellurgytest place 0 " + (bx + 2) + " " + (by + 1) + " " + bz
                + " minecraft:air"));

        String reseal2 = join(client().arrange(
                "stellurgytest vent reseal 0 " + bx + " " + by + " " + bz));
        assertTrue("second reseal probe failed: " + reseal2,
                Reply.of(reseal2).ok());

        String leaked = join(client().read(
                "stellurgytest vent info 0 " + bx + " " + by + " " + bz));
        int leakedBlobSize = Integer.parseInt(matchOrFail(VENT_BLOB_SIZE, leaked));
        boolean leakDetected =
                leakedBlobSize > sealedBlobSize
                || (leakedBlobSize == 0 && matchOrFail(VENT_SEALED, leaked).equals("false"));
        assertTrue("blob must react to wall break — either grow or void"
                        + " (was " + sealedBlobSize + ", now " + leakedBlobSize
                        + "): " + leaked, leakDetected);
    }

    // ─────────────────────────────────────────────────────────────────────
    // From SuitVacuumSubsystemSmokeTest
    // No world placement. Atmosphere density mutation restored in finally.
    // ─────────────────────────────────────────────────────────────────────

    /** Pins INV-CAP-07 (all four suit pieces expose the IProtectiveArmor capability). */
    @Pins("INV-CAP-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CapabilityProtectiveArmor#attachCapabilities",
            at = "if (item instanceof ItemSpaceArmor) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "stellurgy:spaceHelmet missing IProtectiveArmor capability", on = "2026-10-26")
    @Test
    public void suitItemsAndEnchantAreWiredUp() throws Exception {
        // 1. All four suit pieces registered + expose IProtectiveArmor capability.
        for (String id : new String[]{
                "stellurgy:spaceHelmet",
                "stellurgy:spaceChestplate",
                "stellurgy:spaceLeggings",
                "stellurgy:spaceBoots"
        }) {
            String resp = join(client().read(
                    "stellurgytest item check " + id + " protective-armor"));
            assertTrue(id + " not registered: " + resp,
                    Reply.of(resp).bool("registered"));
            assertTrue(id + " missing IProtectiveArmor capability: " + resp,
                    Reply.of(resp).bool("hasCapability"));
        }

        // 2. SpaceBreathing enchantment registered.
        String ench = join(client().read(
                "stellurgytest enchant check stellurgy:spacebreathing"));
        assertTrue("spacebreathing enchant missing: " + ench,
                Reply.of(ench).bool("registered"));

        // 3. Vacuum precondition: Earth -> density 0 -> non-breathable.
        // Snapshot original so we restore it after.
        PlanetAir originalAir = PlanetAir.snapshot(c -> join(client().read(c)), 0);

        try {
            String setVac = join(client().arrange(
                    "stellurgytest atmosphere set-density 0 0"));
            assertTrue("set-density 0 failed: " + setVac,
                    Reply.of(setVac).ok());

            String atm = join(client().read(
                    "stellurgytest atmosphere get 0 0 70 0"));
            assertTrue("density=0 must yield non-breathable atmosphere: " + atm,
                    (!Reply.of(atm).bool("breathable")));
        } finally {
            // The gases, not the pressure: an emptied world cannot be thickened back by a number.
            originalAir.restore(c -> join(client().arrange(c)));
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    // From SpecialInfrastructureSmokeTest
    // Position patch: 4 devices at x=700,710,730,740, z=700, in the open-air band.
    // ─────────────────────────────────────────────────────────────────────

    @Test
    public void allSpecialBlocksPlaceAndTickWithoutException() throws Exception {
        // The band, not terrain. Each device is placed, force-ticked and read back; none of them
        // asks what is beneath it. The Y was a hard-coded 64 until 2026-09-14.
        int y = FixtureSite.OPEN_AIR_Y;
        int baseX = 700, baseZ = 700;

        Map<String, Integer> devices = new LinkedHashMap<>();
        devices.put("stellurgy:railgun", 0);
        devices.put("stellurgy:beacon", 10);
        devices.put("stellurgy:spaceLaser", 30);
        devices.put("stellurgy:spaceElevatorController", 40);

        StringBuilder failures = new StringBuilder();
        int errors = 0;
        for (Map.Entry<String, Integer> e : devices.entrySet()) {
            String blockId = e.getKey();
            int x = baseX + e.getValue();
            String place = join(client().arrange(
                    "stellurgytest place 0 " + x + " " + y + " " + baseZ + " " + blockId));
            // absence is the answer: this suite RECORDS a verdict per block rather
            // than ending on the first one, so a probe that answered nothing is one
            // failed row and not a dead run.
            if (!Reply.of(place).boolOr("placed", false)) {
                failures.append(blockId).append("=PLACE_FAILED;");
                errors++;
                continue;
            }
            // "the probe answered SOMETHING I understand" — either a tile stands there, or it
            // told me none does. Any third shape is the probe failing, and that used to be
            // detected by looking for the word "Exception" anywhere in the rendering, which is
            // also satisfied by a tile whose own class name carries it.
            MachineInfo info = MachineInfo.of(join(client().read(
                    "stellurgytest machine info 0 " + x + " " + y + " " + baseZ)));
            if (!info.hasTile() && !info.reportsNoTile()) {
                failures.append(blockId).append("=INFO_BAD;");
                errors++;
                continue;
            }
            if (info.hasTile()) {
                Reply tick = Reply.of(join(client().act(
                        "stellurgytest tile force-tick 0 " + x + " " + y + " " + baseZ + " 5")));
                // The producer builds this one around a count — "tile.update() threw after N
                // ticks: …" — so a prefix is the reading, and it is a reading OF THE FIELD.
                if (tick.refused() && tick.error().startsWith("tile.update")) {
                    failures.append(blockId).append("=TICK_THREW(").append(tick).append(");");
                    errors++;
                }
            }
        }

        assertEquals("special infrastructure failures: " + failures, 0, errors);
    }

    // ─────────────────────────────────────────────────────────────────────
    // From MicrowaveReceiverSmokeTest
    // Position patch: 5×5 multiblock at x/z 1700..1704 in the open-air band. Controller at +2,+2.
    // ─────────────────────────────────────────────────────────────────────

    @Test
    public void multiblockValidatesAndTicksWithoutCrash() throws Exception {
        // The whole 5x5 is laid by this method, so nothing here wants ground. The Y was a
        // hard-coded 64 until 2026-09-14, which put a sky-facing receiver under whatever the seed
        // had grown over it.
        final FixtureSite site = FixtureSite.openAir(0, 1700, 1700);
        int x0 = site.x, y = site.y, z0 = site.z;
        int xC = x0 + 2, zC = z0 + 2;

        String fill = join(client().arrange(
                "stellurgytest fill 0 " + x0 + " " + y + " " + z0 + " "
                        + (x0 + 4) + " " + y + " " + (z0 + 4)
                        + " stellurgy:solarPanel"));
        assertTrue("solar fill failed: " + fill, Reply.of(fill).ok());

        int[][] airPositions = new int[][]{
                {x0, z0},     {x0 + 4, z0},     {x0, z0 + 4},     {x0 + 4, z0 + 4},
                {x0 + 1, z0}, {x0 + 2, z0},     {x0 + 3, z0},
                {x0 + 1, z0 + 4}, {x0 + 2, z0 + 4}, {x0 + 3, z0 + 4},
                {x0, z0 + 1}, {x0, z0 + 2}, {x0, z0 + 3},
                {x0 + 4, z0 + 1}, {x0 + 4, z0 + 2}, {x0 + 4, z0 + 3}
        };
        for (int[] p : airPositions) {
            client().arrange("stellurgytest place 0 " + p[0] + " " + y + " " + p[1] + " minecraft:air");
        }

        String place = join(client().arrange(
                "stellurgytest place 0 " + xC + " " + y + " " + zC
                        + " stellurgy:microwaveReciever"));
        assertTrue("controller place failed: " + place,
                Reply.of(place).bool("placed"));

        MachineInfo info = MachineInfo.of(join(client().read(
                "stellurgytest machine info 0 " + xC + " " + y + " " + zC)));
        assertEquals("expected microwave-receiver tile: " + info,
                "TileMicrowaveReciever", info.tileSimpleName());

        String tick = join(client().act(
                "stellurgytest tile force-tick 0 " + xC + " " + y + " " + zC + " 40"));
        assertTrue("force-tick errored: " + tick, Reply.of(tick).ok());
        assertEquals("must tick all 40 iterations",
                40, extractInt(tick, "ticked"));

        MachineInfo postInfo = MachineInfo.of(join(client().read(
                "stellurgytest machine info 0 " + xC + " " + y + " " + zC)));
        assertEquals("tile must survive tick burst: " + postInfo,
                "TileMicrowaveReciever", postInfo.tileSimpleName());
    }

    // ─────────────────────────────────────────────────────────────────────
    // From BlackHoleGeneratorSmokeTest
    // Position patch: controller at x/z 1800 in the open-air band, no multiblock structure.
    // ─────────────────────────────────────────────────────────────────────

    @Test
    public void controllerWithoutStructureTicksWithoutCrash() throws Exception {
        // The band, not terrain: a controller that is ticked without its structure has no interest
        // in what is under it, and the Y was a hard-coded 64 until 2026-09-14.
        int x = 1800, y = FixtureSite.OPEN_AIR_Y, z = 1800;

        String place = join(client().arrange(
                "stellurgytest place 0 " + x + " " + y + " " + z
                        + " stellurgy:blackholegenerator"));
        assertTrue("controller place failed: " + place,
                Reply.of(place).bool("placed"));

        MachineInfo info = MachineInfo.of(join(client().read(
                "stellurgytest machine info 0 " + x + " " + y + " " + z)));
        assertEquals("expected black-hole-generator tile: " + info,
                "TileBlackHoleGenerator", info.tileSimpleName());

        String tick = join(client().act(
                "stellurgytest tile force-tick 0 " + x + " " + y + " " + z + " 50"));
        assertTrue("force-tick errored: " + tick, Reply.of(tick).ok());
        assertEquals("must tick all 50 iterations",
                50, extractInt(tick, "ticked"));

        MachineInfo postInfo = MachineInfo.of(join(client().read(
                "stellurgytest machine info 0 " + x + " " + y + " " + z)));
        assertEquals("tile must survive tick burst: " + postInfo,
                "TileBlackHoleGenerator", postInfo.tileSimpleName());
    }

    /** Every core processing machine has at least one registered recipe. */
    @Test
    public void recipesSummaryReportsNonZeroCounts() throws Exception {
        String summary = join(client().read("stellurgytest machine recipes-summary"));
        assertTrue("recipes-summary errored: " + summary, !Reply.of(summary).has("error"));
        String[] requiredMachines = {
                "TileCuttingMachine", "TileElectricArcFurnace", "TileLathe",
                "TileRollingMachine", "TileChemicalReactor",
        };
        Reply counts = Reply.of("stellurgytest machine recipes-summary", summary);
        StringBuilder failures = new StringBuilder();
        for (String name : requiredMachines) {
            if (!counts.has(name)) { failures.append(name).append("=NOT_REPORTED;"); continue; }
            if (counts.integer(name) <= 0) failures.append(name).append("=0;");
        }
        assertTrue("machine recipe counts: " + failures + " full=" + summary, failures.length() == 0);
    }

    /**
     * A built, powered, enabled cutting machine turns its first registered recipe's ingredient into
     * that recipe's output in the output hatch.
     */
    @Test
    public void cuttingMachineRunsFirstRegisteredRecipe() throws Exception {
        FixtureSite s = site();
        int cx = s.x, cy = s.y, cz = s.z;
        String fixture = join(client().arrange(
                "stellurgytest fixture machine cutting 0 " + cx + " " + cy + " " + cz));
        assertTrue("fixture machine cutting failed: " + fixture, Reply.of(fixture).ok());

        int[] ipm = Reply.of(fixture).blockPos("inputPos");
        int[] opm = Reply.of(fixture).blockPos("outputPos");
        int[] ppm = Reply.of(fixture).blockPos("powerPos");
        assertTrue("fixture didn't return input/output/power positions: " + fixture,
                ipm != null && opm != null && ppm != null);
        String inPos = ipm[0] + " " + ipm[1] + " " + ipm[2];
        String outPos = opm[0] + " " + opm[1] + " " + opm[2];
        String pwrPos = ppm[0] + " " + ppm[1] + " " + ppm[2];

        String complete = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("multiblock not complete: " + complete, Reply.of(complete).bool("isComplete"));

        String recipe = join(client().read("stellurgytest machine recipe-info TileCuttingMachine 0"));
        assertTrue("recipe-info errored: " + recipe, !Reply.of(recipe).has("error"));
        Reply info = Reply.of("stellurgytest machine recipe-info", recipe);
        String[] ingredients = info.objectArray("ingredients");
        String[] outputs = info.objectArray("outputs");
        assertTrue("recipe-info missing first ingredient: " + recipe, ingredients.length > 0);
        assertTrue("recipe-info missing first output: " + recipe, outputs.length > 0);
        Reply firstIngredient = Reply.of(ingredients[0]);
        String ingredientItem = firstIngredient.text("item");
        int ingredientCount = firstIngredient.integer("count");
        // Meta matters: oredict ingredients like `bouleSilicon` resolve to a libVulpes meta-item at
        // the material-specific meta, and filling without it inserts a variant no recipe matches.
        int ingredientMeta = firstIngredient.integer("meta");
        String expectedOutput = Reply.of(outputs[0]).text("item");

        String hatchFill = join(client().arrange("stellurgytest hatch fill 0 " + inPos + " 0 "
                + ingredientItem + " " + ingredientCount + " " + ingredientMeta));
        assertTrue("hatch fill failed: " + hatchFill, Reply.of(hatchFill).ok());
        String inject = join(client().arrange("stellurgytest energy inject 0 " + pwrPos + " 10000000"));
        assertTrue("power inject failed: " + inject, Reply.of(inject).ok());
        // libVulpes machines default to disabled until a player flips the GUI switch.
        String enable = join(client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine set-enabled failed: " + enable,
                Reply.of(enable).ok() && Reply.of(enable).bool("enabled"));

        // Forced ticks in batches of 100, reading the hatch after each: a default cutting recipe
        // takes ~100 ticks, and twelve batches is the test's own ceiling on how long it will drive.
        String out = "n/a";
        boolean found = false;
        for (int batch = 0; batch < 12; batch++) {
            String tick = join(client().act(
                    "stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " 100"));
            assertTrue("force-tick failed: " + tick, Reply.of(tick).ok());
            out = join(client().read("stellurgytest hatch read 0 " + outPos));
            assertTrue("hatch read errored: " + out, !Reply.of(out).has("error"));
            // A search across batches: a list with no such element is the "not yet" this loop drives
            // past, so absence is the answer and `element`'s refusal would end it on the first pass.
            if (Reply.of("stellurgytest hatch read", out)
                    .holdsElement("slots", "item", String.valueOf(expectedOutput))) {
                found = true;
                break;
            }
        }
        assertTrue("expected output " + expectedOutput + " not in output hatch — recipe didn't complete:"
                + " ingredient=" + ingredientItem + " last response=" + out, found);
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private static String join(List<String> resp) {
        return String.join("\n", resp);
    }

    /** Asserts the probe response contains {@code "ok":true} and returns nothing. */
    private static void ok(List<String> response) {
        String joined = join(response);
        assertTrue("probe call failed: " + joined, Reply.of(joined).ok());
    }

    /** What the Forge energy capability at one block reports — refusing a block that is not there. */
    private EnergyStore energy(int x, int y, int z) throws Exception {
        return EnergyStore.at(cmd -> join(client().read(cmd)), 0, x, y, z);
    }

    private static String matchOrFail(String field, String s) {
        String value = Reply.of(s).text(field);
        return value;
    }

    private static int extractInt(String s, String field) {
        return Reply.of(s).integer(field);
    }

    // ── Survival recipes: the flight computer and the tier-one actuators ─────────

    /**
     * The advanced flight computer is craftable: a registered shaped recipe produces
     * `stellurgy:advancedflightcomputer` with a positive output count, and every name that recipe
     * keys on — its two ore names and its three exact items — resolves, so the compute member a
     * jumping ship's navigation computer links to aboard the same hull is survivable-obtainable
     * and never creative-only.
     *
     * <p>Contract: fails if the recipe sheet stops registering (a folder the loader never scans, a
     * respelled result or a broken key registers nothing and changes no census row) or if one of
     * its ore-dict ingredients loses its provider, which registers fine and matches nothing. Every
     * read is a registry census taken after a real boot; the whole verdict is one pass with no
     * waits.</p>
     */
    @Pins("INV-HYP-10")
    @RedWitness(member = "assets/stellurgy/recipes/advancedflightcomputer.json#result",
            at = "\"item\": \"stellurgy:advancedflightcomputer\",",
            replacedBy = "\"item\": \"stellurgy:memorycrystal\",",
            fails = "the advanced flight computer is not craftable from a registered recipe",
            on = "2026-12-23")
    @Test
    public void advancedFlightComputerIsCraftableFromRegisteredRecipe() throws Exception {
        Reply census = read("stellurgytest registry recipes stellurgy:advancedflightcomputer 0");
        assertTrue("the advanced flight computer is not craftable from a registered recipe — the"
                + " census probe errored: " + census, census.ok());
        assertTrue("the advanced flight computer is not craftable from a registered recipe — "
                        + census.integerOr("recipes", -1) + " recipe(s) registered, at least one"
                        + " shaped with a positive output expected: " + census,
                census.integerOr("recipes", -1) >= 1 && census.integerOr("shapedRecipes", -1) >= 1
                        && census.integerOr("outputCount", -1) >= 1);
        Reply lookup = read("stellurgytest registry lookup stellurgy:advancedflightcomputer");
        assertTrue("the advanced flight computer is not craftable from a registered recipe — the"
                + " lookup probe errored: " + lookup, lookup.ok());
        assertTrue("the advanced flight computer is not craftable from a registered recipe — the"
                + " item itself is not registered: " + lookup, lookup.bool("itemRegistered"));
        assertTrue("the advanced flight computer is not craftable from a registered recipe — no"
                + " registered recipe resolves to it: " + lookup, lookup.bool("craftable"));
        for (String ore : new String[]{"plateTitaniumAluminide", "dustRedstone"}) {
            Reply members = read("stellurgytest registry ore " + ore);
            assertTrue("the advanced flight computer is not craftable from a registered recipe — its"
                    + " ingredient ore " + ore + " has no member, so the sheet can never match: "
                    + members, members.ok() && members.integerOr("members", -1) >= 1);
        }
        for (String item : new String[]{"stellurgy:ic", "stellurgy:memorycrystal",
                "libvulpes:structuremachine"}) {
            Reply key = read("stellurgytest registry lookup " + item);
            assertTrue("the advanced flight computer is not craftable from a registered recipe — its"
                    + " exact-item ingredient " + item + " is not registered: " + key,
                    key.ok() && key.bool("itemRegistered"));
        }
    }

    /**
     * The tier-one flight actuators are craftable: the omni thruster and the reaction wheel each
     * have a registered crafting recipe with a positive output count, and every name their sheets
     * key on resolves, so a tier-one ship's drive hardware is survivable-obtainable and never
     * creative-only.
     *
     * <p>Contract: fails if either sheet stops registering or if one of its ore-dict ingredients
     * loses its provider. Registry census reads after a real boot, one pass, no waits.</p>
     */
    @Pins("INV-SFM-22")
    @RedWitness(verdict = "the omni thruster is not craftable from a registered recipe",
            member = "assets/stellurgy/recipes/omnithruster.json#result",
            at = "\"item\": \"stellurgy:omnithruster\",",
            replacedBy = "\"item\": \"stellurgy:memorycrystal\",",
            fails = "the tier-one flight actuators are not craftable from registered recipes",
            on = "2026-12-23")
    @RedWitness(verdict = "the reaction wheel is not craftable from a registered recipe",
            member = "assets/stellurgy/recipes/reactionwheel.json#result",
            at = "\"item\": \"stellurgy:reactionwheel\",",
            replacedBy = "\"item\": \"stellurgy:memorycrystal\",",
            fails = "the tier-one flight actuators are not craftable from registered recipes",
            on = "2026-12-23")
    @Test
    public void tierOneFlightActuatorsAreCraftableFromRegisteredRecipes() throws Exception {
        for (String actuator : new String[]{"stellurgy:omnithruster", "stellurgy:reactionwheel"}) {
            Reply census = read("stellurgytest registry recipes " + actuator + " 0");
            assertTrue("the tier-one flight actuators are not craftable from registered recipes — the"
                    + " " + actuator + " census probe errored: " + census, census.ok());
            assertTrue("the tier-one flight actuators are not craftable from registered recipes — the"
                            + " " + actuator + " has " + census.integerOr("recipes", -1)
                            + " recipe(s), at least one shaped with a positive output expected: "
                            + census,
                    census.integerOr("recipes", -1) >= 1 && census.integerOr("shapedRecipes", -1) >= 1
                            && census.integerOr("outputCount", -1) >= 1);
            Reply lookup = read("stellurgytest registry lookup " + actuator);
            assertTrue("the tier-one flight actuators are not craftable from registered recipes — the"
                    + " " + actuator + " lookup probe errored: " + lookup, lookup.ok());
            assertTrue("the tier-one flight actuators are not craftable from registered recipes — the"
                    + " " + actuator + " is not craftable: " + lookup, lookup.bool("craftable"));
        }
        for (String ore : new String[]{"plateSteel", "plateAluminum", "stickSteel", "coilCopper"}) {
            Reply members = read("stellurgytest registry ore " + ore);
            assertTrue("the tier-one flight actuators are not craftable from registered recipes — the"
                    + " ingredient ore " + ore + " has no member, so a sheet keying on it can never"
                    + " match: " + members, members.ok() && members.integerOr("members", -1) >= 1);
        }
        for (String item : new String[]{"libvulpes:motor", "libvulpes:structuremachine"}) {
            Reply key = read("stellurgytest registry lookup " + item);
            assertTrue("the tier-one flight actuators are not craftable from registered recipes — the"
                    + " exact-item ingredient " + item + " is not registered: " + key,
                    key.ok() && key.bool("itemRegistered"));
        }
    }
}
