package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * terraformer powered cycle on overworld with
 * {@code allowTerraformNonStellurgy=true} config flip.
 *
 * <p>Pins the <b>{@code allowTerraformNonStellurgy} branch</b> of
 * {@code TileAtmosphereTerraformer.processComplete()}'s gate:</p>
 *
 * <pre>{@code
 *     (WorldProviderPlanet && isNativeDimension) || allowTerraformNonStellurgy
 * }</pre>
 *
 * <p>Players running modpacks with {@code allowTerraformingNonStellurgyWorlds=true}
 * expect the terraformer to work on the overworld and any other non-Stellurgy
 * dim. Phase 1a pinned the native-planet branch (the default config);
 * this phase pins the explicitly-enabled override.</p>
 *
 * <p><b>State restoration</b>: each test snapshots {@code allowTerraformNonStellurgy}
 * and the overworld's current atmosphere density in {@code @Before}, then
 * restores both in {@code @After} — the shared harness is one JVM across
 * all methods of this class, so leaked config or density would corrupt
 * subsequent methods.</p>
 */
public class TerraformerPoweredCycleOnOverworldTest extends AbstractSharedServerTest {

    private static final int DIM = 0;
    private static final int CY = FixtureSite.OPEN_AIR_Y;
    private static final int CZ = 4000;
    private static final int CX_POSITIVE = 4000;
    private static final int CX_NEGATIVE = 4200;

    private static final String CONFIG_VALUE = "value";
    private static final String CURRENT_ATMOS = "currentAtmosphere";
    private static final String POWER_POS = "powerPos";
    /** All four 'L' hatches of the terraformer structure, as {@code [[x,y,z], …]}. */
    private static final String LIQUID_INPUT_POSITIONS = "liquidInputPositions";

    private boolean originalAllowNonStellurgy;
    private int originalDensity;

    @Before
    public void snapshotConfigAndDensity() throws Exception {
        originalAllowNonStellurgy = readBoolConfig("allowTerraformNonStellurgy");
        originalDensity = readDensity();
    }

    @After
    public void restoreConfigAndDensity() throws Exception {
        // Restore in BOTH cases — even if the config was never flipped this
        // method completes the round-trip cleanly.
        arrange("stellurgytest config set allowTerraformNonStellurgy " + originalAllowNonStellurgy).raw();
        arrange("stellurgytest terraforming set-density " + DIM + " " + originalDensity);
    }

    /**
     * The scenarios above stand at fixed coordinates; one that asks for its site gets plots in a lane of
     * its own, clear of them.
     */
    @Override
    protected dev.stannismod.stellurgy.test.Plot.Lane lane() {
        return new dev.stannismod.stellurgy.test.Plot.Lane(CX_POSITIVE, CZ + 8 * dev.stannismod.stellurgy.test.Plot.SIZE,
                dev.stannismod.stellurgy.test.Plot.SIZE);
    }

