package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.DimInfo;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;

/**
 * terraformer powered cycle on a Stellurgy-native planet.
 *
 * <p>Pins the <b>native-dim branch</b> of {@code TileAtmosphereTerraformer
 * .processComplete()}'s gate:</p>
 *
 * <pre>{@code
 *     (WorldProviderPlanet && isNativeDimension) || allowTerraformNonStellurgy
 * }</pre>
 *
 * <p>Generates a fresh Stellurgy planet via {@code /ar planet generate}, builds
 * the 17×17 multiblock there, drives the libVulpes machine cycle with
 * fuel + power, and asserts the dim's {@code currentAtmosphere} moves.
 * The {@code allowTerraformNonStellurgy} branch is pinned separately by
 * {@code TerraformerPoweredCycleOnOverworldTest} (Phase 1b).</p>
 *
 * <p>Counter-tests pin the no-fuel and no-power branches: each must
 * leave atmosphere density unchanged so the contract reads "all three
 * preconditions necessary, not just one or two".</p>
 *
 * <p>The fresh planet is generated per-method (not class-scope) because
 * the powered-cycle mutates dim-global atmosphere state — sharing it
 * across methods would leak the increase-mode mutation into the no-fuel
 * baseline read.</p>
 */
public class TerraformerPoweredCycleOnStellurgyPlanetTest extends AbstractSharedServerTest {

    /** The terraformer's own ceiling, in atmosphere-density units: the planet must start below it
     *  or the cycle has nothing to do. */
    private static final int TERRAFORMER_CEILING = 1600;

    private static final String CURRENT_ATMOS = "currentAtmosphere";
    private static final String POWER_POS = "powerPos";
    private static final String LIQUID_INPUT_POS = "liquidInputPos";
    /** All four 'L' hatches of the terraformer structure, as {@code [[x,y,z], …]}. */
    private static final String LIQUID_INPUT_POSITIONS = "liquidInputPositions";

    /** Each method picks distinct controller coords so per-method planets
     *  don't collide if a future refactor moves to class-scope. */
    private static final int CY = FixtureSite.OPEN_AIR_Y;
    private static final int CX_POSITIVE = 200;
    private static final int CX_NO_FUEL  = 400;
    private static final int CX_NO_POWER = 600;
    private static final int CZ = 200;

    /** How many of the four boundary regions run the increase direction: the two at or just under
     * the density ceiling, before the two decrease regions. Count in regions. Source: the region
     * tables of the stepping scenario (startingDensity/expectedDensity below). */
    private static final int INCREASE_REGIONS = 2;

    /** What the terraformer-mode read's selected field returns for each direction: the machine's own
     * mode encoding. Count in mode indices. Source: CelestialVerbs's terraformer-mode verb, which
     * writes 0 for increase and 1 for decrease into the tile's saved state. */
    private static final int TERRAFORMER_MODE_INCREASE = 0;
    private static final int TERRAFORMER_MODE_DECREASE = 1;

    /**
     * How many derived bodies the arrangement may draw before concluding the star yields no world
     * with a surface. The TEST's own bound: the derivation states a gas giant as one (it has no world
     * to load), so the draw that lands on one is passed over, and a star that derives this many giants
     * in a row is an arrangement failure worth reporting rather than a reason to keep drawing.
     */
    private static final int MAX_BODIES_DRAWN = 8;

    /** Per-method dim id, allocated in @Before and torn down in @After. */
    private int newDim = -1;
    /** Every body this method's arrangement generated, the surfaceless ones it passed over included. */
    private final Set<Integer> generated = new HashSet<>();

    @Before
    public void generatePlanet() throws Exception {
        // The world is DERIVED, not rolled: /ar planet generate lost its three randomness arguments
        // with the legacy generator behind them, so the same command on the same seed mints the same
        // sequence of bodies — and some of them are gas giants, which have no world to build on.
        String lastLoad = "";
        for (int drawn = 0; drawn < MAX_BODIES_DRAWN && newDim == -1; drawn++) {
            Set<Integer> before = stellurgyDims();
            arrange("ar planet generate 0 Phase1aTerraformer" + drawn);
            Set<Integer> diff = stellurgyDims();
            diff.removeAll(before);
            assertEquals("planet generate must add exactly one dim — diff=" + diff,
                    1, diff.size());
            int dim = diff.iterator().next();
            generated.add(dim);

            // Force-load the new dim so subsequent block/fluid/energy probes can find a live
            // WorldServer for it. A body that cannot load has no surface; draw the next one.
            lastLoad = arrange("stellurgytest dim load " + dim).raw();
            if (Reply.of(lastLoad).bool("loaded")) {
                newDim = dim;
            }
        }
        assertTrue("no generated body within " + MAX_BODIES_DRAWN + " draws had a world to load — "
                + lastLoad, newDim != -1);
    }

