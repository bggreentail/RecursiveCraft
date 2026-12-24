package dev.recursivecraft.minecraft;

import com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantingApparatusRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantmentRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.GlyphRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.ImbuementRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Optional Ars Nouveau recipe decoder for pedestal-distributed machines. */
final class ArsNouveauRecipeSupport {
    private ArsNouveauRecipeSupport() {
    }

    static List<RecipeSpec<CraftResource>> specsFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        List<RecipeSpec.IngredientSpec<CraftResource>> inputs = new ArrayList<>();
        ItemStack output;
        if (holder.value() instanceof EnchantmentRecipe) {
            // Enchantment recipes return the reagent plus a dynamic enchantment, which has no
            // fixed item identity; indexing them would create self-referential graph entries.
            return List.of();
        }
        if (holder.value() instanceof EnchantingApparatusRecipe apparatus) {
            output = apparatus.getResultItem(registries);
            if (!add(inputs, apparatus.reagent(), 1)) return List.of();
            for (Ingredient ingredient : apparatus.pedestalItems()) {
                if (!add(inputs, ingredient, 1)) return List.of();
            }
        } else if (holder.value() instanceof ImbuementRecipe imbuement) {
            output = imbuement.getResultItem(registries);
            if (!add(inputs, imbuement.getInput(), 1)) return List.of();
            // Imbuement catalysts remain on pedestals. Model one reusable copy
            // instead of multiplying them by the requested operation count.
            for (Ingredient ingredient : imbuement.getPedestalItems()) {
                if (!add(inputs, ingredient, Long.MAX_VALUE)) return List.of();
            }
        } else if (holder.value() instanceof GlyphRecipe glyph) {
            // The scribe's table consumes every listed ingredient once per glyph. The experience
            // cost is charged by the executor, since it is not an AE-network resource.
            output = glyph.getOutput();
            for (Ingredient ingredient : glyph.getInputs()) {
                if (!add(inputs, ingredient, 1)) return List.of();
            }
        } else {
            return List.of();
        }
        CraftResource result = CraftResource.item(output);
        return output.isEmpty() || result == null ? List.of() : List.of(new RecipeSpec<>(
                holder.id().toString(), result, output.getCount(), inputs));
    }

    private static boolean add(
            List<RecipeSpec.IngredientSpec<CraftResource>> target,
            Ingredient ingredient, long usesPerUnit) {
        List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                .filter(stack -> !stack.isEmpty())
                .map(CraftResource::item).filter(value -> value != null)
                .distinct().toList();
        if (alternatives.isEmpty()) return false;
        target.add(new RecipeSpec.IngredientSpec<>(alternatives, 1, usesPerUnit));
        return true;
    }
}
