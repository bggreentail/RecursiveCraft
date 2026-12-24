package dev.recursivecraft.runtime;

import static dev.recursivecraft.runtime.MachineInputResources.*;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Executes Mekanism recipes with mixed item/fluid/chemical inputs and outputs. */
final class MekanismMachineExecutor {
    private MekanismMachineExecutor() {
    }

    static boolean isRecipe(net.minecraft.world.item.crafting.RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof mekanism.api.recipes.MekanismRecipe<?>;
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player,
            IGrid grid,
            MachineBinding binding,
            RecipeSpec<CraftResource> spec,
            CraftResource output,
            List<CraftResource> preferredIngredients,
            long requestedOperations) {
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())
                || !MekanismMachineAccess.supports(level, binding.position())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        if (spec == null) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");

        MekanismMachineAccess.prepareOutput(level, binding.position(), output);
        long baseline = MekanismMachineAccess.countExtractable(level, binding.position(), output);
        if (baseline > 0) {
            var cleanup = MachineExecutor.reclaimAll(player, grid, binding);
            if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable(cleanup.message());
            baseline = MekanismMachineAccess.countExtractable(level, binding.position(), output);
            if (baseline > 0) return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        for (RecipeSpec.OutputSpec<CraftResource> byproduct : spec.byproducts()) {
            if (MekanismMachineAccess.countExtractable(
                    level, binding.position(), byproduct.resource()) > 0) {
                var cleanup = MachineExecutor.reclaimAll(player, grid, binding);
                if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable(cleanup.message());
                if (MekanismMachineAccess.countExtractable(level, binding.position(), byproduct.resource()) > 0)
                    return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
            }
        }
        // Query only the current recipe's candidates; a whole-network snapshot
        // for every idle Mekanism lane exceeds the shared scheduler budget.
        Map<CraftResource, Long> stock = new LinkedHashMap<>();
        spec.ingredients().forEach(input -> input.alternatives().forEach(resource ->
                stock.computeIfAbsent(resource, key -> available(grid, key, Long.MAX_VALUE, player))));
        Map<CraftResource, Long> onMachine = new LinkedHashMap<>(
                MekanismMachineAccess.snapshotResources(level, binding.position()));
        for (ItemStack visible : MachineAccess.snapshotInputs(level, binding.position())) {
            if (!visible.isEmpty()) onMachine.merge(CraftResource.item(visible),
                    (long) visible.getCount(), Long::sum);
        }
        Map<CraftResource, Long> adopted = new LinkedHashMap<>();
        boolean reusedInput = false;
        List<ChosenInput> inputs = new ArrayList<>();
        for (int index = 0; index < spec.ingredients().size(); index++) {
            RecipeSpec.IngredientSpec<CraftResource> ingredient = spec.ingredients().get(index);
            CraftResource preferred = index < preferredIngredients.size() ? preferredIngredients.get(index) : null;
            CraftResource selected = ingredient.alternatives().stream()
                    .filter(value -> preferred == null || preferred.equals(value))
                    .filter(value -> stock.getOrDefault(value, 0L) >= Math.max(0,
                            ingredient.amount() - onMachine.getOrDefault(value, 0L)))
                    .sorted((left, right) -> Long.compare(
                            onMachine.getOrDefault(right, 0L), onMachine.getOrDefault(left, 0L)))
                    .findFirst().orElse(null);
            if (selected == null) return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            if (selected.equals(output)) {
                return MachineExecutor.FeedResult.fatal("order.recursivecraft.shared_input_output");
            }
            long reused = Math.min(ingredient.amount(), onMachine.getOrDefault(selected, 0L));
            long missing = ingredient.amount() - reused;
            if (reused > 0) { reusedInput = true; adopted.merge(selected, reused, Long::sum); }
            onMachine.put(selected, onMachine.getOrDefault(selected, 0L) - reused);
            if (missing > 0) inputs.add(new ChosenInput(selected, missing));
            stock.put(selected, stock.getOrDefault(selected, 0L) - missing);
        }
        if (requestedOperations < 1) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        if (inputs.isEmpty()) return reusedInput
                ? MachineSupplyBatch.acquire(player, grid, binding, spec.id(), List.of(), adopted, spec.outputCount(), baseline, 1)
                : MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");

        Map<CraftResource, Long> perOperation = new LinkedHashMap<>();
        for (ChosenInput input : inputs) {
            perOperation.merge(input.resource(), input.amount(), Long::sum);
        }
        long operations = reusedInput ? 1 : Math.min(MachineSupplyBatch.MAX_OPERATIONS, requestedOperations);
        // All compatible input slots contribute capacity. Resource-specific native
        // insertion below still bounds each ingredient and the shared chemical tank.
        for (var input : perOperation.entrySet()) {
            long amount = safeMultiply(input.getValue(), operations);
            long available = available(grid, input.getKey(), amount, player);
            if (available < input.getValue()) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            operations = Math.min(operations, available / input.getValue());
            long capacity = MekanismMachineAccess.insertCapacity(
                    level, binding.position(), input.getKey(),
                    safeMultiply(input.getValue(), operations));
            if (capacity < input.getValue()) {
                if (reusedInput) return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");
                var cleanup = MachineExecutor.reclaimAll(player, grid, binding);
                if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable(cleanup.message());
                capacity = MekanismMachineAccess.insertCapacity(level, binding.position(), input.getKey(),
                        safeMultiply(input.getValue(), operations));
                if (capacity < input.getValue())
                    return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");
            }
            operations = Math.min(operations, capacity / input.getValue());
        }
        if (operations < 1) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        long batchOperations = operations;
        List<ChosenInput> batchedInputs = perOperation.entrySet().stream()
                .map(entry -> new ChosenInput(
                        entry.getKey(), safeMultiply(entry.getValue(), batchOperations)))
                .toList();

        for (ChosenInput input : batchedInputs) {
            if (available(grid, input.resource(), input.amount(), player) != input.amount()) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            long containers = containerCount(grid, input.resource(), input.amount(), player);
            if (containers > 0) {
                AEItemKey emptyBucket = AEItemKey.of(Items.BUCKET.getDefaultInstance());
                if (AeStorageAccess.insert(grid, emptyBucket, containers, true, player) != containers) {
                    return MachineExecutor.FeedResult.retryable("order.recursivecraft.network_full");
                }
            }
            if (MekanismMachineAccess.insertCapacity(
                    level, binding.position(), input.resource(), input.amount()) != input.amount()) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");
            }
        }

