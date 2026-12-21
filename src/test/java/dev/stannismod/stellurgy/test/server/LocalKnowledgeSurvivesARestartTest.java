package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractHeadlessServerTest;
import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * Does what one body learned survive the save that carries it to the next server?
 *
 * <p>The local known-set is a per-body store: {@code discoverPlanet} teaches THIS body, the NBT writer
 * emits the set as the {@code locallyKnownPlanets} int array only when non-empty, and the reader
 * clears before filling. The fast tiers pin the writer's empty case and the set's ownership; what only
 * a real save can answer is the HANDOFF — whether the set one server taught is the set the next server
 * answers from, and whether the load keeps it local instead of promoting it to the pack's global
 * floor. Asked twice: of an authored body, and of the overworld itself — a pack that authors no
 * DIMID 0 leaves Earth out of the registry unless the load registers it, and an unregistered body
 * has no set any save could carry.</p>
 *
 * <p><b>Why this boots its own servers.</b> The reader resolves its star through the side's galaxy
 * ({@code DimensionProperties.readFromNBT} asks the dimension manager, which a plain JVM does not
 * have), and the handoff's medium is the real galaxy save a native shutdown writes
 * ({@code WorldEvent.Save} on the overworld). A shared server cannot be stopped under its siblings,
 * so the restart is the subject.</p>
 *
 * <p>SEPARATE-BOOT: a server restart that is the subject. Each scenario here boots a server,
 * stops it, and boots a second one over the same world directory to read what the save carried
 * across.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.SERVER_RESTART)
public class LocalKnowledgeSurvivesARestartTest extends AbstractMechanicsTest {

    /**
     * The body that learns and the body learned about, authored under Sol and clear of the ids the
     * stock world uses. Neither states {@code <isKnown>}, so neither is in the pack's global floor —
     * the local set is the only thing that can carry the knowledge under test, and a load that
     * promoted it to the global set would show.
     */
    private static final int LEARNER = 480, LEARNED_ABOUT = 481;

    /** The overworld's own dimension — the body a pack that authors no DIMID 0 never states. */
    private static final int OVERWORLD = 0;

    private ServerRoot workDir;
    private RealDedicatedServerHarness firstBoot;
    private RealDedicatedServerHarness secondBoot;

    @Before
    public void prepareWorkDir() throws Exception {
        Assume.assumeTrue(
                "Server harness disabled — set -Dforge.test.harness.enabled=true",
                Boolean.parseBoolean(System.getProperty(
                        AbstractHeadlessServerTest.PROP_HARNESS_ENABLED, "false")));
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<galaxy>\n"
                + "    <star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\""
                + "          isBlackHole=\"false\" diskAngle=\"70\""
                + "          numPlanets=\"2\" numGasGiants=\"0\">\n"
                + planetXml("The Learner", LEARNER, 100)
                + planetXml("The Learned About", LEARNED_ABOUT, 120)
                + "    </star>\n"
                + "</galaxy>\n";
        workDir = ServerRoot.fresh("local-knowledge-restart-")
                .seed(new GameDirSeed().planetDefs(xml, getClass()));
    }

    @After
    public void closeAll() throws Exception {
        Exception deferred = null;
        if (firstBoot != null) {
            try {
                firstBoot.close();
            } catch (Exception e) {
                deferred = e;
            }
            firstBoot = null;
        }
        if (secondBoot != null) {
            try {
                secondBoot.close();
            } catch (Exception e) {
                deferred = deferred == null ? e : deferred;
            }
            secondBoot = null;
        }
        if (workDir != null) {
            workDir.delete();
        }
        if (deferred != null) {
            throw deferred;
        }
    }

    /**
     * The loader refuses a body that states no bulk, and two bodies of one star must not sit on one
     * another's neighbourhood — the file states exactly that much and nothing else.
     */
    private static String planetXml(String name, int dim, int orbit) {
        return "        <planet name=\"" + name + "\" DIMID=\"" + dim + "\">\n"
                + "            <mass>1.0</mass>\n"
                + "            <radius>1.0</radius>\n"
                + "            <orbitalDistance>" + orbit + "</orbitalDistance>\n"
                + "        </planet>\n";
    }

    /** The learner's world, brought up and held — the knowledge probe stands a rocket in it. */
    private static String dimLoaded(RealDedicatedServerHarness boot, int dim) throws Exception {
        return String.join("\n", boot.client().arrange("stellurgytest dim load " + dim));
    }

