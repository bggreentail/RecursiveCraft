package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeManager;

public final class MinecraftRecipeIndex {
    private MinecraftRecipeIndex() {
    }

    /** Reads only crafting-table recipes. Machine recipe types are deliberately excluded. */
    public static List<RecipeSpec<Item>> readCraftingRecipes(
            RecipeManager recipeManager,
            HolderLookup.Provider registries) {
        return readRecipes(recipeManager, registries, Set.of("crafting"));
    }

    /** Reads every item recipe whose execution family is currently available to the linked AE2 network. */
    public static List<RecipeSpec<Item>> readRecipes(
            RecipeManager recipeManager,
            HolderLookup.Provider registries,
            Set<String> availableFamilies) {
        List<RecipeSpec<Item>> result = new ArrayList<>();

        for (RecipeSpec<CraftResource> source : UnifiedRecipeIndex.readRecipes(
                recipeManager, registries, availableFamilies)) {
            if (source.output().kind() != CraftResource.Kind.ITEM) continue;
            Item output = BuiltInRegistries.ITEM.get(source.output().id());
            if (output == Items.AIR) continue;
            List<RecipeSpec.IngredientSpec<Item>> ingredients = new ArrayList<>();
            boolean supported = true;
            for (RecipeSpec.IngredientSpec<CraftResource> ingredient : source.ingredients()) {
                List<Item> alternatives = ingredient.alternatives().stream()
                        .filter(resource -> resource.kind() == CraftResource.Kind.ITEM)
                        .map(resource -> BuiltInRegistries.ITEM.get(resource.id()))
                        .filter(item -> item != Items.AIR)
                        .distinct()
                        .toList();
                if (alternatives.size() != ingredient.alternatives().size()) {
                    supported = false;
                    break;
                }
                ingredients.add(new RecipeSpec.IngredientSpec<>(
                        alternatives, ingredient.amount(), ingredient.usesPerUnit(), alternatives.stream()
                                .collect(java.util.stream.Collectors.toMap(item -> item,
                                        item -> ingredient.usesFor(CraftResource.item(item))))));
            }

            if (supported) {
                result.add(new RecipeSpec<>(
                        source.id(),
                        output,
                        source.outputCount(),
                        ingredients));
            }
        }

        return result;
    }

    public static String itemId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }
}
