package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * NEW-GROUP: the coupled native probe-parts manufacturing path needs a loaded recipe registry,
 * formed machines, real hatch callbacks and powered ticks. Both machines share one server boot.
 * This is a mechanics test, not the survival procurement/player journey.
 */
public class ProbeManufacturingGroupTest extends AbstractSharedServerTest {

    /** Drive the actual machines for their reported remaining work and judge their real inventories. */
    @Test
    @Pins("INV-MBM-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "dosimeter", member = "RecipeMachineFactory#parse",
            at = "RecipesMachine.Recipe recipe = new RecipesMachine.Recipe(outputs, inputs, outputFluids, inputFluids, timeTaken, energy, new HashMap<>());",
            replacedBy = "for (ChanceItemStack output : outputs) { if (output.stack.getItem() == dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction && output.stack.getItemDamage() == 7) { output.stack.setCount(2); } } "
                    + "RecipesMachine.Recipe recipe = new RecipesMachine.Recipe(outputs, inputs, outputFluids, inputFluids, timeTaken, energy, new HashMap<>());",
            fails = "INV-MBM-26: dosimeter output", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "sheet", member = "RecipeHandler#createAutoGennedRecipes",
            at = "aluminumSheet ? 2 : 1", replacedBy = "1", fails = "INV-MBM-26: shielding sheet output", on = "2026-11-04")
    public void nativeMachinesProduceTheDosimeterAndShieldingSheet() throws Exception {
        FixtureSite position = clearedSite(8, 10, "native probe-part production");
        for (int process = 0; process < 2; process++) {
            String key = process == 0 ? "precision-assembler" : "rolling-machine";
            Reply fixture = arrange("stellurgytest fixture machine " + key + " " + position.dim + " "
                    + position.x + " " + position.y + " " + position.z);
            assertTrue("arrangement: the native structure was built", fixture.bool("ok"));
            int[] controller = fixture.intArray("controllerPos");
            int[] in = fixture.intArray("inputPos");
            int[] out = fixture.intArray("outputPos");
            int[] power = fixture.intArray("powerPos");
            String at = position.dim + " " + controller[0] + " " + controller[1] + " " + controller[2];
            String input = position.dim + " " + in[0] + " " + in[1] + " " + in[2];
            String output = position.dim + " " + out[0] + " " + out[1] + " " + out[2];
            arrange("stellurgytest place " + position.dim + " " + power[0] + " " + power[1] + " " + power[2]
                    + " libvulpes:forgepowerinput 0");
            act("stellurgytest machine try-complete " + at);
            assertTrue("arrangement: the machine is formed", read("stellurgytest machine info " + at).bool("isComplete"));
            arrange("stellurgytest machine set-enabled " + at + " false");
            Reply stock = read("stellurgytest weight stock " + (process == 0 ? "Copper" : "Aluminum") + " PLATE 1");
            Reply expectedSheet = read("stellurgytest weight stock Aluminum SHEET 1");
            String liquidAt = null;
            if (process == 0) {
                arrange("stellurgytest hatch fill " + input + " 0 stellurgy:wafer 2 0");
                arrange("stellurgytest hatch fill " + input + " 1 stellurgy:ic 1 0");
            } else {
                int[] liquid = fixture.intArray("liquidInputPos");
                liquidAt = position.dim + " " + liquid[0] + " " + liquid[1] + " " + liquid[2];
                arrange("stellurgytest fluid inject " + liquidAt + " water 100");
            }
            String powerAt = position.dim + " " + power[0] + " " + power[1] + " " + power[2];
            int outputSlots = read("stellurgytest hatch read " + output).integer("size");
            if (process == 0) {
                for (int slot = 0; slot < outputSlots; slot++) {
                    arrange("stellurgytest hatch fill " + output + " " + slot + " minecraft:cobblestone 64 0");
                }
            }
            arrange("stellurgytest machine set-enabled " + at + " true");
            arrange("stellurgytest hatch fill " + input + " " + (process == 0 ? 2 : 0) + " "
                    + stock.text("id") + " 1 " + stock.integer("meta"));
            if (process == 0) {
                assertFalse("INV-MBM-26: full outputs prevent accepting the batch",
                        read("stellurgytest machine info " + at).bool("isRunning"));
                int retained = 0;
                for (String retainedSlot : read("stellurgytest hatch read " + input).objectArray("slots")) {
                    retained += Reply.of("retained ingredient", retainedSlot).integer("count");
                }
                assertEquals("INV-MBM-26: blocked output retains all ingredients", 4, retained);
                for (int slot = 0; slot < outputSlots; slot++) {
                    arrange("stellurgytest hatch fill " + output + " " + slot + " minecraft:air 0 0");
                }
            }
            Reply progress = read("stellurgytest machine info " + at);
            int unpoweredProgress = progress.integer("progress");
            act("stellurgytest tile force-tick " + at + " 1");
            assertEquals("INV-MBM-26: without power the queued work does not advance", unpoweredProgress,
                    read("stellurgytest machine info " + at).integer("progress"));
            arrange("stellurgytest energy inject " + powerAt + " 100000");
            double before = read("stellurgytest energy stored " + powerAt).number("energyStored");
            progress = read("stellurgytest machine info " + at);
            int remaining = Math.max(0, progress.integer("totalProgress") - progress.integer("progress"));
            if (remaining > 0) {
                act("stellurgytest tile force-tick " + at + " " + remaining);
            }
            String wantedItem = process == 0 ? "stellurgy:satelliteprimaryfunction" : expectedSheet.text("id");
            int wantedMeta = process == 0 ? 7 : expectedSheet.integer("meta");
            int produced = 0;
            for (String slot : read("stellurgytest hatch read " + output).objectArray("slots")) {
                Reply stack = Reply.of("produced slot", slot);
                if (wantedItem.equals(stack.text("item")) && wantedMeta == stack.integer("meta")) {
                    produced += stack.integer("count");
                }
            }
            assertEquals(process == 0 ? "INV-MBM-26: dosimeter output" : "INV-MBM-26: shielding sheet output",
                    process == 0 ? 1 : 2, produced);
            assertEquals("INV-MBM-26: ingredients were consumed", 0,
                    read("stellurgytest hatch read " + input).objectArray("slots").length);
            assertTrue("INV-MBM-26: real work consumed power",
                    read("stellurgytest energy stored " + powerAt).number("energyStored") < before);
            if (process == 1) {
                assertTrue("INV-MBM-26: ordinary sheet is usable as shielding", expectedSheet.bool("shield"));
                Reply fluid = read("stellurgytest fluid stored " + liquidAt);
                assertTrue("arrangement: the liquid hatch was observed", fluid.bool("hasFluid"));
                String[] tanks = fluid.objectArray("tanks");
                assertTrue("arrangement: a real tank was inspected", tanks.length > 0);
                int waterLeft = 0;
                for (String tankJson : tanks) {
                    Reply tank = Reply.of("inspected tank", tankJson);
                    // An empty tank reports fluid:null and has no amount field.
                    if (tank.has("amount")) {
                        waterLeft += tank.integer("amount");
                    }
                }
                assertEquals("INV-MBM-26: process water was consumed", 0, waterLeft);
            }
            int[] box = fixture.intArray("boundingBox");
            // Remove only this scenario's observed fixture before reusing its already surveyed site.
            arrange("stellurgytest fill " + position.dim + " " + box[0] + " " + box[1] + " " + box[2]
                    + " " + box[3] + " " + box[4] + " " + box[5] + " minecraft:air");
        }
    }
}
