package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class MonitoringStationOwnershipAdmissionTest extends AbstractSharedServerTest {
    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());
    private final List<String> chunks = new ArrayList<>();

    @After
    public void releaseOwnedFixtures() throws Exception {
        try {
            rockets.disposeStanding();
        } finally {
            for (String chunk : chunks) arrange("stellurgytest chunk release " + chunk).requireOk();
        }
    }

    @Pins("INV-INFRA-04")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "if (!allowed)", replacedBy = "if (Boolean.FALSE)",
            fails = "a mastered monitor must refuse an unclaimed rocket", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "expectedRocketId == rocketId", replacedBy = "Boolean.TRUE",
            fails = "a claim for another craft must not authorize this rocket", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "world.getTotalWorldTime() <= expectedRocketExpiry", replacedBy = "Boolean.TRUE",
            fails = "an expired claim must not authorize a new owner", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "this.linkedRocket != null && this.linkedRocket == rocket", replacedBy = "Boolean.FALSE",
            fails = "the previous owner must reconnect without a matching claim", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "if (haveClaim) { allowed = true; }", replacedBy = "if (haveClaim) { allowed = false; }",
            fails = "a fresh matching assembler claim must authorize its rocket", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "this.linkedRocket = rocket;", replacedBy = "",
            fails = "the accepted callback must retain its actual owner", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "if (!allowed)",
            replacedBy = "if (!allowed) this.linkedRocket = rocket; if (!allowed)",
            fails = "a refused callback must not install an owner", on = "2026-11-27")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), site.dim, ticksUntilExpired)",
            why = "The input is a link request after the actual recorded claim deadline; elapsed time supplies the expired region and is not the verdict.")
    @Test
    public void masterClaimsMatchIdentityAndExpiryWhilePreviousOwnershipSurvives() throws Exception {
        FixtureSite site = site();
        holdChunks(site);
        int[] builder = RocketFixture.placeAt(site, command -> arrange(command).raw(), "simple", 2, 10,
                "the actual assembler that owns the monitoring station");
        int owner = rockets.assembleBuilt(site, command -> act(command).raw(), builder);
        FixtureSite otherSite = plot().siteAt(dev.stannismod.stellurgy.test.Plot.FIXTURE_INSET + 20,
                dev.stannismod.stellurgy.test.Plot.FIXTURE_INSET);
        int other = rockets.assembleAt(otherSite, command -> act(command).raw(), "simple", 2, 10,
                "the distinct craft that must not inherit another rocket's claim");
        String at = placeMonitor(site);
        arrange("stellurgytest infra monitor-owner-master " + at + " " + builder[0] + " " + builder[1] + " " + builder[2]).requireOk();
        requireArranged("the monitor must really be owned by the live assembler", read("stellurgytest infra monitor-owner-info " + at).bool("hasMaster"));
        Reply unclaimed = attempt(at, owner);
        assertFalse("a mastered monitor must refuse an unclaimed rocket", unclaimed.bool("accepted"));
        assertEquals("a refused callback must not install an owner", -1, unclaimed.integer("linkedRocketId"));
        arrange("stellurgytest infra monitor-owner-claim " + at + " " + owner).requireOk();
        Reply wrong = attempt(at, other);
        requireArranged("the wrong-craft request must occur inside the real claim lifetime", wrong.longInteger("worldTick") <= wrong.longInteger("claimExpiry"));
        assertFalse("a claim for another craft must not authorize this rocket", wrong.bool("accepted"));
        assertEquals("a refused callback must not install an owner", -1, wrong.integer("linkedRocketId"));
        Reply accepted = attempt(at, owner);
        requireArranged("the matching request must occur inside its real claim lifetime", accepted.longInteger("worldTick") <= accepted.longInteger("claimExpiry"));
        assertTrue("a fresh matching assembler claim must authorize its rocket", accepted.bool("accepted"));
        assertEquals("the accepted callback must retain its actual owner", owner, accepted.integer("linkedRocketId"));
        arrange("stellurgytest infra monitor-owner-claim " + at + " " + other).requireOk();
        assertTrue("the previous owner must reconnect without a matching claim", attempt(at, owner).bool("accepted"));
        act("stellurgytest infra monitor-owner-unlink " + at).requireOk();
        Reply claim = arrange("stellurgytest infra monitor-owner-claim " + at + " " + other);
        claim.requireOk();
        int ticksUntilExpired = Math.toIntExact(Math.max(0, claim.longInteger("claimExpiry") - claim.longInteger("worldTick")) + 1);
        GameTicks.advanceWorld(client(), site.dim, ticksUntilExpired);
        Reply expired = attempt(at, other);
        requireArranged("the expired request must really be after the claim's deadline", expired.longInteger("worldTick") > expired.longInteger("claimExpiry"));
        assertFalse("an expired claim must not authorize a new owner", expired.bool("accepted"));
        assertEquals("a refused callback must not install an owner", -1, expired.integer("linkedRocketId"));
        arrange("stellurgytest infra monitor-owner-claim " + at + " " + other).requireOk();
        Reply renewed = attempt(at, other);
        requireArranged("the renewed claim must still be live at the request", renewed.longInteger("worldTick") <= renewed.longInteger("claimExpiry"));
        assertTrue("a fresh matching assembler claim must authorize its rocket", renewed.bool("accepted"));
        assertEquals("the accepted callback must retain its actual owner", other, renewed.integer("linkedRocketId"));
    }

    @Pins("INV-INFRA-04")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "if (!world.isRemote && hasMaster())", replacedBy = "if (!world.isRemote)",
            fails = "an unowned monitor must accept a rocket without an assembler claim", on = "2026-11-27")
    @RedWitness(member = "TileRocketMonitoringStation#linkRocket", at = "this.linkedRocket = rocket;", replacedBy = "",
            fails = "the accepted callback must retain its actual owner", on = "2026-11-27")
    @Test
    public void anUnownedMonitorDoesNotRequireAnAssemblerClaim() throws Exception {
        FixtureSite site = site();
        holdChunks(site);
        int rocket = rockets.assembleAt(site, command -> act(command).raw(), "simple", 2, 10,
                "the craft accepted by a free monitoring station");
        String at = placeMonitor(site);
        requireArranged("this station must have no assembler owner", !read("stellurgytest infra monitor-owner-info " + at).bool("hasMaster"));
        Reply accepted = attempt(at, rocket);
        assertTrue("an unowned monitor must accept a rocket without an assembler claim", accepted.bool("accepted"));
        assertEquals("the accepted callback must retain its actual owner", rocket, accepted.integer("linkedRocketId"));
    }

    private Reply attempt(String at, int rocket) throws Exception {
        Reply reply = act("stellurgytest infra monitor-owner-link " + at + " " + rocket);
        reply.requireOk();
        return reply;
    }

    private String placeMonitor(FixtureSite site) throws Exception {
        FixtureSite monitorSite = plot().siteAt(dev.stannismod.stellurgy.test.Plot.FIXTURE_INSET + 10,
                dev.stannismod.stellurgy.test.Plot.FIXTURE_INSET);
        monitorSite.requireClear(command -> arrange(command).raw(), 1, 3, "the monitoring station stands outside both rocket pads");
        String at = site.dim + " " + monitorSite.x + " " + (site.y + 1) + " " + site.z;
        arrange("stellurgytest place " + at + " stellurgy:monitoringStation").requireOk();
        return at;
    }

    private void holdChunks(FixtureSite site) throws Exception {
        for (int x = (site.x - 4) >> 4; x <= (site.x + 29) >> 4; x++) {
            for (int z = (site.z - 3) >> 4; z <= (site.z + 8) >> 4; z++) {
                String chunk = site.dim + " " + x + " " + z;
                arrange("stellurgytest chunk forceload " + chunk).requireOk();
                chunks.add(chunk);
            }
        }
    }
}
