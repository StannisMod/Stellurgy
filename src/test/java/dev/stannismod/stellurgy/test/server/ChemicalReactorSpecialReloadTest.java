package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

public class ChemicalReactorSpecialReloadTest extends AbstractSharedServerTest {
    @Pins("INV-MBM-14")
    @RedWitness(together = {
            @RedWitness.Site(member = "TileChemicalReactor#reloadRecipesSpecial", at = "recipes.removeAll(recipesSpecial);", replacedBy = ""),
            @RedWitness.Site(member = "RecipesMachine#addRecipe(Class,Object[],int,int,Object[])", at = "if(recipes.contains(recipe))", replacedBy = "if (Boolean.FALSE)")},
            fails = "special recipe reload must preserve the complete recipe multiset", on = "2026-11-27")
    @RedWitness(member = "TileChemicalReactor#reloadRecipesSpecial", at = "registerRecipe(recipesMachine, item);",
            replacedBy = "if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance().getTickCounter() == 0) registerRecipe(recipesMachine, item);",
            fails = "special recipe reload must preserve the complete recipe multiset", on = "2026-11-27")
    @Test
    public void repeatedSpecialReloadsNeitherDuplicateNorLoseRegisteredRecipes() throws Exception {
        Reply initial = read("stellurgytest machine chemical-recipe-state");
        requireArranged("the explicit reload must run after serverStarting's initial generation", initial.integer("serverTick") > 0);
        requireArranged("the running mod must actually register sealed-armor outputs", initial.integer("sealedOutputs") > 0);
        List<String> expected = multiset(initial);
        for (int reload = 0; reload < 2; reload++) {
            act("stellurgytest machine chemical-special-reload").requireOk();
            assertEquals("special recipe reload must preserve the complete recipe multiset", expected,
                    multiset(read("stellurgytest machine chemical-recipe-state")));
        }
    }

    private List<String> multiset(Reply state) {
        String[] recipes = state.objectArray("recipes");
        Arrays.sort(recipes);
        return Arrays.asList(recipes);
    }
}
