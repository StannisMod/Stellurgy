package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class RailgunPoweredUpdateRegressionTest extends AbstractMechanicsTest {
    private TestClient client;

    @dev.stannismod.stellurgy.test.contract.Pins("INV-LVP-14")
    @RedWitness(member = "TileRailgun#onRunningPoweredTick", at = "useEnergy(usedPowerPerTick());", replacedBy = ";",
            fails = "a funded ordinary railgun update must deliver cargo and pay the scaled cost", on = "2026-12-09")
    @Test
    public void aFundedOrdinaryUpdateMustDeliverCargoAndPayTheStartupScaledCost() throws Exception {
        int multiplier = 3;
        int cargoCount = 16;
        ServerRoot root = ServerRoot.fresh("railgun-powered-update-").seed(new GameDirSeed()
                .libVulpesConfig("general", "I:PowerMultiplier", multiplier, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            Reply[] fixtures = new Reply[2];
            String[] controllers = new String[2];
            for (int end = 0; end < 2; end++) {
                FixtureSite site = FixtureSite.openAir(0, 4096 + end * 40000, 4096);
                for (int cx = (site.x - 16) >> 4; cx <= (site.x + 16) >> 4; cx++) {
                    for (int cz = (site.z - 16) >> 4; cz <= (site.z + 16) >> 4; cz++) {
                        arrange("stellurgytest chunk forceload 0 " + cx + " " + cz).requireOk();
                    }
                }
                site.requireClear(command -> arrange(command).raw(), 12, 16, "both railguns stand clear of terrain");
                fixtures[end] = arrange("stellurgytest fixture multiblock railgun 0 " + site.x + " " + site.y + " " + site.z);
                fixtures[end].requireOk();
                int[] pos = fixtures[end].requireBlockPos("controllerPos");
                controllers[end] = "0 " + pos[0] + " " + pos[1] + " " + pos[2];
                Reply complete = act("stellurgytest machine try-complete " + controllers[end]);
                complete.requireOk();
                requireArranged("each real railgun must assemble", complete.bool("isComplete"));
                act("stellurgytest machine consumer-update-with-energy " + controllers[end] + " 0").requireOk();
            }
            String cargoRoute = controllers[0] + " " + controllers[1] + " minecraft:cobblestone " + cargoCount;
            Reply prepared = arrange("stellurgytest infra railgun-prepare-cargo " + cargoRoute);
            prepared.requireOk();
            requireArranged("the source must have a programmed linker and cargo in an integrated input",
                    prepared.bool("linkerSet") && prepared.bool("loadedInput") && prepared.integer("inPortCount") > 0);
            arrange("stellurgytest machine set-enabled " + controllers[0] + " true").requireOk();
            Reply ready = read("stellurgytest machine consumer-info " + controllers[0]);
            ready.requireOk();
            requireArranged("the startup multiplier must reach the formed and enabled source",
                    ready.bool("formed") && ready.bool("enabled") && ready.number("multiplier") == multiplier);
            int scaledCost = Math.multiplyExact(ready.integer("baseFePerTick"), multiplier);
            requireArranged("the chosen same-world separation must make the scaled cost the smaller distance cap",
                    40000L * 10 + 50000 >= scaledCost);
            Reply update = act("stellurgytest machine consumer-update-with-energy " + controllers[0] + " " + scaledCost);
            update.requireOk();
            requireArranged("the actual ports must hold the exact charge before an active ordinary update",
                    update.bool("runningBefore") && update.bool("formedBefore") && update.integer("storedBeforeFe") == scaledCost);
            int[] input = fixtures[0].requireBlockPos("inputPos");
            int[] output = fixtures[1].requireBlockPos("outputPos");
            Reply sourceAfter = read("stellurgytest hatch read 0 " + input[0] + " " + input[1] + " " + input[2]);
            Reply targetAfter = read("stellurgytest hatch read 0 " + output[0] + " " + output[1] + " " + output[2]);
            Reply control = act("stellurgytest infra railgun-fire " + cargoRoute);
            control.requireOk();
            requireArranged("the same assembled pair and cargo must pass the actual transfer path as a positive control",
                    control.bool("fired") && control.integer("srcInputRemaining") == 0 && control.integer("destMatched") >= cargoCount);
            assertTrue("a funded ordinary railgun update must deliver cargo and pay the scaled cost: update=" + update.raw()
                            + "; source=" + sourceAfter.raw() + "; target=" + targetAfter.raw(),
                    sourceAfter.arrayLength("slots") == 0 && targetAfter.arrayLength("slots") > 0
                            && update.integer("storedBeforeFe") - update.integer("storedAfterFe") == scaledCost);
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
