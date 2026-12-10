package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertFalse;

/** The station and its realized space world cannot be rolled back for a sibling scenario. */
@OwnBoot(reason = OwnBoot.Reason.GLOBAL_MUTATION)
public class OrbitalDrillTicketLifetimeTest extends AbstractMechanicsTest {
    private TestClient client;

    @Pins("INV-MBM-05")
    @RedWitness(member = "MiningDrill#deactivate", at = "ForgeChunkManager.releaseTicket(ticketLaser);", replacedBy = "",
            fails = "controller teardown must release the allocated mining ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#checkCanRun",
            at = "drill.deactivate(); setRunning(false); } } else if (redstonePower > 0)",
            replacedBy = "setRunning(false); } } else if (redstonePower > 0)",
            fails = "controller teardown must release the allocated mining ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#onDestroy", at = "this.drill.deactivate();", replacedBy = "",
            fails = "controller teardown must release the allocated mining ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#onChunkUnload", at = "this.drill.deactivate();", replacedBy = "",
            fails = "controller teardown must release the allocated mining ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#invalidate", at = "drill.deactivate();", replacedBy = "",
            fails = "controller teardown must release the allocated mining ticket", on = "2026-11-27")
    @Test
    public void miningStrategyReleasesItsTicketAtEveryControllerCallback() throws Exception {
        ServerRoot root = ServerRoot.fresh("orbital-drill-ticket-").seed(new GameDirSeed()
                .config("general", "B:laserDrillPlanet", true, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            Reply station = arrange("stellurgytest station create 0");
            station.requireOk();
            Reply location = read("stellurgytest station info " + station.integer("id"));
            int spaceDim = location.integer("stationDim");
            requireArranged("the drill's source dimension must load", arrange("stellurgytest dim load " + spaceDim).bool("loaded"));
            String[] actions = {"checkCanRun", "onDestroy", "onChunkUnload", "invalidate"};
            for (int region = 0; region < actions.length; region++) {
                FixtureSite site = FixtureSite.openAir(spaceDim, location.integer("spawnX") + region * 48,
                        location.integer("spawnZ"));
                for (int cx = (site.x - 16) >> 4; cx <= (site.x + 16) >> 4; cx++) {
                    for (int cz = (site.z - 16) >> 4; cz <= (site.z + 16) >> 4; cz++) {
                        arrange("stellurgytest chunk forceload " + spaceDim + " " + cx + " " + cz).requireOk();
                    }
                }
                site.requireClear(command -> arrange(command).raw(), 12, 3,
                        "the orbital drill structure and its power source stand in open space");
                Reply built = arrange("stellurgytest fixture multiblock orbital-laser-drill " + spaceDim + " " + site.x + " " + site.y + " " + site.z);
                built.requireOk();
                for (int[] power : built.blockPosArray("powerPositions")) {
                    arrange("stellurgytest place " + spaceDim + " " + power[0] + " " + power[1] + " " + power[2]
                            + " libvulpes:forgepowerinput").requireOk();
                }
                int[] controller = built.blockPos("controllerPos");
                String at = spaceDim + " " + controller[0] + " " + controller[1] + " " + controller[2];
                Reply assembled = act("stellurgytest machine try-complete " + at);
                assembled.requireOk();
                requireArranged("the actual orbital drill structure must complete: " + assembled.raw(), assembled.bool("isComplete"));
                Reply supplied = arrange("stellurgytest machine drill-energy " + at + " 1");
                supplied.requireOk();
                requireArranged("the actual integrated batteries must accept one RF: " + supplied.raw(), supplied.integer("storedRf") == 1);
                String redstoneAt = spaceDim + " " + controller[0] + " " + controller[1] + " " + (controller[2] - 1);
                arrange("stellurgytest place " + redstoneAt + " minecraft:redstone_block").requireOk();
                act("stellurgytest machine drill-check " + at).requireOk();
                Reply active = read("stellurgytest machine drill-info " + at);
                active.requireOk();
                requireArranged("the selected actual mining strategy must own an allocated, forced ticket and live laser",
                        active.bool("ticketReadable") && active.bool("allocatedNow") && active.bool("forcedNow")
                                && active.bool("laserPresent") && !active.bool("laserDeadNow"));
                requireArranged("the running job must stay below operation power so it cannot finish before teardown",
                        active.bool("running") && !active.bool("hasOperationPower"));
                Reply outcome;
                if ("checkCanRun".equals(actions[region])) {
                    arrange("stellurgytest place " + redstoneAt + " minecraft:air").requireOk();
                    outcome = act("stellurgytest machine drill-check " + at);
                } else {
                    outcome = act("stellurgytest machine drill-callback " + at + " " + actions[region]);
                }
                outcome.requireOk();
                requireArranged("the callback's allocation observation must remain readable", outcome.bool("ticketReadable"));
                assertFalse("controller teardown must release the allocated mining ticket: " + actions[region], outcome.bool("allocatedNow"));
            }
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
