package dev.stannismod.stellurgy.test.server;

/** Geode defaults are a Forge list consumed at startup, before any generator is constructed. */
@dev.stannismod.stellurgy.test.contract.OwnBoot(reason = dev.stannismod.stellurgy.test.contract.OwnBoot.Reason.STARTUP_FILE)
public class FeatureOrePoolGenerationTest extends com.github.stannismod.forge.testing.junit.AbstractMechanicsTest {
    private com.github.stannismod.forge.testing.server.TestClient client;

    /** Actual normal/small/huge crater passes, with the global GEODE pool independently nonempty. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-WGEN-07")
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCrater#recursiveGenerate", at = "props.craterOres.stream()", replacedBy = "java.util.stream.Stream.<String>empty()", fails = "crater writes must use planet ores and never borrow geode defaults", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCrater#getBlockToPlace", at = "return world.getBiome(new BlockPos(chunkX * 16, 0, chunkZ * 16)).topBlock;", replacedBy = "return Blocks.IRON_ORE.getDefaultState();", fails = "crater writes must use planet ores and never borrow geode defaults", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCrater#recursiveGenerate", at = "&& shouldCraterSpawn(DimensionManager.getInstance()", replacedBy = "&& Boolean.FALSE && shouldCraterSpawn(DimensionManager.getInstance()", fails = "every enabled crater family must still change real terrain", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterSmall#recursiveGenerate", at = "props.craterOres.stream()", replacedBy = "java.util.stream.Stream.<String>empty()", fails = "crater writes must use planet ores and never borrow geode defaults", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterSmall#getBlockToPlace", at = "return world.getBiome(new BlockPos(chunkX * 16, 0, chunkZ * 16)).topBlock;", replacedBy = "return Blocks.IRON_ORE.getDefaultState();", fails = "crater writes must use planet ores and never borrow geode defaults", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterSmall#recursiveGenerate", at = "&& shouldCraterSpawn(DimensionManager.getInstance()", replacedBy = "&& Boolean.FALSE && shouldCraterSpawn(DimensionManager.getInstance()", fails = "every enabled crater family must still change real terrain", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterHuge#recursiveGenerate", at = "props.craterOres.stream()", replacedBy = "java.util.stream.Stream.<String>empty()", fails = "crater writes must use planet ores and never borrow geode defaults", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterHuge#getBlockToPlace", at = "return world.getBiome(new BlockPos(chunkX * 16, 0, chunkZ * 16)).topBlock;", replacedBy = "return Blocks.IRON_ORE.getDefaultState();", fails = "crater writes must use planet ores and never borrow geode defaults", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterHuge#recursiveGenerate", at = "&& shouldCraterSpawn(DimensionManager.getInstance()", replacedBy = "&& Boolean.FALSE && shouldCraterSpawn(DimensionManager.getInstance()", fails = "every enabled crater family must still change real terrain", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCrater#getBlockToPlace", at = "&& !ores.isEmpty()", replacedBy = "", fails = "crater generation must complete with an empty or populated planet ore pool", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterSmall#getBlockToPlace", at = "&& !ores.isEmpty()", replacedBy = "", fails = "crater generation must complete with an empty or populated planet ore pool", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenCraterHuge#getBlockToPlace", at = "&& !ores.isEmpty()", replacedBy = "", fails = "crater generation must complete with an empty or populated planet ore pool", on = "2026-11-28")
    public void everyCraterUsesOnlyItsPlanetOrePoolAndStillBuildsWithoutOres() throws Exception {
        com.github.stannismod.forge.testing.server.ServerRoot root = com.github.stannismod.forge.testing.server.ServerRoot.fresh("crater-ore-pools-")
                .seed(new dev.stannismod.stellurgy.test.client.GameDirSeed()
                        .configStringList("World and Ore Generation", "S:geodeOres", java.util.Collections.singletonList("oreIron"), getClass())
                        .config("World and Ore Generation", "B:geodeOres_blacklist", false, getClass())
                        .config("World and Ore Generation", "B:generateCraters", true, getClass()));
        try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                     com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(command -> read(command).raw(),
                    ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceObserved(client, dev.stannismod.stellurgy.test.GameTicks.world(0), ticks),
                    new dev.stannismod.stellurgy.test.EvictionReports());
            java.util.List<Integer> created = new java.util.ArrayList<>();
            try {
                for (boolean planetOre : new boolean[]{false, true}) {
                    int dim = arrange("stellurgytest worldgen create-terrain-dim allocate 0 NATIVE").requireOk().integer("dim");
                    created.add(dim);
                    String ores = planetOre ? "[\"oreIron\"]" : "[]";
                    dev.stannismod.stellurgy.test.Reply inputs = arrange("stellurgytest worldgen configure-surface " + dim
                            + " densityCentiAtm=0 averageKelvin=0 rivers=false craters=true geodes=false volcanoes=false structures=false"
                            + " craterMultiplier=1000000 craterBiomeFilter=unrestricted biome=minecraft:plains craterOreNames=" + ores).requireOk();
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("geode defaults are independently present and the crater biome filter is unrestricted",
                            java.util.Arrays.asList(inputs.textArray("globalGeodeOreNames")).equals(java.util.Collections.singletonList("oreIron"))
                                    && inputs.integer("craterBiomeFilterEntries") == 0);
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the planet's crater material input is explicit",
                            java.util.Arrays.asList(inputs.textArray("craterOreNames")).equals(planetOre ? java.util.Collections.singletonList("oreIron") : java.util.Collections.emptyList()));
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native crater fixture world loads", arrange("stellurgytest dim load " + dim).bool("loaded"));
                    dev.stannismod.stellurgy.test.Plot plot = dev.stannismod.stellurgy.test.Plot.forScenario(0, getClass().getName(), dim, dev.stannismod.stellurgy.test.Plot.Lane.DEFAULT);
                    java.util.Map<String, Integer> trialsByKind = new java.util.TreeMap<>();
                    java.util.Map<String, Integer> boundByKind = new java.util.TreeMap<>();
                    java.util.Set<String> oreWritten = new java.util.TreeSet<>();
                    // Sample the allocated plot with one-chunk gaps, so vanilla 2x2 population
                    // cannot generate a target before its observed ACT. Power is judged on
                    // accumulated native opportunities, independently of whether ore appeared.
                    for (int x = plot.originX >> 4; x < (plot.originX + plot.size) >> 4; x += 2) {
                    for (int z = plot.originZ >> 4; z < (plot.originZ + plot.size) >> 4; z += 2) {
                    long mark = events.mark();
                    dev.stannismod.stellurgy.test.Reply action = act("stellurgytest worldgen load-chunk " + dim + " " + x + " " + z);
                    org.junit.Assert.assertTrue("crater generation must complete with an empty or populated planet ore pool: " + action.raw(), action.ok());
                    java.util.List<String> stages = dev.stannismod.stellurgy.test.Events.recordsWhereAll(events.since(mark, "planet_crater_materials"),
                            "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all three actual crater passes were observed", stages.size() == 3 && !action.bool("generatedBefore"));
                    java.util.Set<String> kinds = new java.util.TreeSet<>();
                    for (String raw : stages) {
                        dev.stannismod.stellurgy.test.Reply stage = dev.stannismod.stellurgy.test.Reply.of(raw);
                        kinds.add(stage.text("kind"));
                        System.out.println("craterOreCase planet=" + planetOre + " inputs=" + inputs.raw() + " stage=" + raw);
                        org.junit.Assert.assertTrue("every enabled crater family must still change real terrain: " + raw, stage.integer("changedBlocks") > 0);
                        java.util.Set<String> written = new java.util.TreeSet<>(java.util.Arrays.asList(stage.objectKeys("writtenBlocks")));
                        java.util.Set<String> supplied = new java.util.TreeSet<>(java.util.Arrays.asList(stage.textArray("inputBlocks")));
                        supplied.addAll(java.util.Arrays.asList(stage.textArray("biomeTopInputs")));
                        for (String count : stage.objectValues("choicePoolSizes"))
                            trialsByKind.merge(stage.text("kind"), Integer.parseInt(count), Integer::sum);
                        for (String bound : stage.objectKeys("randomBounds"))
                            boundByKind.merge(stage.text("kind"), Integer.parseInt(bound), Math::max);
                        if (written.contains("minecraft:iron_ore")) oreWritten.add(stage.text("kind"));
                        if (!planetOre) org.junit.Assert.assertTrue("crater writes must use planet ores and never borrow geode defaults: " + raw,
                                supplied.containsAll(written));
                    }
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("small, regular and huge passes are individually identified",
                            kinds.equals(new java.util.TreeSet<>(java.util.Arrays.asList("small", "regular", "huge"))));
                    }
                    }
                    if (planetOre) for (String kind : java.util.Arrays.asList("small", "regular", "huge")) {
                        int trials = trialsByKind.get(kind);
                        int maxBound = boundByKind.containsKey(kind) ? boundByKind.get(kind) : 0;
                        double noHitProbability = maxBound > 0 ? Math.pow(1.0 - 1.0 / maxBound, trials) : 1.0;
                        System.out.println("craterOrePower kind=" + kind + " trials=" + trials + " maxBound=" + maxBound + " noHitProbability=" + noHitProbability);
                        if (!oreWritten.contains(kind) && maxBound > 0)
                            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("a random miss has the declared no-hit power: " + kind,
                                    trials > 0 && noHitProbability <= 1e-9);
                        org.junit.Assert.assertTrue("crater writes must use planet ores and never borrow geode defaults: " + kind,
                                oreWritten.contains(kind));
                    }
                }
            } finally {
                for (int dim : created) arrange("stellurgytest dim unload " + dim).requireOk();
            }
        } finally {
            root.delete();
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-WGEN-07")
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate", at = "if (!ores.isEmpty())", replacedBy = "if (Boolean.TRUE)", fails = "an enabled geode must complete generation even when both effective ore pools are empty", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate", at = "&& !ores.isEmpty()", replacedBy = "", fails = "an enabled geode must complete generation even when both effective ore pools are empty", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate", at = "if (count >= 0)", replacedBy = "if (Boolean.FALSE)", fails = "an enabled geode must build its landform for every ore-pool combination", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#MapGenGeode", at = "i < StellurgyConfiguration.getCurrentConfig().standardGeodeOres.size()", replacedBy = "i < 0", fails = "geode inlays must use configured ores and invent none for an empty effective pool", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate", at = "props.geodeOres.stream()", replacedBy = "java.util.stream.Stream.<String>empty()", fails = "geode inlays must use configured ores and invent none for an empty effective pool", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MapGenGeode#recursiveGenerate", at = "int radius = rand.nextInt", replacedBy = "if (ores.isEmpty()) ores.add(new BlockMeta(Blocks.IRON_ORE, 0)); int radius = rand.nextInt", fails = "geode inlays must use configured ores and invent none for an empty effective pool", on = "2026-11-28")
    public void geodesStillGenerateWhenBothOrePoolsAreEmpty() throws Exception {
        for (boolean globalOre : new boolean[]{false, true}) {
            java.util.List<String> defaults = globalOre ? java.util.Collections.singletonList("oreIron") : java.util.Collections.emptyList();
            com.github.stannismod.forge.testing.server.ServerRoot root = com.github.stannismod.forge.testing.server.ServerRoot.fresh("feature-ore-pools-")
                    .seed(new dev.stannismod.stellurgy.test.client.GameDirSeed()
                            .configStringList("World and Ore Generation", "S:geodeOres", defaults, getClass())
                            .config("World and Ore Generation", "B:geodeOres_blacklist", false, getClass())
                            .config("World and Ore Generation", "B:generateGeodes", true, getClass()));
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
                client = server.client();
                dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(
                        command -> read(command).raw(), ticks -> dev.stannismod.stellurgy.test.GameTicks.advanceObserved(
                                client, dev.stannismod.stellurgy.test.GameTicks.world(0), ticks), new dev.stannismod.stellurgy.test.EvictionReports());
                java.util.List<Integer> created = new java.util.ArrayList<>();
                try {
                    for (boolean planetOre : new boolean[]{false, true}) {
                        int dim = arrange("stellurgytest worldgen create-terrain-dim allocate 0 NATIVE").requireOk().integer("dim");
                        created.add(dim);
                        String local = planetOre ? "[\"oreIron\"]" : "[]";
                        dev.stannismod.stellurgy.test.Reply inputs = arrange("stellurgytest worldgen configure-surface " + dim
                                + " densityCentiAtm=0 averageKelvin=0 rivers=false craters=false geodes=true volcanoes=false structures=false"
                                + " geodeMultiplier=1000000 biome=minecraft:plains geodeOreNames=" + local).requireOk();
                        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the actual startup pool matches the authored Forge list",
                                java.util.Arrays.asList(inputs.textArray("globalGeodeOreNames")).equals(defaults));
                        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the planet ore pool is explicitly empty or iron",
                                java.util.Arrays.asList(inputs.textArray("geodeOreNames")).equals(planetOre ? java.util.Collections.singletonList("oreIron") : java.util.Collections.emptyList()));
                        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native fixture world loads", arrange("stellurgytest dim load " + dim).bool("loaded"));
                        dev.stannismod.stellurgy.test.Plot plot = dev.stannismod.stellurgy.test.Plot.forScenario(0, getClass().getName(), dim, dev.stannismod.stellurgy.test.Plot.Lane.DEFAULT);
                        int x = plot.centerX() >> 4, z = plot.centerZ() >> 4;
                        long mark = events.mark();
                        dev.stannismod.stellurgy.test.Reply action = act("stellurgytest worldgen load-chunk " + dim + " " + x + " " + z);
                        System.out.println("orePoolCase global=" + globalOre + " planet=" + planetOre + " inputs=" + inputs.raw() + " action=" + action.raw());
                        System.out.println("orePoolFailures=" + events.since(mark, "planet_geode_failed"));
                        org.junit.Assert.assertTrue("an enabled geode must complete generation even when both effective ore pools are empty: " + action.raw(), action.ok());
                        java.util.List<String> completed = dev.stannismod.stellurgy.test.Events.recordsWhereAll(events.since(mark, "native_chunk_generated"),
                                "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native generation was real rather than cached",
                                !action.bool("generatedBefore") && completed.size() == 1);
                        java.util.List<String> stages = dev.stannismod.stellurgy.test.Events.recordsWhereAll(events.since(mark, "planet_geode_generated"),
                                "dim", Integer.toString(dim), "chunkX", Integer.toString(x), "chunkZ", Integer.toString(z));
                        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the actual geode stage completed", stages.size() == 1);
                        dev.stannismod.stellurgy.test.Reply stage = dev.stannismod.stellurgy.test.Reply.of(stages.get(0));
                        System.out.println("orePoolStage=" + stage.raw());
                        org.junit.Assert.assertTrue("an enabled geode must build its landform for every ore-pool combination: " + stage.raw(), stage.integer("newGeodeBlocks") > 0);
                        java.util.Set<String> changedKinds = new java.util.TreeSet<>(java.util.Arrays.asList(stage.objectKeys("changedToBlocks")));
                        boolean hasConfiguredOre = changedKinds.contains("minecraft:iron_ore");
                        boolean onlyGeometry = java.util.Arrays.asList("minecraft:air", "minecraft:stone", "stellurgy:geode").containsAll(changedKinds);
                        org.junit.Assert.assertTrue("geode inlays must use configured ores and invent none for an empty effective pool: " + stage.raw(),
                                (globalOre || planetOre) ? hasConfiguredOre : onlyGeometry);
                    }
                } finally {
                    for (int dim : created) arrange("stellurgytest dim unload " + dim).requireOk();
                }
            } finally {
                root.delete();
            }
        }
    }

    private dev.stannismod.stellurgy.test.Reply read(String command) throws Exception { return dev.stannismod.stellurgy.test.Reply.answering(command, client.read(command)); }
    private dev.stannismod.stellurgy.test.Reply arrange(String command) throws Exception { return dev.stannismod.stellurgy.test.Reply.answering(command, client.arrange(command)); }
    private dev.stannismod.stellurgy.test.Reply act(String command) throws Exception { return dev.stannismod.stellurgy.test.Reply.answering(command, client.act(command)); }
}
