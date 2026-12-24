package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/** Shared quantity rules for the brewing stand's one-to-three bottle batch. */
final class BrewingBatchPolicy {
    static final long MAX_BOTTLES = 3;
    static final long BREWS_PER_POWDER = 20;
    static final CraftResource FUEL = CraftResource.parse("minecraft:blaze_powder");

    private BrewingBatchPolicy() {
    }

    static long optimizeRequestedCount(CraftResource target, long requested) {
        if (!isPotion(target) || requested <= 0) return requested;
        long remainder = requested % MAX_BOTTLES;
        if (remainder == 0) return requested;
        long optimized = requested > Long.MAX_VALUE - (MAX_BOTTLES - remainder)
                ? Long.MAX_VALUE : requested + MAX_BOTTLES - remainder;
        return optimized > 1_000_000L ? requested : optimized;
    }

    static ExternalRecipeSnapshot normalize(ExternalRecipeSnapshot recipe) {
        if (!recipe.family().equals("brewing") || !isPotion(recipe.output()) || recipe.ingredients().stream()
                .noneMatch(input -> input.alternatives().stream().anyMatch(BrewingBatchPolicy::isPotion))) {
            return recipe;
        }
        LinkedHashSet<CraftResource> bottleAlternatives = new LinkedHashSet<>();
        long bottleUses = 1;
        for (ExternalRecipeSnapshot.Ingredient input : recipe.ingredients()) {
            if (!isBottleInput(input)) continue;
            input.alternatives().stream().filter(BrewingBatchPolicy::isPotion)
                    .forEach(bottleAlternatives::add);
            bottleUses = Math.max(bottleUses, input.usesPerUnit());
        }
        List<ExternalRecipeSnapshot.Ingredient> inputs = new ArrayList<>();
        boolean bottlesAdded = false;
        for (ExternalRecipeSnapshot.Ingredient input : recipe.ingredients()) {
            if (isBottleInput(input)) {
                if (!bottlesAdded) {
                    inputs.add(new ExternalRecipeSnapshot.Ingredient(
                            List.copyOf(bottleAlternatives), MAX_BOTTLES, bottleUses));
                    bottlesAdded = true;
                }
            } else {
                inputs.add(input);
            }
        }
        if(inputs.stream().noneMatch(input->input.amount()==1&&input.usesPerUnit()==BREWS_PER_POWDER
                &&input.alternatives().equals(List.of(FUEL))))
            inputs.add(new ExternalRecipeSnapshot.Ingredient(List.of(FUEL),1,BREWS_PER_POWDER));
        return new ExternalRecipeSnapshot(recipe.id(), recipe.family(), recipe.output(),
                MAX_BOTTLES, inputs, recipe.byproducts());
    }

    private static boolean isBottleInput(ExternalRecipeSnapshot.Ingredient input) {
        return input.alternatives().stream().anyMatch(BrewingBatchPolicy::isPotion);
    }

    static boolean isPotion(CraftResource resource) {
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return false;
        if (!resource.variant().isEmpty() && net.minecraft.resources.ResourceLocation.tryParse(resource.variant())!=null) return true;
        return resource.id().equals(ResourceLocation.withDefaultNamespace("potion"))
                || resource.id().equals(ResourceLocation.withDefaultNamespace("splash_potion"))
                || resource.id().equals(ResourceLocation.withDefaultNamespace("lingering_potion"));
    }
}
