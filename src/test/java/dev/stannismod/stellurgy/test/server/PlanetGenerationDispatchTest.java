package dev.stannismod.stellurgy.test.server;

/** Native loader entry points, with fresh fixture dimensions rather than direct generator probes. */
public class PlanetGenerationDispatchTest extends AbstractSharedServerTest {
    /**
     * INV-WGEN-02: actual heavy terraforming reaches its helper's provider overload, while normal
     * generation first establishes that the same enabled crater/structure passes can run.
     * PENDING-MOVE: the pure pass-eligibility law is due to move out of this world constructor; the native helper/primer handoff stays here.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-WGEN-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#getChunkPrimer(int,int,BiomeProvider)",
            at = "this.craterGeneratorSmall != null && !is_terraforming", replacedBy = "this.craterGeneratorSmall != null",
            fails = "terraforming never reruns crater passes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#getChunkPrimer(int,int,BiomeProvider)",
            at = "this.craterGenerator != null && !is_terraforming", replacedBy = "this.craterGenerator != null",
            fails = "terraforming never reruns crater passes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#getChunkPrimer(int,int,BiomeProvider)",
            at = "this.craterGeneratorHuge != null && !is_terraforming", replacedBy = "this.craterGeneratorHuge != null",
            fails = "terraforming never reruns crater passes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#getChunkPrimer(int,int,BiomeProvider)",
            at = "this.mapFeaturesEnabled && habitable && !is_terraforming", replacedBy = "this.mapFeaturesEnabled && habitable",
            fails = "terraforming never reruns structure passes", on = "2026-11-28")
    @org.junit.Test
    public void heavyTerraformingRebuildsSurfaceWithoutCraterOrStructurePasses() throws Exception {
        boolean originalCraters = read("stellurgytest config get generateCraters").requireOk().bool("value");
        boolean originalStructures = read("stellurgytest config get generateVanillaStructures").requireOk().bool("value");
        java.util.List<Integer> created = new java.util.ArrayList<>();
        java.util.List<String> craterViolations = new java.util.ArrayList<>(), structureViolations = new java.util.ArrayList<>();
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                c -> read(c).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceObserved(
                        client(), dev.stannismod.stellurgy.test.GameTicks.world(0), ticks), evictionReports());
        try {
            arrange("stellurgytest config set generateCraters true").requireOk();
            arrange("stellurgytest config set generateVanillaStructures true").requireOk();
            for (int density : new int[]{0, 100}) {
                int dim = arrange("stellurgytest worldgen create-terrain-dim allocate 0 NATIVE").requireOk().integer("dim");
                created.add(dim);
                long oneAtm = dev.stannismod.stellurgy.atmosphere.AirState.ONE_ATM;
                String air = density == 0 ? "densityCentiAtm=0"
                        : "nitrogenQuanta=" + (oneAtm * 79 / 100) + " oxygenQuanta=" + (oneAtm * 21 / 100) + " carbonDioxideQuanta=0";
                dev.stannismod.stellurgy.test.Reply configured = arrange("stellurgytest worldgen configure-surface " + dim + " " + air
                        + " averageKelvin=288 rivers=false craters=true geodes=false volcanoes=false structures=true biome=minecraft:plains").requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the authored total pressure is the declared fixture", configured.integer("densityCentiAtm") == density);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native terraforming world loads",
                        arrange("stellurgytest dim load " + dim).bool("loaded"));
                dev.stannismod.stellurgy.test.Plot target = plot().inDimension(dim);
                int x = target.centerX(), z = target.centerZ(), cx = x >> 4, cz = z >> 4;
                long normalMark = events.mark();
                dev.stannismod.stellurgy.test.Reply loaded = act("stellurgytest worldgen load-chunk " + dim + " " + cx + " " + cz).requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the positive is a new native generation", !loaded.bool("generatedBefore"));
                java.util.List<String> normalFrames = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(normalMark, "planet_primer_completed"), "dim", Integer.toString(dim), "chunkX", Integer.toString(cx), "chunkZ", Integer.toString(cz), "terraforming", "false");
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("normal native primer generation completed", normalFrames.size() == 1);
                java.util.List<String> normalCraters = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(normalMark, "planet_crater_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(cx), "chunkZ", Integer.toString(cz));
                java.util.Set<String> tiers = new java.util.TreeSet<>();
                for (String raw : normalCraters) tiers.add(dev.stannismod.stellurgy.test.Reply.of(raw).text("tier"));
                if (density == 0) dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the positive runs all three crater tiers",
                        tiers.contains("small") && tiers.contains("regular-large") && tiers.contains("huge"));
                java.util.List<String> normalStructures = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(normalMark, "planet_structure_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(cx), "chunkZ", Integer.toString(cz));
                java.util.Set<String> kinds = new java.util.TreeSet<>();
                for (String raw : normalStructures) kinds.add(dev.stannismod.stellurgy.test.Reply.of(raw).text("kind"));
                System.out.println("terraformPositiveInputs=" + configured.raw() + " frame=" + normalFrames + " structureStages=" + kinds);
                if (density == 100) dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the positive runs every vanilla structure stage: " + normalFrames + " " + kinds,
                        kinds.containsAll(java.util.Arrays.asList("mineshaft", "village", "stronghold", "scattered", "monument")));
                act("stellurgytest terraforming load-helper " + dim).requireOk();
                long terraformMark = events.mark();
                act("stellurgytest terraforming heavy-column " + dim + " " + x + " " + z).requireOk();
                java.util.List<String> terraformed = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(terraformMark, "planet_primer_completed"), "dim", Integer.toString(dim), "chunkX", Integer.toString(cx), "chunkZ", Integer.toString(cz), "terraforming", "true");
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("actual heavy work reaches and completes the native provider overload", terraformed.size() == 1);
                dev.stannismod.stellurgy.test.Reply frame = dev.stannismod.stellurgy.test.Reply.of(terraformed.get(0));
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the terraforming primer exists with crater and structure generation enabled",
                        frame.bool("resultPresent") && frame.bool("regularPresent") && frame.bool("mapFeaturesEnabled"));
                if (density == 0) dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both other crater tiers exist in the actual helper generator",
                        frame.bool("smallPresent") && frame.bool("hugePresent"));
                if (density == 100) dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the helper's native structure gate is otherwise open", frame.bool("habitable"));
                java.util.List<String> craters = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(terraformMark, "planet_crater_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(cx), "chunkZ", Integer.toString(cz));
                java.util.List<String> structures = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(terraformMark, "planet_structure_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(cx), "chunkZ", Integer.toString(cz));
                craterViolations.addAll(craters);
                structureViolations.addAll(structures);
                System.out.println("terraformDensity=" + density + " normal=" + normalFrames + " normalCraters=" + normalCraters
                        + " normalStructures=" + normalStructures + " terraform=" + frame.raw() + " craterPasses=" + craters + " structurePasses=" + structures);
            }
            org.junit.Assert.assertTrue("terraforming never reruns crater passes: " + craterViolations, craterViolations.isEmpty());
            org.junit.Assert.assertTrue("terraforming never reruns structure passes: " + structureViolations, structureViolations.isEmpty());
        } finally {
            arrange("stellurgytest config set generateCraters " + originalCraters).requireOk();
            arrange("stellurgytest config set generateVanillaStructures " + originalStructures).requireOk();
            for (int dim : created) arrange("stellurgytest dim unload " + dim).requireOk();
        }
    }

    /**
     * INV-WGEN-05: the real native generator sees each chunk twice, in opposite orders, in the
     * same live world. Only unsaved fixture chunks are forgotten; no region file is deleted.
     * Biome terrain, native noise/carvers and the loader require a real World and registries.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-WGEN-05")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#getChunkPrimer(int,int,BiomeProvider)",
            at = "this.rand.setSeed((long) x * 341873128712L + (long) z * 132897987541L);", replacedBy = "",
            fails = "regeneration preserves every top block state", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#generateChunk",
            at = "abyte[i] = (byte) Biome.getIdForBiome(this.biomesForGeneration[i]);",
            replacedBy = "abyte[i] = (byte) (Biome.getIdForBiome(this.biomesForGeneration[i]) + this.worldObj.getTotalWorldTime());",
            fails = "regeneration preserves every biome", on = "2026-11-28")
    @org.junit.Test
    public void regeneratingUnsavedChunksPreservesEverySurfaceColumnAndBiome() throws Exception {
        java.util.List<Integer> created = new java.util.ArrayList<>();
        java.util.List<String> topViolations = new java.util.ArrayList<>();
        java.util.List<String> biomeViolations = new java.util.ArrayList<>();
        java.util.Set<Integer> surfaceTypes = new java.util.TreeSet<>(), biomeTypes = new java.util.TreeSet<>();
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                c -> read(c).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceObserved(
                        client(), dev.stannismod.stellurgy.test.GameTicks.world(0), ticks), evictionReports());
        String firstPlainsSignature = null, secondPlainsSignature = null;
        long firstPlainsSeed = 0, secondPlainsSeed = 0;
        int regenerated = 0;
        try {
            for (String biome : new String[]{"plains", "mesa", "cold_beach", "plains"}) {
                int dim = arrange("stellurgytest worldgen create-terrain-dim allocate 0 NATIVE").requireOk().integer("dim");
                created.add(dim);
                arrange("stellurgytest worldgen configure-surface " + dim
                        + " densityCentiAtm=0 averageKelvin=0 rivers=false craters=false geodes=false volcanoes=false structures=false biome=minecraft:" + biome).requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the regeneration fixture world loads",
                        arrange("stellurgytest dim load " + dim).bool("loaded"));
                dev.stannismod.stellurgy.test.Reply saving = arrange("stellurgytest worldgen saving " + dim + " false").requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("a fresh fixture starts with saving enabled and is explicitly made unsaved",
                        saving.bool("savingPreviouslyEnabled") && !saving.bool("savingEnabled"));
                dev.stannismod.stellurgy.test.Plot target = plot().inDimension(dim);
                java.util.List<int[]> chunks = new java.util.ArrayList<>();
                java.util.List<dev.stannismod.stellurgy.test.Reply> first = new java.util.ArrayList<>();
                // Chunk.populate requires adjacent chunks; a one-chunk gap keeps population from
                // generating extra cached neighbours before their explicitly observed load.
                for (int dz = 0; dz < target.size; dz += 2 * 16) {
                    for (int dx = 0; dx < target.size; dx += 2 * 16) {
                        int x = target.x(dx) >> 4, z = target.z(dz) >> 4;
                        chunks.add(new int[]{x, z});
                        dev.stannismod.stellurgy.test.Reply frame = generateUnsavedFixtureChunk(events, dim, x, z);
                        first.add(frame);
                        for (int state : frame.intArray("surfaceTopStateIds")) surfaceTypes.add(state);
                        for (int id : frame.intArray("surfaceBiomeIds")) biomeTypes.add(id);
                        System.out.println("regenerationFirst=" + biome + " " + frame.raw());
                    }
                }
                if (biome.equals("plains")) {
                    StringBuilder signature = new StringBuilder();
                    for (dev.stannismod.stellurgy.test.Reply frame : first) signature.append(java.util.Arrays.toString(frame.intArray("surfaceTopYBlocks")))
                            .append(java.util.Arrays.toString(frame.intArray("surfaceBiomeIds")));
                    if (firstPlainsSignature == null) {
                        firstPlainsSignature = signature.toString();
                        firstPlainsSeed = first.get(0).longInteger("seed");
                    } else {
                        secondPlainsSignature = signature.toString();
                        secondPlainsSeed = first.get(0).longInteger("seed");
                    }
                }
                for (int[] chunk : chunks) {
                    dev.stannismod.stellurgy.test.Reply forgotten = arrange("stellurgytest worldgen forget-unsaved-chunk " + dim + " " + chunk[0] + " " + chunk[1]).requireOk();
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the old chunk is neither loaded nor saved",
                            !forgotten.bool("loadedAfter") && !forgotten.bool("savedAfter"));
                }
                for (int index = chunks.size() - 1; index >= 0; index--) {
                    int[] chunk = chunks.get(index);
                    dev.stannismod.stellurgy.test.Reply again = generateUnsavedFixtureChunk(events, dim, chunk[0], chunk[1]);
                    dev.stannismod.stellurgy.test.Reply before = first.get(index);
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both actual generations have the same world seed",
                            before.longInteger("seed") == again.longInteger("seed"));
                    String input = "dim=" + dim + " chunk=" + chunk[0] + "," + chunk[1] + " biome=" + biome;
                    if (!java.util.Arrays.equals(before.intArray("surfaceTopStateIds"), again.intArray("surfaceTopStateIds"))) topViolations.add(input);
                    if (!java.util.Arrays.equals(before.intArray("surfaceBiomeIds"), again.intArray("surfaceBiomeIds"))) biomeViolations.add(input);
                    System.out.println("regenerationAgain=" + biome + " " + again.raw());
                    regenerated++;
                }
            }
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the surface/biome instrument sees distinct authored terrain", surfaceTypes.size() > 1 && biomeTypes.size() > 1);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the seed controls differ and actually excite native terrain",
                    firstPlainsSeed != secondPlainsSeed && !firstPlainsSignature.equals(secondPlainsSignature));
            System.out.println("completedRegeneratedChunks=" + regenerated + " topViolations=" + topViolations + " biomeViolations=" + biomeViolations);
            org.junit.Assert.assertTrue("regeneration preserves every top block state: " + topViolations, topViolations.isEmpty());
            org.junit.Assert.assertTrue("regeneration preserves every biome: " + biomeViolations, biomeViolations.isEmpty());
        } finally {
            for (int dim : created) {
                arrange("stellurgytest worldgen saving " + dim + " true").requireOk();
                arrange("stellurgytest dim unload " + dim).requireOk();
            }
        }
    }

    private dev.stannismod.stellurgy.test.Reply generateUnsavedFixtureChunk(dev.stannismod.stellurgy.test.Events events,
            int dim, int x, int z) throws Exception {
        long mark = events.mark();
        dev.stannismod.stellurgy.test.Reply action = act("stellurgytest worldgen load-chunk " + dim + " " + x + " " + z).requireOk();
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native loader sees no saved/cached chunk", !action.bool("generatedBefore"));
        java.util.List<String> completed = dev.stannismod.stellurgy.test.Events.recordsWhereAll(events.since(mark, "native_chunk_generated"),
                "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native generator really completed a new chunk", completed.size() == 1);
        dev.stannismod.stellurgy.test.Reply frame = dev.stannismod.stellurgy.test.Reply.of(completed.get(0));
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the generator is the real native surface and saving is disabled",
                frame.text("generator").equals("dev.stannismod.stellurgy.world.ChunkProviderPlanet") && !frame.bool("savingEnabled"));
        int[] heights = frame.intArray("surfaceTopYBlocks");
        boolean allPresent = heights.length == 16 * 16;
        for (int y : heights) allPresent &= y >= 0;
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the full native surface is present, with no substituted air block", allPresent);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both observed arrays cover every surface column",
                frame.arrayLength("surfaceTopStateIds") == heights.length && frame.arrayLength("surfaceBiomeIds") == heights.length);
        return frame;
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-WGEN-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#canGeodeGenerate",
            at = "!BiomeDictionary.hasType(world.getBiome(new BlockPos(x, 0, z)), BiomeDictionary.Type.OCEAN)", replacedBy = "true",
            fails = "protected biomes must never admit geodes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#canGeodeGenerate",
            at = "!BiomeDictionary.hasType(world.getBiome(new BlockPos(x, 0, z)), BiomeDictionary.Type.RIVER)", replacedBy = "true",
            fails = "protected biomes must never admit geodes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#canGeodeGenerate",
            at = "!BiomeDictionary.hasType(world.getBiome(new BlockPos(x, 0, z)), BiomeDictionary.Type.BEACH)", replacedBy = "true",
            fails = "protected biomes must never admit geodes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#canGeodeGenerate",
            at = "return !BiomeDictionary", replacedBy = "return false && !BiomeDictionary",
            fails = "land must admit and actually carve geodes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate",
            at = "if (count >= 0)", replacedBy = "if (Boolean.FALSE.booleanValue())",
            fails = "land must admit and actually carve geodes", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate",
            at = "canGeodeGenerate(world, chunkX * 16, chunkZ * 16)",
            replacedBy = "(canGeodeGenerate(world, chunkX * 16, chunkZ * 16) || Boolean.TRUE.booleanValue())",
            fails = "protected biomes must never admit geodes", on = "2026-11-28")
    @org.junit.Test
    public void geodeBiomeGuardExcludesEveryShoreCategoryAndStillCarvesLand() throws Exception {
        boolean original = read("stellurgytest config get generateGeodes").requireOk().bool("value");
        java.util.List<Integer> created = new java.util.ArrayList<>();
        java.util.List<String> violations = new java.util.ArrayList<>();
        java.util.Set<String> observed = new java.util.TreeSet<>();
        int landDecisions = 0, carvedLandBlocks = 0, protectedStages = 0;
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                c -> read(c).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceObserved(
                        client(), dev.stannismod.stellurgy.test.GameTicks.world(0), ticks), evictionReports());
        try {
            arrange("stellurgytest config set generateGeodes true").requireOk();
            for (String biome : new String[]{"plains", "ocean", "deep_ocean", "river", "frozen_river", "beaches", "stone_beach", "cold_beach"}) {
                dev.stannismod.stellurgy.test.Reply registered = arrange("stellurgytest worldgen create-terrain-dim allocate 0 NATIVE").requireOk();
                int dim = registered.integer("dim");
                created.add(dim);
                arrange("stellurgytest worldgen configure-surface " + dim
                        + " densityCentiAtm=0 averageKelvin=0 rivers=false craters=false geodes=true volcanoes=false structures=false"
                        + " geodeMultiplier=1000000 biome=minecraft:" + biome).requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the geode fixture world is loaded",
                        arrange("stellurgytest dim load " + dim).bool("loaded"));
                dev.stannismod.stellurgy.test.Plot target = plot().inDimension(dim);
                int x = target.centerX() >> 4, z = target.centerZ() >> 4;
                long mark = events.mark();
                dev.stannismod.stellurgy.test.Reply action = act("stellurgytest worldgen load-chunk " + dim + " " + x + " " + z).requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("a new chunk is generated rather than read", !action.bool("generatedBefore"));
                java.util.List<String> completed = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(mark, "native_chunk_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("native generation completed", completed.size() == 1);
                java.util.List<String> decisions = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(mark, "geode_biome_decision"), "dim", Integer.toString(dim));
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("native random gates reached biome decisions for " + biome, !decisions.isEmpty());
                int matching = 0, unprotectedCandidates = 0;
                for (String raw : decisions) {
                    dev.stannismod.stellurgy.test.Reply decision = dev.stannismod.stellurgy.test.Reply.of(raw);
                    String actualBiome = decision.text("biome");
                    boolean ocean = decision.bool("ocean"), river = decision.bool("river"), beach = decision.bool("beach");
                    boolean allowed = decision.bool("allowed");
                    if (actualBiome.equals("minecraft:" + biome)) matching++;
                    boolean protectedBiome = ocean || river || beach;
                    if (ocean) observed.add("ocean");
                    if (river) observed.add("river");
                    if (beach) observed.add("beach");
                    if (protectedBiome && allowed) violations.add(raw);
                    if (!protectedBiome) unprotectedCandidates++;
                    if (!protectedBiome && allowed) landDecisions++;
                }
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the authored biome was actually examined: " + biome, matching > 0);
                java.util.List<String> stages = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                        events.since(mark, "planet_geode_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native geode stage completed", stages.size() == 1);
                dev.stannismod.stellurgy.test.Reply stage = dev.stannismod.stellurgy.test.Reply.of(stages.get(0));
                int newGeodeBlocks = stage.integer("newGeodeBlocks");
                if (unprotectedCandidates == 0) {
                    protectedStages++;
                    if (newGeodeBlocks != 0) violations.add("nativeStage=" + stage.raw());
                }
                if (biome.equals("plains")) carvedLandBlocks += newGeodeBlocks;
                System.out.println("geodeFixture=" + biome + " matchingDecisions=" + matching + " decisions=" + decisions + " stage=" + stage.raw());
            }
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all protected biome categories were measured",
                    observed.contains("ocean") && observed.contains("river") && observed.contains("beach"));
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("actual generation was measured where every candidate biome was protected", protectedStages > 0);
            org.junit.Assert.assertTrue("protected biomes must never admit geodes: " + violations, violations.isEmpty());
            org.junit.Assert.assertTrue("land must admit and actually carve geodes: admitted=" + landDecisions + " geodeBlocks=" + carvedLandBlocks,
                    landDecisions > 0 && carvedLandBlocks > 0);
        } finally {
            arrange("stellurgytest config set generateGeodes " + original).requireOk();
            for (int dim : created) arrange("stellurgytest dim unload " + dim).requireOk();
        }
    }

    /**
     * INV-WGEN-03: density selects crater tiers only when both switches admit them. Native generator
     * calls are observed after forwarding the real pass. Presence is the promise, not a fixed number
     * of passes; multiple legitimate passes of the same tier do not change which tiers were selected.
     * PENDING-MOVE: the pure selection law is due to move out of this world constructor; this sweep
     * remains native until the fast law and a thinner routing check replace it together.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-WGEN-03")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#ChunkProviderPlanet",
            at = "atmDensity <= 0.05f", replacedBy = "atmDensity <= 0.05",
            fails = "crater stage dispatch must follow density and both switches", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#ChunkProviderPlanet",
            at = "StellurgyConfiguration.getCurrentConfig().generateCraters && dimProps.canGenerateCraters() && atmDensity <= 0.05f",
            replacedBy = "dimProps.canGenerateCraters() && atmDensity <= 0.05f",
            fails = "crater stage dispatch must follow density and both switches", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#ChunkProviderPlanet",
            at = "StellurgyConfiguration.getCurrentConfig().generateCraters && dimProps.canGenerateCraters() && atmDensity <= 0.05f",
            replacedBy = "StellurgyConfiguration.getCurrentConfig().generateCraters && atmDensity <= 0.05f",
            fails = "crater stage dispatch must follow density and both switches", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#ChunkProviderPlanet",
            at = "atmDensity < 2", replacedBy = "true",
            fails = "crater stage dispatch must follow density and both switches", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#ChunkProviderPlanet",
            at = "atmDensity < 0.05", replacedBy = "false",
            fails = "crater stage dispatch must follow density and both switches", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ChunkProviderPlanet#ChunkProviderPlanet",
            at = "atmDensity == 0", replacedBy = "true",
            fails = "crater stage dispatch must follow density and both switches", on = "2026-11-28")
    @org.junit.Test
    public void craterStagesFollowDensityAndBothSwitches() throws Exception {
        boolean original = read("stellurgytest config get generateCraters").requireOk().bool("value");
        java.util.List<Integer> created = new java.util.ArrayList<>();
        java.util.List<String> violations = new java.util.ArrayList<>();
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                c -> read(c).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceObserved(
                        client(), dev.stannismod.stellurgy.test.GameTicks.world(0), ticks), evictionReports());
        int cases = 0;
        try {
            for (int density : new int[]{0, 1, 4, 5, 6, 199, 200, 201}) {
                for (int switches = 0; switches < 4; switches++) {
                    boolean global = (switches & 1) != 0;
                    boolean planet = (switches & 2) != 0;
                    arrange("stellurgytest config set generateCraters " + global).requireOk("author the global crater switch before construction");
                    dev.stannismod.stellurgy.test.Reply registered = arrange("stellurgytest worldgen create-terrain-dim allocate 0 NATIVE").requireOk("allocate a fresh native surface world");
                    int dim = registered.integer("dim");
                    created.add(dim);
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the fixture was newly registered", registered.bool("registered") && registered.bool("forgeRegistered"));
                    arrange("stellurgytest worldgen configure-surface " + dim + " densityCentiAtm=" + density
                            + " craters=" + planet + " geodes=false volcanoes=false structures=false biome=minecraft:plains craterMultiplier=1")
                            .requireOk("author all relevant generator inputs before the world exists");
                    dev.stannismod.stellurgy.test.Reply loaded = arrange("stellurgytest dim load " + dim);
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native world is loaded", loaded.bool("loaded"));
                    dev.stannismod.stellurgy.test.Plot target = plot().inDimension(dim);
                    int x = target.centerX() >> 4, z = target.centerZ() >> 4;
                    long mark = events.mark();
                    dev.stannismod.stellurgy.test.Reply action = act("stellurgytest worldgen load-chunk " + dim + " " + x + " " + z).requireOk("enter through vanilla chunk loading");
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("this is generation, not a read of stored terrain", !action.bool("generatedBefore"));
                    java.util.List<String> completed = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                            events.since(mark, "native_chunk_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the synchronous native entry point completed exactly one generation", completed.size() == 1);
                    dev.stannismod.stellurgy.test.Reply frame = dev.stannismod.stellurgy.test.Reply.of(completed.get(0));
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the generator received the declared inputs", frame.bool("chunkPresent")
                            && frame.text("generator").equals("dev.stannismod.stellurgy.world.ChunkProviderPlanet")
                            && frame.integer("densityCentiAtm") == density && frame.bool("planetCraters") == planet
                            && frame.bool("globalCraters") == global);
                    java.util.List<String> passes = dev.stannismod.stellurgy.test.Events.recordsWhereAll(
                            events.since(mark, "planet_crater_generated"), "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                    java.util.Set<String> actual = new java.util.TreeSet<>();
                    for (String pass : passes) actual.add(dev.stannismod.stellurgy.test.Reply.of(pass).text("tier"));
                    java.util.Set<String> expected = new java.util.TreeSet<>();
                    if (global && planet) {
                        if (density <= 5) expected.add("small");
                        if (density < 200) expected.add(density < 5 ? "regular-large" : "regular");
                        if (density == 0) expected.add("huge");
                    }
                    String input = "densityCentiAtm=" + density + " global=" + global + " planet=" + planet;
                    System.out.println("craterCase=" + cases + " " + input + " frame=" + frame.raw() + " passes=" + passes);
                    if (!expected.equals(actual)) violations.add(input + " expected=" + expected + " actual=" + actual);
                    cases++;
                }
            }
            System.out.println("completedCraterCases=" + cases + " craterViolations=" + violations);
            org.junit.Assert.assertTrue("crater stage dispatch must follow density and both switches: " + violations, violations.isEmpty());
        } finally {
            arrange("stellurgytest config set generateCraters " + original).requireOk("restore the global crater switch");
            for (int dim : created) arrange("stellurgytest dim unload " + dim).requireOk("release the fixture world's keep-loaded ownership");
        }
    }
}
