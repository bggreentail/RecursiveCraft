package dev.recursivecraft.minecraft;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Optional recipe decoder for Draconic Evolution fusion crafting. */
final class DraconicEvolutionRecipeSupport {
    private static final String FUSION_RECIPE =
            "com.brandon3055.draconicevolution.api.crafting.IFusionRecipe";
    private static final Set<Class<?>> REPORTED_FAILURES = ConcurrentHashMap.newKeySet();

    private DraconicEvolutionRecipeSupport() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && hasType(holder.value().getClass(), FUSION_RECIPE);
    }

    static List<RecipeSpec<CraftResource>> specsFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (!isRecipe(holder)) return List.of();
        Object recipe = holder.value();
        try {
            ItemStack output = holder.value().getResultItem(registries);
            CraftResource outputResource = CraftResource.item(output);
            if (output.isEmpty() || outputResource == null) return List.of();
            List<RecipeSpec.IngredientSpec<CraftResource>> ingredients = new ArrayList<>();
            if (!add(ingredients, (Ingredient) invoke(recipe, "getCatalyst"), 1)) return List.of();
            Object rawIngredients = invoke(recipe, "fusionIngredients");
            if (!(rawIngredients instanceof Collection<?> fusionIngredients)) return List.of();
            for (Object entry : fusionIngredients) {
                Ingredient ingredient = (Ingredient) invoke(entry, "get");
                boolean consumed = Boolean.TRUE.equals(invoke(entry, "consume"));
                if (!add(ingredients, ingredient, consumed ? 1 : Long.MAX_VALUE)) return List.of();
            }
            return List.of(new RecipeSpec<>(holder.id().toString(), outputResource,
                    output.getCount(), ingredients));
        } catch (RuntimeException | LinkageError exception) {
            if (REPORTED_FAILURES.add(recipe.getClass())) {
                RecursiveCraftMod.LOGGER.warn(
                        "Unable to decode Draconic Evolution fusion recipes of type {}",
                        recipe.getClass().getName(), exception);
            }
            return List.of();
        }
    }

    private static boolean add(
            List<RecipeSpec.IngredientSpec<CraftResource>> target,
            Ingredient ingredient, long usesPerUnit) {
        if (ingredient == null || ingredient.isEmpty()) return false;
        List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                .filter(stack -> !stack.isEmpty())
                .map(CraftResource::item).filter(value -> value != null)
                .distinct().toList();
        if (alternatives.isEmpty()) return false;
        target.add(new RecipeSpec.IngredientSpec<>(alternatives, 1, usesPerUnit));
        return true;
    }

    private static Object invoke(Object target, String method) {
        try {
            Method value = target.getClass().getMethod(method);
            return value.invoke(target);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unsupported Draconic Evolution recipe layout", exception);
        }
    }

    private static boolean hasType(Class<?> type, String name) {
        if (type == null) return false;
        if (type.getName().equals(name)) return true;
        for (Class<?> contract : type.getInterfaces()) {
            if (hasType(contract, name)) return true;
        }
        return hasType(type.getSuperclass(), name);
    }
}