    @After
    public void cleanupPlanet() throws Exception {
        for (int dim : generated) {
            try {
                arrange("ar planet delete " + dim);
            } catch (Exception ignored) {
                // Best-effort cleanup; harness teardown will reclaim anyway.
            }
        }
        generated.clear();
        newDim = -1;
    }

    /** Powered + fueled + enabled multiblock on a native planet must
     *  mutate atmosphere density at least once over a long force-tick
     *  burst. Direction (increase vs decrease) is the default the GUI
     *  ships with — {@code buttonIncrease} defaults to true per
     *  {@code TileAtmosphereTerraformer.<init>}.
     *
     *  <p>A single density step requires {@code completionTime = 18000 ×
     *  terraformSpeed} (default 18000) onRunningPoweredTick() calls, each
     *  consuming {@code terraformliquidRate = 40} mB of both N2 and O2.
     *  The test runs in a fill&rarr;tick refill loop because no fluid hatch
     *  can hold the full 18000×40 = 720000 mB single-step requirement.</p>
     * Pins INV-MBM-06 (on a native planet the density moves with power and fuel and does not without either).
     */
    @Pins("INV-MBM-06")
    @RedWitness(member = "TileAtmosphereTerraformer#processComplete", at = "properties.addToAtmosphere(new AirState(STEP_PER_GAS, STEP_PER_GAS, 0L));",
            replacedBy = "",
            fails = "powered + fueled terraformer did not move density", on = "2026-10-19")
    @Test
    public void nativePlanetTerraformerWithFuelAndPowerStepsDensity() throws Exception {
        assertDimIsNativeStellurgyPlanet();

        String fixture = buildAndCompleteFixture(CX_POSITIVE);
        // 18000 ticks × 1000 powerPerTick = 18 M energy. Inject 30 M for
        // headroom; libVulpes power hatches accept large bursts.
        injectPower(fixture, 30_000_000);
        enableMachine(CX_POSITIVE);

        // DIAGNOSTIC — dump the controller's internal aggregator state so
        // a failure points directly at integration (P/L hatches not added)
        // vs cycle (currentTime not incrementing).
        String preState = read("stellurgytest machine controller-state "
                + newDim + " " + CX_POSITIVE + " " + CY + " " + CZ).raw();
        assertTrue("controller-state probe missing batteries readout — " + preState,
                Reply.of(preState).bool("batteriesPresent"));

        // ARRANGE the starting density instead of taking whatever the world hands over. The
        // terraformer only steps UP while density is below its ceiling of 1600, and a planet's
        // pressure is now DERIVED from its own physics — so a fixture that inherits it can be handed
        // a world already AT the ceiling and then measures nothing. (It was: this leg failed with
        // before=1600 after=1600 while its two siblings passed, which is what a fixture at the
        // ceiling looks like, not a terraformer that does not work.) The subject is whether a
        // powered, fuelled terraformer MOVES the density; where it starts is arrangement.
        arrange("ar planet set " + newDim + " atmosphereDensity 100").raw();
        int densityBefore = readDensity();
        assertTrue("arrangement: the planet must start below the terraformer's ceiling, got "
                + densityBefore, densityBefore < TERRAFORMER_CEILING);
        // Refill loop: terraformer needs BOTH N2 and O2 each tick.
        // TileFluidHatch holds one fluid per tank — so split: hatch 0+1
        // are N2 sources, hatch 2+3 are O2 sources. The controller's
        // drain loop iterates fluidInPorts; it picks up N2 from the
        // first two and O2 from the last two.
        // Budget: 60 iterations × 400 ticks = 24000 ticks -> at least
        // one density step (every 18000 ticks).
        for (int i = 0; i < 60; i++) {
            injectFluidAt(fixture, 0, "nitrogen", 16000);
            injectFluidAt(fixture, 1, "nitrogen", 16000);
            injectFluidAt(fixture, 2, "oxygen", 16000);
            injectFluidAt(fixture, 3, "oxygen", 16000);
            forceTick(CX_POSITIVE, 400);
        }
        int densityAfter = readDensity();

        String postState = read("stellurgytest machine controller-state "
                + newDim + " " + CX_POSITIVE + " " + CY + " " + CZ).raw();
        assertNotEquals("powered + fueled terraformer did not move density"
                        + " (before=" + densityBefore + " after=" + densityAfter + ")"
                        + "; preState=" + preState
                        + "; postState=" + postState,
                densityBefore, densityAfter);
    }

