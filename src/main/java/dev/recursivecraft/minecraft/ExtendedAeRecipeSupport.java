package dev.recursivecraft.minecraft;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

/** ExtendedAE's getIngredients() is empty; read the actual sized ingredient API. */
final class ExtendedAeRecipeSupport {
    private static final String CUTTER = "com.glodblock.github.extendedae.recipe.CircuitCutterRecipe";
    private static final String ASSEMBLER = "com.glodblock.github.extendedae.recipe.CrystalAssemblerRecipe";
    private ExtendedAeRecipeSupport() { }

    static boolean supports(RecipeHolder<?> holder) { return family(holder.value()) != null; }
    private static String family(Object recipe) {
        for (Class<?> type = recipe.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals(CUTTER) || type.getName().equals(ASSEMBLER)) return type.getName();
        }
        return null;
    }
    static List<RecipeSpec<CraftResource>> specsFor(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        try {
            var recipe = holder.value();
            ItemStack output = recipe.getResultItem(registries);
            if (output.isEmpty()) return List.of();
            var inputs = new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
            if (CUTTER.equals(family(recipe))) {
                AdvancedAeRecipeSupport.add(inputs, recipe.getClass().getMethod("getInput").invoke(recipe));
            } else {
                for (Object input : (List<?>) recipe.getClass().getMethod("getInputs").invoke(recipe)) {
                    AdvancedAeRecipeSupport.add(inputs, input);
                }
                AdvancedAeRecipeSupport.add(inputs, recipe.getClass().getMethod("getFluid").invoke(recipe));
            }
            return inputs.isEmpty() ? List.of() : List.of(new RecipeSpec<>(holder.id().toString(),
                    CraftResource.item(output), output.getCount(), inputs));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            RecursiveCraftMod.LOGGER.warn("Cannot read complete ExtendedAE recipe {}", holder.id(), error);
            return List.of();
        }
    }
}
