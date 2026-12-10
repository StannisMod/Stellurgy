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

/** Actual block, chunk and world disposal cannot be rolled back inside a shared plot. */
@OwnBoot(reason = OwnBoot.Reason.GLOBAL_MUTATION)
public class OrbitalDrillWorldTeardownTest extends AbstractMechanicsTest {
    private TestClient client;

    @Pins("INV-MBM-05")
    @RedWitness(member = "MiningDrill#deactivate", at = "ForgeChunkManager.releaseTicket(ticketLaser);", replacedBy = "",
            fails = "world teardown must release the drill's allocated ticket", on = "2026-11-27")
    @RedWitness(member = "terraformingdrill#deactivate", at = "releaseticket();", replacedBy = "",
            fails = "world teardown must release the drill's allocated ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#invalidate", at = "drill.deactivate();", replacedBy = "",
            fails = "world teardown must release the drill's allocated ticket", on = "2026-11-27")
    @RedWitness(member = "TileOrbitalLaserDrill#onChunkUnload", at = "this.drill.deactivate();", replacedBy = "",
            fails = "world teardown must release the drill's allocated ticket", on = "2026-11-27")
    @Test
    public void removingTheBlockOrUnloadingItsChunkReleasesBothStrategies() throws Exception {
        runDisposals(new String[]{"block", "chunk", "block", "chunk"}, new boolean[]{false, false, true, true});
    }

    @Pins("INV-MBM-05")
    @RedWitness(member = "PlanetEventHandler#worldUnloadEvent", at = "tile.onChunkUnload();", replacedBy = "",
            fails = "world teardown must release the drill's allocated ticket", on = "2026-12-09")
    @Test
    public void unloadingTheSourceDimensionReleasesItsCrossWorldTickets() throws Exception {
        runDisposals(new String[]{"dimension"}, new boolean[]{false});
    }

    @Pins("INV-MBM-05")
    @RedWitness(member = "PlanetEventHandler#worldUnloadEvent", at = "tile.onChunkUnload();", replacedBy = "",
            fails = "world teardown must release the drill's allocated ticket", on = "2026-12-09")
    @Test
    public void unloadingTheSourceDimensionReleasesItsTerraformingTicket() throws Exception {
        runDisposals(new String[]{"dimension"}, new boolean[]{true});
    }

    private void runDisposals(String[] actions, boolean[] terraforming) throws Exception {
        ServerRoot root = ServerRoot.fresh("drill-world-teardown-").seed(new GameDirSeed()
                .config("general", "B:laserDrillPlanet", true, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            for (int region = 0; region < actions.length; region++) {
                Reply station = arrange("stellurgytest station create 0");
                station.requireOk();
                Reply location = read("stellurgytest station info " + station.integer("id"));
                int spaceDim = location.integer("stationDim");
                requireArranged("the actual source world must load", arrange("stellurgytest dim load " + spaceDim).bool("loaded"));
                FixtureSite site = FixtureSite.openAir(spaceDim, location.integer("spawnX"), location.integer("spawnZ"));
                for (int cx = (site.x - 16) >> 4; cx <= (site.x + 16) >> 4; cx++) {
                    for (int cz = (site.z - 16) >> 4; cz <= (site.z + 16) >> 4; cz++) {
                        arrange("stellurgytest chunk forceload " + spaceDim + " " + cx + " " + cz).requireOk();
                    }
                }
                site.requireClear(command -> arrange(command).raw(), 12, 3, "the drill to be disposed stands in open space");
                Reply built = arrange("stellurgytest fixture multiblock orbital-laser-drill " + spaceDim + " " + site.x + " " + site.y + " " + site.z);
                built.requireOk();
                for (int[] port : built.blockPosArray("powerPositions")) {
                    arrange("stellurgytest place " + spaceDim + " " + port[0] + " " + port[1] + " " + port[2] + " libvulpes:forgepowerinput").requireOk();
                }
                int[] pos = built.blockPos("controllerPos");
                String at = spaceDim + " " + pos[0] + " " + pos[1] + " " + pos[2];
                Reply complete = act("stellurgytest machine try-complete " + at);
                complete.requireOk();
                requireArranged("the real controller must assemble", complete.bool("isComplete"));
                Reply power = arrange("stellurgytest machine drill-energy " + at + " 1");
                power.requireOk();
                requireArranged("the ports must hold one RF", power.integer("storedRf") == 1);
                if (terraforming[region]) {
                    act("stellurgytest player ensure-fake " + spaceDim + " " + pos[0] + " " + (pos[1] + 3) + " " + pos[2]).requireOk();
                    int mode = dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill.MODE.T_FORM.ordinal();
                    act("stellurgytest client machine " + at + " 14 int:" + mode + " int:0 int:0").requireOk();
                    for (int queued = 0; queued < 24; queued++) {
                        arrange("stellurgytest machine drill-terraform-queue " + at + " "
                                + (8192 + region * 64 + (queued % 2) * 16) + " 8192").requireOk();
                    }
                }
                arrange("stellurgytest place " + spaceDim + " " + pos[0] + " " + pos[1] + " " + (pos[2] - 1) + " minecraft:redstone_block").requireOk();
                act("stellurgytest machine drill-check " + at).requireOk();
                if (terraforming[region]) act("stellurgytest machine drill-operation " + at).requireOk();
                Reply active = read("stellurgytest machine drill-info " + at);
                active.requireOk();
                String expectedStrategy = "dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill."
                        + (terraforming[region] ? "terraformingdrill" : "MiningDrill");
                requireArranged("the named strategy must own a live, allocated and forced ticket",
                        expectedStrategy.equals(active.text("strategy")) && active.bool("ticketReadable")
                                && active.bool("allocatedNow") && active.bool("forcedNow") && active.bool("laserPresent") && !active.bool("laserDeadNow"));
                requireArranged("the strategy must not operate between observations", active.bool("running") && !active.bool("hasOperationPower"));
                Reply disposed = act("stellurgytest machine drill-world-teardown " + at + " " + actions[region]);
                disposed.requireOk();
                requireArranged("actual world disposal must complete", disposed.bool(actions[region] + "Removed"));
                requireArranged("the original ticket must remain readable after disposal", disposed.bool("ticketReadable") && disposed.bool("allocatedBefore"));
                assertFalse("world teardown must release the drill's allocated ticket: " + actions[region]
                        + " " + expectedStrategy, disposed.bool("allocatedNow"));
            }
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
