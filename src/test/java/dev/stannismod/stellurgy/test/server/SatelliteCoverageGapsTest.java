package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import org.junit.Test;


import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * coverage-gap closure for per-satellite behaviour.
 *
 * <p>Adds contract-level pins for behaviour the first two satellite
 * suites didn't reach. All assertions target observable outcomes
 * (block state, biome state, satellite-query result) rather than
 * internal counters or specific impl constants.</p>
 *
 * <ul>
 *   <li>WeatherController mode 1 (water &rarr; air) and mode 2 (air &rarr;
 *       water) — pinning the visible block-state outcomes of each
 *       mode (the prior suite only covered mode 0).</li>
 *   <li>Mode-change discards old-mode queued work — switching modes
 *       between queue-build and tick must NOT process the queued
 *       positions under the OLD mode's rules.</li>
 *   <li>BiomeChanger drains multiple queued positions over time when
 *       given power.</li>
 *   <li>BiomeChanger with no configured biome leaves the world's
 *       biomes unchanged (no rogue mutation under misconfiguration).</li>
 *   <li>{@code canTick()=false} gate — production's
 *       {@code DimensionProperties.addSatellite} filters non-tickable
 *       satellites out of the tick loop's data structure. This pin
 *       is necessarily structural (SpyTelescope's tickEntity is a
 *       no-op so an observable-side-effect probe can't distinguish
 *       "in map but no-op" from "not in map"); the comment in the
 *       test documents the rationale.</li>
 *   <li>Dead satellites are purged from satellite queries on the next
 *       dim tick — the user-observable consequence of the
 *       {@code DimensionProperties.tick} removal branch.</li>
 * </ul>
 */