    /**
     * The terraforming switch stops a formed, powered, switched-on terraformer in its tracks: turned off, the
     * cycle it had counted is gone and it counts no further — INV-MBM-08, "the flag gates the consequence, not
     * just the display".
     *
     * <p>The machine is the fixture's blocks, formed by a right-click on its controller ({@code block
     * activate}), fed by a creative inject into its power plug, switched on as its screen's toggle does
     * ({@code machine set-enabled}) and with the gas requirement off ({@code terraformRequiresFluid}), so the
     * only thing between it and its cycle is the switch. Its chunks are held loaded so it ticks with nobody
     * near. The cycle is read as its screen's progress bar shows it ({@code machine info}'s {@code progress},
     * the controller's {@code getProgress}).</p>
     *
     * <p>First, with the switch on, the cycle must be seen to count — the premise, over a window. Then the
     * switch is turned off and the world runs 40 ticks: a count that was merely frozen would read what it
     * had, one reset once and then counting would read about 40, one reset every tick but still counting
     * would read 1; the contract reads 0. Not seen: the density, which no cycle short of its full length
     * (18 000 ticks by default) can move, and a terraformer on a native planet.</p>
     */
    @Pins("INV-MBM-08")
    @RedWitness(member = "TileAtmosphereTerraformer#isRunning",
            at = "currentTime = 0;", replacedBy = ";",
            fails = "with the terraforming switch off, the terraformer's cycle is gone and stays gone",
            on = "2026-10-26")
    @RedWitness(member = "TileAtmosphereTerraformer#isRunning",
            at = "if (!bool) currentTime = 0; return bool;", replacedBy = "return getMachineEnabled();",
            fails = "with the terraforming switch off, the terraformer's cycle is gone and stays gone",
            on = "2026-10-26")
    @Wait(shape = Wait.Shape.EXPERIMENT,
            at = "GameTicks.advanceWorld(client(), DIM, SWITCHED_OFF_TICKS);",
            why = "the dose is the switch being off for SWITCHED_OFF_TICKS world ticks; the count read after it"
                    + " must be zero whatever the dose, so the number sizes the experiment, not a wait")
    @Test
    public void theTerraformingSwitchTakesAwayTheCycleAndStopsIt() throws Exception {
        boolean switchBefore = readBoolConfig("enableTerraforming");
        boolean fluidBefore = readBoolConfig("terraformRequiresFluid");
        FixtureSite site = clearedSite(9, 12, "the terraformer");
        Reply fixture = arrange("stellurgytest fixture multiblock terraformer " + site.dim + " " + site.x + " "
                + site.y + " " + site.z).requireOk("the terraformer's blocks");
        int[] box = fixture.intArray("boundingBox");
        java.util.List<String> held = new java.util.ArrayList<>();
        try {
            for (int cx = box[0] >> 4; cx <= box[3] >> 4; cx++) {
                for (int cz = box[2] >> 4; cz <= box[5] >> 4; cz++) {
                    arrange("stellurgytest chunk forceload " + DIM + " " + cx + " " + cz).requireOk("a chunk held");
                    held.add(cx + " " + cz);
                }
            }
            arrange("stellurgytest config set terraformRequiresFluid false").requireOk("the gas requirement off");
            arrange("stellurgytest config set enableTerraforming true").requireOk("the switch on");
            String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
            act("stellurgytest block activate " + at).requireOk("the controller right-clicked");
            int[] plug = fixture.intArray(POWER_POS);
            arrange("stellurgytest energy inject " + DIM + " " + plug[0] + " " + plug[1] + " " + plug[2] + " 2000000")
                    .requireOk("the power plug charged");
            arrange("stellurgytest machine set-enabled " + at + " true").requireOk("the machine switched on");

            dev.stannismod.stellurgy.test.Window<Reply> counting = dev.stannismod.stellurgy.test.Window.over(
                    () -> cycle(at), client(), dev.stannismod.stellurgy.test.GameTicks.world(DIM),
                    n -> dev.stannismod.stellurgy.test.GameTicks.advanceWorld(client(), DIM, n), 20);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "with the switch on, the formed, powered terraformer must count its cycle: " + counting,
                    counting.change(r -> r.number("progress")) > 0);

            arrange("stellurgytest config set enableTerraforming false").requireOk("the switch off");
            dev.stannismod.stellurgy.test.GameTicks.advanceWorld(client(), DIM, SWITCHED_OFF_TICKS);
            Reply off = cycle(at);
            assertEquals("with the terraforming switch off, the terraformer's cycle is gone and stays gone: "
                    + off.raw(), 0, off.integer("progress"));
        } finally {
            arrange("stellurgytest config set enableTerraforming " + switchBefore);
            arrange("stellurgytest config set terraformRequiresFluid " + fluidBefore);
            for (String chunk : held) {
                arrange("stellurgytest chunk release " + DIM + " " + chunk);
            }
            arrange("stellurgytest fill " + DIM + " " + box[0] + " " + box[1] + " " + box[2] + " " + box[3] + " "
                    + box[4] + " " + box[5] + " minecraft:air");
        }
    }

    /** How long the switch stays off before the cycle is read: an experiment's dose (see the test). */
    private static final int SWITCHED_OFF_TICKS = 40;

    /** The terraformer's controller as {@code machine info} reads it, with its cycle count. */
    private Reply cycle(String at) throws Exception {
        Reply info = read("stellurgytest machine info " + at);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the controller must be a formed terraformer reporting its cycle count: " + info.raw(),
                info.has("progress") && info.has("isComplete") && info.bool("isComplete"));
        return info;
    }

    /** With the config flipped, an overworld-placed terraformer with fuel +
     *  power must mutate dim 0's atmosphere density. */
    @Test
    public void overworldTerraformerWithNonStellurgyConfigFlipStepsDensity() throws Exception {
        String flip = arrange("stellurgytest config set allowTerraformNonStellurgy true").raw();
        assertTrue("config flip failed: " + flip,
                Reply.of(flip).ok() && Reply.of(flip).bool("newValue"));

        String fixture = buildAndCompleteFixture(CX_POSITIVE);
        injectPower(fixture, 30_000_000);
        enableMachine(CX_POSITIVE);

        int densityBefore = readDensity();
        runRefillCycle(fixture, CX_POSITIVE, 60, 400);
        int densityAfter = readDensity();

        assertNotEquals("non-Stellurgy-config-flipped terraformer did not move density"
                        + " on overworld (before=" + densityBefore
                        + " after=" + densityAfter + ")",
                densityBefore, densityAfter);
    }

    /** Counter-test: with the default config ({@code allowTerraformNonStellurgy=false}),
     *  the same fuel+power+tick combination on overworld must NOT move
     *  density — the dim-check gate is the sole reason. */
    @Test
    public void overworldTerraformerWithoutConfigFlipDoesNotStep() throws Exception {
        // Explicit set to false (idempotent with the default) so a stale
        // value from a sibling test or harness boot can't masquerade as
        // a passing default-branch test.
        String set = arrange("stellurgytest config set allowTerraformNonStellurgy false").raw();
        assertTrue("config set-false failed: " + set,
                Reply.of(set).ok());

        String fixture = buildAndCompleteFixture(CX_NEGATIVE);
        injectPower(fixture, 30_000_000);
        enableMachine(CX_NEGATIVE);

        int densityBefore = readDensity();
        runRefillCycle(fixture, CX_NEGATIVE, 60, 400);
        int densityAfter = readDensity();

        assertEquals("default-config terraformer moved overworld density anyway"
                        + " (before=" + densityBefore + " after=" + densityAfter + ")"
                        + " — gate branch ((WorldProviderPlanet && isNative) ||"
                        + " allowTerraformNonStellurgy) leaked through",
                densityBefore, densityAfter);
    }

    // ─── helpers ───────────────────────────────────────────────────────

    private String buildAndCompleteFixture(int cx) throws Exception {
        String fixture = arrange("stellurgytest fixture multiblock terraformer "
                + DIM + " " + cx + " " + CY + " " + CZ).raw();
        assertTrue("terraformer fixture build failed: " + fixture,
                Reply.of(fixture).ok() && (Reply.of(fixture).integer("unresolved") == 0));
        String tryComplete = act("stellurgytest machine try-complete "
                + DIM + " " + cx + " " + CY + " " + CZ).raw();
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
                + DIM + " " + px + " " + py + " " + pz + " " + amount).raw();
        assertTrue("energy inject failed: " + resp, Reply.of(resp).ok());
    }

    private void enableMachine(int cx) throws Exception {
        String resp = arrange("stellurgytest machine set-enabled "
                + DIM + " " + cx + " " + CY + " " + CZ + " true").raw();
        assertTrue("machine set-enabled failed: " + resp, Reply.of(resp).bool("enabled"));
    }

    private void runRefillCycle(String fixture, int cx, int iterations, int ticksPerIter)
            throws Exception {
        for (int i = 0; i < iterations; i++) {
            injectFluidAt(fixture, 0, "nitrogen", 16000);
            injectFluidAt(fixture, 1, "nitrogen", 16000);
            injectFluidAt(fixture, 2, "oxygen", 16000);
            injectFluidAt(fixture, 3, "oxygen", 16000);
            String tick = act("stellurgytest tile force-tick "
                    + DIM + " " + cx + " " + CY + " " + CZ + " " + ticksPerIter).raw();
            assertTrue("force-tick errored on iter " + i + ": " + tick,
                    Reply.of(tick).ok());
        }
    }

    private void injectFluidAt(String fixture, int hatchIndex, String fluidName, int amount)
            throws Exception {
        int[][] hatches = Reply.of("stellurgytest fixture machine", fixture)
                .blockPosArray(LIQUID_INPUT_POSITIONS);
        assertTrue("liquidInputPositions has fewer than " + (hatchIndex + 1)
                + " hatches: " + fixture, hatchIndex < hatches.length);
        int lx = hatches[hatchIndex][0];
        int ly = hatches[hatchIndex][1];
        int lz = hatches[hatchIndex][2];
        String resp = arrange("stellurgytest fluid inject "
                + DIM + " " + lx + " " + ly + " " + lz + " " + fluidName + " " + amount).raw();
        assertTrue(fluidName + " inject failed at hatch " + hatchIndex + ": " + resp,
                Reply.of(resp).ok());
    }

    private int readDensity() throws Exception {
        String info = read("stellurgytest terraforming info " + DIM).raw();
        Reply mReply = Reply.of(info);
        assertTrue("no currentAtmosphere in terraforming info: " + info, mReply.has(CURRENT_ATMOS));
        return Integer.parseInt(mReply.text(CURRENT_ATMOS));
    }

    private boolean readBoolConfig(String key) throws Exception {
        String resp = read("stellurgytest config get " + key).raw();
        Reply mReply = Reply.of(resp);
        assertTrue("config get " + key + " did not yield value: " + resp, mReply.has(CONFIG_VALUE));
        return Boolean.parseBoolean(mReply.text(CONFIG_VALUE));
    }
}
