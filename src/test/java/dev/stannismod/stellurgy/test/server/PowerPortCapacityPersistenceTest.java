package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/** The multiplier is assigned during postInit from the startup configuration. */
@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class PowerPortCapacityPersistenceTest extends AbstractMechanicsTest {
    private TestClient client;
    @Pins("INV-LVP-24")
    @RedWitness(member = "TilePlugBase#getMaxEnergy", at = "Math.pow(10,teir)", replacedBy = "Math.pow(2,teir)",
            fails = "capacity must follow tier and the startup multiplier", on = "2026-11-27")
    @RedWitness(member = "TilePlugBase#getMaxEnergy", at = "*10000", replacedBy = "*1000",
            fails = "capacity must follow tier and the startup multiplier", on = "2026-11-27")
    @RedWitness(member = "TilePlugBase#getMaxEnergy", at = "* energy_multiplier", replacedBy = "",
            fails = "capacity must follow tier and the startup multiplier", on = "2026-11-27")
    @RedWitness(member = "TilePlugBase#readFromNBT", at = "storage.readFromNBT(nbt);", replacedBy = "",
            fails = "the saved capacity must override the tier formula after reload", on = "2026-11-27")
    @RedWitness(member = "UniversalBattery#writeToNBT", at = "nbt.setInteger(\"maxEnergy\", this.maxEnergy);", replacedBy = "",
            fails = "the saved capacity must override the tier formula after reload", on = "2026-11-27")
    @RedWitness(member = "UniversalBattery#readFromNBT", at = "this.maxEnergy = nbt.getInteger(\"maxEnergy\");", replacedBy = "",
            fails = "the saved capacity must override the tier formula after reload", on = "2026-11-27")
    @Test
    public void startupMultiplierScalesEachTierAndPersistedCapacityOverridesIt() throws Exception {
        ServerRoot root = ServerRoot.fresh("power-port-capacity-").seed(new GameDirSeed()
                .config("general", "D:blockEnergyHatchCapacityMultiplier", 2.5, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            assertEquals("capacity must follow tier and the startup multiplier", 25000,
                    read("stellurgytest machine plug-construct").integer("capacityRf"));
            FixtureSite site = Plot.forScenario(0, getClass().getName(), 0, Plot.Lane.DEFAULT).site();
            site.requireClear(command -> Reply.answering(command, client.arrange(command)).raw(), 2, 4,
                    "the power port must stand alone without a neighbouring energy source");
            String at = "0 " + site.x + " " + site.y + " " + site.z;
            arrange("stellurgytest place " + at + " libvulpes:forgepowerinput").requireOk();
            int expected = 25000;
            for (int tier = 0; tier <= 3; tier++, expected *= 10) {
                Reply set = arrange("stellurgytest machine plug-tier " + at + " " + tier);
                set.requireOk();
                assertEquals("capacity must follow tier and the startup multiplier", expected, set.integer("capacityRf"));
                int persistedCapacity = expected + 137;
                Reply saved = arrange("stellurgytest machine plug-capacity " + at + " " + persistedCapacity);
                saved.requireOk();
                requireArranged("the saved override must differ from the constructed capacity", saved.integer("capacityRf") == persistedCapacity);
                Reply cycle = arrange("stellurgytest chunk cycle 0 " + (site.x >> 4) + " " + (site.z >> 4));
                cycle.requireOk();
                requireArranged("the port chunk must really unload and reload", cycle.bool("dropped") && cycle.bool("reloaded") && !cycle.bool("sameInstance"));
                Reply loaded = read("stellurgytest machine plug-info " + at);
                loaded.requireOk();
                assertEquals("the saved capacity must override the tier formula after reload", persistedCapacity, loaded.integer("capacityRf"));
            }
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
}
