package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * A server-persisted recipe description captured from a JEI category.
 *
 * <p>Some mods keep machine recipes outside Minecraft's RecipeManager. JEI still
 * knows how to display those recipes, so the client sends this small, data-only
 * representation while a machine is being bound. The server validates all
 * resource ids before storing it.</p>
 */
public record ExternalRecipeSnapshot(
        ResourceLocation id,
        String family,
        CraftResource output,
        long outputCount,
        List<Ingredient> ingredients,
        List<Output> byproducts) {

    public ExternalRecipeSnapshot(
            ResourceLocation id, String family, CraftResource output,
            long outputCount, List<Ingredient> ingredients) {
        this(id, family, output, outputCount, ingredients, List.of());
    }

    public ExternalRecipeSnapshot {
        if("enderio:enchanter".equals(family))family="enderio:enchanting";
        if("actuallyadditions:empowering".equals(family))family="actuallyadditions:empower";
        if (id == null || family == null || family.isBlank() || output == null || outputCount <= 0) {
            throw new IllegalArgumentException("Invalid external recipe snapshot");
        }
        ingredients = List.copyOf(ingredients);
        byproducts = List.copyOf(byproducts);
        if (ingredients.isEmpty()&&!family.equals(LightningGeneration.FAMILY)) throw new IllegalArgumentException("External recipe has no inputs");
    }

    public RecipeSpec<CraftResource> toSpec() {
        return new RecipeSpec<>(id.toString(), output, outputCount, ingredients.stream()
                .map(value -> new RecipeSpec.IngredientSpec<>(
                        value.alternatives(), value.amount(), value.usesPerUnit(), value.alternativeUses()))
                .toList(), byproducts.stream().map(value -> new RecipeSpec.OutputSpec<>(
                        value.resource(), value.amount(), value.probabilityPpm())).toList());
    }

    public record Ingredient(List<CraftResource> alternatives, long amount, long usesPerUnit,
            java.util.Map<CraftResource,Long> alternativeUses) {
        public Ingredient(List<CraftResource> alternatives, long amount, long usesPerUnit) {
            this(alternatives, amount, usesPerUnit, java.util.Map.of());
        }
        public Ingredient(List<CraftResource> alternatives, long amount) {
            this(alternatives, amount, 1);
        }

        public Ingredient {
            alternatives = List.copyOf(alternatives);
            alternativeUses = java.util.Map.copyOf(alternativeUses);
            if(alternativeUses.values().stream().anyMatch(value -> value<1))throw new IllegalArgumentException("Invalid reuse capacity");
            if (alternatives.isEmpty() || amount <= 0 || usesPerUnit <= 0) {
                throw new IllegalArgumentException("Invalid external recipe input");
            }
        }
    }

    public record Output(CraftResource resource, long amount, int probabilityPpm) {
        public Output {
            if (resource == null || amount <= 0 || probabilityPpm < 0 || probabilityPpm > 1_000_000) {
                throw new IllegalArgumentException("Invalid external recipe output");
            }
        }
    }
}