    /** Counter-test: fuel hatch empty &rarr; setOOF(true) &rarr; no power consumed,
     *  no progress, no density mutation. Pins the fuel-required branch.
     * Pins INV-MBM-06 (on a native planet the density moves with power and fuel and does not without either).
     */
    @Pins("INV-MBM-06")
    @Test
    public void nativePlanetTerraformerWithoutFuelDoesNotStep() throws Exception {
        assertDimIsNativeStellurgyPlanet();
        String fixture = buildAndCompleteFixture(CX_NO_FUEL);
        injectPower(fixture, 30_000_000);
        // Deliberately skip fluid injection.
        enableMachine(CX_NO_FUEL);

        int densityBefore = readDensity();
        // Same tick budget as the positive test — proves OOF gate holds
        // for the full window during which the positive test mutates.
        forceTick(CX_NO_FUEL, 24000);
        int densityAfter = readDensity();

        assertEquals("fuel-less terraformer moved density anyway"
                        + " (before=" + densityBefore + " after=" + densityAfter + ")",
                densityBefore, densityAfter);
    }

    /** Counter-test: controller's battery aggregator cleared
     *  ({@code MultiBattery.clear()}) so {@code hasEnergy(powerPerTick)}
     *  reads 0 &rarr;  libVulpes' update() skips onRunningPoweredTick &rarr;
     *  currentTime never increments &rarr; processComplete never fires &rarr;
     *  density unchanged. Pins the power-required branch.
     *
     *  <p><b>Why clear-batteries instead of skip-inject</b>: the default
     *  'P'-mapping fixture places creative input plugs whose
     *  {@code TileCreativePowerInput.getUniversalEnergyStored()} returns
     *  {@code Integer.MAX_VALUE >> 4} unconditionally. Skipping
     *  {@code energy inject} still leaves the controller with effectively
     *  infinite aggregated power, so this counter-test wouldn't actually
     *  exercise the no-power branch without the explicit clear.</p>
     * Pins INV-MBM-06 (on a native planet the density moves with power and fuel and does not without either).
     */
    @Pins("INV-MBM-06")
    @Test
    public void nativePlanetTerraformerWithoutPowerDoesNotStep() throws Exception {
        assertDimIsNativeStellurgyPlanet();
        String fixture = buildAndCompleteFixture(CX_NO_POWER);
        enableMachine(CX_NO_POWER);
        // Wipe the aggregator AFTER integrateTile populated it, so the
        // controller observes an empty battery list each tick.
        String drain = arrange("stellurgytest machine clear-batteries " + newDim
                + " " + CX_NO_POWER + " " + CY + " " + CZ).raw();
        assertTrue("clear-batteries probe failed: " + drain,
                Reply.of(drain).bool("cleared"));

        // Top up fluid each iteration so OOF can't be the cause of any
        // non-progression observed below — power-absence must be the
        // sole reason.
        int densityBefore = readDensity();
        for (int i = 0; i < 60; i++) {
            injectFluidAt(fixture, 0, "nitrogen", 16000);
            injectFluidAt(fixture, 1, "nitrogen", 16000);
            injectFluidAt(fixture, 2, "oxygen", 16000);
            injectFluidAt(fixture, 3, "oxygen", 16000);
            forceTick(CX_NO_POWER, 400);
        }
        int densityAfter = readDensity();

        assertEquals("battery-drained terraformer moved density anyway"
                        + " (before=" + densityBefore + " after=" + densityAfter + ")",
                densityBefore, densityAfter);
    }

    /**
     * How long the window is that the cycle is watched over, in machine ticks. Any positive count
     * would do — the claim is that the cycle moves at all — and this one is short of the cycle's own
     * {@code completionTime} (18000 at the shipped {@code terraformSpeed}), so no step completes
     * and resets the count inside it.
     */
    private static final int FLUIDLESS_WINDOW_TICKS = 100;

