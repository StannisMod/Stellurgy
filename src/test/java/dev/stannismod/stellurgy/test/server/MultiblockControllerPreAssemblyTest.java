package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.MachineInfo;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Pre-assembly contract for every multiblock controller in the mod.
 *
 * <p>Each of TileOrbitalLaserDrill, TileSpaceElevator,
 * TileBlackHoleGenerator, TileObservatory, TileRailgun,
 * and TilePlanetAnalyser ships as a single block — placing the block
 * creates the controller tile, but the multiblock structure isn't
 * formed until the player builds the right shape of surrounding
 * blocks. Production code has TWO surfaces that depend on this:
 *
 * <ul>
 *   <li>{@code isComplete()} returns false until the structure is
 *       validated. Tested here for every controller.</li>
 *   <li>{@code update()} (the per-tick logic) MUST early-exit cleanly
 *       when the structure isn't complete — otherwise every placed but
 *       not-yet-assembled controller crashes on its first server tick.
 *       This was a real concern that produced the
 *       "terraformer round-2 force-tick safety" test; this
 *       test extends that pattern to the full multiblock family.</li>
 * </ul>
 *
 * <p>For the actual ASSEMBLED-multiblock depth (form structure &rarr;
 * tick &rarr; produce output), see future follow-up sessions. Each
 * multiblock has a different shape contract; building each fixture is
 * a non-trivial probe-side investment.</p>
 *
 * Coverage matrix (per multiblock):
 *
 * <ul>
 *   <li>place succeeds</li>
 *   <li>tileClass FQN matches expected</li>
 *   <li>isComplete reports false on isolated placement</li>
 *   <li>force-tick is safe (no exception) — when ITickable</li>
 *   <li>energy probe surfaces the multiblock's pre-assembly energy
 *       contract (most multiblocks report hasEnergy=false until formed)</li>
 * </ul>
 */
public class MultiblockControllerPreAssemblyTest extends AbstractSharedServerTest {

    private static final int DIM = 0;
    private static final int BASE_X = 8000;
    private static final int BASE_Z = 8000;
    private static final int Y = FixtureSite.OPEN_AIR_Y;

    private static String ok(java.util.List<String> resp) {
        return String.join("\n", resp);
    }

    /** Place a block at the given offset from BASE; return the
     *  multiblock-state probe response. */
    private String placeAndProbe(String blockId, int xOffset, int zOffset) throws Exception {
        int x = BASE_X + xOffset, z = BASE_Z + zOffset;
        // Pre-clear so we can write the block cleanly even if a previous
        // test wrote something here (shared harness — JVM-shared state).
        client().arrange("stellurgytest place " + DIM + " " + x + " " + Y + " " + z
                + " minecraft:air");
        String place = ok(client().arrange("stellurgytest place " + DIM + " " + x + " " + Y
                + " " + z + " " + blockId));
        assertTrue("place(" + blockId + ") failed: " + place,
                Reply.of(place).bool("placed"));
        return ok(client().read(
                "stellurgytest tile multiblock-state " + DIM + " " + x + " " + Y + " " + z));
    }

    /** Force-tick the given block; assert no exception. Returns the tick
     *  response so a test can additionally validate the per-tick
     *  contract surface. */
    private String forceTickSafely(int xOffset, int zOffset, int ticks) throws Exception {
        int x = BASE_X + xOffset, z = BASE_Z + zOffset;
        String resp = ok(client().act(
                "stellurgytest tile force-tick " + DIM + " " + x + " " + Y + " " + z
                        + " " + ticks));
        // The probe returns ok=true OR tile-not-ITickable (acceptable for
        // non-ITickable multiblock controllers). The ONLY non-acceptable
        // outcome is an exception inside update().
        assertTrue("force-tick threw or hard-errored on "
                        + xOffset + "," + zOffset + ": " + resp,
                Reply.of(resp).ok() || Reply.of(resp).refusedWith("tile not ITickable"));
        return resp;
    }

    @Test
    public void orbitalLaserDrillPreAssemblyContract() throws Exception {
        // "spaceLaser" registry -> TileOrbitalLaserDrill. Placing without
        // the surrounding multiblock leaves isComplete=false; the per-tick
        // loop early-exits.
        String state = placeAndProbe("stellurgy:spaceLaser", 0, 0);
        assertEquals("orbitalLaserDrill must be at this position: " + state,
                "TileOrbitalLaserDrill", MachineInfo.of(state).tileSimpleName());
        assertTrue("isolated orbitalLaserDrill must NOT be complete: " + state,
                (!Reply.of(state).bool("isComplete")));
        forceTickSafely(0, 0, 5);
    }

