package dev.stannismod.stellurgy.test.server;

// migrated to AbstractSharedServerTest

import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.world.ChunkProviderCavePlanet;
import dev.stannismod.stellurgy.world.ChunkProviderPlanet;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * worldgen smoke + determinism.
 *
 * Until this point we had zero coverage of the actual chunk-generation path.
 * Here we exercise the public probe surface ({@code /stellurgytest worldgen sample}
 * and {@code worldgen ore-stats}) on a real Stellurgy planet dim to:
 *
 *   - prove {@code WorldProviderPlanet}'s chunk provider returns a chunk
 *     with valid top-Y / top-block / biome (smoke);
 *   - prove the same chunk sampled twice in the same session returns the
 *     same answer (within-session determinism — guards against a future
 *     "regenerate on every probe" bug);
 *   - prove the biome reported by sample matches the biome reported by
 *     ore-stats (the underlying ChunkProvider must be the SAME instance
 *     for both subcommands, not two parallel providers handing out
 *     different biome lookups).
 *
 * Cross-session determinism (same seed &rarr; identical histogram across server
 * restarts) is intentionally deferred to a later phase — it doubles the
 * harness boot time and the within-session check already catches the
 * majority of regenerator bugs.
 */
public class WorldgenDeterminismAndSamplingTest extends AbstractSharedServerTest {

    private static final String AR_DIMS_ARRAY_PATTERN = "stellurgyDimensions";
    private static final String TOP_Y_PATTERN = "topY";
    private static final String BIOME_PATTERN = "biome";
    private static final String TOP_BLOCK_PATTERN = "topBlock";

    private int firstNonOverworldStellurgyDimOrSkip() throws Exception {
        String joined = String.join("\n", client().read("stellurgytest dim list"));
        Assume.assumeFalse(
                "No Stellurgy dimensions registered — skipping (empty galaxy?)",
                (Reply.of(joined).arrayLength("stellurgyDimensions") == 0));
        Reply dims = Reply.of("stellurgytest dim list", joined);
        assertTrue("could not parse stellurgyDimensions array: " + joined, dims.has(AR_DIMS_ARRAY_PATTERN));
        for (int dim : dims.intArray(AR_DIMS_ARRAY_PATTERN)) {
            if (dim != 0) return dim;
        }
        Assume.assumeTrue(
                "Only overworld (dim 0) is registered as a Stellurgy planet — skipping",
                false);
        return -1;
    }

    private static String group(String field, String resp, String label) {
        Reply reply = Reply.of(resp);
        assertTrue("could not parse " + label + ": " + resp, reply.has(field));
        return reply.text(field);
    }

    @Test
    public void differentChunksReturnIndependentlyAddressableData() throws Exception {
        // Sanity that the probe isn't returning a cached "single chunk" for
        // every query — sample three distinct chunks and assert they don't
        // collapse to identical (topY,topBlock) triples.
        int dim = firstNonOverworldStellurgyDimOrSkip();
        client().arrange("stellurgytest dim load " + dim);

        // Use wider chunk spread (0/64/128 in X) so adjacent biome boundaries
        // are crossed even on Stellurgy's flat moon-style planets. With (0,4,8)
        // every sample landed in the same 16×16 biome cell on `moondark`,
        // legitimately collapsing topY+biome to identical and flaking the
        // assertion.
        String a = String.join("\n",
                client().read("stellurgytest worldgen sample " + dim + " 0 0"));
        String b = String.join("\n",
                client().read("stellurgytest worldgen sample " + dim + " 64 64"));
        String c = String.join("\n",
                client().read("stellurgytest worldgen sample " + dim + " 128 0"));

        String topAandBandC =
                group(TOP_Y_PATTERN, a, "topY") + "/"
                        + group(TOP_Y_PATTERN, b, "topY") + "/"
                        + group(TOP_Y_PATTERN, c, "topY");
        // If all three chunks have *identical* topY, that's possible on a
        // flat planet biome (atmosphere-vacuum desert moon, e.g.) — only
        // flag if all three are the same AND the biome is also the same;
        // the combined signature is what would betray a cache bug.
        String biomeSig = group(BIOME_PATTERN, a, "biome") + "/"
                + group(BIOME_PATTERN, b, "biome") + "/"
                + group(BIOME_PATTERN, c, "biome");
        // Either the topY differs OR the biome differs across the three.
        // If both are identical for three deliberately-spaced chunks, the
        // probe is almost certainly broken.
        boolean topYAllSame = group(TOP_Y_PATTERN, a, "topY")
                .equals(group(TOP_Y_PATTERN, b, "topY"))
                && group(TOP_Y_PATTERN, b, "topY")
                        .equals(group(TOP_Y_PATTERN, c, "topY"));
        boolean biomeAllSame = group(BIOME_PATTERN, a, "biome")
                .equals(group(BIOME_PATTERN, b, "biome"))
                && group(BIOME_PATTERN, b, "biome")
                        .equals(group(BIOME_PATTERN, c, "biome"));
        assertTrue("three spaced chunks reported identical (topY,biome) — probe likely caching\n"
                        + "  topY=" + topAandBandC + "\n  biome=" + biomeSig,
                !(topYAllSame && biomeAllSame));
    }

