package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

/**
 * Precision Laser Etcher end-to-end recipe contract.
 */
public class PrecisionLaserEtcherRecipeEndToEndTest extends AbstractSharedServerTest {

    private static final String FIXTURE_KEY = "precision-laser-etcher";
    private static final String TILE_SHORT  = "TilePrecisionLaserEtcher";

    @Pins("INV-LVP-11")
    @RedWitness(verdict = "consumes an input", member = "TileMultiblockMachine#consumeItems",
            at = "takeClaimedItems(recipe);", replacedBy = "",
            fails = "no input items consumed for", on = "2026-10-26")
    @RedWitness(verdict = "the output reaches the hatch", member = "TileMultiblockMachine#processComplete",
            at = "dumpOutputToInventory();", replacedBy = "",
            fails = "expected output", on = "2026-10-26")
    @Test
    public void precisionLaserEtcherRunsFirstRegisteredRecipe() throws Exception {
        MachineRecipeEndToEndKit.runFirstRecipeEndToEnd(client(),
                FIXTURE_KEY, TILE_SHORT, 500, 70, 400);
    }
}
