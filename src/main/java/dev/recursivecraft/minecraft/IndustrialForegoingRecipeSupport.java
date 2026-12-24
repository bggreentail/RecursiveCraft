package dev.recursivecraft.minecraft;

import com.buuz135.industrial.recipe.DissolutionChamberRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.item.crafting.RecipeHolder;

/** The native dissolution recipe has no vanilla ingredient list. Keep its slot multiplicity. */
final class IndustrialForegoingRecipeSupport {
    private IndustrialForegoingRecipeSupport() { }

    static boolean supports(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof DissolutionChamberRecipe;
    }

    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder) {
        var recipe = (DissolutionChamberRecipe) holder.value();
        var inputs = new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for (var ingredient : recipe.input) {
            var alternatives = Arrays.stream(ingredient.getItems()).filter(s -> !s.isEmpty())
                    .map(CraftResource::item).distinct().toList();
            if (alternatives.isEmpty()) return List.of();
            inputs.add(new RecipeSpec.IngredientSpec<>(alternatives, 1));
        }
        if (recipe.inputFluid.amount() > 0) {
            var fluids = Arrays.stream(recipe.inputFluid.ingredient().getStacks()).filter(s -> !s.isEmpty())
                    .map(s -> CraftResource.fluid(s.getFluid())).distinct().toList();
            if (fluids.isEmpty()) return List.of();
            inputs.add(new RecipeSpec.IngredientSpec<>(fluids, recipe.inputFluid.amount()));
        }
        if (inputs.isEmpty()) return List.of();
        var outputs = new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
        recipe.output.filter(s -> !s.isEmpty()).ifPresent(s ->
                outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.item(s), s.getCount())));
        recipe.outputFluid.filter(s -> !s.isEmpty()).ifPresent(s ->
                outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.fluid(s.getFluid()), s.getAmount())));
        var result = new ArrayList<RecipeSpec<CraftResource>>();
        for (int index = 0; index < outputs.size(); index++) {
            var primary = outputs.get(index);
            var secondary = new ArrayList<>(outputs);
            secondary.remove(index);
            result.add(new RecipeSpec<>(holder.id().toString(), primary.resource(), primary.amount(), inputs, secondary));
        }
        return List.copyOf(result);
    }
}
