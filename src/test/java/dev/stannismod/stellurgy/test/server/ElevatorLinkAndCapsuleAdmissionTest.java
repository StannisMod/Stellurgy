package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractHeadlessServerTest;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/** Registering a station and realizing its space world cannot be undone for a sibling scenario. */
@OwnBoot(reason = OwnBoot.Reason.GLOBAL_MUTATION)
public class ElevatorLinkAndCapsuleAdmissionTest extends AbstractHeadlessServerTest {
    @Pins("INV-MBM-22")
    @RedWitness(together = {
            @RedWitness.Site(member = "TileSpaceElevator#onLinkComplete", at = "if (dimPos.dimid == world.provider.getDimension())", replacedBy = "if (Boolean.FALSE)"),
            @RedWitness.Site(member = "TileSpaceElevator#onLinkComplete", at = "if (!isDestinationValid(dimPos.dimid, dimPos, new HashedBlockPosition(getPos()), myWorld.provider.getDimension()))", replacedBy = "if (dimPos.dimid != myWorld.provider.getDimension() && !isDestinationValid(dimPos.dimid, dimPos, new HashedBlockPosition(getPos()), myWorld.provider.getDimension()))")},
            fails = "two elevators in the same dimension must not link", on = "2026-11-27")
    @RedWitness(member = "TileSpaceElevator#onLinkComplete", at = "if (!isDestinationValid(dimPos.dimid, dimPos, new HashedBlockPosition(getPos()), myWorld.provider.getDimension()))",
            replacedBy = "if (Boolean.FALSE)", fails = "a station below geostationary orbit must not link", on = "2026-11-27")
    @RedWitness(member = "TileSpaceElevator#onLinkComplete", at = "return true;", replacedBy = "return false;",
            fails = "a geostationary ground-to-station link must be accepted", on = "2026-11-27")
    @RedWitness(member = "TileSpaceElevator#onLinkComplete", at = "this.isTetherConnected = true;", replacedBy = "this.isTetherConnected = false;",
            fails = "an accepted link must actually establish its tether", on = "2026-11-27")
    @RedWitness(member = "TileSpaceElevator#summonCapsule", at = "world.spawnEntity(capsule);", replacedBy = "",
            fails = "a linked summon must create exactly one live capsule", on = "2026-11-27")
    @RedWitness(member = "TileSpaceElevator#summonCapsule", at = "while (getCapsuleOnLine() != null){ getCapsuleOnLine().setDead(); }", replacedBy = "",
            fails = "repeated summons at one endpoint must leave one live capsule", on = "2026-11-27")
    @RedWitness(member = "TileSpaceElevator#summonCapsule", at = "if (((TileSpaceElevator) tile).getCapsuleOnLine() != null) {((TileSpaceElevator) tile).getCapsuleOnLine().setDead();}", replacedBy = "",
            fails = "summoning from the opposite endpoint must preserve line uniqueness", on = "2026-11-27")
    @Test
    public void linkGuardsAndBothSummonDirectionsKeepOneLiveCapsulePerLine() throws Exception {
        Plot plot = Plot.forScenario(0, getClass().getName(), 0, Plot.Lane.DEFAULT);
        FixtureSite ground = plot.site();
        FixtureSite sameWorld = plot.siteAt(Plot.FIXTURE_INSET + 20, Plot.FIXTURE_INSET);
        String groundAt = place(ground);
        String sameAt = place(sameWorld);
        act("stellurgytest player ensure-fake 0 " + (ground.x - 10) + " " + (ground.y + 1) + " " + ground.z + " connected").requireOk();
        Reply same = act("stellurgytest infra elevator-link " + groundAt + " " + sameAt);
        same.requireOk();
        assertFalse("two elevators in the same dimension must not link", same.bool("accepted"));
        Reply created = arrange("stellurgytest station create 0");
        created.requireOk();
        int stationId = created.integer("id");
        Reply station = read("stellurgytest station info " + stationId);
        requireArranged("the test station must orbit the ground's actual planet", station.integer("orbitingPlanetId") == ground.dim);
        requireArranged("the initial station must actually be below the geostationary lower bound", station.number("orbitalDistance") < 177);
        int spaceDim = station.integer("stationDim");
        requireArranged("the station's space dimension must really load", arrange("stellurgytest dim load " + spaceDim).bool("loaded"));
        FixtureSite space = FixtureSite.openAir(spaceDim, station.integer("spawnX"), station.integer("spawnZ"));
        String spaceAt = place(space);
        Reply low = act("stellurgytest infra elevator-link " + groundAt + " " + spaceAt);
        low.requireOk();
        assertFalse("a station below geostationary orbit must not link", low.bool("accepted"));
        // PlanetaryTravelHelper's lower geostationary bound is 177 orbital-distance units.
        Reply raised = arrange("stellurgytest infra elevator-orbit " + stationId + " 177");
        raised.requireOk();
        requireArranged("the station must actually reach the supplied geostationary bound", raised.number("orbitalDistance") == 177);
        Reply linked = act("stellurgytest infra elevator-link " + groundAt + " " + spaceAt);
        linked.requireOk();
        assertTrue("a geostationary ground-to-station link must be accepted", linked.bool("accepted"));
        assertTrue("an accepted link must actually establish its tether", linked.bool("connected"));
        act("stellurgytest infra elevator-summon " + groundAt).requireOk();
        assertEquals("a linked summon must create exactly one live capsule", 1, line(groundAt, spaceAt).objectArray("capsules").length);
        act("stellurgytest infra elevator-summon " + groundAt).requireOk();
        assertEquals("repeated summons at one endpoint must leave one live capsule", 1, line(groundAt, spaceAt).objectArray("capsules").length);
        act("stellurgytest infra elevator-summon " + spaceAt).requireOk();
        assertEquals("summoning from the opposite endpoint must preserve line uniqueness", 1, line(groundAt, spaceAt).objectArray("capsules").length);
    }

    private String place(FixtureSite site) throws Exception {
        for (int x = (site.x - 6) >> 4; x <= (site.x + 6) >> 4; x++) {
            for (int z = (site.z - 6) >> 4; z <= (site.z + 6) >> 4; z++) {
                arrange("stellurgytest chunk forceload " + site.dim + " " + x + " " + z).requireOk();
            }
        }
        site.requireClear(command -> arrange(command).raw(), 1, 4, "the elevator callback is exercised on an isolated controller");
        String at = site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z;
        arrange("stellurgytest place " + at + " stellurgy:spaceElevatorController").requireOk();
        return at;
    }

    private Reply line(String first, String second) throws Exception {
        return read("stellurgytest infra elevator-line-info " + first + " " + second);
    }

    private Reply read(String command) throws Exception {
        return Reply.answering(command, client().read(command));
    }

    private Reply arrange(String command) throws Exception {
        return Reply.answering(command, client().arrange(command));
    }

    private Reply act(String command) throws Exception {
        return Reply.answering(command, client().act(command));
    }
}
