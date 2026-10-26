package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

/**
 * Chemical Reactor end-to-end recipe contract.
 */
public class ChemicalReactorRecipeEndToEndTest extends AbstractSharedServerTest {

    private static final String FIXTURE_KEY = "chemical-reactor";
    private static final String TILE_SHORT  = "TileChemicalReactor";

    @Pins("INV-LVP-11")
    @RedWitness(verdict = "the output reaches the hatch", member = "TileMultiblockMachine#processComplete",
            at = "dumpOutputToInventory();", replacedBy = "",
            fails = "expected output", on = "2026-10-26")
    @Test
    public void chemicalReactorRunsFirstRegisteredRecipe() throws Exception {
        MachineRecipeEndToEndKit.runFirstRecipeEndToEnd(client(),
                FIXTURE_KEY, TILE_SHORT, 500, 70, 400);
    }
}
