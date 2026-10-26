package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

/**
 * Precision Assembler end-to-end recipe contract.
 *
 * <p>Wildcard-structure machine: the structure array has NO explicit
 * hatch chars at all — every hatch slot is a {@code '*'} wildcard. The
 * test relies on {@code lookupWildcardMachineOverrides} (probe
 * extension) to overlay all three role hatches (I, O, P) onto the
 * front-row wildcards on the bottom layer.</p>
 *
 * <p>Shape mirrors the 7 machines via {@link MachineRecipeEndToEndKit}.</p>
 */
public class PrecisionAssemblerRecipeEndToEndTest extends AbstractSharedServerTest {

    private static final String FIXTURE_KEY = "precision-assembler";
    private static final String TILE_SHORT  = "TilePrecisionAssembler";

    @Pins("INV-LVP-11")
    @RedWitness(verdict = "the output reaches the hatch", member = "TileMultiblockMachine#processComplete",
            at = "dumpOutputToInventory();", replacedBy = "",
            fails = "expected output", on = "2026-10-26")
    @Test
    public void precisionAssemblerRunsFirstRegisteredRecipe() throws Exception {
        MachineRecipeEndToEndKit.runFirstRecipeEndToEnd(client(),
                FIXTURE_KEY, TILE_SHORT, 500, 70, 400);
    }
}