    /**
     * With its planet's per-biome crater gate FALSE, {@code MapGenCrater} carves no crater.
     *
     * <p>{@code MapGenCrater.recursiveGenerate} (and {@code MapGenCraterSmall}) had the spawn
     * condition {@code A || B && shouldCraterSpawn(...)}, which parses as {@code A || (B && gate)}: the
     * gate was bypassed whenever the chunkX RNG disjunct matched, so craters spawned in biomes with no
     * crater weight. The {@code worldgen crater-gate} probe drives the real generator on a
     * stone-filled ChunkPrimer with the planet's gate forced false (one weight-0 entry, restored
     * afterwards) and {@code chancePerChunk=1}, and counts excavated air.</p>
     */
    @Test
    public void craterGateRejectsNonCraterBiome() throws Exception {
        assertCraterGateRejects("");
    }

    /** The same gate in {@code MapGenCraterSmall}, which carried the same precedence bug. */
    @Test
    public void smallCraterGateRejectsNonCraterBiome() throws Exception {
        assertCraterGateRejects("small");
    }

    private void assertCraterGateRejects(String generatorArg) throws Exception {
        final int spaceDim = -2;
        String list = String.join("\n", client().read("stellurgytest dim list"));
        int dim = Integer.MIN_VALUE;
        for (int d : Reply.of("stellurgytest dim list", list).intArray(AR_DIMS_ARRAY_PATTERN)) {
            if (d != 0 && d != -1 && d != spaceDim) {
                dim = d;
                break;
            }
        }
        // A registered planet: the crater's ridge placement dereferences its biome and topBlock.
        ArrangementFailure.requireArranged(
                "a registered Stellurgy planet dim (valid biome/topBlock) is needed: " + list,
                dim != Integer.MIN_VALUE);
        client().arrange("stellurgytest dim load " + dim);

        String r = String.join("\n", client().arrange(
                ("stellurgytest worldgen crater-gate " + dim + " " + generatorArg).trim()));
        Reply reply = Reply.of(r);
        assertTrue("probe must run: " + r, reply.ok());
        assertTrue("field `airBlocks` not found in: " + r, reply.has("airBlocks"));
        int air = reply.integer("airBlocks");
        assertTrue("with the per-biome crater gate FALSE, the fixed (A||B)&&gate carves NO "
                        + "crater into the stone-filled chunk (0 excavated air). The buggy A||(B&&gate) "
                        + "bypasses the gate when the chunkX disjunct matches and drills air holes (>0). "
                        + "generator=" + (generatorArg.isEmpty() ? "crater" : generatorArg)
                        + " got airBlocks=" + air + " in " + r,
                air == 0);
    }

    // ---- the lander, the cave generator and the empty biome list ------------------------------------

    /** The block the Luna lander stands its engine on; the only rocket motor any generator lays. */
    private static final String ENGINE = "stellurgy:rocketmotor";
    /** The column the lander is laid in, as a decorator coordinate: chunk (146, 4), offset (11, 3). */
    private static final int LANDER_X = 2347;
    private static final int LANDER_Z = 67;
    /** The same offset in the next chunk east: a column every Luna chunk has, and only one may hold it. */
    private static final int NEIGHBOUR_X = LANDER_X + 16;

