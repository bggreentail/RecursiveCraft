package dev.recursivecraft.minecraft;

import com.github.tartaricacid.touhoulittlemaid.crafting.AltarRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Decode native item products only. Entity placeholders are JEI icons, never AE products. */
public final class TouhouAltarRecipes {
    public static final String FAMILY = "touhou_little_maid:altar_recipe";
    public static boolean supports(RecipeHolder<?> holder) { return holder.value() instanceof AltarRecipe; }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder) {
        if (!(holder.value() instanceof AltarRecipe recipe) || !recipe.isItemCraft()
                || recipe.getResult().isEmpty() || recipe.getIngredients().isEmpty()
                || recipe.getIngredients().size() > 6 || !Float.isFinite(recipe.getPower()) || recipe.getPower() < 0) return List.of();
        var inputs = new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for (var ingredient : recipe.getIngredients()) {
            var alternatives = Arrays.stream(ingredient.getItems()).filter(s -> !s.isEmpty()).map(CraftResource::item).distinct().toList();
            if (alternatives.isEmpty()) return List.of();
            inputs.add(new RecipeSpec.IngredientSpec<>(alternatives, 1));
        }
        return List.of(new RecipeSpec<>(holder.id().toString(), CraftResource.item(recipe.getResult()), recipe.getResult().getCount(), inputs));
    }
}
