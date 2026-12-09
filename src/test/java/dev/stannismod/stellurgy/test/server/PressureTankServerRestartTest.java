package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/** The world must stop between the write and read; a shared running server cannot provide that boundary. */
@OwnBoot(reason = OwnBoot.Reason.SERVER_RESTART)
public class PressureTankServerRestartTest extends AbstractMechanicsTest {
    @Pins("INV-INFRA-24")
    @RedWitness(together = {
            @RedWitness.Site(member = "TileFluidTank#writeToNBTHelper", at = "fluidTank.writeToNBT(nbtTagCompound);", replacedBy = ""),
            @RedWitness.Site(member = "TileFluidHatch#writeToNBT", at = "fluidTank.writeToNBT(nbt);", replacedBy = "")},
            fails = "a restarted pressure tank must retain its fluid identity", on = "2026-11-27")
    @RedWitness(member = "TileFluidHatch#readFromNBT", at = "fluidTank.readFromNBT(nbt);", replacedBy = "",
            fails = "a restarted pressure tank must retain its fluid identity", on = "2026-11-27")
    @RedWitness(member = "TileFluidHatch#readFromNBT", at = "fluidTank.readFromNBT(nbt);",
            replacedBy = "fluidTank.readFromNBT(nbt); if (fluidTank.getFluid() != null) fluidTank.getFluid().amount = 1;",
            fails = "a restarted pressure tank must retain its fluid amount", on = "2026-11-27")
    @Test
    public void twoDistinctFluidsKeepTheirIdentityAndQuantityAcrossARealServerRestart() throws Exception {
        ServerRoot root = ServerRoot.fresh("pressure-tank-restart-");
        FixtureSite site = Plot.forScenario(0, getClass().getName(), 0, Plot.Lane.DEFAULT).site();
        String[] fluids = {"water", "lava"};
        int[] quantities = {1379, 2301};
        try {
            try (RealDedicatedServerHarness first = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                TestClient client = first.client();
                site.requireClear(command -> Reply.answering(command, client.arrange(command)).raw(), 2, 4,
                        "the isolated pressure tanks have no adjacent fluid column");
                for (int i = 0; i < fluids.length; i++) {
                    String at = site.dim + " " + (site.x + i * 2) + " " + (site.y + 1) + " " + site.z;
                    String place = "stellurgytest place " + at + " stellurgy:liquidTank";
                    Reply.answering(place, client.arrange(place)).requireOk();
                    String fill = "stellurgytest fluid inject " + at + " " + fluids[i] + " " + quantities[i];
                    Reply inserted = Reply.answering(fill, client.arrange(fill));
                    inserted.requireOk();
                    requireArranged("the actual tank must accept all of this scenario's fluid", inserted.integer("filled") == quantities[i]);
                }
            }
            try (RealDedicatedServerHarness second = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                TestClient client = second.client();
                for (int i = 0; i < fluids.length; i++) {
                    String at = site.dim + " " + (site.x + i * 2) + " " + (site.y + 1) + " " + site.z;
                    String load = "stellurgytest chunk forceload " + site.dim + " " + ((site.x + i * 2) >> 4) + " " + (site.z >> 4);
                    Reply.answering(load, client.arrange(load)).requireOk();
                    String inspect = "stellurgytest fluid stored " + at;
                    Reply stored = Reply.answering(inspect, client.read(inspect));
                    requireArranged("the saved block must reload as an actual fluid tank", stored.bool("hasFluid"));
                    Reply tank = Reply.of(stored.objectArray("tanks")[0]);
                    com.google.gson.JsonElement fluid = new com.google.gson.JsonParser().parse(tank.raw()).getAsJsonObject().get("fluid");
                    requireArranged("the tank report must distinguish empty contents from an absent field", fluid != null);
                    assertEquals("a restarted pressure tank must retain its fluid identity", new com.google.gson.JsonPrimitive(fluids[i]), fluid);
                    assertEquals("a restarted pressure tank must retain its fluid amount", quantities[i], tank.integer("amount"));
                }
            }
        } finally {
            root.delete();
        }
    }
}