    /** The one registered planet named exactly {@code name}. */
    private int planetNamed(String name) throws Exception {
        int[] dims = read("stellurgytest planet named " + name).intArray("dims");
        ArrangementFailure.requireArranged("exactly one planet must be named " + name + ": "
                + java.util.Arrays.toString(dims), dims.length == 1);
        return dims[0];
    }

    /** The heights at which the engine stands in one column, refusing a column whose chunk was never populated. */
    private int[] enginesIn(int dim, int x, int z) throws Exception {
        Reply column = read("stellurgytest worldgen column " + dim + " " + x + " " + z + " " + ENGINE);
        ArrangementFailure.requireArranged("the column's chunk must have been populated, or no decorator"
                + " has had its say there: " + column.raw(), column.bool("populated"));
        return column.intArray("ys");
    }

    /**
     * Pins INV-WGEN-09: the lander is laid in exactly one column, and only on the world named Luna — its
     * engine stands once in Luna's lander column, not in the same offset of the next chunk of Luna, and not
     * in the same column of the overworld. Each of the three columns is read after its chunk was populated,
     * which is when the decorator runs.
     */
    @Pins("INV-WGEN-09")
    @RedWitness(verdict = "Luna's lander column", member = "MapGenLander#populateChunkPostEvent",
            at = "position.getZ() == 67 && position.getX() == 2347", replacedBy = "Boolean.FALSE",
            fails = "Luna's lander column must hold the lander's one engine", on = "2026-10-26")
    @RedWitness(verdict = "the next Luna chunk", member = "MapGenLander#populateChunkPostEvent",
            at = "&& position.getZ() == 67 && position.getX() == 2347", replacedBy = "",
            fails = "the same offset of the next Luna chunk must hold no engine", on = "2026-10-26")
    @RedWitness(verdict = "the overworld", member = "MapGenLander#populateChunkPostEvent",
            at = "DimensionManager.getInstance().getDimensionProperties(worldIn.provider.getDimension()).getName().equals(\"Luna\")",
            replacedBy = "Boolean.TRUE",
            fails = "the overworld's lander column must hold no engine", on = "2026-10-26")
    @Test
    public void theLanderStandsInOneColumnOfLunaAndNowhereElse() throws Exception {
        int luna = planetNamed("Luna");
        int[] atLander = enginesIn(luna, LANDER_X, LANDER_Z);
        int[] nextChunk = enginesIn(luna, NEIGHBOUR_X, LANDER_Z);
        int[] overworld = enginesIn(0, LANDER_X, LANDER_Z);
        assertEquals("Luna's lander column must hold the lander's one engine: "
                + java.util.Arrays.toString(atLander), 1, atLander.length);
        assertEquals("the same offset of the next Luna chunk must hold no engine: "
                + java.util.Arrays.toString(nextChunk), 0, nextChunk.length);
        assertEquals("the overworld's lander column must hold no engine: "
                + java.util.Arrays.toString(overworld), 0, overworld.length);
    }

    /**
     * A new planet cloned from Luna (so it inherits a working star, atmosphere and gravity), registered and
     * not yet loaded. Its world is built from its properties at its first load, so whatever the scenario
     * writes into them before that is what generation reads.
     */
    private int newPlanetLikeLuna(int dim) throws Exception {
        Reply created = arrange("stellurgytest worldgen create-terrain-dim " + dim + " " + planetNamed("Luna")
                + " NATIVE").requireOk("a planet must be registered for the scenario");
        // Absence is the answer: the verb writes `alreadyExists` only for an id that was registered
        // before, so a missing field means it registered a new planet.
        ArrangementFailure.requireArranged("the planet must be a NEW one, whose world nothing has built yet: "
                + created.raw(), !created.boolOr("alreadyExists", false) && created.bool("registered"));
        return dim;
    }

    /** Builds a planet's world, refusing when the probe could not bring it up. */
    private void loadWorld(int dim) throws Exception {
        Reply load = arrange("stellurgytest dim load " + dim);
        ArrangementFailure.requireArranged("the planet's world must load: " + load.raw(), load.bool("loaded"));
    }

    /** The generator a loaded planet's chunks come from, as the world holds it. */
    private String generatorOf(int dim) throws Exception {
        loadWorld(dim);
        return read("stellurgytest dim info " + dim).text("chunkGeneratorClass");
    }

