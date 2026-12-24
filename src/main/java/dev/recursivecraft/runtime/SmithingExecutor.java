package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

/** Executes a native smithing recipe transactionally while preserving item components. */
final class SmithingExecutor {
    private SmithingExecutor() {
    }

    static CraftingExecutor.Attempt craftOne(
            ServerPlayer player, IGrid grid, RecipeHolder<?> holder,
            List<CraftResource> preferredIngredients) {
        if (!(holder.value() instanceof SmithingRecipe recipe)) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.recipe_unavailable");
        }
        List<Ingredient> ingredients = dev.recursivecraft.minecraft.SmithingIngredients.read(recipe, player.registryAccess());
        if (ingredients.size() < 3) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.recipe_unavailable");
        }
        List<AEItemKey> selected = new ArrayList<>(3);
        Map<AEItemKey, Long> allocated = new LinkedHashMap<>();
        for (int index = 0; index < 3; index++) {
            Ingredient ingredient = ingredients.get(index);
            CraftResource preferred = index < preferredIngredients.size()
                    ? preferredIngredients.get(index) : null;
            AEItemKey key = AeStorageAccess.matching(grid, ingredient).stream()
                    .filter(candidate -> preferred == null
                            || preferred.kind() == CraftResource.Kind.ITEM
                            && BuiltInRegistries.ITEM.getKey(candidate.key().getItem()).equals(preferred.id()))
                    .filter(candidate -> candidate.amount() > allocated.getOrDefault(candidate.key(), 0L))
                    .map(AeStorageAccess.AvailableItem::key)
                    .findFirst().orElse(null);
            if (key == null) {
                return CraftingExecutor.Attempt.failed("order.recursivecraft.waiting_inputs");
            }
            selected.add(key);
            allocated.merge(key, 1L, Long::sum);
        }

        SmithingRecipeInput input = new SmithingRecipeInput(
                selected.get(0).toStack(), selected.get(1).toStack(), selected.get(2).toStack());
        ItemStack output;
        try {
            if (!recipe.matches(input, player.serverLevel())) {
                return CraftingExecutor.Attempt.failed("order.recursivecraft.recipe_failed");
            }
            output = recipe.assemble(input, player.registryAccess());
        } catch (RuntimeException exception) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.recipe_failed");
        }
        AEItemKey outputKey = AEItemKey.of(output);
        if (outputKey == null || output.isEmpty()) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.recipe_failed");
        }
        for (var entry : allocated.entrySet()) {
            if (AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), true, player)
                    != entry.getValue()) {
                return CraftingExecutor.Attempt.failed("order.recursivecraft.waiting_inputs");
            }
        }
        if (AeStorageAccess.insert(grid, outputKey, output.getCount(), true, player)
                != output.getCount()) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.network_full");
        }

        Map<AEItemKey, Long> extracted = new LinkedHashMap<>();
        for (var entry : allocated.entrySet()) {
            long taken = AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), false, player);
            if (taken != entry.getValue()) {
                if (taken > 0) extracted.put(entry.getKey(), taken);
                extracted.forEach((key, amount) -> AeStorageAccess.insert(
                        grid, key, amount, false, player));
                return CraftingExecutor.Attempt.failed("order.recursivecraft.inputs_changed");
            }
            extracted.put(entry.getKey(), taken);
        }
        long inserted = AeStorageAccess.insert(grid, outputKey, output.getCount(), false, player);
        if (inserted != output.getCount()) {
            if (inserted > 0) AeStorageAccess.extract(grid, outputKey, inserted, false, player);
            extracted.forEach((key, amount) -> AeStorageAccess.insert(
                    grid, key, amount, false, player));
            return CraftingExecutor.Attempt.failed("order.recursivecraft.transaction_rolled_back");
        }
        return CraftingExecutor.Attempt.succeeded(output);
    }
}
