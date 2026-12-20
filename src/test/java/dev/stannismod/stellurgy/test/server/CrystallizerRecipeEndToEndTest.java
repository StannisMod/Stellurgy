package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

/**
 * Crystallizer end-to-end recipe contract.
 */
public class CrystallizerRecipeEndToEndTest extends AbstractSharedServerTest {

    @Pins("INV-MBM-15")
    @RedWitness(member = "TileCrystallizer#onRunningPoweredTick", at = "if (isGravityWithinBounds())",
            replacedBy = "if (Boolean.TRUE)", fails = "gravity must block accrual", on = "2026-11-27")
    @RedWitness(member = "TileCrystallizer#onRunningPoweredTick", at = "super.onRunningPoweredTick();",
            replacedBy = "", fails = "gravity must permit accrual", on = "2026-11-27")
    @RedWitness(member = "TileCrystallizer#isGravityWithinBounds",
            at = "return StellurgyConfiguration.getCurrentConfig().crystalliserMaximumGravity > DimensionManager.getInstance().getDimensionProperties(world.provider.getDimension()).getGravitationalMultiplier();",
            replacedBy = "return StellurgyConfiguration.getCurrentConfig().crystalliserMaximumGravity >= DimensionManager.getInstance().getDimensionProperties(world.provider.getDimension()).getGravitationalMultiplier();",
            fails = "gravity must block accrual", on = "2026-11-27")
    @RedWitness(member = "TileCrystallizer#isGravityWithinBounds", at = "return true;",
            replacedBy = "return false;", fails = "gravity must permit accrual", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.Wait(
            shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.STIMULUS,
            at = "for (int region = 0; region < limits.length; region++)",
            why = "Each region supplies a fresh registered recipe under a different gravity limit; every iteration is a new stimulus.")
    @Test
    public void theGravityLimitGatesActualPoweredRecipeAccrual() throws Exception {
        String original = read("stellurgytest config get crystalliserMaximumGravity").text("value");
        float gravity = Float.parseFloat(read("stellurgytest dim info 0").text("gravity"));
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("a positive finite surface gravity",
                Float.isFinite(gravity) && gravity > 0);
        float[] limits = {Math.nextDown(gravity), gravity, Math.nextUp(gravity), 0f};
        java.util.List<String> held = new java.util.ArrayList<>();
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                command -> read(command).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceWorld(
                        client(), 0, ticks), evictionReports());
        try {
            for (int region = 0; region < limits.length; region++) {
                int x = 720 + region * 16;
                int y = 70;
                int z = 720;
                for (int chunkX = (x - 2) >> 4; chunkX <= (x + 2) >> 4; chunkX++) {
                    for (int chunkZ = (z - 2) >> 4; chunkZ <= (z + 2) >> 4; chunkZ++) {
                        String chunk = "0 " + chunkX + " " + chunkZ;
                        if (!held.contains(chunk)) {
                            arrange("stellurgytest chunk forceload " + chunk).requireOk();
                            held.add(chunk);
                        }
                    }
                }
                arrange("stellurgytest config set crystalliserMaximumGravity " + limits[region]).requireOk();
                MachineRecipeEndToEndKit.FixturePositions positions = MachineRecipeEndToEndKit.placeFixture(
                        client(), "crystallizer", x, y, z);
                MachineRecipeEndToEndKit.assertFixtureValidates(client(), x, y, z, "gravity fixture", positions.fullResp);
                MachineRecipeEndToEndKit.FirstRecipe recipe = MachineRecipeEndToEndKit.supplyFirstRecipe(
                        client(), "crystallizer", "TileCrystallizer", positions);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the registered recipe has measurable progress",
                        recipe.time > 1);
                arrange("stellurgytest energy inject 0 " + positions.firstPower() + " 10000000").requireOk();
                long mark = events.mark();
                arrange("stellurgytest machine set-enabled 0 " + x + " " + y + " " + z + " true").requireOk();
                dev.stannismod.stellurgy.test.Reply tick = dev.stannismod.stellurgy.test.Reply.of(events.awaitRecordWithFields(mark, "crystallizer_powered_tick",
                        "the supplied controller must reach its actual powered tick", 200,
                        "dim", "0", "x", Integer.toString(x), "y", Integer.toString(y), "z", Integer.toString(z)));
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the tick must use the arranged gravity limit",
                        Float.parseFloat(tick.text("limit")) == limits[region]
                                && Float.parseFloat(tick.text("gravity")) == gravity);
                if (region < 2) {
                    org.junit.Assert.assertEquals("gravity must block accrual at or above the configured limit: " + tick.raw(),
                            tick.integer("before"), tick.integer("after"));
                } else {
                    org.junit.Assert.assertTrue("gravity must permit accrual below the limit or with the gate disabled: " + tick.raw(),
                            tick.integer("after") != tick.integer("before"));
                }
                arrange("stellurgytest machine set-enabled 0 " + x + " " + y + " " + z + " false").requireOk();
            }
        } finally {
            arrange("stellurgytest config set crystalliserMaximumGravity " + original).requireOk();
            for (String chunk : held) arrange("stellurgytest chunk release " + chunk).requireOk();
        }
    }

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
