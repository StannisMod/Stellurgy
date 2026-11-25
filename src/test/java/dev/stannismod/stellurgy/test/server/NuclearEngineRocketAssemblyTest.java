package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * nuclear-engine rocket assembly thrust aggregation.
 *
 * <p>The nuclear engine family — {@link
 * dev.stannismod.stellurgy.block.BlockNuclearRocketMotor},
 * {@link dev.stannismod.stellurgy.block.BlockNuclearCore},
 * {@link dev.stannismod.stellurgy.block.BlockNuclearFuelTank},
 * and the {@link dev.stannismod.stellurgy.api.IRocketNuclearCore}
 * interface — is wired into rocket assembly via two distinct scan paths:
 *
 * <ul>
 *   <li>{@link dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine}
 *       lines 386-395 — initial scan during the player's "Build" click.</li>
 *   <li>{@link dev.stannismod.stellurgy.util.StorageChunk#recalculateStats}
 *       lines 222-224 — re-scan from the storage chunk's own snapshot.</li>
 * </ul>
 *
 * <p>Both paths apply a cohesion check: a placed {@code IRocketNuclearCore}
 * contributes its {@code getMaxThrust()} to {@code thrustNuclearReactorLimit}
 * <em>only if</em> the block directly below is either another
 * {@code IRocketNuclearCore} OR an {@code IRocketEngine}. The final rocket
 * thrust is {@code max(monopropellant, bipropellant, nuclearTotal)} where
 * {@code nuclearTotal = min(nozzleLimit, reactorLimit)} — so a nuclear
 * motor with NO contributing core gates the nuclear branch to zero, and
 * with no chemical engines either the final {@code stats.thrust} stays at
 * 0 (the player-visible "rocket cannot launch" state).</p>
 *
 * <p>Contracts pinned (two paired tests share one fixture chassis so the
 * delta isolates the cohesion check):</p>
 *
 * <ul>
 *   <li><b>Core stacked above nuclear motor &rarr; thrust &gt; 0.</b> The
 *       {@code with-nuclear-stack} fixture places 2 nuclear motors with
 *       cores directly above; the assembled rocket reports a positive
 *       {@code stats.thrust}, proving the nuclear chain energises the
 *       launch-readiness gate.</li>
 *   <li><b>Core misplaced (no engine/core below) &rarr; thrust = 0.</b> The
 *       {@code with-nuclear-misplaced} fixture places the same 2 nuclear
 *       motors but the core sits at the center column where below is air;
 *       {@code reactorLimit} stays 0 &rarr; {@code nuclearTotal=min(N,0)=0} &rarr;
 *       {@code thrust=max(0,0,0)=0}. Pins that the cohesion check is the
 *       difference, not just "presence of any nuclear block".</li>
 * </ul>
 *
 * <p>Rejected sub-pins: exact thrust magnitude (= 35 per motor × ratio)
 * is an impl detail — the player-visible contract is "rocket has thrust"
 * vs "rocket has none", not the specific numbers. The
 * {@code nuclearCoreThrustRatio} config flows through {@link
 * dev.stannismod.stellurgy.test.unit.StellurgyConfigurationTest} and is
 * impl on this surface.</p>
 */
public class NuclearEngineRocketAssemblyTest extends AbstractSharedServerTest {

    /**
     * MECH-RKT-02/03: a normally fuelled craft climbs to the world's own orbit line.
     * The arranged pad is not a procurement path; this measurement sees neither the
     * player's input pipeline nor the production of its blocks. The 3,000-tick
     * observation window includes 800 burning ticks and 2,200 ticks of coasting.
     */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-RKT-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityRocket#hasMissionFuelFor",
            at = "return dev.stannismod.stellurgy.util.ClassicAscent.loadedFuelReachesLine(stats, main, gSrc,\n                flightOrbitHeight() - this.posY, this.motionY);",
            replacedBy = "return false;", fails = "the native fuel gate accepts the actual ascent", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.EXPERIMENT,
            at = "for (int sample = 0; sample < 10; sample++)",
            why = "observe the trajectory during a fixed 3,000-world-tick window, including burnout and coast")
    public void aNormallyFuelledNuclearCraftReachesTheNativeOrbitLine() throws Exception {
        FixtureSite site = site();
        arrange("stellurgytest config set rocketRequireFuel true").requireOk();
        try {
        arrange("stellurgytest chunk forceload 0 " + (site.x >> 4) + " " + (site.z >> 4)).requireOk();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(),
                "with-nuclear-stack", 2, 15, "the full-fuel ascent measurement");
        for (int dy = 3; dy <= 8; dy++) {
            for (int dx : new int[]{2, 4}) {
                arrange("stellurgytest place 0 " + (site.x + dx) + " " + (site.y + 1 + dy)
                        + " " + (site.z + 3) + " stellurgy:nuclearfueltank")
                        .requireOk("extending the two tank columns");
            }
        }
        for (int dy = 7; dy <= 11; dy++) {
            arrange("stellurgytest place 0 " + (site.x - 1) + " " + (site.y + dy)
                    + " " + (site.z + 2) + " stellurgy:structureTower")
                    .requireOk("extending the assembly scan tower");
        }
        int rocket = rockets.assembleBuilt(site, c -> act(c).raw(), builder);
        arrange("stellurgytest rocket set-destination " + rocket + " 0").requireOk();
        String station = "0 " + (site.x + 6) + " " + (site.y + 1) + " " + (site.z + 3);
        arrange("stellurgytest place " + station + " stellurgy:fuelingStation").requireOk();
        arrange("stellurgytest infra link " + station + " " + rocket).requireOk();
        for (int batch = 0; batch < 100; batch++) {
            arrange("stellurgytest energy inject " + station + " 1000").requireOk();
            arrange("stellurgytest fluid inject " + station + " hydrogen 5000").requireOk();
            act("stellurgytest tile force-tick-clock " + station + " 30").requireOk();
        }
        Reply fuelled = read("stellurgytest rocket info " + rocket);
        System.out.println("NATIVE_ASCENT_FUELLED " + fuelled.raw());
        Reply workingFluid = Reply.of(Reply.of(fuelled.object("fuel")).object("NUCLEAR_WORKING_FLUID"));
        assertEquals("sixteen full native tanks", 16000, workingFluid.integer("amount"));
        assertEquals("the actual hydrogen-specific burn, not the base flow", 20, workingFluid.integer("rate"));
        Events ascent = new Events(c -> read(c).raw(),
                t -> GameTicks.advance(client(), GameTicks.world(0), t), evictionReports());
        long mark = ascent.markInstrumented();
        Reply launched = act("stellurgytest rocket launch " + rocket + " false instant").requireOk();
        assertTrue("the native fuel gate accepts the actual ascent: "
                + read("stellurgytest rocket info " + rocket).raw(), launched.bool("isInFlight"));
        for (int sample = 0; sample < 10; sample++) {
            GameTicks.advance(client(), GameTicks.world(0), 300);
            System.out.println("NATIVE_ASCENT_SAMPLE " + read("stellurgytest rocket info " + rocket).raw());
        }
        String arrival = ascent.since(mark, "rocket_ascent_arrival");
        assertEquals("a full-fuel ascent must reach the native line: " + arrival,
                1, Events.recordsWhere(arrival, "e", String.valueOf(rocket)).size());
        } finally {
            arrange("stellurgytest chunk release 0 " + (site.x >> 4) + " " + (site.z >> 4)).requireOk();
            arrange("stellurgytest config set rocketRequireFuel false").requireOk();
        }
    }

    @Test
    public void nuclearCoreAboveMotorContributesNuclearThrust() throws Exception {
        int entityId = buildAndAssemble(FixtureSite.openAir(0, 1700, 500), "with-nuclear-stack");
        RocketInfo info = RocketInfo.byId(
                cmd -> String.join("\n", client().read(cmd)), entityId);
        // Both nuclear motors must register in engineCount via the
        // IRocketEngine + air-below scan branch (BlockNuclearRocketMotor
        // extends BlockRocketMotor; with-nuclear-stack overrides BOTH
        // engine positions with nuclear motors).
        assertEquals("with-nuclear-stack must register both nuclear motors: " + info.raw(),
                2, info.engineCount);
        // Positive-thrust contract — the cohesion check found cores above
        // motors, so nuclearReactorLimit > 0 and nuclearTotal > 0.
        assertTrue("nuclear stack with cohesion must yield thrust > 0: "
                + info.raw(), info.thrust > 0);
    }

    @Test
    public void misplacedNuclearCoreFailsAssemblyWithNoEngines() throws Exception {
        // No buildAndAssemble — the contract here is that scanRocket
        // REJECTS the rocket entirely. The probe surfaces the scan status
        // when not SUCCESS, mirroring the chat / GUI error the player
        // sees when they hit "Build" without proper engine wiring.
        String assemble = setupAndAttemptAssemble(
                FixtureSite.openAir(0, 1800, 500), "with-nuclear-misplaced");
        // Player-visible contract — nuclear motor with core misplaced
        // (no IRocketEngine or IRocketNuclearCore below) leaves
        // thrustNuclearReactorLimit=0 -> nuclearTotalLimit=0 ->
        // stats.thrust=max(0,0,0)=0 -> scan gate at
        // TileRocketAssemblingMachine line 457 (getThrust() <=
        // getNeededThrust()) fires -> status NOENGINES.
        assertTrue("misplaced-core assemble must NOT succeed: " + assemble,
                Reply.of(assemble).has("error"));
        assertTrue("misplaced-core scan must surface NOENGINES status: " + assemble,
                "NOENGINES".equals(Reply.of(assemble).text("status")));
    }

    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    @After
    public void disposeOfThisScenariosRockets() throws Exception {
        rockets.disposeStanding();
    }

    /** Four tanks lift the craft, but their actual hydrogen burn cannot carry it to the native line. */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins({"INV-RASM-13", "INV-RKT-27"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ClassicAscent#someFullFuelReachesLine",
            at = "full.setFuelRate(main, (int) (stats.getBaseFuelRate(main) * fuels.getMultiplier(main, fluid)));",
            replacedBy = "full.setFuelRate(main, stats.getBaseFuelRate(main));",
            fails = "a rejected build must make no rocket", on = "2026-11-25")
    public void fourNuclearTanksCannotBorrowTheBaseRatesLongerBurn() throws Exception {
        arrange("stellurgytest config set rocketRequireFuel true").requireOk();
        try {
            String refused = setupAndAttemptAssemble(site(), "with-nuclear-stack");
            assertEquals("full-tank range uses the registered fuel consumption: " + refused,
                    "NOFUEL", Reply.of(refused).text("status"));
        } finally {
            arrange("stellurgytest config set rocketRequireFuel false").requireOk();
        }
    }

    /** Run fixture + assemble but DON'T assert SUCCESS — returns the raw
     *  assemble response so the caller can pin a specific error status
     *  (e.g. NOENGINES) on the failure path. Asserts the refusal made no
     *  rocket: the press wrote no {@code rocket_born} record. */
    private String setupAndAttemptAssemble(FixtureSite site, String variant) throws Exception {
        // FIRST link: the volume this build stands in is EMPTY. The site is in open air, so this
        // ASSERTS rather than digs, and its fill force-loads every chunk in the box — the warmup it
        // replaces lost nothing. Nothing flies here: the subject is the assembly scan's REFUSAL.
        int[] bp = RocketFixture.placeAt(site, cmd -> String.join("\n", client().arrange(cmd)),
                variant, 2, 10,
                "the build the assembly scan must reject stands in this volume");
        long mark = rockets.mark();
        String assemble = RocketFixture.assembleBuilt(site, cmd -> String.join("\n", client().act(cmd)), bp);
        java.util.List<String> born = rockets.allBornAt(mark, bp);
        assertTrue("a rejected build must make no rocket, but the press wrote " + born
                + "; assemble " + assemble, born.isEmpty());
        return assemble;
    }

    /** The rocket this scenario's press made, named by that press's own {@code rocket_born} record. */
    private int buildAndAssemble(FixtureSite site, String variant) throws Exception {
        // FIRST link: the volume this craft is built in is EMPTY. Open air, so it ASSERTS rather
        // than digs, and the fill inside it force-loads every chunk in the box.
        return rockets.assembleAt(site, cmd -> String.join("\n", client().act(cmd)), variant, 2, 10,
                "the craft whose thrust is read stands in this volume");
    }

}