    /**
     * Pins INV-WGEN-01: a planet's generator type 1 gives it the cave generator, and every other value —
     * the standard 0 and the mod's one other named type, 2 — gives it the standard planet generator. Three
     * planets identical but for that one property; the type is written before each world is built, because
     * the generator is chosen at the build.
     */
    @Pins("INV-WGEN-01")
    @RedWitness(verdict = "type 1", member = "WorldProviderPlanet#createChunkGenerator",
            at = "if (genType == 1) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "generator type 1 must give the cave generator", on = "2026-10-26")
    @RedWitness(verdict = "type 0", member = "WorldProviderPlanet#createChunkGenerator",
            at = "if (genType == 1) {", replacedBy = "if (genType <= 1) {",
            fails = "generator type 0 must give the standard planet generator", on = "2026-10-26")
    @RedWitness(verdict = "type 2", member = "WorldProviderPlanet#createChunkGenerator",
            at = "if (genType == 1) {", replacedBy = "if (genType >= 1) {",
            fails = "generator type 2 must give the standard planet generator", on = "2026-10-26")
    @Test
    public void onlyGeneratorTypeOneGivesAPlanetTheCaveGenerator() throws Exception {
        int cave = newPlanetLikeLuna(9401);
        int standard = newPlanetLikeLuna(9402);
        int other = newPlanetLikeLuna(9403);
        // The operator's own setter; the property is the field `generatorType` the planet file's genType fills.
        arrange("stellurgy planet set " + cave + " generatorType 1");
        arrange("stellurgy planet set " + standard + " generatorType 0");
        arrange("stellurgy planet set " + other + " generatorType 2");
        for (int dim : new int[] {cave, standard, other}) {
            ArrangementFailure.requireArranged("the generator type must be written before the world is built (dim "
                    + dim + ")", !read("stellurgytest dim info " + dim).bool("loaded"));
        }
        String caveGenerator = generatorOf(cave);
        String standardGenerator = generatorOf(standard);
        String otherGenerator = generatorOf(other);
        assertEquals("generator type 1 must give the cave generator", ChunkProviderCavePlanet.class.getName(),
                caveGenerator);
        assertEquals("generator type 0 must give the standard planet generator", ChunkProviderPlanet.class.getName(),
                standardGenerator);
        assertEquals("generator type 2 must give the standard planet generator", ChunkProviderPlanet.class.getName(),
                otherGenerator);
    }

    /**
     * Pins INV-WGEN-04: a planet whose allowed-biome list is empty — what a planet file leaves when none of
     * its biome names resolves — still generates, and every column of it is ocean. The list is emptied
     * before the world is built, since the world's biome layers are made from it then; one chunk is then
     * generated and read.
     */
    @Pins("INV-WGEN-04")
    @RedWitness(verdict = "ocean", member = "GenLayerBiomePlanet#getWeightedBiomeEntry",
            at = "return new BiomeEntry(Biomes.OCEAN, 100);", replacedBy = "return new BiomeEntry(Biomes.DESERT, 100);",
            fails = "a planet with no allowed biome must generate ocean", on = "2026-10-26")
    @RedWitness(verdict = "no crash", member = "GenLayerBiomePlanet#getWeightedBiomeEntry",
            at = "if (biomeEntries == null || biomeEntries.isEmpty()) return new BiomeEntry(Biomes.OCEAN, 100);",
            replacedBy = "",
            fails = "a planet with no allowed biome must still generate its chunks", on = "2026-10-26")
    @Test
    public void aPlanetWithNoAllowedBiomeGeneratesOcean() throws Exception {
        int dim = newPlanetLikeLuna(9404);
        Reply cleared = arrange("stellurgytest worldgen clear-biomes " + dim).requireOk("the biome list must be emptied");
        ArrangementFailure.requireArranged("the planet's biome list must be empty before its world is built: "
                + cleared.raw(), cleared.integer("biomeCount") == 0);
        loadWorld(dim);
        Reply sample = read("stellurgytest worldgen sample " + dim + " 0 0");
        assertFalse("a planet with no allowed biome must still generate its chunks: " + sample.raw(),
                sample.has("error"));
        assertEquals("a planet with no allowed biome must generate ocean: " + sample.raw(), "minecraft:ocean",
                sample.text("biome"));
    }
}