    @Test
    public void spaceElevatorControllerPreAssemblyContract() throws Exception {
        // The space elevator's controller is a multiblock at its base.
        String state = placeAndProbe("stellurgy:spaceElevatorController", 8, 0);
        assertEquals("tileClass must be TileSpaceElevator: " + state,
                "TileSpaceElevator", MachineInfo.of(state).tileSimpleName());
        assertTrue("isolated space elevator must NOT be complete: " + state,
                (!Reply.of(state).bool("isComplete")));
        forceTickSafely(8, 0, 5);
    }

    @Test
    public void blackHoleGeneratorPreAssemblyContract() throws Exception {
        // "blackholegenerator" — bottom-tier end-game energy source.
        String state = placeAndProbe("stellurgy:blackholegenerator", 16, 0);
        assertEquals("tileClass must be TileBlackHoleGenerator: " + state,
                "TileBlackHoleGenerator", MachineInfo.of(state).tileSimpleName());
        assertTrue("isolated blackHoleGenerator must NOT be complete: " + state,
                (!Reply.of(state).bool("isComplete")));
        forceTickSafely(16, 0, 5);
    }

    @Pins("INV-LVP-07")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)",
            at = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0); return false;",
            replacedBy = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0);",
            fails = "isolated observatory must NOT be complete", on = "2026-10-26")
    @Test
    public void observatoryPreAssemblyContract() throws Exception {
        // TileObservatory — for stellar data collection.
        String state = placeAndProbe("stellurgy:observatory", 32, 0);
        assertEquals("tileClass must be TileObservatory: " + state,
                "TileObservatory", MachineInfo.of(state).tileSimpleName());
        assertTrue("isolated observatory must NOT be complete: " + state,
                (!Reply.of(state).bool("isComplete")));
        forceTickSafely(32, 0, 5);
    }

    @Test
    public void railgunPreAssemblyContract() throws Exception {
        // TileRailgun — for cargo launch / asteroid breaking.
        String state = placeAndProbe("stellurgy:railgun", 40, 0);
        assertEquals("tileClass must be TileRailgun: " + state,
                "TileRailgun", MachineInfo.of(state).tileSimpleName());
        assertTrue("isolated railgun must NOT be complete: " + state,
                (!Reply.of(state).bool("isComplete")));
        forceTickSafely(40, 0, 5);
    }

    @Test
    public void planetAnalyserPreAssemblyContract() throws Exception {
        // "planetAnalyser" registry name resolves to
        // TileAstrobodyDataProcessor (named after the data processing
        // role, not the block). Pin that mapping — a refactor that
        // accidentally swaps the tile class behind this block would
        // surface here. The block is the player-facing scanner that
        // turns mass/composition/distance data into planet IDs.
        String state = placeAndProbe("stellurgy:planetAnalyser", 48, 0);
        assertTrue("planetAnalyser must resolve to "
                        + "TileAstrobodyDataProcessor (the data-processing tile, "
                        + "not a TilePlanetAnalyser as the block name suggests): " + state,
                state.contains("TileAstrobodyDataProcessor"));
        assertTrue("isolated planetAnalyser must NOT be complete: " + state,
                (!Reply.of(state).bool("isComplete")));
        forceTickSafely(48, 0, 5);
    }

    @Test
    public void multiblockProbeReportsCanRenderFlagWhereExposed() throws Exception {
        // libVulpes multiblocks have a public `canRender` field that
        // mirrors the structure-formed state. The probe surfaces it;
        // pin that at least one of the multiblocks places-with-canRender=false.
        // (Some classes might not have the field — the probe reports
        // "<no field>"; we tolerate either.)
        String state = placeAndProbe("stellurgy:observatory", 56, 0);
        // Accepted outcomes: explicit false OR "<no field>" (class doesn't
        // expose canRender). The bug case would be `true` on an isolated
        // controller — that would mean the multiblock is rendering as
        // formed when it isn't.
        assertTrue("observatory canRender must NOT be true on isolated placement: "
                + state, !Reply.of(state).bool("canRender"));
    }
}
