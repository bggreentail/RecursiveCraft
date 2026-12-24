package dev.recursivecraft.runtime;

import static dev.recursivecraft.runtime.MachineInputResources.*;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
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

/** Executes JEI packet recipes through standard NeoForge item/fluid capabilities. */
final class CapabilityMachineExecutor {
    private CapabilityMachineExecutor() {
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding,
            RecipeSpec<CraftResource> spec, CraftResource output,
            List<CraftResource> preferredIngredients, long requestedOperations) {
        return feedBatch(player, grid, binding, spec, output, preferredIngredients, requestedOperations, true);
    }

    private static MachineExecutor.FeedResult feedBatch(ServerPlayer player, IGrid grid,
            MachineBinding binding, RecipeSpec<CraftResource> spec, CraftResource output,
            List<CraftResource> preferredIngredients, long requestedOperations, boolean allowCleanup) {
        ServerLevel level = player.server.getLevel(binding.dimension());
        if(level!=null&&!MachineIdentity.primary(level,binding.position()).equals(binding.position()))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.alias_receipt_review");
        if (level == null || !level.isLoaded(binding.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())
                || !CapabilityMachineAccess.supports(level, binding.position())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        if (spec == null || requestedOperations < 1
                || output.kind() == CraftResource.Kind.CHEMICAL
                || spec.ingredients().stream().flatMap(value -> value.alternatives().stream())
                        .anyMatch(value -> value.kind() == CraftResource.Kind.CHEMICAL)) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }

        if (net.neoforged.fml.ModList.get().isLoaded("enderio")) {
            var cleanup = EnderIoMachineAccess.collectOutputs(player, grid, level, binding.position(), null);
            if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable("order.recursivecraft.network_full");
        }
        long baseline = CapabilityMachineAccess.countExtractable(level, binding.position(), output);
        boolean dirty = baseline > 0 || spec.byproducts().stream().anyMatch(value ->
                CapabilityMachineAccess.countExtractable(
                        level, binding.position(), value.resource()) > 0);
        if (dirty) {
            MachineExecutor.ReclaimResult cleanup = reclaimAll(player, grid, level, binding.position());
            if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable(cleanup.message());
            baseline = CapabilityMachineAccess.countExtractable(level, binding.position(), output);
            if (baseline > 0) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
            }
        }
        // A previous recipe may have left an unrelated item in the only output
        // slot. It must be removed before this batch is fed, even though it is
        // neither this recipe's target nor one of its declared byproducts.
        if (!MachineAccess.reclaimUnexpectedOutputItems(
                player, grid, level, binding.position(), output).complete()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.network_full");
        }

