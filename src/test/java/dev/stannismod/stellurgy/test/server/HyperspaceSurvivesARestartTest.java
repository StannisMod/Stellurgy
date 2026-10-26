package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractHeadlessServerTest;
import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * <b>A restart is something a jump survives.</b> A ship parked in hyperspace is still parked in
 * hyperspace after the server has actually stopped and started again — JUMP-9's physical half.
 *
 * <h2>Why this needs TWO server JVMs</h2>
 *
 * The claim is about what survives a shutdown save and a fresh boot, and neither of those happens
 * in-process. An in-process "restart" — re-importing a record into a live manager — is the shape
 * {@code VSShipTransitPersistTest} already uses, and its own javadoc says so: the JVM does not
 * restart, so hyperspace is never truly re-created and the physics mod's per-world data is never
 * re-read from disk. That is exactly the half this test exists to measure, so this class manages its
 * own harnesses rather than extending the one-harness base.
 *
 * <h2>What it measures</h2>
 *
 * Two things, in the order that makes a failure readable:
 *
 * <ol>
 *   <li><b>The jump came back as the SHIP</b> — production's restore found the hull still standing in
 *       its lane and resumed the jump on it ({@code transitsParked}). A jump whose lane came back
 *       empty is still "in transit" and still arrives, by pasting the block snapshot it carries, so
 *       the count of jumps cannot tell a survived hull from a rebuilt copy. The snapshot path is what
 *       a jump silently degrades to when hyperspace does not come back, which is why this is asserted
 *       first.</li>
 *   <li><b>The hull itself survived</b> — the ship is still registered in hyperspace, from the
 *       physics mod's own per-world registry, read on a fresh JVM off the same world root.</li>
 * </ol>
 *
 * <p>Hyperspace's chunks live in a folder named after the world rather than after the dimension id
 * this boot happened to mint, and nothing wipes it: the ids differ freely between the two boots and
 * the content does not move.</p>
 *
 * <h2>Why the arrangement hands the jump to production</h2>
 *
 * <p>The {@code stellurgytest space transit-*} probes build a PRIVATE transit manager, so a jump they start
 * is invisible to production's save and restore. Left that way, the hull this test parks looks to the
 * boot reconciliation exactly like a hull no record claims — and it is collected, correctly. So the
 * arrangement calls {@code transit-claim} before the shutdown: being claimed is the difference
 * between a ship in flight and abandoned debris, and only a claimed jump is the subject here.</p>
 *
 * <p>The record's own decisions — reclaiming the lane, adopting the parked hull, falling back to the
 * snapshot when the lane came back empty, disposing of what no record claims — are pinned in
 * {@code testUnit} ({@code ShipTransitManagerTest}); this pins the physical half those decisions are
 * made about, across a real restart.</p>
 *
 * <p>SEPARATE-BOOT: a server restart that is the subject — the scenario boots a server, parks a hull
 * mid-jump, stops it, and boots a second one over the same world root. A mechanics test (the jump is
 * arranged by probes), not a player's path, hence no {@code E2E} in its name.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.SERVER_RESTART)
public class HyperspaceSurvivesARestartTest extends AbstractMechanicsTest {

    /**
     * The eviction announcements already made for this test's own logs. Per test INSTANCE: this class
     * boots its harness per test (or manages it itself), so the server and client whose counters it
     * compares live no longer than this instance.
     */
    private final EvictionReports evictions = new EvictionReports();

    private EvictionReports evictionReports() {
        return evictions;
    }

    /** World a ship is given to appear in VS's registry - the old 60 x 250 ms. */
    private static final int REGISTER_TICKS = 300;

    /**
     * Slow enough that the ship is still parked in its lane when the server goes down AND for the
     * whole of the next boot. The cells sit a sector (4M blocks) apart, so one block per tick is
     * roughly forever: production picks the restored jump up and advances it from this boot's clock,
     * and a speed that merely outlasts the shutdown would let it ARRIVE while boot 2 is coming up —
     * an empty hyperspace that looks exactly like a lost one.
     */
    private static final long PARK_SPEED = 1L;