    /**
     * With {@code terraformRequiresFluid} off, a powered terraformer with no gas in its hatches still
     * runs its cycle: the setting skips the gas requirement, not the work.
     *
     * <p>Contract: fails if {@code TileAtmosphereTerraformer#onRunningPoweredTick} stops deciding
     * that a terraformer not required to draw gas goes on counting its cycle, and returns before the
     * count instead. Read off the controller's own {@code currentTime} and {@code outOfFluid}
     * ({@code machine controller-state}) before and after a window of ticks. Silent about the power
     * it pays: the fixture's creative plugs report the same store whatever is drawn.</p>
     */
    @Pins("INV-MBM-25")
    @RedWitness(member = "TileAtmosphereTerraformer#onRunningPoweredTick",
            at = "&& StellurgyConfiguration.getCurrentConfig().terraformRequiresFluid) {",
            replacedBy = ") { if (!StellurgyConfiguration.getCurrentConfig().terraformRequiresFluid) return;",
            fails = "with fluids not required a powered terraformer with empty hatches must still count its cycle",
            on = "2026-10-07")
    @Test
    public void withFluidsNotRequiredAnUnfuelledTerraformerStillRunsItsCycle() throws Exception {
        FixtureSite site = plot().inDimension(newDim).site();
        site.requireClear(c -> arrange(c).raw(), 8, 12, "the terraformer's volume");
        int cx = site.x + 2;
        int cy = site.y + 5;
        int cz = site.z + 2;
        String controller = newDim + " " + cx + " " + cy + " " + cz;
        Reply fixture = arrange("stellurgytest fixture multiblock terraformer " + controller);
        requireArranged("the terraformer fixture must build whole: " + fixture,
                fixture.ok() && fixture.integer("unresolved") == 0);
        Reply formed = act("stellurgytest machine try-complete " + controller);
        requireArranged("the terraformer must form: " + formed, formed.bool("isComplete"));

        String found = read("stellurgytest config get terraformRequiresFluid").text("value");
        try {
            Reply off = arrange("stellurgytest config set terraformRequiresFluid false");
            requireArranged("the setting must go off: " + off, off.ok());
            Reply enabled = arrange("stellurgytest machine set-enabled " + controller + " true");
            requireArranged("the terraformer must switch on: " + enabled, enabled.bool("enabled"));

            Reply before = read("stellurgytest machine controller-state " + controller);
            Reply tick = act("stellurgytest tile force-tick " + controller + " " + FLUIDLESS_WINDOW_TICKS);
            requireArranged("the window must run: " + tick, tick.ok());
            Reply after = read("stellurgytest machine controller-state " + controller);

            int countedBefore = before.integer("currentTime");
            int countedAfter = after.integer("currentTime");
            assertTrue("with fluids not required a powered terraformer with empty hatches must still"
                            + " count its cycle and not stand out of fluid — currentTime " + countedBefore
                            + " -> " + countedAfter + " over " + FLUIDLESS_WINDOW_TICKS + " ticks, after: "
                            + after,
                    countedAfter > countedBefore && !after.bool("outOfFluid"));
        } finally {
            arrange("stellurgytest config set terraformRequiresFluid " + found).requireOk();
        }
    }

    // ─── helpers ───────────────────────────────────────────────────────

