package dev.stannismod.stellurgy.test.client;

@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class JeiVoidDrillClientTest extends AbstractJeiClientTest {
    @Override protected void seedClientGameDirectory(GameDirSeed seed) {
        super.seedClientGameDirectory(seed);
        seed.asteroidDefs("<Asteroids><asteroid name=\"Routing asteroid\" distance=\"10\" mass=\"200\""
                + " massVariability=\"0.5\" minLevel=\"0\" probability=\"20\" richness=\"0.3\" richnessVariability=\"0.5\">"
                + "<ore itemStack=\"minecraft:iron_ore\" chance=\"100\"/></asteroid></Asteroids>", getClass());
    }
    @Override protected void seedGameDirectory(GameDirSeed seed) {
        super.seedGameDirectory(seed);
        seed.planetDefs("<galaxy><star name=\"Sol\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"Earth\" DIMID=\"0\"><mass>1</mass><radius>1</radius><atmosphere><gas name=\"nitrogen\" ppm=\"790000\"/>"
                + "<gas name=\"oxygen\" ppm=\"210000\"/></atmosphere></planet>"
                + "<planet name=\"Hydrogen giant\" DIMID=\"200\"><mass>300</mass><radius>11</radius><GasGiant>true</GasGiant>"
                + "<atmosphere><gas name=\"hydrogen\" ppm=\"1000000\"/></atmosphere></planet>"
                + "</star></galaxy>", getClass());
    }
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-JEI-01")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "LatheRecipeHandler#getRecipeCategoryUid",
            at = "return StellurgyJeiPlugin.latheUUID;", replacedBy = "return StellurgyJeiPlugin.arcFurnaceUUID;",
            fails = "each registered recipe must route back to its registration category", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "AsteroidRecipeHandler#getRecipeCategoryUid",
            at = "return StellurgyJeiPlugin.asteroidsUUID;", replacedBy = "return StellurgyJeiPlugin.latheUUID;",
            fails = "each registered recipe must route back to its registration category", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "GasGiantRecipeHandler#getRecipeCategoryUid",
            at = "return GasGiantCategory.UID;", replacedBy = "return \"stellurgy.lathe\";",
            fails = "each registered recipe must route back to its registration category", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#register",
            at = "registry.addRecipes(AsteroidRecipeMaker.getRecipes(jeiHelpers), asteroidsUUID);", replacedBy = "",
            fails = "every registered handler must be exercised with an actual configured recipe", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#refreshGasGiantRecipes",
            at = "recipeRegistry.addRecipe(recipe, gasGiantsUUID);", replacedBy = "",
            fails = "every registered handler must be exercised with an actual configured recipe", on = "2026-11-25")
    public void everyRecipeHandlerRoutesTheRegisteredRecipesToTheirOwnCategory() throws Exception {
        long refresh = clientEvents().mark();
        com.google.gson.JsonObject registration = new com.google.gson.JsonParser().parse(
                bot().invokeStaticInt(JeiRegistrationReading.class.getName(), "readOnClient")
                        .get("returned").getAsString()).getAsJsonObject();
        boolean catalogueSeen = false;
        for (com.google.gson.JsonElement dim : registration.getAsJsonArray("gasRefreshDimensions")) {
            if (dim.getAsInt() == 200) catalogueSeen = true;
        }
        if (!catalogueSeen) {
            clientEvents().awaitRecordWithFields(refresh, "jei_gas_refresh",
                    "the recipe refresh must have seen this galaxy's gas giant", 200, "ran", "true", "dim", "200");
            registration = new com.google.gson.JsonParser().parse(bot().invokeStaticInt(
                    JeiRegistrationReading.class.getName(), "readOnClient").get("returned").getAsString()).getAsJsonObject();
        }
        com.google.gson.JsonArray routes = registration.getAsJsonArray("routes");
        scenario().requireArranged("the actual JEI registration must expose recipe routing", routes.size() > 0);
        for (com.google.gson.JsonElement element : routes) {
            com.google.gson.JsonObject route = element.getAsJsonObject();
            org.junit.Assert.assertFalse("every registered handler must be exercised with an actual configured recipe: " + route,
                    route.has("unobserved"));
            org.junit.Assert.assertEquals("each registered recipe must route back to its registration category: " + route,
                    route.get("registered").getAsString(), route.get("handled").getAsString());
        }
    }
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-JEI-06")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#isVoidDrillJeiEnabled",
            at = "return cfg.enableLaserDrill && !cfg.laserDrillPlanet;",
            replacedBy = "return !(cfg.enableLaserDrill && !cfg.laserDrillPlanet);",
            fails = "the void-drill category must follow both startup flags", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#register",
            at = "registry.addRecipeHandlers(new OrbitalLaserDrillRecipeHandler());", replacedBy = "",
            fails = "the void-drill handler must follow both startup flags", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#register",
            at = "registry.addRecipes(OrbitalLaserDrillRecipeMaker.getRecipes(jeiHelpers), orbitalLaserDrillUUID);", replacedBy = "",
            fails = "the void-drill tab must be visible exactly in void-mining mode", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#register",
            at = "registry.addRecipeCatalyst(new ItemStack(StellurgyBlocks.blockSpaceLaser), orbitalLaserDrillUUID);", replacedBy = "",
            fails = "the void-drill catalyst must follow both startup flags", on = "2026-11-25")
    @Override public void voidDrillRegistrationFollowsBothStartupFlags() throws Exception {
        super.voidDrillRegistrationFollowsBothStartupFlags();
    }
    @Override protected boolean drillEnabled() { return true; }
    @Override protected boolean minesPlanet() { return false; }
}