    /**
     * A per-world ship registry holding nothing weighs this on disk. Diagnostic only — it separates
     * the registries worth printing from the ~100 empty ones every space dim writes, and it is a
     * lower bound rather than an exact figure, so a payload that only just carries something still
     * prints.
     */
    private static final long EMPTY_REGISTRY_BYTES = 200L;

    private ServerRoot root;
    private RealDedicatedServerHarness harness;

    @Before
    public void seedWorldDirectory() throws Exception {
        Assume.assumeTrue(
                "Server harness disabled - set -D" + AbstractHeadlessServerTest.PROP_HARNESS_ENABLED + "=true",
                Boolean.parseBoolean(System.getProperty(
                        AbstractHeadlessServerTest.PROP_HARNESS_ENABLED, "false")));
        root = ServerRoot.fresh("forge-server-hyperspace-durability-");
    }

    @After
    public void closeHarness() throws Exception {
        if (harness != null) {
            harness.close();
            harness = null;
        }
    }

    /** The JSON object a probe answered, out of the lines it was sent back as (each caller sends in its role). */
    private static String envelope(List<String> lines) {
        String envelope = "";
        for (String line : lines) {
            int brace = line.indexOf('{');
            if (brace >= 0 && line.endsWith("}")) {
                envelope = line.substring(brace);
            }
        }
        return envelope;
    }

    private static int readInt(String json, String key) {
        Reply reply = Reply.of(json);
        assertTrue("expected int \"" + key + "\" in: " + json, reply.has(key));
        return reply.integer(key);
    }

