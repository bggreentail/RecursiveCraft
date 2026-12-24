package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.phys.AABB;

/** Drives a real campfire and recovers its popped result into AE storage. */
final class CampfireExecutor {
    private CampfireExecutor() {
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, CraftResource outputResource,
            List<CraftResource> preferredResources, long requestedOperations) {
        if (!(holder.value() instanceof CampfireCookingRecipe recipe)
                || spec == null || spec.ingredients().size() != 1
                || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !(level.getBlockEntity(binding.position()) instanceof CampfireBlockEntity campfire)
                || !level.getBlockState(binding.position()).hasProperty(CampfireBlock.LIT)
                || !level.getBlockState(binding.position()).getValue(CampfireBlock.LIT)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        long freeSlots = campfire.getItems().stream().filter(ItemStack::isEmpty).count();
        if (freeSlots < 1) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");
        }
        RecipeSpec.IngredientSpec<CraftResource> ingredient = spec.ingredients().getFirst();
        Map<CraftResource, Long> stock = new LinkedHashMap<>(AeStorageAccess.snapshotResources(grid));
        CraftResource preferred = preferredResources.isEmpty() ? null : preferredResources.getFirst();
        CraftResource selected = ingredient.alternatives().stream()
                .filter(value -> value.kind() == CraftResource.Kind.ITEM)
                .filter(value -> preferred == null || preferred.equals(value))
                .filter(value -> stock.getOrDefault(value, 0L) >= ingredient.amount())
                .findFirst().orElse(null);
        ItemStack selectedStack = selected == null
                ? ItemStack.EMPTY : selected.itemStack(player.registryAccess());
        AEItemKey key = selectedStack.isEmpty() ? null : AEItemKey.of(selectedStack);
        if (key == null) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        long operations = Math.min(requestedOperations, freeSlots);
        operations = Math.min(operations,
                AeStorageAccess.extract(grid, key, operations, true, player));
        if (operations < 1) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        ItemStack output = outputResource.itemStack(player.registryAccess());
        if (output.isEmpty()) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        long baseline = countNearby(level, binding.position(), output);
        long extracted = AeStorageAccess.extract(grid, key, operations, false, player);
        if (extracted != operations) {
            if (extracted > 0) AeStorageAccess.insert(grid, key, extracted, false, player);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        }
        long placed = 0;
        for (; placed < operations; placed++) {
            if (!campfire.placeFood(player, selectedStack.copyWithCount(1), recipe.getCookingTime())) break;
        }
        if (placed < operations) {
            AeStorageAccess.insert(grid, key, operations - placed, false, player);
        }
        if (placed < 1) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");
        }
        return MachineExecutor.FeedResult.succeeded(
                safeMultiply(spec.outputCount(), placed), baseline, placed);
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        ItemStack output = wait.output().itemStack(player.registryAccess());
        if (level == null || !level.isLoaded(wait.position())
                || !(level.getBlockEntity(wait.position()) instanceof CampfireBlockEntity)
                || output.isEmpty()) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        List<ItemEntity> entities = matchingEntities(level, wait.position(), output);
        long total = entities.stream().mapToLong(entity -> entity.getItem().getCount()).sum();
        long requested = Math.min(Math.max(0, total - wait.baseline()), wait.expectedAmount());
        if (requested < 1) return MachineExecutor.CollectResult.waiting();
        AEItemKey key = AEItemKey.of(output);
        long accepted = key == null ? 0 : AeStorageAccess.insert(grid, key, requested, true, player);
        if (accepted < 1) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        requested = Math.min(requested, accepted);
        Map<ItemEntity, Integer> before = new LinkedHashMap<>();
        long remaining = requested;
        for (ItemEntity entity : entities) {
            if (remaining < 1) break;
            ItemStack stack = entity.getItem();
            before.put(entity, stack.getCount());
            int taken = (int) Math.min(remaining, stack.getCount());
            stack.shrink(taken);
            remaining -= taken;
            if (stack.isEmpty()) entity.discard();
            else entity.setItem(stack);
        }
        long removed = requested - remaining;
        long inserted = key == null ? 0 : AeStorageAccess.insert(grid, key, removed, false, player);
        if (inserted != removed) {
            if (inserted > 0) AeStorageAccess.extract(grid, key, inserted, false, player);
            for (var entry : before.entrySet()) {
                ItemEntity entity = entry.getKey();
                if (entity.isRemoved()) {
                    level.addFreshEntity(new ItemEntity(level,
                            wait.position().getX() + 0.5, wait.position().getY() + 1.0,
                            wait.position().getZ() + 0.5,
                            output.copyWithCount(entry.getValue())));
                } else {
                    entity.setItem(output.copyWithCount(entry.getValue()));
                }
            }
            return MachineExecutor.CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        return MachineExecutor.CollectResult.collected(
                removed, removed >= wait.expectedAmount());
    }

    private static long countNearby(ServerLevel level, net.minecraft.core.BlockPos position, ItemStack output) {
        return matchingEntities(level, position, output).stream()
                .mapToLong(entity -> entity.getItem().getCount()).sum();
    }

    private static List<ItemEntity> matchingEntities(
            ServerLevel level, net.minecraft.core.BlockPos position, ItemStack output) {
        AABB area = new AABB(position).inflate(2.0, 2.0, 2.0);
        return new ArrayList<>(level.getEntitiesOfClass(ItemEntity.class, area,
                entity -> ItemStack.isSameItemSameComponents(entity.getItem(), output)));
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }
}
