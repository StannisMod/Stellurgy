package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class MachineRecipeSpeedFloorTest extends AbstractMechanicsTest {
    private TestClient client;

    @Pins("INV-LVP-12")
    @RedWitness(member = "TileMultiPowerConsumer#replaceStandardBlock",
            at = "timeMultiplier *= getTimeMultiplierForBlock(state, tile);",
            replacedBy = "timeMultiplier = getTimeMultiplierForBlock(state, tile);",
            fails = "recipe duration must use the product of every installed accelerating coil", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#deconstructMultiBlock", at = "timeMultiplier = 1f;", replacedBy = "",
            fails = "reforming the same coils must not multiply in the previous formation", on = "2026-11-27")
    @RedWitness(member = "TileMultiblockMachine#onInventoryUpdated",
            at = "Math.max((int)(getTimeMultiplierForRecipe(recipe)*recipe.getTime()), 1)",
            replacedBy = "(int)(getTimeMultiplierForRecipe(recipe)*recipe.getTime())",
            fails = "an accelerated one-tick recipe must still have one tick of work", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#onRunningPoweredTick", at = "currentTime++;", replacedBy = "",
            fails = "an accelerated one-tick recipe must still have one tick of work", on = "2026-11-27")
    @Test
    public void acceleratingCellsMultiplyOncePerFormationAndRecipeTimeHasAOneTickFloor() throws Exception {
        int longRecipeTicks = 1000;
        int shortRecipeTicks = 1;
        float iridiumCoilTimeFactor = 0.5f;
        String xml = "<Recipes useDefault=\"false\">\n"
                + "  <Recipe timeRequired=\"" + longRecipeTicks + "\" power=\"10\">\n"
                + "    <input><itemStack>minecraft:stone;1;0</itemStack></input>\n"
                + "    <output><itemStack>minecraft:cobblestone;1;0</itemStack></output>\n"
                + "  </Recipe>\n"
                + "  <Recipe timeRequired=\"" + shortRecipeTicks + "\" power=\"10\">\n"
                + "    <input><itemStack>minecraft:dirt;1;0</itemStack></input>\n"
                + "    <output><itemStack>minecraft:gravel;1;0</itemStack></output>\n"
                + "  </Recipe>\n</Recipes>\n";
        GameDirSeed seed = new GameDirSeed().electricArcFurnaceRecipes(xml, getClass());
        requireArranged("a recipe-only start must be recognized as nonempty", !seed.isEmpty());
        ServerRoot root = ServerRoot.fresh("machine-recipe-speed-").seed(seed);
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            Reply longRecipe = read("stellurgytest machine recipe-info TileElectricArcFurnace 0");
            Reply shortRecipe = read("stellurgytest machine recipe-info TileElectricArcFurnace 1");
            requireArranged("both recipe lookups must provide their actual data",
                    !longRecipe.has("error") && !shortRecipe.has("error")
                            && longRecipe.has("time") && shortRecipe.has("time"));
            requireArranged("the actual startup loader must install both declared recipes, not a default recipe",
                    longRecipe.integer("time") == longRecipeTicks && shortRecipe.integer("time") == shortRecipeTicks
                            && "minecraft:stone".equals(Reply.of(longRecipe.objectArray("ingredients")[0]).text("item"))
                            && "minecraft:dirt".equals(Reply.of(shortRecipe.objectArray("ingredients")[0]).text("item"))
                            && "minecraft:cobblestone".equals(Reply.of(longRecipe.objectArray("outputs")[0]).text("item"))
                            && "minecraft:gravel".equals(Reply.of(shortRecipe.objectArray("outputs")[0]).text("item")));
            FixtureSite site = FixtureSite.openAir(0, 4096, 4096);
            for (int cx = (site.x - 16) >> 4; cx <= (site.x + 16) >> 4; cx++) {
                for (int cz = (site.z - 16) >> 4; cz <= (site.z + 16) >> 4; cz++) {
                    arrange("stellurgytest chunk forceload 0 " + cx + " " + cz).requireOk();
                }
            }
            site.requireClear(command -> arrange(command).raw(), 8, 12, "the actual arc furnace and all coils fit in open air");
            MachineRecipeEndToEndKit.FixturePositions ports = MachineRecipeEndToEndKit.placeFixture(client, "arc-furnace", site.x, site.y, site.z);
            Reply built = Reply.of(ports.fullResp);
            Reply coil = read("stellurgytest machine first-ore-block coilIridium");
            coil.requireOk();
            float expectedFactor = 1f;
            int acceleratingCells = 0;
            for (String raw : built.objectArray("oreCells")) {
                Reply cell = Reply.of(raw);
                // The producer always writes ore for these cells:
                // TestProbeCommand.java:22136 (2026-11-27).
                if (!"blockCoil".equals(cell.text("ore"))) continue;
                int[] pos = cell.requireBlockPos("pos");
                arrange("stellurgytest place 0 " + pos[0] + " " + pos[1] + " " + pos[2] + " "
                        + coil.text("block") + " " + coil.integer("meta")).requireOk();
                expectedFactor *= iridiumCoilTimeFactor;
                acceleratingCells++;
            }
            requireArranged("the fixture must exercise several simultaneous accelerating cells", acceleratingCells > 1);
            for (String power : ports.powerPositions) arrange("stellurgytest place 0 " + power + " libvulpes:forgepowerinput").requireOk();
            String at = "0 " + site.x + " " + site.y + " " + site.z;
            Reply formed = act("stellurgytest machine try-complete " + at);
            formed.requireOk();
            requireArranged("the actual furnace must accept these installed coils", formed.bool("isComplete"));
            act("stellurgytest machine consumer-update-with-energy " + at + " 0").requireOk();
            arrange("stellurgytest hatch fill 0 " + ports.firstInput() + " 0 minecraft:stone 1 0").requireOk();
            arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
            Reply started = read("stellurgytest machine consumer-info " + at);
            assertEquals("recipe duration must use the product of every installed accelerating coil",
                    (int) (longRecipeTicks * expectedFactor), started.integer("completionTicks"));
            String plug = "0 " + ports.firstPower();
            arrange("stellurgytest place " + plug + " minecraft:air").requireOk();
            requireArranged("breaking the integrated plug must actually deconstruct this controller",
                    !read("stellurgytest machine consumer-info " + at).bool("formed"));
            arrange("stellurgytest place " + plug + " libvulpes:forgepowerinput").requireOk();
            Reply rebuilt = act("stellurgytest machine try-complete " + at);
            rebuilt.requireOk();
            requireArranged("the same controller and coils must form again", rebuilt.bool("isComplete"));
            arrange("stellurgytest hatch fill 0 " + ports.firstInput() + " 0 minecraft:stone 1 0").requireOk();
            arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
            assertEquals("reforming the same coils must not multiply in the previous formation",
                    (int) (longRecipeTicks * expectedFactor), read("stellurgytest machine consumer-info " + at).integer("completionTicks"));
            arrange("stellurgytest place " + plug + " minecraft:air").requireOk();
            arrange("stellurgytest place " + plug + " libvulpes:forgepowerinput").requireOk();
            Reply shortFormation = act("stellurgytest machine try-complete " + at);
            shortFormation.requireOk();
            requireArranged("the short-recipe furnace must re-form", shortFormation.bool("isComplete"));
            arrange("stellurgytest hatch fill 0 " + ports.firstInput() + " 0 minecraft:dirt 1 0").requireOk();
            arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
            Reply shortStarted = read("stellurgytest machine consumer-info " + at);
            int oneStepChargeFe = (int) Math.max(shortRecipe.integer("power") * shortStarted.number("multiplier"), 1);
            act("stellurgytest machine consumer-update-with-energy " + at + " " + oneStepChargeFe).requireOk();
            Reply output = read("stellurgytest hatch read 0 " + ports.firstOutput());
            String[] delivered = output.objectArray("slots");
            org.junit.Assert.assertTrue("an accelerated one-tick recipe must still have one tick of work: started="
                            + shortStarted.raw() + "; output=" + output.raw(),
                    shortStarted.integer("completionTicks") == 1 && delivered.length == 1
                            && "minecraft:gravel".equals(Reply.of(delivered[0]).text("item"))
                            && Reply.of(delivered[0]).integer("meta") == 0 && Reply.of(delivered[0]).integer("count") == 1);
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