    @Pins("INV-MBM-07")
    @RedWitness(member = "TileAtmosphereTerraformer#processComplete",
            at = "if (buttonIncrease.getState() && properties.getAtmosphereDensity() < 1600)",
            replacedBy = "if (buttonIncrease.getState())",
            fails = "a completed cycle must respect the density bound", on = "2026-11-27")
    @RedWitness(member = "TileAtmosphereTerraformer#processComplete",
            at = "properties.setAtmosphereDensity(properties.getAtmosphereDensity() - 1);",
            replacedBy = "properties.setAtmosphereDensity(properties.getAtmosphereDensity() + 1);",
            fails = "a completed cycle must respect the density bound", on = "2026-11-27")
    @RedWitness(member = "TileAtmosphereTerraformer#processComplete",
            at = "if (buttonIncrease.getState() && properties.getAtmosphereDensity() >= 1600) { this.setMachineEnabled(false);",
            replacedBy = "if (buttonIncrease.getState() && properties.getAtmosphereDensity() >= 1600) {",
            fails = "reaching the density bound must disable the machine", on = "2026-11-27")
    @RedWitness(member = "TileAtmosphereTerraformer#processComplete",
            at = "if (buttonDecrease.getState() && properties.getAtmosphereDensity() <= 0) { this.setMachineEnabled(false);",
            replacedBy = "if (buttonDecrease.getState() && properties.getAtmosphereDensity() <= 0) {",
            fails = "reaching the density bound must disable the machine", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.Wait(
            shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.STIMULUS,
            at = "for (int region = 0; region < startingDensity.length; region++)",
            why = "Each region runs a new machine cycle with its own direction and starting density; the iterations supply distinct stimuli.")
    @Test
    public void completedCyclesRespectBothDensityBoundsAndDisableOnArrival() throws Exception {
        assertDimIsNativeStellurgyPlanet();
        String oldSpeed = read("stellurgytest config get terraformSpeed").text("value");
        String oldFluid = read("stellurgytest config get terraformRequiresFluid").text("value");
        String oldEnabled = read("stellurgytest config get enableTerraforming").text("value");
        java.util.List<String> held = new java.util.ArrayList<>();
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                command -> read(command).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceWorld(
                        client(), newDim, ticks), evictionReports());
        int[] startingDensity = {1599, 1600, 1, 0};
        int[] expectedDensity = {1600, 1600, 0, 0};
        try {
            arrange("stellurgytest config set terraformSpeed 0.001").requireOk();
            arrange("stellurgytest config set terraformRequiresFluid false").requireOk();
            arrange("stellurgytest config set enableTerraforming true").requireOk();
            for (int region = 0; region < startingDensity.length; region++) {
                int x = 960 + region * 48;
                for (int chunkX = (x - 17) >> 4; chunkX <= (x + 17) >> 4; chunkX++) {
                    for (int chunkZ = (CZ - 17) >> 4; chunkZ <= (CZ + 17) >> 4; chunkZ++) {
                        String chunk = newDim + " " + chunkX + " " + chunkZ;
                        if (!held.contains(chunk)) {
                            arrange("stellurgytest chunk forceload " + chunk).requireOk();
                            held.add(chunk);
                        }
                    }
                }
                // Thicken before the zero-density region destroys the last gas in this owned world.
                arrange("ar planet set " + newDim + " atmosphereDensity " + startingDensity[region]);
                requireArranged("the owned planet must start at the requested boundary input",
                        readDensity() == startingDensity[region]);
                String fixture = buildAndCompleteFixture(x);
                injectPower(fixture, 1000000);
                String controller = newDim + " " + x + " " + CY + " " + CZ;
                Reply mode = arrange("stellurgytest machine terraformer-mode " + controller
                        + (region < INCREASE_REGIONS ? " increase" : " decrease"));
                mode.requireOk();
                requireArranged("the fixture must use the requested direction", mode.integer("selected") == (region < INCREASE_REGIONS ? TERRAFORMER_MODE_INCREASE : TERRAFORMER_MODE_DECREASE));
                long mark = events.mark();
                enableMachine(x);
                Reply completed = Reply.of(events.awaitRecordWithFields(mark, "terraformer_cycle_completed",
                        "this terraformer must finish its natural powered cycle", 200,
                        "dim", Integer.toString(newDim), "x", Integer.toString(x), "y", Integer.toString(CY), "z", Integer.toString(CZ)));
                requireArranged("the completed cycle must have the arranged density input",
                        completed.integer("before") == startingDensity[region]);
                assertEquals("a completed cycle must respect the density bound: " + completed,
                        expectedDensity[region], completed.integer("after"));
                if (region == 0 || region == 2) {
                    assertFalse("reaching the density bound must disable the machine: " + completed,
                            completed.bool("enabled"));
                }
                arrange("stellurgytest machine set-enabled " + controller + " false").requireOk();
            }
        } finally {
            arrange("stellurgytest config set terraformSpeed " + oldSpeed).requireOk();
            arrange("stellurgytest config set terraformRequiresFluid " + oldFluid).requireOk();
            arrange("stellurgytest config set enableTerraforming " + oldEnabled).requireOk();
            for (String chunk : held) arrange("stellurgytest chunk release " + chunk).requireOk();
        }
    }

    private String buildAndCompleteFixture(int cx) throws Exception {
        String fixture = arrange("stellurgytest fixture multiblock terraformer "
                + newDim + " " + cx + " " + CY + " " + CZ).raw();
        assertTrue("terraformer fixture build failed: " + fixture,
                Reply.of(fixture).ok() && (Reply.of(fixture).integer("unresolved") == 0));
        String tryComplete = act("stellurgytest machine try-complete "
                + newDim + " " + cx + " " + CY + " " + CZ).raw();
        assertTrue("terraformer structure failed to complete: " + tryComplete,
                Reply.of(tryComplete).bool("isComplete"));
        return fixture;
    }

