package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Applies the player's persisted manual corrections to planning and execution alike. */
final class RecipeAmountOverrides {
    private RecipeAmountOverrides() {
    }

    static String key(String recipeId, CraftResource resource, boolean output) {
        return recipeId + "\u001f" + (output ? "output" : "input") + "\u001f" + resource.wire();
    }

    static RecipeSpec<CraftResource> apply(
            RecipeSpec<CraftResource> recipe, Map<String, Long> overrides) {
        // Legacy maps remain readable, but quantities now come exclusively from native recipes.
        return recipe;
    }
}
