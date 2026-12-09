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
 * <p>Both gas and ore missions are read by id in one reply per start. After the restart, backdating
 * their start arranges an expired duration; ordinary satellite ticks must then return a live rocket.
 * Not seen: the launch GUI, the player's wait for the expedition, or the size of a harvested cargo.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.SERVER_RESTART)
public class MissionSurvivesARestartTest extends AbstractMechanicsTest {

    /** Long enough that no restart's worth of world time can complete it: a mission that ended is not the subject. */
    private static final long DURATION_TICKS = 1_000_000L;

    @Pins("INV-MSN-03")
    @RedWitness(member = "MissionResourceCollection#writeToNBT", at = "nbt.setLong(\"duration\", duration);",
            replacedBy = "", verdict = "gas mission identity, duration and survival",
            fails = "a gas mission comes back from a restart as the mission it was", on = "2026-11-27")
    @RedWitness(member = "SatelliteBase#writeToNBT",
            at = "nbt.setString(\"dataType\", SatelliteRegistry.getKey(this.getClass()));",
            replacedBy = "nbt.setString(\"dataType\", this instanceof dev.stannismod.stellurgy.mission.MissionGasCollection ? \"asteroidMiner\" : SatelliteRegistry.getKey(this.getClass()));",
            verdict = "gas mission identity, duration and survival",
            fails = "a gas mission comes back from a restart as the mission it was", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#writeTechnicalNBT", at = "nbt.setTag(\"satallites\", allSatelliteNBT);",
            replacedBy = "", verdict = "gas mission identity, duration and survival",
            fails = "a gas mission comes back from a restart as the mission it was", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#readFromTechnicalNBT",
            at = "tickingSatellites.put(satellite.getId(), satellite);", replacedBy = "",
            verdict = "gas mission resumes through ordinary ticks",
            fails = "the reloaded gas mission returns a rocket", on = "2026-11-27")
    @RedWitness(member = "MissionGasCollection#onMissionComplete", at = "world.spawnEntity(rocket);",
            replacedBy = "world.spawnEntity(new EntityRocket(world, rocketStorage, rocketStats, x, y, z));",
            verdict = "gas mission returns its own kind of craft",
            fails = "the reloaded gas mission returns a craft of its own kind", on = "2026-11-27")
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
                returnedRocket(second, missionId, "gas", "EntityStationDeployedRocket");
            }
        } finally {
            root.delete();
        }
    }

    @Pins("INV-MSN-03")
    @RedWitness(member = "MissionResourceCollection#readFromNBT", at = "duration = nbt.getLong(\"duration\");",
            replacedBy = "duration = 1L;", verdict = "ore mission identity, duration and survival",
            fails = "an ore mission comes back from a restart as the mission it was", on = "2026-11-27")
    @RedWitness(member = "SatelliteBase#writeToNBT",
            at = "nbt.setString(\"dataType\", SatelliteRegistry.getKey(this.getClass()));",
            replacedBy = "nbt.setString(\"dataType\", this instanceof dev.stannismod.stellurgy.mission.MissionOreMining ? \"gasMining\" : SatelliteRegistry.getKey(this.getClass()));",
            verdict = "ore mission identity, duration and survival",
            fails = "an ore mission comes back from a restart as the mission it was", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#writeTechnicalNBT", at = "nbt.setTag(\"satallites\", allSatelliteNBT);",
            replacedBy = "", verdict = "ore mission identity, duration and survival",
            fails = "an ore mission comes back from a restart as the mission it was", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#readFromTechnicalNBT",
            at = "tickingSatellites.put(satellite.getId(), satellite);", replacedBy = "",
            verdict = "ore mission resumes through ordinary ticks",
            fails = "the reloaded ore mission returns a rocket", on = "2026-11-27")
    @RedWitness(member = "MissionOreMining#onMissionComplete", at = "world.spawnEntity(rocket);",
            replacedBy = "world.spawnEntity(new dev.stannismod.stellurgy.entity.EntityStationDeployedRocket(world, rocketStorage, rocketStats, x, 999, z));",
            verdict = "ore mission returns its own kind of craft",
            fails = "the reloaded ore mission returns a craft of its own kind", on = "2026-11-27")
    @Test
    public void anOreMissionComesBackFromARestartAndReturnsItsRocket() throws Exception {
        ServerRoot root = ServerRoot.fresh("forge-server-ore-mission-restart-");
        try {
            long missionId;
            String before;
            try (RealDedicatedServerHarness first = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                FixtureSite site = FixtureSite.openAir(0, 0, 0);
                Events.Probe arrange = c -> String.join("\n", first.client().arrange(c));
                Events events = new Events(c -> String.join("\n", first.client().read(c)),
                        n -> GameTicks.advance(first.client(), GameTicks.server(), n), new EvictionReports());
                // TestProbeCommand#handleFixture: the simple tower reaches y+6 and x/z extend to -1.
                int[] builder = RocketFixture.placeAt(site, arrange, "simple", 1, 6, "the ore mission's source craft");
                long mark = events.mark();
                RocketFixture.assembleBuilt(site, c -> String.join("\n", first.client().act(c)), builder);
                int rocket = RocketFixture.rocketBornAt(events, mark, builder);
                // Zero drilling power makes the post-reload return independent of random ore generation.
                String command = "stellurgytest mission start-ore 0 " + rocket + " " + DURATION_TICKS + " 0";
                missionId = Reply.of(command, String.join("\n", first.client().arrange(command)))
                        .requireOk("the ore mission started").longInteger("missionId");
                before = shape(first, missionId);
                requireArranged("a live ore expedition exists before saving: " + before,
                        ("ore|" + DURATION_TICKS + "|false").equals(before));
            }
            try (RealDedicatedServerHarness second = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                assertEquals("an ore mission comes back from a restart as the mission it was", before,
                        shape(second, missionId));
                returnedRocket(second, missionId, "ore", "EntityRocket");
            }
        } finally {
            root.delete();
        }
    }

    private static void returnedRocket(RealDedicatedServerHarness harness, long missionId,
                                       String kind, String rocketClass) throws Exception {
        Events events = new Events(c -> String.join("\n", harness.client().read(c)),
                n -> GameTicks.advance(harness.client(), GameTicks.server(), n), new EvictionReports());
        long mark = events.mark();
        String advance = "stellurgytest mission advance " + missionId + " " + DURATION_TICKS;
        Reply.of(advance, String.join("\n", harness.client().arrange(advance))).requireOk("the duration has elapsed");
        // MissionResourceCollection#MISSION_COMPLETION_TICKS is 60; the link allows one entire check cycle.
        String birth = events.awaitRecordWithField(mark, "rocket_born", "mission", missionId,
                "the reloaded " + kind + " mission returns a rocket", 60);
        String command = "stellurgytest mission rocket-cargo " + (int) Events.number(birth, "e");
        Reply cargo = Reply.of(command, String.join("\n", harness.client().read(command)))
                .requireOk("the returned craft's inventory");
        org.junit.Assert.assertTrue("the reloaded " + kind + " mission returns a craft of its own kind",
                cargo.bool("found") && rocketClass.equals(cargo.text("cls")) && cargo.integer("dim") == 0);
    }

    /** The mission's kind, length and whether it is over, from one {@code mission state} reply. */
    private static String shape(RealDedicatedServerHarness harness, long missionId) throws Exception {
        String state = "stellurgytest mission state " + missionId;
        Reply mission = Reply.of(state, String.join("\n", harness.client().read(state)));
        // The producer always writes missionId here: TestProbeCommand#handleMission's state refusal (2026-11-27).
        if (mission.refused() && "mission not found".equals(mission.error())
                && mission.longInteger("missionId") == missionId) {
            return "missing mission " + missionId;
        }
        mission.requireOk("the mission, by its id");
        return mission.text("type") + "|" + mission.longInteger("duration") + "|" + mission.bool("isDead");
    }
}
