package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MachineItemRecipeLifetimeTest extends AbstractSharedServerTest {
    @Pins("INV-LVP-10")
    @RedWitness(member = "TileMultiblockMachine#onInventoryUpdated", at = "consumeItems(recipe);", replacedBy = "",
            fails = "starting an item recipe must take its batch from the input hatches", on = "2026-11-27")
    @RedWitness(member = "TileMultiblockMachine#onInventoryUpdated", at = "outputFluidStacks = recipe.getFluidOutputs();",
            replacedBy = "outputFluidStacks = recipe.getFluidOutputs(); dumpOutputToInventory();",
            fails = "pending item outputs must stay out of the hatches before completion", on = "2026-11-27")
    @RedWitness(member = "TileMultiblockMachine#processComplete", at = "dumpOutputToInventory();", replacedBy = "",
            fails = "completion must deliver the exact registered item outputs", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#onRunningPoweredTick", at = "currentTime++;", replacedBy = "",
            fails = "completion must deliver the exact registered item outputs", on = "2026-11-27")
    @Test
    public void itemInputsLeaveAtStartAndItemOutputsArriveOnlyAtCompletion() throws Exception {
        FixtureSite site = clearedSite(8, 12, "the lathe's work volume and item hatches");
        MachineRecipeEndToEndKit.FixturePositions ports = standLathe(site);
        String at = plot().dim + " " + site.x + " " + site.y + " " + site.z;
        MachineRecipeEndToEndKit.FirstRecipe recipe = MachineRecipeEndToEndKit.supplyFirstRecipe(client(), "lathe", "TileLathe", ports);
        java.util.Map<String, Integer> expected = expectedItems(recipe);
        requireArranged("the registered recipe must have item inputs and outputs, without fluid ingredients",
                !recipe.itemIngredients.isEmpty() && !expected.isEmpty() && recipe.fluidIngredients.isEmpty());
        requireArranged("the supplied batch must actually stand in input hatches and outputs must start empty",
                !itemsIn(ports.inputPositions).isEmpty() && itemsIn(ports.outputPositions).isEmpty());
        arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
        assertTrue("starting an item recipe must take its batch from the input hatches", itemsIn(ports.inputPositions).isEmpty());
        assertTrue("pending item outputs must stay out of the hatches before completion", itemsIn(ports.outputPositions).isEmpty());
        completeFundedWork(at);
        assertEquals("completion must deliver the exact registered item outputs", expected, itemsIn(ports.outputPositions));
    }

    @Pins("INV-LVP-10")
    @RedWitness(member = "TileMultiblockMachine#deconstructMultiBlock", at = "outputItemStacks = null;", replacedBy = "",
            fails = "a rebuilt item machine must take its next batch instead of retaining the aborted one", on = "2026-11-27")
    @RedWitness(member = "TileMultiblockMachine#deconstructMultiBlock", at = "outputItemStacks = null;",
            replacedBy = "dumpOutputToInventory(); outputItemStacks = null;",
            fails = "an aborted item batch must never be delivered by teardown or rebuilding", on = "2026-11-27")
    @RedWitness(member = "TileMultiblockMachine#processComplete", at = "dumpOutputToInventory();", replacedBy = "",
            fails = "only the post-rebuild item batch must reach the output hatches", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#onRunningPoweredTick", at = "currentTime++;", replacedBy = "",
            fails = "only the post-rebuild item batch must reach the output hatches", on = "2026-11-27")
    @Test
    public void breakingAPowerPortMidRecipeDiscardsItemOutputsAndAllowsANewBatch() throws Exception {
        FixtureSite site = clearedSite(8, 12, "a lathe to dismantle during an actual item recipe");
        MachineRecipeEndToEndKit.FixturePositions ports = standLathe(site);
        String at = plot().dim + " " + site.x + " " + site.y + " " + site.z;
        MachineRecipeEndToEndKit.FirstRecipe recipe = MachineRecipeEndToEndKit.supplyFirstRecipe(client(), "lathe", "TileLathe", ports);
        java.util.Map<String, Integer> expected = expectedItems(recipe);
        requireArranged("the batch must have concrete item output", !expected.isEmpty() && !recipe.itemIngredients.isEmpty());
        arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
        Reply active = read("stellurgytest machine consumer-info " + at);
        active.requireOk();
        requireArranged("the first batch must already have been consumed with its output still pending",
                itemsIn(ports.inputPositions).isEmpty() && itemsIn(ports.outputPositions).isEmpty()
                        && active.integer("completionTicks") > active.integer("progressTicks"));
        String plug = plot().dim + " " + ports.firstPower();
        arrange("stellurgytest place " + plug + " minecraft:air").requireOk();
        Reply broken = read("stellurgytest machine consumer-info " + at);
        broken.requireOk();
        requireArranged("breaking the actual integrated port must deconstruct the controller", !broken.bool("formed"));
        arrange("stellurgytest place " + plug + " libvulpes:forgepowerinput").requireOk();
        Reply rebuilt = act("stellurgytest machine try-complete " + at);
        rebuilt.requireOk();
        requireArranged("the same controller must form again", rebuilt.bool("isComplete"));
        assertTrue("an aborted item batch must never be delivered by teardown or rebuilding", itemsIn(ports.outputPositions).isEmpty());
        MachineRecipeEndToEndKit.supplyFirstRecipe(client(), "lathe", "TileLathe", ports);
        arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
        assertTrue("a rebuilt item machine must take its next batch instead of retaining the aborted one", itemsIn(ports.inputPositions).isEmpty());
        completeFundedWork(at);
        assertEquals("only the post-rebuild item batch must reach the output hatches", expected, itemsIn(ports.outputPositions));
    }

    private MachineRecipeEndToEndKit.FixturePositions standLathe(FixtureSite site) throws Exception {
        requireArranged("the fixture kit supplies overworld recipes", plot().dim == 0);
        MachineRecipeEndToEndKit.FixturePositions ports = MachineRecipeEndToEndKit.placeFixture(client(), "lathe", site.x, site.y, site.z);
        for (String power : ports.powerPositions) {
            arrange("stellurgytest place 0 " + power + " libvulpes:forgepowerinput").requireOk();
        }
        String at = "0 " + site.x + " " + site.y + " " + site.z;
        Reply formed = act("stellurgytest machine try-complete " + at);
        formed.requireOk();
        requireArranged("the actual lathe must form", formed.bool("isComplete"));
        act("stellurgytest machine consumer-update-with-energy " + at + " 0").requireOk();
        return ports;
    }

    private void completeFundedWork(String at) throws Exception {
        Reply state = read("stellurgytest machine consumer-info " + at);
        state.requireOk();
        int updatesToCompletion = state.integer("completionTicks") - state.integer("progressTicks");
        requireArranged("the supplied recipe must be pending on an enabled, formed machine",
                state.bool("formed") && state.bool("enabled") && updatesToCompletion > 0);
        int costPerTick = (int) Math.max(state.integer("baseFePerTick") * state.number("multiplier"), 1);
        int charge = Math.multiplyExact(costPerTick, updatesToCompletion);
        Reply first = act("stellurgytest machine consumer-update-with-energy " + at + " " + charge);
        first.requireOk();
        requireArranged("the ordinary power port must hold the entire requested work dose", first.integer("storedBeforeFe") == charge);
        // A dose through the recipe's own remaining work, not a poll that stops when output appears.
        act("stellurgytest tile force-tick " + at + " " + updatesToCompletion).requireOk();
    }

    private java.util.Map<String, Integer> expectedItems(MachineRecipeEndToEndKit.FirstRecipe recipe) {
        java.util.Map<String, Integer> result = new java.util.TreeMap<>();
        for (String raw : Reply.of(recipe.raw).objectArray("outputs")) {
            Reply item = Reply.of(raw);
            result.merge(item.text("item") + ":" + item.integer("meta"), item.integer("count"), Integer::sum);
        }
        return result;
    }

    private java.util.Map<String, Integer> itemsIn(java.util.List<String> ports) throws Exception {
        java.util.Map<String, Integer> result = new java.util.TreeMap<>();
        for (String pos : ports) {
            Reply inventory = read("stellurgytest hatch read " + plot().dim + " " + pos);
            for (String raw : inventory.objectArray("slots")) {
                Reply item = Reply.of(raw);
                result.merge(item.text("item") + ":" + item.integer("meta"), item.integer("count"), Integer::sum);
            }
        }
        return result;
    }
}
