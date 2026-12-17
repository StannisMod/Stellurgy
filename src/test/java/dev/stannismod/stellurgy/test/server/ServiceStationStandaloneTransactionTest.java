package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class ServiceStationStandaloneTransactionTest extends AbstractSharedServerTest {
    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());
    private final List<String> heldChunks = new ArrayList<>();
    private boolean ownsLinkerUser;

    @After
    public void releaseOwnedFixtures() throws Exception {
        try {
            if (ownsLinkerUser) act("stellurgytest player release").requireOk();
            rockets.disposeStanding();
        } finally {
            for (String chunk : heldChunks) arrange("stellurgytest chunk release " + chunk).requireOk();
        }
    }

    @Pins({"INV-INFRA-06", "INV-INFRA-07"})
    @RedWitness(together = {
            @RedWitness.Site(member = "TileRocketServiceStation#performFunction", at = "if (linkedRocket instanceof EntityRocket)", replacedBy = "if (Boolean.TRUE)"),
            @RedWitness.Site(member = "TileRocketServiceStation#performFunction", at = "getEquivalentPower() && linkedRocket != null", replacedBy = "getEquivalentPower()"),
            @RedWitness.Site(member = "TileRocketServiceStation#tryStandaloneRepair", at = "if (partsToRepair.isEmpty()) { return false; }", replacedBy = "if (Boolean.FALSE) { return false; }")},
            fails = "an unlinked powered station must finish without an error", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#unlinkRocket", at = "linkedRocket = null;", replacedBy = "",
            fails = "disconnecting must release the linked rocket", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#unlinkRocket", at = "dropRepairStats();", replacedBy = "",
            fails = "disconnecting must clear the old repair queue", on = "2026-11-27")
    @Test
    public void unlinkedWorkIsSafeAndDisconnectReleasesAnExistingRepairQueue() throws Exception {
        FixtureSite site = site();
        String at = placePoweredStation(site);
        assertEquals("the fresh station must have no linked rocket", -1, state(at).integer("linkedRocketId"));
        assertEquals("the fresh station must have no repair queue", 0, state(at).integer("partsToRepairCount"));
        assertTrue("an unlinked powered station must finish without an error",
                act("stellurgytest infra service-perform-function " + at).ok());
        assertEquals("unlinked work must leave the queue empty", 0, state(at).integer("partsToRepairCount"));
        int rocket = rockets.assembleAt(site, command -> act(command).raw(), "simple", 2, 10,
                "the worn craft whose repair ownership will be released");
        arrange("stellurgytest infra inject-broken-part " + rocket + " 5").requireOk();
        arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
        requireArranged("a real worn part must be queued before disconnecting", state(at).integer("partsToRepairCount") == 1);
        act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z).requireOk();
        ownsLinkerUser = true;
        act("stellurgytest infra service-start-link " + at).requireOk();
        Reply disconnected = state(at);
        assertEquals("disconnecting must release the linked rocket", -1, disconnected.integer("linkedRocketId"));
        assertEquals("disconnecting must clear the old repair queue", 0, disconnected.integer("partsToRepairCount"));
        assertTrue("an unlinked powered station must finish without an error",
                act("stellurgytest infra service-perform-function " + at).ok());
        assertEquals("unlinked work must not revive the old queue", 0, state(at).integer("partsToRepairCount"));
    }

    private String placePoweredStation(FixtureSite site) throws Exception {
        for (int cx = (site.x - 4) >> 4; cx <= (site.x + 27) >> 4; cx++) {
            for (int cz = (site.z - 5) >> 4; cz <= (site.z + 12) >> 4; cz++) {
                String chunk = site.dim + " " + cx + " " + cz;
                arrange("stellurgytest chunk forceload " + chunk).requireOk();
                heldChunks.add(chunk);
            }
        }
        FixtureSite.openAir(site.dim, site.x + 16, site.z).requireClear(command -> arrange(command).raw(), 5, 5,
                "the standalone station and its assembler scan must have no other machine in range");
        String at = site.dim + " " + (site.x + 16) + " " + (site.y + 1) + " " + site.z;
        arrange("stellurgytest place " + at + " stellurgy:serviceStation").requireOk();
        arrange("stellurgytest place " + site.dim + " " + (site.x + 17) + " " + (site.y + 1) + " " + site.z + " minecraft:redstone_block").requireOk();
        arrange("stellurgytest energy inject " + at + " 10000").requireOk();
        requireArranged("the station must actually receive redstone power",
                read("stellurgytest infra service-repair-info " + at + " none").bool("powered"));
        return at;
    }

    private Reply state(String at) throws Exception {
        return read("stellurgytest infra service-state " + at);
    }
}