    private void injectPower(String fixture, int amount) throws Exception {
        int[] m = Reply.of(fixture).blockPos(POWER_POS);
        assertTrue("no powerPos in fixture response: " + fixture, m != null);
        int px = m[0];
        int py = m[1];
        int pz = m[2];
        String resp = arrange("stellurgytest energy inject "
                + newDim + " " + px + " " + py + " " + pz + " " + amount).raw();
        assertTrue("energy inject failed: " + resp, Reply.of(resp).ok());
    }

    /** Precondition guard: a freshly-generated Stellurgy planet must report as
     *  a native Stellurgy dim (controller's {@code processComplete()} gate
     *  requires this). If this assert fires, the planet-generate or
     *  dim-load handshake has regressed and the powered-cycle assertions
     *  below would fail for an irrelevant reason. */
    private void assertDimIsNativeStellurgyPlanet() throws Exception {
        DimInfo info = DimInfo.forDim(c -> read(c).raw(), newDim);
        assertTrue("dim info missing isStellurgyPlanet:true — " + info.raw(), info.stellurgyPlanet);
        // The terraformer gate also needs WorldProviderPlanet, asked of the field that names the
        // provider: the `contains` this replaces would have been answered by the save folder or by
        // the chunk generator's own class name.
        assertTrue("dim provider is not WorldProviderPlanet — " + info.raw(),
                info.providerClass().endsWith("WorldProviderPlanet"));
    }

    /** Injects {@code amount} mB of {@code fluidName} into the
     *  {@code hatchIndex}-th 'L' hatch returned by the fixture probe.
     *  {@code TileFluidHatch} holds one fluid type at a time, so the
     *  terraformer's onRunningPoweredTick (which demands BOTH N2 and O2)
     *  needs N2 in some hatches and O2 in others — see
     *  {@link #nativePlanetTerraformerWithFuelAndPowerStepsDensity}'s
     *  per-hatch loop. */
    private void injectFluidAt(String fixture, int hatchIndex, String fluidName,
                               int amount) throws Exception {
        int[] pos = nthLiquidInputPos(fixture, hatchIndex);
        String resp = arrange("stellurgytest fluid inject "
                + newDim + " " + pos[0] + " " + pos[1] + " " + pos[2]
                + " " + fluidName + " " + amount).raw();
        assertTrue(fluidName + " inject failed at hatch " + hatchIndex + ": " + resp,
                Reply.of(resp).ok());
    }

    /** Scans the fixture response's {@code liquidInputPositions} array
     *  for the n-th triple. */
    private static int[] nthLiquidInputPos(String fixture, int n) {
        // Asked for by NAME, which is also what keeps it clear of the back-compat single
        // `liquidInputPos` and of every other position list in the same reply — the slice-then-scan
        // this replaces had to know where the section started to get that right.
        int[][] hatches = Reply.of("stellurgytest fixture machine", fixture)
                .blockPosArray(LIQUID_INPUT_POSITIONS);
        assertTrue("liquidInputPositions has fewer than " + (n + 1) + " hatches: " + fixture,
                n < hatches.length);
        return hatches[n];
    }

    private void enableMachine(int cx) throws Exception {
        String resp = arrange("stellurgytest machine set-enabled "
                + newDim + " " + cx + " " + CY + " " + CZ + " true").raw();
        assertTrue("machine set-enabled failed: " + resp, Reply.of(resp).bool("enabled"));
    }

    private void forceTick(int cx, int ticks) throws Exception {
        String resp = act("stellurgytest tile force-tick "
                + newDim + " " + cx + " " + CY + " " + CZ + " " + ticks).raw();
        assertTrue("force-tick errored: " + resp, Reply.of(resp).ok());
    }

    private int readDensity() throws Exception {
        String info = read("stellurgytest terraforming info " + newDim).raw();
        Reply mReply = Reply.of(info);
        assertTrue("no currentAtmosphere in terraforming info: " + info, mReply.has(CURRENT_ATMOS));
        return Integer.parseInt(mReply.text(CURRENT_ATMOS));
    }

