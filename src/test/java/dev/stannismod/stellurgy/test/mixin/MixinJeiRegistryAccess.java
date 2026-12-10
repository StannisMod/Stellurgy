package dev.stannismod.stellurgy.test.mixin;

import mezz.jei.api.recipe.IRecipeHandler;
import mezz.jei.collect.ListMultiMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.List;

@Mixin(targets = "mezz.jei.startup.ModRegistry", remap = false)
public interface MixinJeiRegistryAccess {
    @Accessor("recipes") ListMultiMap<String, Object> stellurgyTest$recipes();
    @Accessor("recipeCatalysts") ListMultiMap<String, Object> stellurgyTest$catalysts();
    @Accessor("unsortedRecipeHandlers") List<IRecipeHandler> stellurgyTest$handlers();
    @Accessor("recipeCategories") List<mezz.jei.api.recipe.IRecipeCategory> stellurgyTest$categories();
}