        var transfers = batchedInputs.stream().map(input -> new MachineSupplyBatch.Transfer(
                input.resource(), "mek", -1, -1, input.amount())).toList();
        return MachineSupplyBatch.acquire(player, grid, binding, spec.id(), transfers, adopted,
                safeMultiply(spec.outputCount(), operations), baseline, operations);
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts) {
        return collect(player, grid, wait, byproducts, Long.MAX_VALUE);
    }

    static MachineExecutor.CollectResult collect(ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts, long returnLimit) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(wait.position()).getBlock())
                        .equals(wait.blockId())
                || !MekanismMachineAccess.supports(level, wait.position())) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        // Also repair already-owned waits after a restart or a manual mode change.
        // The scheduler has checked binding ownership before calling collection.
        MekanismMachineAccess.prepareOutput(level, wait.position(), wait.output());
        for (RecipeSpec.OutputSpec<CraftResource> byproduct : byproducts) {
            MachineExecutor.CollectResult drained = collectAvailable(
                    player, grid, level, wait, byproduct.resource());
            if (!drained.success()) return drained;
        }
        long current = MekanismMachineAccess.countCollectable(level, wait.position(), wait.output());
        long available = Math.max(0, current - wait.baseline());
        long requested = Math.min(available, wait.expectedAmount());
        if (wait.output().kind() == CraftResource.Kind.ITEM) requested = Math.min(requested, Math.max(1, returnLimit));
        if (requested <= 0) return MachineExecutor.CollectResult.waiting();
        AEKey key = AeStorageAccess.key(wait.output(), player.registryAccess());
        long accepted = AeStorageAccess.insert(grid, key, requested, true, player);
        if (accepted <= 0) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        requested = Math.min(requested, accepted);
        long extracted = MekanismMachineAccess.extractBatch(level, wait.position(), wait.output(), requested);
        if (extracted <= 0) return MachineExecutor.CollectResult.waiting();
        long inserted = AeStorageAccess.insert(grid, key, extracted, false, player);
        if (inserted != extracted) {
            if (inserted > 0) AeStorageAccess.extract(grid, key, inserted, false, player);
            MekanismMachineAccess.insert(level, wait.position(), wait.output(), extracted, false);
            return MachineExecutor.CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        return MachineExecutor.CollectResult.collected(
                extracted, extracted >= wait.expectedAmount());
    }

    static MachineExecutor.CollectResult collectAvailable(
            ServerPlayer player, IGrid grid, ServerLevel level,
            CraftOrder.MachineWait wait, CraftResource resource) {
        long available = MekanismMachineAccess.countExtractable(level, wait.position(), resource);
        if (available <= 0) return MachineExecutor.CollectResult.waiting();
        AEKey key = AeStorageAccess.key(resource, player.registryAccess());
        long accepted = AeStorageAccess.insert(grid, key, available, true, player);
        if (accepted <= 0) return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        long extracted = MekanismMachineAccess.extract(
                level, wait.position(), resource, Math.min(available, accepted), false);
        if (extracted <= 0) return MachineExecutor.CollectResult.waiting();
        long inserted = AeStorageAccess.insert(grid, key, extracted, false, player);
        if (inserted != extracted) {
            if (inserted > 0) AeStorageAccess.extract(grid, key, inserted, false, player);
            MekanismMachineAccess.insert(level, wait.position(), resource, extracted, false);
            return MachineExecutor.CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        return MachineExecutor.CollectResult.collected(inserted, false);
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        if (left > Long.MAX_VALUE / right) return Long.MAX_VALUE;
        return left * right;
    }

    private record ChosenInput(CraftResource resource, long amount) {
    }

}
