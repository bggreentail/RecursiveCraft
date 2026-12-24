package dev.recursivecraft.planner;

import java.util.List;
import java.util.Objects;

/**
 * Loader-independent representation of one crafting recipe.
 * Each entry in {@code ingredients} is one consumed resource and its accepted alternatives.
 */
public record RecipeSpec<K>(
        String id, K output, long outputCount,
        List<IngredientSpec<K>> ingredients, List<OutputSpec<K>> byproducts) {
    public RecipeSpec(String id, K output, long outputCount, List<IngredientSpec<K>> ingredients) {
        this(id, output, outputCount, ingredients, List.of());
    }

    public RecipeSpec {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(output, "output");
        ingredients = List.copyOf(ingredients);
        byproducts = List.copyOf(byproducts);
        if (outputCount <= 0) {
            throw new IllegalArgumentException("outputCount must be positive");
        }
        if (ingredients.stream().anyMatch(ingredient -> ingredient.alternatives().isEmpty())) {
            throw new IllegalArgumentException("ingredient alternatives must not be empty");
        }
    }

    /** Probability is stored in parts per million to avoid floating-point drift. */
    public record OutputSpec<K>(K resource, long amount, int probabilityPpm) {
        public OutputSpec(K resource, long amount) {
            this(resource, amount, 1_000_000);
        }

        public OutputSpec {
            Objects.requireNonNull(resource, "resource");
            if (amount <= 0) throw new IllegalArgumentException("output amount must be positive");
            if (probabilityPpm < 0 || probabilityPpm > 1_000_000) {
                throw new IllegalArgumentException("output probability must be between 0 and 1000000");
            }
        }
    }

    public record IngredientSpec<K>(List<K> alternatives, long amount, long usesPerUnit,
            java.util.Map<K, Long> alternativeUses) {
        public IngredientSpec(List<K> alternatives, long amount, long usesPerUnit) {
            this(alternatives, amount, usesPerUnit, java.util.Map.of());
        }
        public IngredientSpec(List<K> alternatives, long amount) {
            this(alternatives, amount, 1);
        }

        public IngredientSpec {
            alternatives = List.copyOf(alternatives);
            alternativeUses = java.util.Map.copyOf(alternativeUses);
            if (alternativeUses.values().stream().anyMatch(value -> value < 1))
                throw new IllegalArgumentException("invalid alternative reuse capacity");
            if (alternatives.isEmpty()) throw new IllegalArgumentException("ingredient alternatives must not be empty");
            if (amount <= 0) throw new IllegalArgumentException("ingredient amount must be positive");
            if (usesPerUnit <= 0) throw new IllegalArgumentException("usesPerUnit must be positive");
        }

        public boolean reusable() { return alternatives.stream().anyMatch(value -> usesFor(value) > 1); }
        public long usesFor(K alternative) { return alternativeUses.getOrDefault(alternative, usesPerUnit); }
    }
}
