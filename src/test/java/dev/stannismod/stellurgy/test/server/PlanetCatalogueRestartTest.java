package dev.stannismod.stellurgy.test.server;

/** A saved galaxy must be consumed by another server, including its registry-bound biome references. */
@dev.stannismod.stellurgy.test.contract.OwnBoot(reason = {
        dev.stannismod.stellurgy.test.contract.OwnBoot.Reason.SERVER_RESTART,
        dev.stannismod.stellurgy.test.contract.OwnBoot.Reason.STARTUP_FILE})
public class PlanetCatalogueRestartTest extends com.github.stannismod.forge.testing.junit.AbstractMechanicsTest {
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("DIMID-5")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#createFromNBT", at = "properties.planetId = id;", replacedBy = "properties.planetId = id == 0 ? 0 : id + 1000;", fails = "every saved body's dimension id must survive a real server restart", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionManager#createAndLoadDimensions", at = "this.registerDimNoUpdate(props, props.isNativeDimension); props.setStar(props.getStarId(), this);", replacedBy = "", fails = "every saved body's dimension id must survive a real server restart", on = "2026-11-28")
    public void savedAllocatedStatedMoonGiantAndMetadataIdsOutliveTheirServer() throws Exception {
        com.github.stannismod.forge.testing.server.ServerRoot root = com.github.stannismod.forge.testing.server.ServerRoot.fresh("catalogue-ids-")
                .seed(catalogueWithAllocatedMoonAndMetadataBody());
        try {
            java.util.Map<String, Integer> before;
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                dev.stannismod.stellurgy.test.Reply catalogue = read(server.client(), "stellurgytest dim catalogue");
                before = catalogueIds(catalogue);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all authored body kinds actually entered the initial registry",
                        before.keySet().containsAll(java.util.Arrays.asList("Allocated", "AllocatedMoon", "Stated", "Giant", "Metadata"))
                                && before.get("Stated") == 42 && before.get("Metadata") == 87
                                && catalogue.holdsElementWithAll("bodies", "name", "Giant", "gasGiant", "true")
                                && catalogue.holdsElementWithAll("bodies", "name", "Metadata", "native", "false")
                                && catalogue.holdsElementWithAll("bodies", "name", "AllocatedMoon", "parent", before.get("Allocated").toString()));
                System.out.println("catalogueIdsBefore=" + before);
                System.out.println("catalogueBeforeFrame=" + catalogue.raw());
            }
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("native shutdown left both galaxy stores",
                    root.exists(SavedWorldEdit.PLANET_DEFS) && root.exists(galaxyFile()));
            root.editWhileDown(SavedWorldEdit.withoutBody("Metadata"));
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                dev.stannismod.stellurgy.test.Reply catalogueAfter = read(server.client(), "stellurgytest dim catalogue");
                java.util.Map<String, Integer> after = catalogueIds(catalogueAfter);
                System.out.println("catalogueIdsAfter=" + after);
                System.out.println("catalogueAfterFrame=" + catalogueAfter.raw());
                org.junit.Assert.assertTrue("every saved body's dimension id must survive a real server restart: " + before + " -> " + after,
                        before.equals(after));
            }
        } finally { root.delete(); }
    }

    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-DIM-12")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT", at = "biomeNames.appendTag(new NBTTagString(biomeName.toString()));", replacedBy = "biomeNames.appendTag(new NBTTagString(Integer.toString(Biome.getIdForBiome(entry.biome))));", fails = "native surface biome lists must be saved as their registry names", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT", at = "craterNames.appendTag(new NBTTagString(biomeName.toString()));", replacedBy = "craterNames.appendTag(new NBTTagString(Integer.toString(Biome.getIdForBiome(entry.biome))));", fails = "native surface biome lists must be saved as their registry names", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "XMLPlanetLoader#writePlanet", at = "nodePlanet.appendChild(createTextNode(doc, ELEMENT_BIOMEIDS, biomeIds.toString()));", replacedBy = "nodePlanet.appendChild(createTextNode(doc, ELEMENT_BIOMEIDS, \"minecraft:forest;100\"));", fails = "a native planet's palette must survive the saved catalogue restart", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "XMLPlanetLoader#writePlanet", at = "nodePlanet.appendChild(createTextNode(doc, ELEMENT_CRATER_BIOMEIDS, biomeIds.toString()));", replacedBy = "nodePlanet.appendChild(createTextNode(doc, ELEMENT_CRATER_BIOMEIDS, \"minecraft:plains;100\"));", fails = "a native planet's palette must survive the saved catalogue restart", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#readFromNBT", at = "Stellurgy.logger.warn(\"Unknown biome registry name '\"", replacedBy = "biomesList.add(new BiomeEntry(null, weight)); Stellurgy.logger.warn(\"Unknown biome registry name '\"", fails = "an unavailable saved biome must never become a null entry", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#readFromNBT", at = "Stellurgy.logger.warn(\"Unknown biome registry name '\"", replacedBy = "biomesList.add(new BiomeEntry(net.minecraft.init.Biomes.PLAINS, weight)); Stellurgy.logger.warn(\"Unknown biome registry name '\"", fails = "unavailable saved biome names must be skipped without invented replacements", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#readFromNBT", at = "Stellurgy.logger.warn(\"Unknown crater biome registry name '\"", replacedBy = "biomesList.add(new BiomeEntry(null, weight)); Stellurgy.logger.warn(\"Unknown crater biome registry name '\"", fails = "an unavailable saved biome must never become a null entry", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#readFromNBT", at = "Stellurgy.logger.warn(\"Unknown crater biome registry name '\"", replacedBy = "biomesList.add(new BiomeEntry(net.minecraft.init.Biomes.PLAINS, weight)); Stellurgy.logger.warn(\"Unknown crater biome registry name '\"", fails = "unavailable saved biome names must be skipped without invented replacements", on = "2026-11-28")
    public void savedBiomeNamesReachAnotherBootAndUnavailableReferencesNeverBecomeBiomes() throws Exception {
        com.github.stannismod.forge.testing.server.ServerRoot root = com.github.stannismod.forge.testing.server.ServerRoot.fresh("catalogue-biomes-")
                .seed(catalogueWithAllocatedMoonAndMetadataBody());
        try {
            java.util.Map<String, Integer> ids;
            java.util.Map<Integer, dev.stannismod.stellurgy.test.Reply> original = new java.util.TreeMap<>();
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                ids = namedIds(server.client());
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both native palette subjects are registered", ids.containsKey("Allocated") && ids.containsKey("Stated"));
                for (String name : java.util.Arrays.asList("Allocated", "Stated")) {
                    int dim = ids.get(name);
                    dev.stannismod.stellurgy.test.Reply palette = read(server.client(), "stellurgytest dim biome-lists " + dim);
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("explicit nonempty native surface palettes were loaded",
                            palette.bool("native") && palette.bool("hasSurface") && palette.integer("nullBiomeEntries") == 0
                                    && java.util.Arrays.asList(palette.textArray("biomes")).equals(java.util.Arrays.asList("minecraft:plains", "minecraft:desert"))
                                    && java.util.Arrays.asList(palette.textArray("craterBiomes")).equals(java.util.Arrays.asList("minecraft:forest", "minecraft:mesa")));
                    original.put(dim, palette);
                }
            }
            net.minecraft.nbt.NBTTagCompound dims = readSavedGalaxy(root).getCompoundTag("dimList");
            for (java.util.Map.Entry<Integer, dev.stannismod.stellurgy.test.Reply> entry : original.entrySet()) {
                String key = entry.getKey().toString();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native galaxy save contains the subject", dims.hasKey(key, 10));
                net.minecraft.nbt.NBTTagCompound planet = dims.getCompoundTag(key);
                for (String field : new String[]{"biomeNames", "craterBiomeNames"}) {
                    String live = "biomeNames".equals(field) ? "biomes" : "craterBiomes";
                    java.util.List<String> stored = new java.util.ArrayList<>();
                    net.minecraft.nbt.NBTTagList names = planet.getTagList(field, 8);
                    for (int i = 0; i < names.tagCount(); i++) stored.add(names.getStringTagAt(i));
                    System.out.println("savedBiomeNames dim=" + key + " field=" + field + " stored=" + stored);
                    org.junit.Assert.assertTrue("native surface biome lists must be saved as their registry names: " + field + " " + stored,
                            planet.hasKey(field, 9) && names.getTagType() == net.minecraftforge.common.util.Constants.NBT.TAG_STRING
                                    && stored.equals(java.util.Arrays.asList(entry.getValue().textArray(live))));
                }
            }
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                for (java.util.Map.Entry<Integer, dev.stannismod.stellurgy.test.Reply> entry : original.entrySet()) {
                    dev.stannismod.stellurgy.test.Reply palette = read(server.client(), "stellurgytest dim biome-lists " + entry.getKey());
                    org.junit.Assert.assertTrue("a native planet's palette must survive the saved catalogue restart: " + palette.raw(),
                            java.util.Arrays.equals(entry.getValue().textArray("biomes"), palette.textArray("biomes"))
                                    && java.util.Arrays.equals(entry.getValue().textArray("craterBiomes"), palette.textArray("craterBiomes")));
                }
            }
            root.editBinaryWhileDown(new SavedGalaxyBiomeEdit(ids.get("Allocated"), true));
            root.editBinaryWhileDown(new SavedGalaxyBiomeEdit(ids.get("Stated"), false));
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                dev.stannismod.stellurgy.test.Reply load = read(server.client(), "stellurgytest dim saved-biome-loads");
                java.util.Map<Integer, dev.stannismod.stellurgy.test.Reply> loaded = new java.util.TreeMap<>();
                for (String raw : load.textArray("records")) {
                    dev.stannismod.stellurgy.test.Reply record = dev.stannismod.stellurgy.test.Reply.of(raw);
                    loaded.put(record.integer("dim"), record);
                }
                for (String name : java.util.Arrays.asList("Allocated", "Stated")) {
                    int dim = ids.get(name);
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the real startup NBT reader completed for the subject", loaded.containsKey(dim));
                    dev.stannismod.stellurgy.test.Reply record = loaded.get(dim);
                    System.out.println("savedBiomeLoad subject=" + name + " record=" + record.raw());
                    org.junit.Assert.assertTrue("an unavailable saved biome must never become a null entry: " + record.raw(), record.integer("nullBiomeEntries") == 0);
                    for (String field : new String[]{"biomes", "craterBiomes"}) {
                        java.util.List<String> expected = "Allocated".equals(name)
                                ? java.util.Arrays.asList(original.get(dim).textArray(field)) : java.util.Collections.emptyList();
                        org.junit.Assert.assertTrue("unavailable saved biome names must be skipped without invented replacements: " + field + " " + record.raw(),
                                expected.equals(java.util.Arrays.asList(record.textArray(field))));
                    }
                }
            }
        } finally { root.delete(); }
    }

    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-DIM-12")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT", at = "nbt.setTag(\"biomeNames\", biomeNames);", replacedBy = "nbt.setTag(\"biomeNames\", biomeNames); nbt.setIntArray(\"biomes\", new int[]{1});", fails = "biome identity must not also be persisted through legacy numeric fields", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT", at = "nbt.setTag(\"craterBiomeNames\", craterNames);", replacedBy = "nbt.setTag(\"craterBiomeNames\", craterNames); nbt.setIntArray(\"craterBiomes\", new int[]{1});", fails = "biome identity must not also be persisted through legacy numeric fields", on = "2026-11-28")
    public void nativeSavesDoNotCarryNumericBiomeIdentityAlongsideTheirNames() throws Exception {
        com.github.stannismod.forge.testing.server.ServerRoot root = com.github.stannismod.forge.testing.server.ServerRoot.fresh("catalogue-biome-format-")
                .seed(catalogueWithAllocatedMoonAndMetadataBody());
        try {
            java.util.Map<String, Integer> ids;
            try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                         com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                ids = catalogueIds(read(server.client(), "stellurgytest dim catalogue"));
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both native surface subjects exist before saving",
                        ids.containsKey("Allocated") && ids.containsKey("Stated"));
            }
            net.minecraft.nbt.NBTTagCompound dims = readSavedGalaxy(root).getCompoundTag("dimList");
            for (String name : java.util.Arrays.asList("Allocated", "Stated")) {
                String key = ids.get(name).toString();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native writer actually saved this planet", dims.hasKey(key, 10));
                net.minecraft.nbt.NBTTagCompound planet = dims.getCompoundTag(key);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both real canonical name lists were written",
                        planet.getTagList("biomeNames", 8).tagCount() > 0 && planet.getTagList("craterBiomeNames", 8).tagCount() > 0);
                System.out.println("savedBiomeKeys subject=" + name + " keys=" + new com.google.gson.Gson().toJson(planet.getKeySet()));
                org.junit.Assert.assertTrue("biome identity must not also be persisted through legacy numeric fields: " + name,
                        !planet.hasKey("biomes") && !planet.hasKey("craterBiomes"));
            }
        } finally { root.delete(); }
    }

    private java.util.Map<String, Integer> catalogueIds(dev.stannismod.stellurgy.test.Reply catalogue) {
        java.util.Map<String, Integer> ids = new java.util.TreeMap<>();
        for (String raw : catalogue.objectArray("bodies")) {
            dev.stannismod.stellurgy.test.Reply body = dev.stannismod.stellurgy.test.Reply.of(raw);
            String name = body.text("name");
            // the producer always writes dim on every body row of the catalogue read, so a row
            // without one is not a body this producer makes
            if (ids.put(name, body.integer("dim")) != null)
                throw new IllegalStateException("Ambiguous body identity in the authored catalogue: " + name);
        }
        return ids;
    }

    private dev.stannismod.stellurgy.test.client.GameDirSeed catalogueWithAllocatedMoonAndMetadataBody() {
        String palette = "<biomeIds>minecraft:plains;17,minecraft:desert;43</biomeIds>"
                + "<craterBiomeWeights>minecraft:forest;29,minecraft:mesa;71</craterBiomeWeights>";
        String earthBulk = "<mass>1</mass><radius>1</radius>";
        return new dev.stannismod.stellurgy.test.client.GameDirSeed().planetDefs(
                "<galaxy><star name=\"Persistence\" temp=\"100\" x=\"0\" y=\"0\" numPlanets=\"0\" numGasGiants=\"0\">"
                        + "<planet name=\"Earth\" DIMID=\"0\" dimMapping=\"\">" + earthBulk + "</planet>"
                        + "<planet name=\"Allocated\">" + earthBulk + palette
                        + "<planet name=\"AllocatedMoon\"><mass>0.01</mass><radius>0.25</radius></planet></planet>"
                        + "<planet name=\"Stated\" DIMID=\"42\">" + earthBulk + palette + "</planet>"
                        + "<planet name=\"Giant\"><mass>318</mass><radius>11</radius><GasGiant>true</GasGiant></planet>"
                        + "<planet name=\"Metadata\" DIMID=\"87\" dimMapping=\"\">" + earthBulk + "</planet>"
                        + "</star></galaxy>", getClass());
    }

    private java.util.Map<String, Integer> namedIds(com.github.stannismod.forge.testing.server.TestClient client) throws Exception {
        java.util.Map<String, Integer> ids = new java.util.TreeMap<>();
        for (int dim : read(client, "stellurgytest dim list").intArray("stellurgyDimensions")) {
            dev.stannismod.stellurgy.test.Reply info = read(client, "stellurgytest dim info " + dim);
            String name = info.text("name");
            if (java.util.Arrays.asList("Earth", "Allocated", "AllocatedMoon", "Stated", "Giant", "Metadata").contains(name)) {
                if (ids.put(name, dim) != null) throw new IllegalStateException("Duplicate body name in this authored fixture: " + name);
            }
        }
        return ids;
    }

    private dev.stannismod.stellurgy.test.Reply read(com.github.stannismod.forge.testing.server.TestClient client, String command) throws Exception {
        dev.stannismod.stellurgy.test.Reply reply = dev.stannismod.stellurgy.test.Reply.answering(command, client.read(command));
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the catalogue read did not refuse: " + reply.raw(), !reply.refused());
        return reply;
    }

    private String galaxyFile() {
        return com.github.stannismod.forge.testing.server.ServerRoot.LEVEL_NAME + "/"
                + dev.stannismod.stellurgy.dimension.DimensionManager.workingPath
                + dev.stannismod.stellurgy.dimension.DimensionManager.tempFile;
    }

    private net.minecraft.nbt.NBTTagCompound readSavedGalaxy(com.github.stannismod.forge.testing.server.ServerRoot root) throws java.io.IOException {
        return net.minecraft.nbt.CompressedStreamTools.readCompressed(new java.io.ByteArrayInputStream(root.readBytesWhileDown(galaxyFile())));
    }
}
