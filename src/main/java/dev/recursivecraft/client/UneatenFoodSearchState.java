package dev.recursivecraft.client;

import dev.recursivecraft.network.SearchPayloads;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class UneatenFoodSearchState {
    private static final Set<ResourceLocation> EATEN = new HashSet<>();

    private UneatenFoodSearchState() {
    }

    public static void receive(SearchPayloads.EatenFoods payload) {
        if (payload.replace()) EATEN.clear();
        payload.items().stream().map(ResourceLocation::tryParse)
                .filter(id -> id != null).forEach(EATEN::add);
    }

    public static boolean matches(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.FOOD)
                && !EATEN.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
}
