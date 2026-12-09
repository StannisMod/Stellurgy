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
import static org.junit.Assert.assertFalse;

/** Station creation and actual terraforming change worlds beyond a shared plot's lifetime. */
@OwnBoot(reason = OwnBoot.Reason.GLOBAL_MUTATION)
public class TerraformingDrillTicketLifetimeTest extends AbstractMechanicsTest {
    private TestClient client;

    @Pins("INV-MBM-05")
    @RedWitness(member = "terraformingdrill#releaseticket", at = "if (ticketLaser != null) ForgeChunkManager.releaseTicket(ticketLaser);", replacedBy = "",
            fails = "moving terraforming work must release its previous ticket", on = "2026-11-27")
    @RedWitness(member = "terraformingdrill#deactivate", at = "releaseticket();", replacedBy = "",
            fails = "controller teardown must release the allocated terraforming ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#checkCanRun",
            at = "drill.deactivate(); setRunning(false); } } else if (redstonePower > 0)",
            replacedBy = "setRunning(false); } } else if (redstonePower > 0)",
            fails = "controller teardown must release the allocated terraforming ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#onDestroy", at = "this.drill.deactivate();", replacedBy = "",
            fails = "controller teardown must release the allocated terraforming ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#onChunkUnload", at = "this.drill.deactivate();", replacedBy = "",
            fails = "controller teardown must release the allocated terraforming ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#invalidate", at = "drill.deactivate();", replacedBy = "",
            fails = "controller teardown must release the allocated terraforming ticket", on = "2026-11-27")
    @Test
    public void realTerraformingWorkReplacesItsTicketAndEveryControllerCallbackReleasesIt() throws Exception {
        ServerRoot root = ServerRoot.fresh("terraforming-drill-ticket-").seed(new GameDirSeed()
                .config("general", "B:laserDrillPlanet", true, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            Reply station = arrange("stellurgytest station create 0");
            station.requireOk();
            Reply location = read("stellurgytest station info " + station.integer("id"));
            int spaceDim = location.integer("stationDim");
            requireArranged("the source space world must load", arrange("stellurgytest dim load " + spaceDim).bool("loaded"));
            String[] callbacks = {"checkCanRun", "onDestroy", "onChunkUnload", "invalidate"};
            for (int region = 0; region < callbacks.length; region++) {
                FixtureSite site = FixtureSite.openAir(spaceDim, location.integer("spawnX") + region * 48, location.integer("spawnZ"));
                for (int cx = (site.x - 16) >> 4; cx <= (site.x + 16) >> 4; cx++) {
                    for (int cz = (site.z - 16) >> 4; cz <= (site.z + 16) >> 4; cz++) {
                        arrange("stellurgytest chunk forceload " + spaceDim + " " + cx + " " + cz).requireOk();
                    }
                }
                site.requireClear(command -> arrange(command).raw(), 12, 3, "the complete drill stands in open space");
                Reply built = arrange("stellurgytest fixture multiblock orbital-laser-drill " + spaceDim + " " + site.x + " " + site.y + " " + site.z);
                built.requireOk();
                for (int[] port : built.blockPosArray("powerPositions")) {
                    arrange("stellurgytest place " + spaceDim + " " + port[0] + " " + port[1] + " " + port[2] + " libvulpes:forgepowerinput").requireOk();
                }
                int[] pos = built.blockPos("controllerPos");
                String at = spaceDim + " " + pos[0] + " " + pos[1] + " " + pos[2];
                Reply assembled = act("stellurgytest machine try-complete " + at);
                assembled.requireOk();
                requireArranged("the real structure must complete", assembled.bool("isComplete"));
                Reply energy = arrange("stellurgytest machine drill-energy " + at + " 1");
                energy.requireOk();
                requireArranged("ordinary ports must retain one RF", energy.integer("storedRf") == 1);
                act("stellurgytest player ensure-fake " + spaceDim + " " + pos[0] + " " + (pos[1] + 3) + " " + pos[2]).requireOk();
                int mode = dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill.MODE.T_FORM.ordinal();
                act("stellurgytest client machine " + at + " 14 int:" + mode + " int:0 int:0").requireOk();
                Reply selected = read("stellurgytest machine drill-info " + at);
                selected.requireOk();
                requireArranged("the real mode packet must select the actual terraforming strategy",
                        "T_FORM".equals(selected.text("mode")) && selected.text("strategy").equals(
                                "dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.terraformingdrill"));
                for (int position = 0; position < 24; position++) {
                    arrange("stellurgytest machine drill-terraform-queue " + at + " "
                            + (4096 + region * 64 + (position % 2) * 16) + " 4096").requireOk();
                }
                String power = spaceDim + " " + pos[0] + " " + pos[1] + " " + (pos[2] - 1);
                arrange("stellurgytest place " + power + " minecraft:redstone_block").requireOk();
                act("stellurgytest machine drill-check " + at).requireOk();
                act("stellurgytest machine drill-operation " + at).requireOk();
                Reply active = read("stellurgytest machine drill-info " + at);
                active.requireOk();
                requireArranged("real terraforming work must allocate and force a ticket with a live laser",
                        active.bool("ticketReadable") && active.bool("allocatedNow") && active.bool("forcedNow")
                                && active.bool("laserPresent") && !active.bool("laserDeadNow"));
                requireArranged("automatic operations must remain disabled while explicit operations run",
                        active.bool("running") && !active.bool("hasOperationPower"));
                Reply moved = act("stellurgytest machine drill-operation " + at);
                moved.requireOk();
                requireArranged("the replaced ticket must remain observable by identity", moved.bool("ticketReadable") && moved.bool("allocatedBefore"));
                assertFalse("moving terraforming work must release its previous ticket", moved.bool("allocatedNow"));
                Reply current = read("stellurgytest machine drill-info " + at);
                current.requireOk();
                requireArranged("the replacement ticket must actually be allocated", current.bool("allocatedNow") && current.bool("forcedNow"));
                Reply stopped;
                if ("checkCanRun".equals(callbacks[region])) {
                    arrange("stellurgytest place " + power + " minecraft:air").requireOk();
                    stopped = act("stellurgytest machine drill-check " + at);
                } else {
                    stopped = act("stellurgytest machine drill-callback " + at + " " + callbacks[region]);
                }
                stopped.requireOk();
                requireArranged("the teardown allocation reading must remain available", stopped.bool("ticketReadable"));
                assertFalse("controller teardown must release the allocated terraforming ticket: " + callbacks[region], stopped.bool("allocatedNow"));
            }
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
