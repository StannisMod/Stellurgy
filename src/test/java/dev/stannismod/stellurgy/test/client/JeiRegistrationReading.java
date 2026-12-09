package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.trace.SideTrace;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.recipe.IRecipeHandler;
import dev.stannismod.stellurgy.test.mixin.MixinJeiRegistryAccess;

/** The actual JEI registration, retained before JEI drops entries for absent categories. */
public final class JeiRegistrationReading {
    private JsonObject registration;
    private java.util.List<IRecipeHandler> registeredHandlers;
    private int gasRefreshes;
    private int[] gasRefreshDimensions = new int[0];

    private JeiRegistrationReading() {
    }

    public static void capture(IModRegistry registry) {
            MixinJeiRegistryAccess access = (MixinJeiRegistryAccess) registry;
            JsonObject result = new JsonObject();
            String uid = "stellurgy.orbitalLaserDrill";
            result.addProperty("recipes", access.stellurgyTest$recipes().getTotalSize());
            result.addProperty("drillRecipes", access.stellurgyTest$recipes().get(uid).size());
            result.addProperty("drillCatalysts", access.stellurgyTest$catalysts().get(uid).size());
            int handlers = 0;
            for (IRecipeHandler<?> handler : access.stellurgyTest$handlers()) {
                if (handler.getClass().getName().contains(".orbitalLaserDrill.")) handlers++;
            }
            result.addProperty("drillHandlers", handlers);
            com.google.gson.JsonArray routes = new com.google.gson.JsonArray();
            for (IRecipeHandler handler : access.stellurgyTest$handlers()) {
                if (!handler.getClass().getName().startsWith("dev.stannismod.stellurgy.integration.jei.")) continue;
                boolean observed = false;
                for (java.util.Map.Entry<String, java.util.List<Object>> entry : access.stellurgyTest$recipes().entrySet()) {
                    for (Object recipe : entry.getValue()) {
                        if (!handler.getRecipeClass().isInstance(recipe)) continue;
                        JsonObject route = new JsonObject();
                        route.addProperty("handler", handler.getClass().getSimpleName());
                        route.addProperty("registered", entry.getKey());
                        route.addProperty("handled", handler.getRecipeCategoryUid(recipe));
                        routes.add(route);
                        observed = true;
                    }
                }
                if (!observed) {
                    JsonObject route = new JsonObject();
                    route.addProperty("handler", handler.getClass().getSimpleName());
                    route.addProperty("unobserved", true);
                    routes.add(route);
                }
            }
            result.add("routes", routes);
            JsonObject categories = new JsonObject();
            for (mezz.jei.api.recipe.IRecipeCategory category : access.stellurgyTest$categories()) {
                categories.addProperty(category.getUid(), category.getUid());
            }
            result.add("categories", categories);
            result.addProperty("enabled", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().enableLaserDrill);
            result.addProperty("planet", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().laserDrillPlanet);
            JeiRegistrationReading reading = SideTrace.client().memory(JeiRegistrationReading.class, JeiRegistrationReading::new);
            reading.registration = result;
            reading.registeredHandlers = new java.util.ArrayList<>();
            for (IRecipeHandler handler : access.stellurgyTest$handlers()) {
                if (handler.getClass().getName().startsWith("dev.stannismod.stellurgy.integration.jei.")) {
                    reading.registeredHandlers.add(handler);
                }
            }
    }

    public static void gasRecipesRefreshed() {
        JeiRegistrationReading reading = SideTrace.client().memory(JeiRegistrationReading.class, JeiRegistrationReading::new);
        reading.gasRefreshes++;
        reading.gasRefreshDimensions = java.util.Arrays.stream(
                dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getRegisteredDimensions())
                .mapToInt(Integer::intValue).toArray();
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("jei_gas_refresh");
        for (int dim : reading.gasRefreshDimensions) {
            dev.stannismod.stellurgy.test.trace.TestTrace.recordHere("jei_gas_refresh", "\"ran\":true,\"dim\":" + dim);
        }
    }

    static String readOnClient() {
        JeiRegistrationReading reading = SideTrace.client().memory(JeiRegistrationReading.class, JeiRegistrationReading::new);
        JsonObject saved = reading.registration;
        if (saved == null) throw new IllegalStateException("Stellurgy did not register with JEI");
        JsonObject result = new com.google.gson.JsonParser().parse(saved.toString()).getAsJsonObject();
        mezz.jei.api.IRecipeRegistry registry = mezz.jei.Internal.getRuntime().getRecipeRegistry();
        mezz.jei.api.recipe.IRecipeCategory<?> category = registry.getRecipeCategory("stellurgy.orbitalLaserDrill");
        result.addProperty("drillCategory", category != null);
        result.addProperty("visible", category != null && registry.getRecipeCategories().contains(category));
        result.addProperty("runtimeRecipes", category == null ? 0 : registry.getRecipeWrappers(category).size());
        result.addProperty("runtimeCatalysts", category == null ? 0 : registry.getRecipeCatalysts(category).size());
        result.addProperty("gasRefreshes", reading.gasRefreshes);
        com.google.gson.JsonArray refreshDimensions = new com.google.gson.JsonArray();
        for (int dim : reading.gasRefreshDimensions) refreshDimensions.add(dim);
        result.add("gasRefreshDimensions", refreshDimensions);
        com.google.gson.JsonArray routes = result.getAsJsonArray("routes");
        com.google.gson.JsonArray completeRoutes = new com.google.gson.JsonArray();
        for (com.google.gson.JsonElement element : routes) {
            JsonObject route = element.getAsJsonObject();
            if (!route.has("unobserved")) {
                completeRoutes.add(route);
                continue;
            }
            String handlerName = route.get("handler").getAsString();
            if (!handlerName.equals("GasGiantRecipeHandler")) {
                completeRoutes.add(route);
                continue;
            }
            String uid = "stellurgy.gasGiants";
            mezz.jei.api.recipe.IRecipeCategory<?> gasCategory = registry.getRecipeCategory(uid);
            java.util.List<?> recipes = gasCategory == null ? java.util.Collections.emptyList() : registry.getRecipeWrappers(gasCategory);
            if (recipes.isEmpty() || !result.getAsJsonObject("categories").has(uid)) {
                route.addProperty("runtimeRecipes", recipes.size());
                route.addProperty("registeredCategory", result.getAsJsonObject("categories").has(uid));
                completeRoutes.add(route);
                continue;
            }
            for (IRecipeHandler handler : reading.registeredHandlers) {
                if (!handler.getClass().getSimpleName().equals(handlerName)) continue;
                for (Object recipe : recipes) {
                    JsonObject observed = new JsonObject();
                    observed.addProperty("handler", handlerName);
                    observed.addProperty("registered", result.getAsJsonObject("categories").get(uid).getAsString());
                    observed.addProperty("handled", handler.getRecipeCategoryUid(recipe));
                    completeRoutes.add(observed);
                }
            }
        }
        result.add("routes", completeRoutes);
        return result.toString();
    }
}
