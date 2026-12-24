package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;

/** Resolves each exact recipe selection once within one live capacity calculation. */
final class OrderRecipeMemo implements Function<OrderStep, RecipeSpec<CraftResource>> {
    private record Key(ResourceLocation id, String family, CraftResource output, List<CraftResource> inputs) { }
    private final Map<Key, Optional<RecipeSpec<CraftResource>>> resolved = new HashMap<>();
    private final Function<OrderStep, RecipeSpec<CraftResource>> resolver;

    OrderRecipeMemo(Function<OrderStep, RecipeSpec<CraftResource>> resolver) { this.resolver = resolver; }

    @Override public RecipeSpec<CraftResource> apply(OrderStep step) {
        var key = new Key(step.recipeId(), step.family(), step.output(), step.preferredIngredients());
        return resolved.computeIfAbsent(key, ignored -> Optional.ofNullable(resolver.apply(step))).orElse(null);
    }
}