    /**
     * This test fails if production breaks the contract that a body's learned knowledge is carried by
     * the galaxy save to the next server — so what a pad on the second boot may be aimed at is what
     * the first boot taught, and no load promotes one body's learning into the pack's global floor.
     */
    @Test
    @Pins("INV-DIM-21")
    @RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setIntArray(\"locallyKnownPlanets\", known);",
            replacedBy = "nbt.setIntArray(\"locallyKnownPlanets\", new int[0]);",
            fails = "what one body learned must still be known to it on the next server",
            on = "2026-12-21")
    public void whatOneBodyLearnedIsStillKnownToItOnTheNextServer() throws Exception {
        firstBoot = RealDedicatedServerHarness.startWith(harnessBoot(), workDir, /*cleanupOnClose=*/false);

        // ARRANGEMENT, stated as premises so a fixture failure cannot read as a handoff failure: the
        // learner's world is up, the production setter taught it, and the taught address sits in ITS
        // set alone — this pack authors no <isKnown>, so the global floor holds nothing here.
        String up = dimLoaded(firstBoot, LEARNER);
        ArrangementFailure.requireArranged("the learner's world must load on the first server: " + up,
                Reply.of(up).bool("loaded"));
        String taught = String.join("\n", firstBoot.client().arrange(
                "stellurgytest arrange planet-teach " + LEARNER + " " + LEARNED_ABOUT));
        ArrangementFailure.requireArranged(
                "the production setter must teach the learner its neighbour: " + taught,
                Reply.of(taught).ok() && Reply.of(taught).bool("local"));
        String before = String.join("\n", firstBoot.client().read(
                "stellurgytest planet knowledge " + LEARNER + " " + LEARNED_ABOUT));
        ArrangementFailure.requireArranged(
                "the taught address must sit in the learner's own set and in no global one: " + before,
                Reply.of(before).bool("local") && !Reply.of(before).bool("global"));

        firstBoot.close();
        firstBoot = null;

        secondBoot = RealDedicatedServerHarness.startWith(harnessBoot(), workDir, /*cleanupOnClose=*/false);
        String upAgain = dimLoaded(secondBoot, LEARNER);
        ArrangementFailure.requireArranged("the learner's world must load on the second server: " + upAgain,
                Reply.of(upAgain).bool("loaded"));
        String after = String.join("\n", secondBoot.client().read(
                "stellurgytest planet knowledge " + LEARNER + " " + LEARNED_ABOUT));

        // THE HANDOFF. What the first server taught, the second server must still answer from the
        // learner's own set — and only from there: a load that promoted one body's learning to the
        // global floor would put a place one body had found into every pad's list in the galaxy.
        assertTrue("what one body learned must still be known to it on the next server"
                + " (before=" + before + " after=" + after + ")", Reply.of(after).bool("local"));
        assertTrue("the load must not promote one body's learning into the global floor"
                + " (before=" + before + " after=" + after + ")", !Reply.of(after).bool("global"));
    }

    /**
     * This test fails if production breaks the contract that the overworld is a body of an authored
     * galaxy — dim 0 in the registry the save writes — so what a pad standing on EARTH may be aimed
     * at after a restart is what the first server taught it, and only that.
     */
    @Test
    @Pins("INV-DIM-22")
    @RedWitness(member = "DimensionManager#createAndLoadDimensions",
            at = "// The overworld is a body of an authored galaxy too. A pack that states no DIMID 0\n"
                    + "// still has an Earth, and what Earth learns is carried by the save only while dim 0\n"
                    + "// sits in the registry the save writes; a reload then registers the SAVED dim 0\n"
                    + "// through the reconcile loop below, carrying that learning back in. A pack that\n"
                    + "// DOES state a DIMID 0 has it registered above, this call is refused, and the\n"
                    + "// authored body stays the one.\n"
                    + "this.registerDimNoUpdate(overworldProperties, false);",
            replacedBy = "",
            fails = "the overworld must be a body an authored galaxy registers",
            on = "2026-12-21")
    public void whatTheOverworldLearnedIsStillKnownToItOnTheNextServer() throws Exception {
        firstBoot = RealDedicatedServerHarness.startWith(harnessBoot(), workDir, /*cleanupOnClose=*/false);

        // ARRANGEMENT, stated as premises so a fixture failure cannot read as a handoff failure:
        // the pack authors no DIMID 0, so Earth is in the registry only through the registration
        // under test; the production setter taught it, and the taught address sits in ITS set
        // alone. Earth's world is the server's own overworld, always up — there is no dim load to
        // do before asking either verb of it.
        String taught = String.join("\n", firstBoot.client().arrange(
                "stellurgytest arrange planet-teach " + OVERWORLD + " " + LEARNED_ABOUT));
        ArrangementFailure.requireArranged(
                "the overworld must be a body an authored galaxy registers: " + taught,
                Reply.of(taught).ok() && Reply.of(taught).bool("local"));
        String before = String.join("\n", firstBoot.client().read(
                "stellurgytest planet knowledge " + OVERWORLD + " " + LEARNED_ABOUT));
        ArrangementFailure.requireArranged(
                "the taught address must sit in the overworld's own set and in no global one: " + before,
                Reply.of(before).bool("local") && !Reply.of(before).bool("global"));

        firstBoot.close();
        firstBoot = null;

        secondBoot = RealDedicatedServerHarness.startWith(harnessBoot(), workDir, /*cleanupOnClose=*/false);
        String after = String.join("\n", secondBoot.client().read(
                "stellurgytest planet knowledge " + OVERWORLD + " " + LEARNED_ABOUT));

        // THE HANDOFF. The pack authors no body at dim 0, so Earth crosses the restart through the
        // save alone, and what it learned must come back on the body that learned it — a load that
        // promoted Earth's finding to the pack's global floor would put it in every pad's list in
        // the galaxy.
        assertTrue("what the overworld learned must still be known to it on the next server"
                + " (before=" + before + " after=" + after + ")", Reply.of(after).bool("local"));
        assertTrue("the load must not promote the overworld's learning into the global floor"
                + " (before=" + before + " after=" + after + ")", !Reply.of(after).bool("global"));
    }
}
