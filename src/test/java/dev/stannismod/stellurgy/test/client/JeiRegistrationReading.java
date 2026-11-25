package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.trace.SideTrace;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.recipe.IRecipeHandler;
import dev.stannismod.stellurgy.test.mixin.MixinJeiRegistryAccess;

/** The actual JEI registration, retained before JEI drops entries for absent categories. */
public final class JeiRegistrationReading {
    private JsonObject registration;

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
            result.addProperty("enabled", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().enableLaserDrill);
            result.addProperty("planet", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().laserDrillPlanet);
            SideTrace.client().memory(JeiRegistrationReading.class, JeiRegistrationReading::new).registration = result;
    }

    static String readOnClient() {
        JsonObject saved = SideTrace.client().memory(JeiRegistrationReading.class, JeiRegistrationReading::new).registration;
        if (saved == null) throw new IllegalStateException("Stellurgy did not register with JEI");
        JsonObject result = new com.google.gson.JsonParser().parse(saved.toString()).getAsJsonObject();
        mezz.jei.api.IRecipeRegistry registry = mezz.jei.Internal.getRuntime().getRecipeRegistry();
        mezz.jei.api.recipe.IRecipeCategory<?> category = registry.getRecipeCategory("stellurgy.orbitalLaserDrill");
        result.addProperty("drillCategory", category != null);
        result.addProperty("visible", category != null && registry.getRecipeCategories().contains(category));
        result.addProperty("runtimeRecipes", category == null ? 0 : registry.getRecipeWrappers(category).size());
        result.addProperty("runtimeCatalysts", category == null ? 0 : registry.getRecipeCatalysts(category).size());
        return result.toString();
    }
}