        // Only look up the keys this recipe can consume. Copying the entire ME
        // inventory for every machine dispatch scales with the whole modpack.
        Map<CraftResource, Long> required = new LinkedHashMap<>();
        spec.ingredients().forEach(input -> input.alternatives().forEach(resource ->
                required.merge(resource, input.amount(), CapabilityMachineExecutor::safeAdd)));
        Map<CraftResource, Long> stock = new LinkedHashMap<>();
        required.forEach((resource, amount) ->
                stock.put(resource, available(grid, resource, amount, player)));
        Map<CraftResource, Long> onMachine = new LinkedHashMap<>(
                MachineMaterialAccess.inputs(level, binding.position()));
        boolean unrelated = onMachine.entrySet().stream().anyMatch(entry -> entry.getValue() > 0
                && spec.ingredients().stream().noneMatch(ingredient -> ingredient.alternatives().contains(entry.getKey())));
        if (unrelated) {
            if (!allowCleanup) return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            var cleanup = MachineMaterialAccess.reclaim(player, grid, level, binding.position());
            if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable(cleanup.message());
            return feedBatch(player, grid, binding, spec, output, preferredIngredients, requestedOperations, false);
        }
        Map<CraftResource, Long> adopted = new LinkedHashMap<>();
        boolean reusedInput = false;
        List<ChosenInput> chosen = new ArrayList<>();
        long networkOperations = requestedOperations;
        for (int index = 0; index < spec.ingredients().size(); index++) {
            RecipeSpec.IngredientSpec<CraftResource> ingredient = spec.ingredients().get(index);
            CraftResource preferred = index < preferredIngredients.size()
                    ? preferredIngredients.get(index) : null;
            CraftResource selected = ingredient.alternatives().stream()
                    .filter(value -> value.kind() != CraftResource.Kind.CHEMICAL)
                    .filter(value -> preferred == null || preferred.equals(value))
                    .filter(value -> stock.getOrDefault(value, 0L) >= Math.max(0,
                            ingredient.amount() - onMachine.getOrDefault(value, 0L)))
                    .sorted((left, right) -> Long.compare(
                            onMachine.getOrDefault(right, 0L), onMachine.getOrDefault(left, 0L)))
                    .findFirst().orElse(null);
            if (selected == null) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            if (selected.equals(output)) {
                return MachineExecutor.FeedResult.fatal("order.recursivecraft.shared_input_output");
            }
            if (selected.kind() == CraftResource.Kind.LIGHTNING) {
                // NativeLightningPayments redirects completion to the owning
                // order's reservation. Check the budget; lightning has no slot input.
                if (!binding.blockId().getNamespace().equals("ae2lt")
                        || !(level.getBlockEntity(binding.position()) instanceof appeng.blockentity.grid.AENetworkedBlockEntity machine)
                        || machine.getMainNode().getGrid() != grid)
                    return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
                networkOperations = Math.min(networkOperations, stock.getOrDefault(selected, 0L) / ingredient.amount());
                stock.put(selected, stock.getOrDefault(selected, 0L) - ingredient.amount());
                continue;
            }
            long reused = Math.min(ingredient.amount(), onMachine.getOrDefault(selected, 0L));
            long missing = ingredient.amount() - reused;
            if (reused > 0) { reusedInput = true; adopted.merge(selected, reused, Long::sum); }
            onMachine.put(selected, onMachine.getOrDefault(selected, 0L) - reused);
            if (missing > 0) chosen.add(new ChosenInput(selected, missing));
            stock.put(selected, stock.getOrDefault(selected, 0L) - missing);
        }
        if (chosen.isEmpty()) {
            return reusedInput ? MachineSupplyBatch.acquire(player, grid, binding, spec.id(), List.of(), adopted, spec.outputCount(), baseline, 1)
                    : MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }

        Map<CraftResource, Long> perOperation = new LinkedHashMap<>();
        chosen.forEach(value -> perOperation.merge(value.resource(), value.amount(), Long::sum));
        long operations = reusedInput ? 1 : Math.min(MachineSupplyBatch.MAX_OPERATIONS, networkOperations);
        if (net.neoforged.fml.ModList.get().isLoaded("enderio"))
            operations=Math.min(operations,MachineReplenishment.outputRoom(player,binding,spec,0));
        if(operations<1)return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        for (var input : perOperation.entrySet()) {
            if (input.getKey().kind() == CraftResource.Kind.ITEM
                    && !MachineBatchPolicy.capacitySized(binding.blockId())) {
                Item item = BuiltInRegistries.ITEM.get(input.getKey().id());
                if (item != null) operations = Math.min(operations,
                        Math.max(1, item.getDefaultInstance().getMaxStackSize() / input.getValue()));
            }
        }
        for (var input : perOperation.entrySet()) {
            long requested = safeMultiply(input.getValue(), operations);
            long available = available(grid, input.getKey(), requested, player);
            if (available < input.getValue()) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            operations = Math.min(operations, available / input.getValue());
        }
        CapabilityInputBatch inputBatch = new CapabilityInputBatch(level, binding.position(), perOperation, operations);
        if (inputBatch.operations() < 1 && allowCleanup) {
            var cleanup = MachineMaterialAccess.reclaim(player, grid, level, binding.position());
            if (!cleanup.complete()) return MachineExecutor.FeedResult.retryable(cleanup.message());
            // Cleanup changes both machine and AE stock. Never reuse the old missing-input plan.
            return feedBatch(player, grid, binding, spec, output, preferredIngredients, requestedOperations, false);
        }
        if (inputBatch.operations() < 1) {
            return MachineExecutor.FeedResult.retryable(inputBatch.blocked() == CraftResource.Kind.FLUID
                    ? "order.recursivecraft.machine_fluid_input_full" : "order.recursivecraft.machine_item_input_full");
        }
        operations = inputBatch.operations();
        if (!inputBatch.valid()) return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");

