package dev.recursivecraft.runtime;

import java.util.List;
import net.minecraft.resources.ResourceLocation;

public record OrderStep(
        ResourceLocation recipeId,
        String family,
        CraftResource output,
        long operations,
        long outputPerCraft,
        List<CraftResource> preferredIngredients) {
    public OrderStep {
        if ("enderio:enchanter".equals(family)) family = "enderio:enchanting";
        preferredIngredients = List.copyOf(preferredIngredients);
    }
}
