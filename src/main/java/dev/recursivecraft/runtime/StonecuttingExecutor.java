package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;

/** Stateless native stonecutting execution, available by default like terminal crafting. */
final class StonecuttingExecutor {
    private StonecuttingExecutor() {
    }

    static CraftingExecutor.Attempt craftOne(
            ServerPlayer player, IGrid grid, RecipeHolder<?> holder,
            List<CraftResource> preferredIngredients) {
        if (!(holder.value() instanceof StonecutterRecipe recipe)
                || recipe.getIngredients().isEmpty()) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.recipe_unavailable");
        }
        CraftResource preferred = preferredIngredients.isEmpty() ? null : preferredIngredients.getFirst();
        AEItemKey inputKey = AeStorageAccess.matching(grid, recipe.getIngredients().getFirst()).stream()
                .filter(candidate -> preferred == null
                        || preferred.kind() == CraftResource.Kind.ITEM
                        && BuiltInRegistries.ITEM.getKey(candidate.key().getItem()).equals(preferred.id()))
                .filter(candidate -> candidate.amount() > 0)
                .map(AeStorageAccess.AvailableItem::key)
                .findFirst().orElse(null);
        if (inputKey == null) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.waiting_inputs");
        }
        SingleRecipeInput input = new SingleRecipeInput(inputKey.toStack());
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
        if (AeStorageAccess.extract(grid, inputKey, 1, true, player) != 1) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.waiting_inputs");
        }
        if (AeStorageAccess.insert(grid, outputKey, output.getCount(), true, player)
                != output.getCount()) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.network_full");
        }
        if (AeStorageAccess.extract(grid, inputKey, 1, false, player) != 1) {
            return CraftingExecutor.Attempt.failed("order.recursivecraft.inputs_changed");
        }
        long inserted = AeStorageAccess.insert(grid, outputKey, output.getCount(), false, player);
        if (inserted != output.getCount()) {
            if (inserted > 0) AeStorageAccess.extract(grid, outputKey, inserted, false, player);
            AeStorageAccess.insert(grid, inputKey, 1, false, player);
            return CraftingExecutor.Attempt.failed("order.recursivecraft.transaction_rolled_back");
        }
        return CraftingExecutor.Attempt.succeeded(output);
    }
}
