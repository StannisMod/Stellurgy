package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/**
 * A resource-collection mission in flight is still the same mission after the server stops and starts
 * again: the same kind, the same length, and not over (INV-MSN-03).
 *
 * <p>OWN BOOT: a server restart is the subject. One game directory, two starts. A rocket is built on a pad
 * and assembled by its assembler; a gas mission is then started with it (the probe constructs the mission
 * as the mission screen's launch does, and registers it with the world's properties). Between the starts
 * the world is saved by the server's own stop, and the second start reads it back through the mission's
 * own writer and reader — no NBT is built here.</p>
 *
 * <p>The mission is read through {@code mission state}, by its id, in one reply per start: its kind (the
 * class the saved satellite record is rebuilt as), its {@code duration}, and whether it is over. Not seen:
 * an ore mission (its chip in the guidance computer is another arrangement), and a mission that completes
 * across the restart.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.SERVER_RESTART)
public class MissionSurvivesARestartTest extends AbstractMechanicsTest {

    /** Long enough that no restart's worth of world time can complete it: a mission that ended is not the subject. */
    private static final long DURATION_TICKS = 1_000_000L;

    @Pins("INV-MSN-03")
    @RedWitness(member = "MissionResourceCollection#writeToNBT", at = "nbt.setLong(\"duration\", duration);",
            replacedBy = "", fails = "a gas mission comes back from a restart as the mission it was", on = "2026-10-26")
    @Test
    public void aGasMissionComesBackFromARestartAsTheMissionItWas() throws Exception {
        ServerRoot root = ServerRoot.fresh("forge-server-mission-restart-");
        try {
            long missionId;
            String before;
            try (RealDedicatedServerHarness first = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                FixtureSite site = FixtureSite.openAir(0, 0, 0);
                Events.Probe arrange = c -> String.join("\n", first.client().arrange(c));
                Events events = new Events(c -> String.join("\n", first.client().read(c)),
                        n -> GameTicks.advance(first.client(), GameTicks.server(), n), new EvictionReports());
                int[] builder = RocketFixture.placeAt(site, arrange, "simple", 2, 10, "the rocket and its pad");
                long mark = events.mark();
                RocketFixture.assembleBuilt(site, c -> String.join("\n", first.client().act(c)), builder);
                int rocket = RocketFixture.rocketBornAt(events, mark, builder);
                String start = "stellurgytest mission start-gas 0 " + rocket + " " + DURATION_TICKS + " oxygen";
                missionId = Reply.of(start, String.join("\n", first.client().arrange(start)))
                        .requireOk("the gas mission started").longInteger("missionId");
                before = shape(first, missionId);
                requireArranged("the mission must be a live gas mission of its length before the stop: " + before,
                        ("gas|" + DURATION_TICKS + "|false").equals(before));
            }
            try (RealDedicatedServerHarness second = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                assertEquals("a gas mission comes back from a restart as the mission it was", before,
                        shape(second, missionId));
            }
        } finally {
            root.delete();
        }
    }

    /** The mission's kind, length and whether it is over, from one {@code mission state} reply. */
    private static String shape(RealDedicatedServerHarness harness, long missionId) throws Exception {
        String state = "stellurgytest mission state " + missionId;
        Reply mission = Reply.of(state, String.join("\n", harness.client().read(state)))
                .requireOk("the mission, by its id");
        return mission.text("type") + "|" + mission.longInteger("duration") + "|" + mission.bool("isDead");
    }
}