public class SatelliteCoverageGapsTest extends AbstractSharedServerTest {
    @dev.stannismod.stellurgy.test.contract.Pins("INV-SAT-10")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SatelliteBiomeChanger#addBlockToList",
            at = "if (toChangeList.size() < maxQueuedBlocks)", replacedBy = "if (Boolean.TRUE)",
            fails = "an untouched satellite must stop accepting positions at its initial limit", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SatelliteBiomeChanger#performAction",
            at = "maxQueuedBlocks = 8000;", replacedBy = "maxQueuedBlocks = 1024;",
            fails = "the activated satellite must accept positions up to its raised limit", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SatelliteBiomeChanger#performAction",
            at = "maxQueuedBlocks = 8000;",
            replacedBy = "maxQueuedBlocks = 8000; for (SatelliteBase other : dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getDimensionProperties(getDimensionId()).getAllSatellites()) { if (other instanceof SatelliteBiomeChanger) ((SatelliteBiomeChanger) other).maxQueuedBlocks = 8000; }",
            fails = "activating another satellite must not raise this satellite's limit", on = "2026-11-25")
    @Test public void aBiomeChangersFirstActionRaisesOnlyItsOwnQueueLimit() throws Exception {
        int dim = plot().dim;
        String first = arrange("stellurgytest satellite create " + dim + " biomeChanger 0 0 0").text("id");
        String second = arrange("stellurgytest satellite create " + dim + " biomeChanger 0 0 0").text("id");
        String location = " " + plot().centerX() + " 0 " + plot().centerZ();
        try {
            for (String id : new String[]{first, second}) {
                arrange("stellurgytest satellite queue-biome-batch " + dim + " " + id + location + " 1025").requireOk();
                assertEquals("an untouched satellite must stop accepting positions at its initial limit",
                        1024 * 3, read("stellurgytest satellite poslist-size " + dim + " " + id).integer("posListSize"));
            }
            act("stellurgytest satellite perform-action " + dim + " " + first + location).requireOk();
            for (String id : new String[]{first, second}) {
                arrange("stellurgytest satellite queue-biome-batch " + dim + " " + id + location + " 8001").requireOk();
            }
            assertEquals("the activated satellite must accept positions up to its raised limit", 8000 * 3,
                    read("stellurgytest satellite poslist-size " + dim + " " + first).integer("posListSize"));
            assertEquals("activating another satellite must not raise this satellite's limit", 1024 * 3,
                    read("stellurgytest satellite poslist-size " + dim + " " + second).integer("posListSize"));
        } finally {
            for (String id : new String[]{first, second}) arrange("stellurgytest satellite set-dead " + dim + " " + id);
        }
    }

    private static final String ID = "id";
    private static final String BLOCK = "block";
    private static final String BIOME = "biome";
    private static final String TICKING_IDS = "ids";
    private static final String CAN_TICK = "canTick";

    /** Pin: WeatherController mode 1 (drain) — a queued water-block
     *  position becomes air after one tick. */
    @Test
    public void weatherControllerMode1ReplacesWaterWithAir() throws Exception {
        long satId = createSat("weatherController", 100, 10_000, 1000);
        int x = 5200, y = 200, z = 5200;

        client().arrange("stellurgytest fill 0 " + x + " " + y + " " + z + " "
                + x + " " + y + " " + z + " minecraft:water");
        String preBlock = String.join("\n", client().read(
                "stellurgytest block at 0 " + x + " " + y + " " + z));
        String preBlockName = stringField(BLOCK, preBlock, "block");
        assertTrue("test setup: pre-block must be water or flowing_water; " + preBlock,
                "minecraft:water".equals(preBlockName)
                        || "minecraft:flowing_water".equals(preBlockName));

        client().arrange("stellurgytest satellite weather-mode 0 " + satId + " 1");
        client().arrange("stellurgytest satellite weather-add-pos 0 " + satId
                + " " + x + " " + y + " " + z);
        client().act("stellurgytest satellite tick 0 " + satId + " 1");

        String postBlock = String.join("\n", client().read(
                "stellurgytest block at 0 " + x + " " + y + " " + z));
        String b = stringField(BLOCK, postBlock, "block");
        assertEquals("mode-1 WeatherController tick must replace a water "
                + "block in viable_positions with air; " + postBlock,
                "minecraft:air", b);
    }

    /** Pin: WeatherController mode 2 (alt rain) — air &rarr; water like
     *  mode 0 but via the independent mode-2 code branch. */
    @Test
    public void weatherControllerMode2ReplacesAirWithWater() throws Exception {
        long satId = createSat("weatherController", 100, 10_000, 1000);
        int x = 5300, y = 200, z = 5300;

        client().arrange("stellurgytest fill 0 " + x + " " + y + " " + z + " "
                + x + " " + y + " " + z + " minecraft:air");
        client().arrange("stellurgytest satellite weather-mode 0 " + satId + " 2");
        client().arrange("stellurgytest satellite weather-add-pos 0 " + satId
                + " " + x + " " + y + " " + z);
        client().act("stellurgytest satellite tick 0 " + satId + " 1");

        String postBlock = String.join("\n", client().read(
                "stellurgytest block at 0 " + x + " " + y + " " + z));
        String b = stringField(BLOCK, postBlock, "block");
        assertEquals("mode-2 WeatherController tick must replace an air "
                + "block in viable_positions with water; " + postBlock,
                "minecraft:water", b);
    }

    /** Pin: when the satellite's mode changes between queue-build and
     *  tick, the queued positions must NOT be processed under either
     *  the old mode's rules or the new mode's rules — they're
     *  discarded.
     *
     *  <p>This contract represents the player atomically changing mode
     *  while work is queued. The test uses an atomic compound probe
     *  ({@code weather-discard-test}) so the mode-mismatch window
     *  isn't lost to a racing background dim tick — without
     *  atomicity, a background tick can synchronise
     *  {@code last_mode_id} before our forced tick observes the
     *  mismatch, and subsequent ticks would process the queue
     *  normally.</p>
     */
    @Test
    public void weatherControllerModeChangeDiscardsQueuedWork() throws Exception {
        long satId = createSat("weatherController", 100, 10_000, 1000);
        int x = 5400, y = 200, z = 5400;
        int n = 3;

        // Set up AIR blocks. Without a mode change, mode 2 would
        // convert these to WATER.
        client().arrange("stellurgytest fill 0 " + x + " " + y + " " + z + " "
                + (x + n - 1) + " " + y + " " + z + " minecraft:air");

        // Atomic: queue N AIR-targeting positions, switch mode_id to 2
        // (last_mode_id stays 0), invoke tickEntity once — all on the
        // same server-thread call, so the mode-mismatch IS the state
        // visible to that single tickEntity.
        client().act("stellurgytest satellite weather-discard-test 0 " + satId
                + " 2 " + x + " " + y + " " + z + " " + n);

        // None of the queued positions must have been converted to
        // water — the mode-change discarded the work.
        for (int i = 0; i < n; i++) {
            int px = x + i;
            String b = stringField(BLOCK, String.join("\n", client().read(
                    "stellurgytest block at 0 " + px + " " + y + " " + z)), "block");
            assertEquals("queued positions must NOT be processed when "
                    + "mode changes between queue-build and tick; pos=("
                    + px + "," + y + "," + z + ") block=" + b,
                    "minecraft:air", b);
        }
    }

    /** Pin: multiple queued positions all eventually terraform when
     *  the satellite has sufficient power and time. Pins the
     *  multi-position contract (queueing more than one pos isn't a
     *  stuck path) without nailing down exact batch size or per-tick
     *  throughput. */
    @Test
    public void biomeChangerEventuallyTerraformsAllQueuedPositions() throws Exception {
        long satId = createSat("biomeChanger", 100, 10_000, 1000);
        // The band. A biome is a property of the COLUMN in 1.12, so the Y this reads and terraforms
        // at never mattered — which is exactly why it sat at a hard-coded 70 until 2026-09-14,
        // inheriting whatever the seed put there for no reason at all.
        int baseX = 5500, y = dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y, z = 5500;
        int n = 5;

        // Pre-load chunks at the synthetic test positions.
        client().arrange("stellurgytest fill 0 " + baseX + " " + y + " " + z + " "
                + (baseX + n - 1) + " " + y + " " + z + " minecraft:air");

        // Snapshot the pre-terraform biome — for the assertion to be
        // meaningful, the target must differ from this. Use desert
        // (id=2); fall back to plains if pre is already desert.
        String preBiomeResp = String.join("\n", client().read(
                "stellurgytest block biome-at 0 " + baseX + " " + y + " " + z));
        String preBiome = stringField(BIOME, preBiomeResp, "biome");
        int targetBiomeId = preBiome.endsWith("desert") ? 1 : 2;

        client().arrange("stellurgytest satellite biome-set 0 " + satId + " " + targetBiomeId);
        client().arrange("stellurgytest satellite force-charge 0 " + satId + " 5000");
        for (int i = 0; i < n; i++) {
            client().arrange("stellurgytest satellite biome-add-pos 0 " + satId
                    + " " + (baseX + i) + " " + y + " " + z);
        }
        // Give the satellite a generous tick budget — the contract is
        // "all queued positions eventually terraform with power"; the
        // exact tick count is impl. 5 ticks is enough even under
        // pessimistic per-tick throughput.
        client().act("stellurgytest satellite tick 0 " + satId + " 5");

        for (int i = 0; i < n; i++) {
            int px = baseX + i;
            String b = stringField(BIOME, String.join("\n", client().read(
                    "stellurgytest block biome-at 0 " + px + " " + y + " " + z)), "biome");
            assertTrue("queued position must be terraformed after the "
                    + "satellite ticks with sufficient power; pos=("
                    + px + "," + y + "," + z + ") preBiome=" + preBiome
                    + " biome=" + b,
                    !preBiome.equals(b));
        }
    }

    /** Pin: a BiomeChanger with no configured biome does NOT mutate
     *  world biomes — under misconfiguration (null biomeId from save
     *  corruption, mod-compat fallback, etc.) the satellite must be
     *  inert from the player's POV, not silently terraform to some
     *  default. */
    @Test
    public void biomeChangerWithoutConfiguredBiomeLeavesWorldUnchanged() throws Exception {
        long satId = createSat("biomeChanger", 100, 10_000, 1000);
        int x = 5600, y = dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y, z = 5600;

        client().arrange("stellurgytest fill 0 " + (x - 1) + " " + (y - 1) + " " + (z - 1) + " "
                + (x + 1) + " " + (y + 1) + " " + (z + 1) + " minecraft:air");
        String preBiome = stringField(BIOME, String.join("\n", client().read(
                "stellurgytest block biome-at 0 " + x + " " + y + " " + z)), "biome");

        // Null biomeId BEFORE queueing so any background tick can only
        // observe the null state.
        client().arrange("stellurgytest satellite biome-null 0 " + satId);
        client().arrange("stellurgytest satellite force-charge 0 " + satId + " 5000");
        client().arrange("stellurgytest satellite biome-add-pos 0 " + satId + " " + x + " " + y + " " + z);
        client().act("stellurgytest satellite tick 0 " + satId + " 1");

        String postBiome = stringField(BIOME, String.join("\n", client().read(
                "stellurgytest block biome-at 0 " + x + " " + y + " " + z)), "biome");
        assertEquals("biome at pos must be unchanged when satellite has "
                + "no configured biome; preBiome=" + preBiome
                + " postBiome=" + postBiome,
                preBiome, postBiome);
    }

    /** Structural pin:
     *  a satellite with {@code canTick()=false} (SpyTelescope) is
     *  registered in the dim's satellite list but excluded from the
     *  production tick loop's data structure ({@code tickingSatellites}).
     *
     *  <p>Ideally we'd assert this via an observable side effect (i.e.
     *  "no tick = no battery growth"), but SpyTelescope's
     *  {@code tickEntity} is a no-op that doesn't call super either —
     *  battery would not change whether the production gate fires or
     *  not, so the observable-side-effect approach can't distinguish
     *  "in the map but no-op" from "not in the map".</p>
     *
     *  <p>The contract this pin protects: production's tick loop
     *  iterates {@code tickingSatellites} (not {@code satellites}),
     *  so the gate matters for any future canTick=false satellite
     *  with side-effect-bearing tickEntity. We test the gate
     *  directly because the visible consequence isn't reachable
     *  through SpyTelescope.</p>
     */
    @Test
    public void satelliteWithCanTickFalseIsNotAddedToTickingList() throws Exception {
        String resp = String.join("\n", client().arrange(
                "stellurgytest satellite create-spy-telescope 0"));
        assertTrue("create-spy-telescope failed: " + resp, Reply.of(resp).ok());
        Reply mReply = Reply.of(resp);
        assertTrue("could not extract id from create response: " + resp, mReply.has(ID));
        long spyId = Long.parseLong(mReply.text(ID));
        assertEquals("SpyTelescope MUST report canTick=false (the registration "
                + "gate that protects DimensionProperties.tick from ticking "
                + "non-ticking satellites); " + resp,
                "false", stringField(CAN_TICK, resp, "canTick"));

        // The SpyTelescope must be in the satellites lifecycle list...
        String lifecycle = String.join("\n", client().read(
                "stellurgytest satellite list 0"));
        Reply.of(lifecycle).element("satellites", "id", String.valueOf(spyId));

        // ...but NOT in the tickingSatellites map.
        String ticking = String.join("\n", client().read(
                "stellurgytest satellite ticking-list 0"));
        // The field is a JSON ARRAY; its text comes back bracketed and the reader below asks whether
        // an id is IN it, so the brackets go rather than being matched around.
        String ids = String.valueOf(stringField(TICKING_IDS, ticking, "ids"))
                .replace("[", "").replace("]", "");
        // ids is a comma-joined list of longs (or empty). Match the
        // exact id as a token to avoid false positives via substring.
        boolean inTicking = (',' + ids + ',').contains("," + spyId + ",");
        assertTrue("canTick=false satellite must NOT be in tickingSatellites; "
                + "id=" + spyId + " ticking ids=" + ids, !inTicking);
    }

    /** Pin: a dead satellite disappears from satellite queries —
     *  callers querying it by id after death receive a "not found"
     *  response, not a stale reference. Observable through the
     *  public {@code satellite info} probe (which itself wraps the
     *  same {@code DimensionProperties.getSatellite} call any
     *  in-mod consumer would use). */
    @Test
    public void deadSatelliteIsRemovedFromSatelliteQueries() throws Exception {
        // A type the server ticks: the tick's removal branch decides only for those. A satellite that is not
        // ticked becomes dead in production only through removeSatellite, which has already removed it.
        long satId = createSat("biomeChanger", 100, 1000, 1000);

        // Sanity: freshly-created satellite is queryable.
        String pre = String.join("\n", client().read(
                "stellurgytest satellite info 0 " + satId));
        assertTrue("freshly-created satellite must be queryable via "
                + "satellite info; resp=" + pre,
                String.valueOf(satId).equals(Reply.of(pre).text("id")));

        // Mark dead + drive one DimensionProperties.tick() so the
        // production removal branch fires synchronously (instead of
        // waiting for the next background dim tick).
        client().arrange("stellurgytest satellite set-dead 0 " + satId);
        client().act("stellurgytest satellite force-tick-dim 0");

        String post = String.join("\n", client().read(
                "stellurgytest satellite info 0 " + satId));
        // absence is the answer: a reply with NO `error` is the success shape, and "the
        // verb refused, with this reason" is exactly what this claim measures.
        assertTrue("dead satellite must no longer be queryable by id; "
                + "info should report not-found, got=" + post,
                "satellite not found".equals(Reply.of(post).textOr("error", null)));
    }

    // -- helpers ----------------------------------------------------------

    private long createSat(String type, int powerGen, int powerStorage, int maxData) throws Exception {
        String resp = String.join("\n", client().arrange(
                "stellurgytest satellite create 0 " + type + " " + powerGen + " "
                        + powerStorage + " " + maxData));
        assertTrue("satellite create (" + type + ") failed: " + resp,
                Reply.of(resp).ok());
        Reply mReply = Reply.of(resp);
        assertTrue("could not extract id from create response: " + resp, mReply.has(ID));
        return Long.parseLong(mReply.text(ID));
    }

    private String stringField(String field, String src, String name) {
        Reply reply = Reply.of(src);
        assertTrue("field " + name + " missing in: " + src, reply.has(field));
        return reply.text(field);
    }
}
