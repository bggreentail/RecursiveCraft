package dev.recursivecraft.minecraft;

import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import com.klikli_dev.occultism.crafting.recipe.SpiritFireRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Optional Occultism ritual decoder: activation item plus sacrificial bowls. */
final class OccultismRecipeSupport {
    private OccultismRecipeSupport() {
    }

    static List<RecipeSpec<CraftResource>> specsFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (OccultismBookRecipes.supports(holder.value())) return OccultismBookRecipes.specs(holder);
        if (holder.value() instanceof SpiritFireRecipe fire) {
            var inputs = new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
            for (Ingredient ingredient : fire.getIngredients()) if (!add(inputs, ingredient)) return List.of();
            if (inputs.size() != 1) return List.of();
            // Occultism's assemble uses the input count, even if the displayed result has another count.
            var probe = fire.getIngredients().getFirst().getItems()[0].copyWithCount(1);
            ItemStack output = fire.assemble(new net.minecraft.world.item.crafting.SingleRecipeInput(probe), registries);
            CraftResource result = CraftResource.item(output);
            return result == null || output.isEmpty() ? List.of()
                    : List.of(new RecipeSpec<>(holder.id().toString(), result, output.getCount(), inputs));
        }
        if (!(holder.value() instanceof RitualRecipe ritual)) return List.of();
        ItemStack output = ritual.getResultItem(registries);
        CraftResource result = CraftResource.item(output);
        if (output.isEmpty() || result == null) return List.of();
        List<RecipeSpec.IngredientSpec<CraftResource>> inputs = new ArrayList<>();
        if (!add(inputs, ritual.getActivationItem())) return List.of();
        for (Ingredient ingredient : ritual.getIngredients()) {
            if (!add(inputs, ingredient)) return List.of();
        }
        return List.of(new RecipeSpec<>(holder.id().toString(), result, output.getCount(), inputs));
    }

    private static boolean add(
            List<RecipeSpec.IngredientSpec<CraftResource>> target, Ingredient ingredient) {
        List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                .filter(stack -> !stack.isEmpty())
                .map(CraftResource::item).filter(value -> value != null)
                .distinct().toList();
        if (alternatives.isEmpty()) return false;
        target.add(new RecipeSpec.IngredientSpec<>(alternatives, 1));
        return true;
    }
}
