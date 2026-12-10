package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

/**
 * Electric Arc Furnace end-to-end recipe contract.
 *
 * <p>Wildcard-structure machine: structure declares hatch slots via
 * {@code '*'} wildcards, so the test relies on
 * {@code lookupWildcardMachineOverrides} to
 * overlay concrete libVulpes I/O hatches at the chosen wildcard cells.
 * 'P' is already present as an explicit char in the structure top layer
 * and is picked up by the generic structure scan.</p>
 *
 * <p>Shape mirrors the 7 machines via {@link MachineRecipeEndToEndKit}.</p>
 */
public class ArcFurnaceRecipeEndToEndTest extends AbstractSharedServerTest {

    private static final String FIXTURE_KEY = "arc-furnace";
    private static final String TILE_SHORT  = "TileElectricArcFurnace";

    @Pins("INV-LVP-11")
    @RedWitness(verdict = "consumes an input", member = "TileMultiblockMachine#consumeItems",
            at = "takeClaimedItems(recipe);", replacedBy = "",
            fails = "no input items consumed for", on = "2026-10-26")
    @RedWitness(verdict = "the output reaches the hatch", member = "TileMultiblockMachine#processComplete",
            at = "dumpOutputToInventory();", replacedBy = "",
            fails = "expected output", on = "2026-10-26")
    @Test
    public void arcFurnaceRunsFirstRegisteredRecipe() throws Exception {
        MachineRecipeEndToEndKit.runFirstRecipeEndToEnd(client(),
                FIXTURE_KEY, TILE_SHORT, 500, 70, 400);
    }
}