    private static int readIntOr(String json, String key, int def) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb takes the
        // default as an argument, so every call site names what a missing field means there.
        return Reply.of(json).integerOr(key, def);
    }

    private static boolean readBool(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).boolOr(key, false);
    }

    /**
     * This boot's reader of the server's ordered event log.
     *
     * <p>Built per call rather than held in a field: {@code harness} is a different JVM on either
     * side of the restart this class exists to measure, and a reader captured on boot 1 would be
     * addressing a server that has stopped.</p>
     */
    private Events serverEvents() {
        return new Events(c -> envelope(harness.client().read(c)),
                ticks -> GameTicks.advance(harness.client(), GameTicks.server(), ticks), evictionReports());
    }

    /**
     * Wait for the substrate's registry to take THIS craft, and raise an arrangement failure if it
     * never does.
     *
     * <p>{@code ship_spawned} is written from the registry's own {@code addShip} and carries the
     * durable Stellurgy id the hull was bound with, so the wait ends on the add itself and names the craft
     * the fixture just built. The count it replaces ({@code vs ship-count-all >= 1}) could not say
     * WHICH ship it had found — a dimension holding somebody else's hull satisfied it — and needed
     * a budget to say how long it would keep asking.</p>
     *
     * <p>The mark is the caller's and must precede {@link TransitSetup#piloted}: the registry add
     * happens inside that call, so a mark taken after it would be waiting for a second ship.</p>
     */
    private void requireRegistered(long mark, TransitSetup setup, int dim) throws Exception {
        try {
            serverEvents().awaitField(mark, "ship_spawned", "stellurgyShip", setup.durableId,
                    "the fixture ship never entered the registry in the origin cell (dim "
                            + dim + ")", REGISTER_TICKS);
        } catch (AssertionError neverBuilt) {
            // The TYPE is what carries the distinction into the gate's XML: nothing has been
            // measured yet at this line, so this is a fixture that did not come up rather than a
            // product that is broken.
            ArrangementFailure.arrangementFailed(neverBuilt.getMessage());
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"JUMP-9", "JUMP-10", "INV-SPC-14"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "carrying its parked hull", member = "SpaceSlotPool#hyperspaceSubfolder",
            at = "return \"advRocketry/hyperspace\";",
            replacedBy = "return \"advRocketry/hyperspace\" + java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();",
            fails = "a jump restored across the restart must still be carrying its parked hull", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "carrying its parked hull",
            member = "ShipTransitManager#importTransit",
            at = "boolean parked = record.hyperAnchor != null && crosser.parkedShipPresent(record.hyperAnchor);",
            replacedBy = "boolean parked = Boolean.FALSE;",
            fails = "a jump restored across the restart must still be carrying its parked hull", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "still parked",
            member = "ShipTransitManager#reconcileParkedShips",
            at = "if (lane == null || claimed.contains(lane)) {", replacedBy = "if (lane == null) {",
            fails = "a ship parked in hyperspace must still be parked in hyperspace after a real", on = "2026-10-26")
    @Test
    public void aShipParkedInHyperspaceIsStillThereAfterTheServerRestarts() throws Exception {
        // ── boot 1: put a real ship into hyperspace and shut the server down under it ────────────
        harness = RealDedicatedServerHarness.startWith(harnessBoot(), root, false);

        // Marked before the fixture is built: the registry add awaited below happens INSIDE
        // `piloted`, so a mark taken after it would be waiting for a second ship.
        long buildMark = serverEvents().mark();
        TransitSetup setup = TransitSetup.piloted(c -> envelope(harness.client().arrange(c)));
        int originDim = setup.originDim;
        requireRegistered(buildMark, setup, originDim);

        String begin = envelope(harness.client().act("stellurgytest space transit-begin " + originDim + " 1 64 1 " + PARK_SPEED));
        assertTrue("the departure crossing must put the ship into hyperspace: " + begin,
                readBool(begin, "began"));

        // READ, not driven. This scenario needs the jump to still be IN FLIGHT when the server
        // goes down, and the server is now advancing it on its own tick -- so a pump here would
        // be pushing this test's own subject towards the exit for the sake of a field read.
        String tick = envelope(harness.client().arrange("stellurgytest space transit-status"));
        TransitStatus parked = TransitStatus.of(tick);
        int hyperDimBefore = parked.hyperDim;
        int inTransit = parked.inTransit;
        requireArranged("the jump must still be in flight when the server goes down, or"
                + " nothing is parked to survive anything: " + tick, inTransit >= 1);

        // THE CONTROL, and it is not optional: if this craft did not reach hyperspace on this boot,
        // "not there after the restart" would be the arrangement's own answer rather than the
        // product's. Asked by the craft's durable name, the identity a crossing preserves.
        String durable = setup.requireDurableId();
        String parkedBefore = envelope(harness.client().read("stellurgytest vs ship-uuid " + hyperDimBefore
                + " " + durable));
        requireArranged("this scenario's craft " + durable + " must actually be registered in hyperspace"
                + " (dim " + hyperDimBefore + ") before the restart: " + parkedBefore,
                Reply.of(parkedBefore).bool("found"));

        // Hand the jump to PRODUCTION, so what crosses the restart is a claimed jump rather than a
        // hull sitting in a lane. It is the arrangement's job because the probe stack builds its own
        // transit manager: without the claim the boot reconciliation is right to collect the hull, and
        // this test would be measuring an abandoned ship rather than a jump in flight.
        String claim = envelope(harness.client().arrange("stellurgytest space transit-claim"));
        requireArranged("production must take the claim, or nothing on the far side of the"
                + " restart is restoring a jump: " + claim,
                readBool(claim, "ok") && readIntOr(claim, "claimed", 0) >= 1);

        // No explicit save: what survives has to survive the shutdown save alone, which is the only
        // save a real operator's stop ever runs.
        harness.close();
        harness = null;

        // Boot 1's own account of that save, read BETWEEN the boots. Both readings have to be taken
        // here: boot 2 re-inits hyperspace (rewriting its data file) and the preserved server log is
        // one file per test JVM, so boot 2 overwrites both. A reading taken after the whole run
        // describes boot 2 while appearing to describe boot 1.
        String savedRegistries = capabilityFilesOnDisk();
        String boot1Serialisations = serialisationLines();

        // ── boot 2: a brand new server JVM, same world root ──────────────────────────────────────
        harness = RealDedicatedServerHarness.startWith(harnessBoot(), root, false);
        SubsystemStatus status = SubsystemStatus.read(c -> envelope(harness.client().read(c)));
        assertTrue("the production subsystem must come up again on boot 2, or nothing below is"
                + " exercising it: " + status.raw(), status.registered);

        // The jump resumed as the SHIP, not as a copy of it. A restored transit that found its lane
        // empty is still "in transit" and still arrives — by pasting the block snapshot it carries —
        // so the count of jumps alone cannot tell a survived hull from a rebuilt one, and the snapshot
        // path is exactly what a jump degrades to when hyperspace does not come back. Asserted BEFORE
        // the ship count below, because this is the reading that says which product came back.
        assertTrue("a jump restored across the restart must still be carrying its parked hull, not"
                        + " falling back to the block snapshot: " + status.raw()
                        + "\n  registries on disk after boot 1: " + savedRegistries,
                status.transitsParked >= 1);

        // Re-derive hyperspace's id on THIS boot rather than reusing boot 1's: the id is minted per
        // boot by a free-id scan, and the whole point of naming the folder after the world is that
        // the content no longer depends on which id the scan lands on.
        TransitSetup.piloted(c -> envelope(harness.client().arrange(c))); // the probe stack must come up on boot 2, or nothing below reads anything
        int hyperDimAfter = TransitStatus.read(c -> envelope(harness.client().arrange(c))).hyperDim;

        String parkedAfter = envelope(harness.client().read("stellurgytest vs ship-uuid " + hyperDimAfter
                + " " + durable));
        assertTrue("a ship parked in hyperspace must still be parked in hyperspace after a real"
                + " restart - that is what makes a jump something a restart is survivable BY."
                + " Hyperspace was dim " + hyperDimBefore + " on boot 1 and dim " + hyperDimAfter
                + " on boot 2; craft " + durable + " before: " + parkedBefore + ", after: " + parkedAfter
                + "\n  registries on disk after boot 1: " + savedRegistries
                + "\n  boot 1 serialisations: " + boot1Serialisations,
                Reply.of(parkedAfter).bool("found"));
    }

    /**
     * Every per-world ship registry the save holds, with its size — the on-disk half of the reading.
     * Which world each file belongs to is in its PATH, so a payload can be attributed to a dimension
     * instead of guessed at from its size.
     */
    private String capabilityFilesOnDisk() {
        String space = ServerRoot.LEVEL_NAME + "/advRocketry";
        if (!root.exists(space)) {
            return "no " + space + " on disk at all";
        }
        StringBuilder out = new StringBuilder();
        int empty = 0;
        try {
            for (java.util.Map.Entry<String, Long> dat : root.sizesUnder(space, "capabilities.dat").entrySet()) {
                // Every space dim writes one of these and almost all of them are the empty payload;
                // listing a hundred of those buries the two that carry a ship. The count is kept so
                // "nothing was written at all" stays distinguishable from "everything was empty".
                if (dat.getValue() <= EMPTY_REGISTRY_BYTES) {
                    empty++;
                    continue;
                }
                out.append("\n    ").append(dat.getKey()).append(" = ")
                        .append(dat.getValue()).append(" bytes");
            }
        } catch (Exception e) {
            return "could not be read: " + e;
        }
        return (out.length() == 0 ? "every registry on disk is empty" : out.toString())
                + "\n    (" + empty + " further registries hold no ship)";
    }

    /**
     * What the physics mod said it wrote, from the server log the harness preserves at close. Each
     * line names the world and the ship count, so "one big payload and several empty ones" can be
     * attributed rather than inferred from the sizes.
     */
    private String serialisationLines() {
        try {
            Path log = RealDedicatedServerHarness.preservedLogPath();
            if (!Files.isRegularFile(log)) {
                return "no preserved server log at " + log;
            }
            java.util.List<String> hits = new java.util.ArrayList<>();
            for (String line : Files.readAllLines(log, java.nio.charset.StandardCharsets.UTF_8)) {
                if (line.contains("VS serialization") || line.contains("VS deserialization")) {
                    hits.add(line.substring(Math.max(0, line.indexOf("VS "))));
                }
            }
            if (hits.isEmpty()) {
                return "the server log holds no VS (de)serialization line at all";
            }
            // The tail is the shutdown save; earlier lines are autosaves of the same worlds.
            return "\n    " + String.join("\n    ",
                    hits.subList(Math.max(0, hits.size() - 20), hits.size()));
        } catch (Exception e) {
            return "could not be read: " + e;
        }
    }
}
