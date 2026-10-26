package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

/**
 * Crystallizer end-to-end recipe contract.
 */
public class CrystallizerRecipeEndToEndTest extends AbstractSharedServerTest {

    private static final String FIXTURE_KEY = "crystallizer";
    private static final String TILE_SHORT  = "TileCrystallizer";

    /** Pins INV-MBM-13 (a centrifuge and a crystallizer run a full recipe end to end). */
    @Pins({"INV-MBM-13", "INV-LVP-11"})
    @RedWitness(verdict = "consumes an input", member = "TileMultiblockMachine#consumeItems",
            at = "takeClaimedItems(recipe);", replacedBy = "",
            fails = "no input items consumed for", on = "2026-10-26")
    @RedWitness(verdict = "the output reaches the hatch", member = "TileMultiblockMachine#processComplete",
            at = "dumpOutputToInventory();", replacedBy = "",
            fails = "expected output", on = "2026-10-26")
    @RedWitness(verdict = "the gravity window", member = "TileCrystallizer#onRunningPoweredTick", at = "if (isGravityWithinBounds())",
            replacedBy = "if (!isGravityWithinBounds())",
            fails = "expected output libvulpes:productgem not in the output hatch for crystallizer", on = "2026-10-19")
    @Test
    public void crystallizerRunsFirstRegisteredRecipe() throws Exception {
        MachineRecipeEndToEndKit.runFirstRecipeEndToEnd(client(),
                FIXTURE_KEY, TILE_SHORT, 500, 70, 400);
    }
}
