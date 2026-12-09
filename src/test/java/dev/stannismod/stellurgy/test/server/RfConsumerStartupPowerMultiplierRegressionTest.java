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
public class RfConsumerStartupPowerMultiplierRegressionTest extends AbstractMechanicsTest {
    private TestClient client;

    @dev.stannismod.stellurgy.test.contract.Pins("INV-LVP-14")
    @RedWitness(verdict = "underfunded operations preserve charge and room gases",
            member = "TileEntityRFConsumer#update", at = "if(hasEnoughEnergy(costPerOperationFe)) {",
            replacedBy = "if(Boolean.TRUE) {",
            fails = "underfunded RF operations must preserve charge and room gases", on = "2026-12-09")
    @RedWitness(verdict = "a funded operation spends its startup-scaled admission cost",
            member = "TileEntityRFConsumer#update", at = "this.energy.extractEnergy(costPerOperationFe, false);",
            replacedBy = "this.energy.extractEnergy(getPowerPerOperation(), false);",
            fails = "a real RF consumer operation must spend its startup-scaled admission cost", on = "2026-12-09")
    @Test
    public void actualRegenerationMustSpendTheSameScaledCostThatAdmitsItsOperation() throws Exception {
        int multiplier = 3;
        int baseCostFe = 1000;
        // A complete local operation period, not a poll for a desired result (TileAirRecirculator#canPerformFunction).
        int operationPeriodUpdates = 20;
        ServerRoot root = ServerRoot.fresh("rf-consumer-power-multiplier-").seed(new GameDirSeed()
                .libVulpesConfig("general", "I:PowerMultiplier", multiplier, getClass())
                .config("\"oxygen system\"", "I:lifeSupportRecirculatorPower", baseCostFe, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            FixtureSite site = FixtureSite.openAir(0, 4096, 4096);
            for (int cx = (site.x - 16) >> 4; cx <= (site.x + 16) >> 4; cx++) {
                for (int cz = (site.z - 16) >> 4; cz <= (site.z + 16) >> 4; cz++) {
                    arrange("stellurgytest chunk forceload 0 " + cx + " " + cz).requireOk();
                }
            }
            site.requireClear(command -> arrange(command).raw(), 8, 10, "a small sealed room holds the actual recirculator");
            int x = site.x, y = site.y + 2, z = site.z;
            arrange("stellurgytest fill 0 " + (x - 2) + " " + (y - 1) + " " + (z - 2) + " "
                    + (x + 2) + " " + (y + 3) + " " + (z + 2) + " minecraft:stone").requireOk();
            arrange("stellurgytest fill 0 " + (x - 1) + " " + (y + 1) + " " + (z - 1) + " "
                    + (x + 1) + " " + (y + 2) + " " + (z + 1) + " minecraft:air").requireOk();
            String vent = "0 " + x + " " + y + " " + z;
            String recirculator = "0 " + (x + 1) + " " + y + " " + z;
            arrange("stellurgytest place " + vent + " stellurgy:oxygenvent").requireOk();
            arrange("stellurgytest place " + recirculator + " stellurgy:airrecirculator").requireOk();
            arrange("stellurgytest energy inject " + vent + " 100000").requireOk();
            act("stellurgytest tile force-tick " + vent + " 1").requireOk();
            Reply sealed = arrange("stellurgytest vent reseal " + vent);
            sealed.requireOk();
            requireArranged("the room must have an actual sealed zone", sealed.bool("sealed") && sealed.integer("blobSize") > 0);
            long ppm = dev.stannismod.stellurgy.atmosphere.AirState.PER_PPM;
            arrange("stellurgytest vent setair " + vent + " " + (790000L * ppm) + " "
                    + (60000L * ppm) + " " + (150000L * ppm)).requireOk();
            Reply blocked = act("stellurgytest machine recirculator-cycle-with-energy " + recirculator + " "
                    + Math.multiplyExact(baseCostFe, multiplier - 1) + " " + operationPeriodUpdates);
            blocked.requireOk();
            requireArranged("the actual startup file and cost configuration must reach the placed RF consumer",
                    blocked.number("multiplier") == multiplier && blocked.integer("baseFePerOperation") == baseCostFe
                            && blocked.longInteger("co2Before") > 0);
            assertTrue("underfunded RF operations must preserve charge and room gases: " + blocked.raw(),
                    blocked.integer("storedAfterFe") == blocked.integer("storedBeforeFe")
                            && blocked.longInteger("co2After") == blocked.longInteger("co2Before")
                            && blocked.longInteger("oxygenAfter") == blocked.longInteger("oxygenBefore"));
            int scaledCostFe = Math.multiplyExact(baseCostFe, multiplier);
            Reply funded = act("stellurgytest machine recirculator-cycle-with-energy " + recirculator + " "
                    + scaledCostFe + " " + operationPeriodUpdates);
            funded.requireOk();
            requireArranged("the positive control must actually regenerate its served room's gas",
                    funded.integer("storedBeforeFe") == scaledCostFe && funded.longInteger("co2After") < funded.longInteger("co2Before")
                            && funded.longInteger("oxygenAfter") > funded.longInteger("oxygenBefore"));
            assertTrue("a real RF consumer operation must spend its startup-scaled admission cost: " + funded.raw(),
                    funded.integer("storedBeforeFe") - funded.integer("storedAfterFe") == scaledCostFe);
        } finally {
            root.delete();
        }
    }

    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