        long batchOperations = operations;
        List<ChosenInput> batched = perOperation.entrySet().stream()
                .map(entry -> new ChosenInput(entry.getKey(),
                        safeMultiply(entry.getValue(), batchOperations)))
                .toList();
        for (ChosenInput input : batched) {
            if (available(grid, input.resource(), input.amount(), player) != input.amount()) {
                return MachineExecutor.FeedResult.retryable(
                        "order.recursivecraft.inputs_changed");
            }
            long containers = containerCount(grid, input.resource(), input.amount(), player);
            if (containers > 0) {
                AEItemKey emptyBucket = AEItemKey.of(Items.BUCKET.getDefaultInstance());
                if (AeStorageAccess.insert(grid, emptyBucket, containers, true, player) != containers) {
                    return MachineExecutor.FeedResult.retryable("order.recursivecraft.network_full");
                }
            }
        }

        return MachineSupplyBatch.acquire(player, grid, binding, spec.id(), inputBatch.transfers(), adopted,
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
                || !CapabilityMachineAccess.supports(level, wait.position())) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        if (net.neoforged.fml.ModList.get().isLoaded("enderio")) {
            var recovery = EnderIoMachineAccess.collectOutputs(player, grid, level, wait.position(), wait.output());
            if (!recovery.complete()) return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        for (RecipeSpec.OutputSpec<CraftResource> byproduct : byproducts) {
            if (byproduct.resource().equals(wait.output())) continue;
            long available = CapabilityMachineAccess.countExtractable(
                    level, wait.position(), byproduct.resource());
            if (available > 0) {
                MachineExecutor.CollectResult collected = collectAvailable(
                        player, grid, level, wait.position(), byproduct.resource(), available);
                if (!collected.success()) return collected;
            }
        }
        // Also repair already-reserved lanes. Without this check, a machine
        // whose old output blocks the current recipe waits forever and never
        // reaches feedBatch again.
        if (!MachineAccess.reclaimUnexpectedOutputItems(
                player, grid, level, wait.position(), wait.output()).complete()) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        boolean probabilistic=net.neoforged.fml.ModList.get().isLoaded("enderio")&&EnderIoMachineAccess.probabilisticMachine(level,wait.position());
        boolean ended=probabilistic&&EnderIoMachineAccess.batchEnded(level,wait.position());
        long current = CapabilityMachineAccess.countCollectable(
                level, wait.position(), wait.output());
        long available = Math.max(0, current - wait.baseline());
        long requested = probabilistic?available:Math.min(available, wait.expectedAmount());
        if (wait.output().kind() == CraftResource.Kind.ITEM) requested = Math.min(requested, Math.max(1, returnLimit));
        if (requested <= 0) {
            if(ended)return wait.expectedAmount()==0?MachineExecutor.CollectResult.collected(0,true)
                    :MachineExecutor.CollectResult.failed("order.recursivecraft.probabilistic_shortfall");
            return MachineExecutor.CollectResult.waiting();
        }
        MachineExecutor.CollectResult result = collectAvailable(
                player, grid, level, wait.position(), wait.output(), requested);
        return !result.success() ? result : MachineExecutor.CollectResult.collected(
                result.collected(), result.collected() >= wait.expectedAmount()&&(!probabilistic||ended));
    }

    private static MachineExecutor.CollectResult collectAvailable(
            ServerPlayer player, IGrid grid, ServerLevel level, net.minecraft.core.BlockPos position,
            CraftResource resource, long amount) {
        AEKey key = AeStorageAccess.key(resource, player.registryAccess());
        if (key == null) return MachineExecutor.CollectResult.failed(
                "order.recursivecraft.recipe_unavailable");
        long accepted = AeStorageAccess.insert(grid, key, amount, true, player);
        if (accepted <= 0) return MachineExecutor.CollectResult.failed(
                "order.recursivecraft.network_full");
        long extracted = CapabilityMachineAccess.extractBatch(
                level, position, resource, Math.min(amount, accepted));
        if (extracted <= 0) return MachineExecutor.CollectResult.waiting();
        long inserted = AeStorageAccess.insert(grid, key, extracted, false, player);
        if (inserted != extracted) {
            if (inserted > 0) AeStorageAccess.extract(grid, key, inserted, false, player);
            CapabilityMachineAccess.insert(level, position, resource, extracted, false);
            return MachineExecutor.CollectResult.failed(
                    "order.recursivecraft.transaction_rolled_back");
        }
        return MachineExecutor.CollectResult.collected(inserted, false);
    }

    private static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, net.minecraft.core.BlockPos position) {
        return MachineMaterialAccess.reclaim(player, grid, level, position);
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private static long safeAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private record ChosenInput(CraftResource resource, long amount) {
    }

}