    /**
     * The Stellurgy dimensions registered right now, asked of the probe rather than scraped out of
     * {@code ar planet list}. Nothing here claims anything about that command's output; both read
     * {@code DimensionManager.getInstance().getRegisteredDimensions()}.
     */
    /**
     * A planet's air may change while nobody is on it, and the terraforming its world had done under
     * the old climate is retired when the world is next worked — the same as when the air changes with
     * the world loaded. The change itself is taken and reported as taken.
     *
     * <p>The decision is {@code DimensionProperties#load_terraforming_helper} comparing the climate count
     * its world's record was made under with the planet's own, which {@code atmosphereChanged} advances.
     * Arranged: this class's freshly generated planet, one chunk recorded as terraformed
     * ({@code terraforming mark}), the world saved and unloaded ({@code space unload}). The helper is
     * loaded the way a terraforming terminal or drill loads it ({@code terraforming load-helper}). First a
     * reload with the air untouched — the progress must stand, or "retired" below proves nothing — then
     * the air changed while unloaded, and a reload.</p>
     *
     * <p>What it does not see: the terminal and drill that load the helper in play, and a terraforming
     * cycle run afterwards.</p>
     */
    @RedWitness(verdict = "the terraforming done under the old air must be retired on the next load",
            member = "DimensionProperties#load_terraforming_helper",
            at = "if (reset || record.climate() != passport.climateChanges)", replacedBy = "if (reset)",
            fails = "the terraforming done under the old air must be retired on the next load", on = "2026-10-07")
    @RedWitness(verdict = "a reload with the air untouched must keep the terraforming done",
            member = "DimensionProperties#load_terraforming_helper",
            at = "if (reset || record.climate() != passport.climateChanges)",
            replacedBy = "if (reset || record.climate() != passport.climateChanges + 1)",
            fails = "a reload with the air untouched must keep the terraforming done", on = "2026-10-07")
    @RedWitness(verdict = "a change to the air of a planet nobody is on must be taken",
            member = "DimensionProperties#atmosphereChanged",
            at = "if (hasSurface() && net.minecraftforge.common.DimensionManager.getWorld(getId()) != null)",
            replacedBy = "if (hasSurface())",
            fails = "a change to the air of a planet nobody is on must be taken", on = "2026-10-07")
    @Pins("MECH-DIM-10")
    @Test
    public void airChangedWhileThePlanetIsUnloadedRetiresItsTerraformingOnTheNextLoad() throws Exception {
        int dim = newDim;
        Reply marked = arrange("stellurgytest terraforming mark " + dim + " 0 0");
        requireArranged("one chunk must stand terraformed: " + marked,
                marked.integer("chunksFullyTerraformed") == 1);

        reload(dim);
        assertEquals("a reload with the air untouched must keep the terraforming done",
                1, terraformedChunks(dim));

        arrange("stellurgytest space unload " + dim);
        Reply unloaded = read("stellurgytest terraforming info " + dim);
        requireArranged("the planet's world must be unloaded before its air changes: " + unloaded,
                !unloaded.bool("worldLoaded"));
        Reply changed = arrange("stellurgytest planet add-gas " + dim + " oxygen 1000000000");
        assertTrue("a change to the air of a planet nobody is on must be taken: " + changed, changed.ok());

        reload(dim);
        assertEquals("the terraforming done under the old air must be retired on the next load",
                0, terraformedChunks(dim));
    }

    /** Save and unload {@code dim}'s world, load it again, and load its terraforming helper. */
    private void reload(int dim) throws Exception {
        arrange("stellurgytest space unload " + dim);
        Reply loaded = arrange("stellurgytest dim load " + dim);
        requireArranged("the planet's world must load again: " + loaded, loaded.bool("loaded"));
        act("stellurgytest terraforming load-helper " + dim).requireOk();
    }

    private int terraformedChunks(int dim) throws Exception {
        Reply info = read("stellurgytest terraforming info " + dim);
        requireArranged("the planet's world must be loaded to read its record: " + info, info.bool("worldLoaded"));
        return info.integer("chunksFullyTerraformed");
    }

    private static void requireArranged(String message, boolean holds) {
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(message, holds);
    }

    private Set<Integer> stellurgyDims() throws Exception {
        Set<Integer> ids = new HashSet<>();
        for (int dim : Reply.of("stellurgytest dim list", read("stellurgytest dim list").raw()).intArray("stellurgyDimensions")) {
            ids.add(dim);
        }
        return ids;
    }
}
