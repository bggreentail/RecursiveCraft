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
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

final class MachineExecutor {
    private MachineExecutor() {
    }

    static FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec,
            CraftResource outputResource, List<CraftResource> preferredResources,
            long requestedOperations) {
        // GUI-only recipes must never fall through to physical inventory automation.
        if (dev.recursivecraft.minecraft.GuiOnlyRecipes.family(binding.blockId().toString())) {
            if (!dev.recursivecraft.minecraft.GuiOnlyRecipes.supports(holder))
                return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            return GuiOnlyRecipeExecutor.feed(player,grid,binding,holder,spec,preferredResources,requestedOperations);
        }
        if (binding.blockId().equals(net.minecraft.resources.ResourceLocation.parse("recursivecraft:manual_pattern_provider")))
            return ManualPatternExecutor.feed(player, grid, binding, spec, preferredResources, requestedOperations);
        var identityLevel = player.server.getLevel(binding.dimension());
        if(identityLevel!=null&&!NativeOperationJobs.FEED.get()&&NativeOperationJobs.reserved(identityLevel,binding.position()))return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        if (identityLevel != null && !MachineIdentity.primary(identityLevel, binding.position()).equals(binding.position()))
            return FeedResult.retryable("order.recursivecraft.alias_receipt_review");
        var context = new MachineCompatibilityBindings.FeedContext(player, grid, binding, holder,
                spec, outputResource, preferredResources, requestedOperations);
        FeedResult adapted = MachineCompatibilityBindings.FEED.dispatch(context);
        if (adapted != null) return adapted;
        requestedOperations = context.requestedOperations;
        if (spec == null || requestedOperations < 1) {
            return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        if (outputResource.kind() != CraftResource.Kind.ITEM
                || preferredResources.stream().anyMatch(value -> value.kind() != CraftResource.Kind.ITEM)) {
            return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null
                || !level.isLoaded(binding.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())
                || !MachineAccess.isAutomatable(level, binding.position())) {
            return FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        ItemStack outputStack = outputResource.itemStack(player.registryAccess());
        if (outputStack.isEmpty()) return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        long baseline = OrderSandbox.ignoreItemComponents() && ItemComponentMode.canIgnore(outputResource) && outputResource.variant().isEmpty()
                ? countOutputsByItem(level, binding.position(), outputStack)
                : MachineAccess.countExtractable(level, binding.position(), outputStack);
        boolean dirtyOutput = baseline > 0;
        for (RecipeSpec.OutputSpec<CraftResource> byproduct : spec.byproducts()) {
            if (byproduct.resource().kind() == CraftResource.Kind.ITEM) {
                ItemStack item = byproduct.resource().itemStack(player.registryAccess());
                if (!item.isEmpty() && MachineAccess.countExtractable(level, binding.position(), item) > 0) {
                    dirtyOutput = true;
                }
            }
        }
        if (dirtyOutput) {
            ReclaimResult cleanup = reclaimAll(player, grid, binding);
            if (!cleanup.complete()) return FeedResult.retryable(cleanup.message());
            baseline = OrderSandbox.ignoreItemComponents() && ItemComponentMode.canIgnore(outputResource) && outputResource.variant().isEmpty()
                    ? countOutputsByItem(level, binding.position(), outputStack)
                    : MachineAccess.countExtractable(level, binding.position(), outputStack);
            if (baseline > 0) {
                return FeedResult.retryable("order.recursivecraft.clear_machine_output");
            }
        }

        Map<AEItemKey, Long> inputs = new LinkedHashMap<>();
        // Query only ingredients of this recipe. A full ME snapshot for every free
        // machine consumes the shared per-tick scheduler budget in large networks.
        Map<CraftResource, Long> required = new LinkedHashMap<>();
        spec.ingredients().forEach(input -> input.alternatives().stream()
                .filter(resource -> resource.kind() == CraftResource.Kind.ITEM)
                .forEach(resource -> required.merge(resource, input.amount(), MachineExecutor::safeAdd)));
        Map<CraftResource, Long> stock = new LinkedHashMap<>();
        required.forEach((resource, amount) ->
                stock.put(resource, MachineInputResources.available(grid, resource, amount, player)));
        boolean ignoreComponents = OrderSandbox.ignoreItemComponents();
        if (ignoreComponents) AeStorageAccess.snapshotResources(grid).forEach((resource, amount) -> {
            if (resource.kind() == CraftResource.Kind.ITEM && amount > 0 && required.keySet().stream()
                    .anyMatch(expected -> ItemComponentMode.matches(expected, resource, true)))
                stock.put(resource, amount);
        });
        Map<CraftResource, Long> onMachine = new LinkedHashMap<>();
        for (ItemStack visible : MachineAccess.snapshotInputs(level, binding.position())) {
            if (!visible.isEmpty()) onMachine.merge(CraftResource.item(visible),
                    (long) visible.getCount(), Long::sum);
        }
        if (ignoreComponents) onMachine.keySet().forEach(resource -> stock.putIfAbsent(resource, 0L));
        Map<CraftResource, Long> adopted = new LinkedHashMap<>();
        boolean reusedInput = false;
        for (int index = 0; index < spec.ingredients().size(); index++) {
            RecipeSpec.IngredientSpec<CraftResource> ingredient = spec.ingredients().get(index);
            CraftResource preferred = index < preferredResources.size() ? preferredResources.get(index) : null;
            CraftResource selectedResource = stock.keySet().stream()
                    .filter(value -> value.kind() == CraftResource.Kind.ITEM)
                    .filter(value -> ingredient.alternatives().stream().anyMatch(expected ->
                            ItemComponentMode.matches(expected, value, ignoreComponents)))
                    .filter(value -> preferred == null || ItemComponentMode.matches(preferred, value, ignoreComponents))
                    .filter(value -> stock.getOrDefault(value, 0L) >= Math.max(0,
                            ingredient.amount() - onMachine.getOrDefault(value, 0L)))
                    .sorted((left, right) -> Long.compare(
                            onMachine.getOrDefault(right, 0L), onMachine.getOrDefault(left, 0L)))
                    .findFirst().orElse(null);
            if (selectedResource == null) {
                return FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            if (ItemComponentMode.matches(selectedResource, outputResource, ignoreComponents)) {
                return FeedResult.fatal("order.recursivecraft.shared_input_output");
            }
            ItemStack selectedStack = selectedResource.itemStack(player.registryAccess());
            AEItemKey selected = selectedStack.isEmpty() ? null : AEItemKey.of(selectedStack);
            if (selected == null) return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            long reused = Math.min(ingredient.amount(), onMachine.getOrDefault(selectedResource, 0L));
            long missing = ingredient.amount() - reused;
            if (reused > 0) { reusedInput = true; adopted.merge(selectedResource, reused, Long::sum); }
            onMachine.put(selectedResource, onMachine.getOrDefault(selectedResource, 0L) - reused);
            if (missing > 0) inputs.merge(selected, missing, Long::sum);
            stock.put(selectedResource, stock.getOrDefault(selectedResource, 0L) - missing);
        }
        if (inputs.isEmpty()) return reusedInput
                ? MachineSupplyBatch.acquire(player, grid, binding, spec.id(), List.of(), adopted, spec.outputCount(), baseline, 1)
                : FeedResult.fatal("order.recursivecraft.recipe_unavailable");

        long operations = reusedInput ? 1 : Math.min(MachineSupplyBatch.MAX_OPERATIONS, requestedOperations);
        if (inputs.size() > 1) {
            long balancedLimit = Long.MAX_VALUE;
            for (var entry : inputs.entrySet()) {
                long perOperation = entry.getValue();
                long oneSlot = Math.max(1, entry.getKey().toStack().getMaxStackSize());
                balancedLimit = Math.min(balancedLimit, Math.max(1, oneSlot / perOperation));
            }
            operations = Math.min(operations, balancedLimit);
        }
        for (var entry : inputs.entrySet()) {
            long perOperation = entry.getValue();
            long requested = safeMultiply(perOperation, operations);
            long available = AeStorageAccess.extract(grid, entry.getKey(), requested, true, player);
            if (available < perOperation) {
                return FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            operations = Math.min(operations, available / perOperation);
            long capacity = MachineAccess.insertCapacity(
                    level, binding.position(), entry.getKey().toStack(),
                    safeMultiply(perOperation, operations));
            if (capacity < perOperation) {
                if (reusedInput) return FeedResult.retryable("order.recursivecraft.machine_input_full");
                ReclaimResult cleanup = reclaimAll(player, grid, binding);
                if (!cleanup.complete()) return FeedResult.retryable(cleanup.message());
                capacity = MachineAccess.insertCapacity(
                        level, binding.position(), entry.getKey().toStack(),
                        safeMultiply(perOperation, operations));
                if (capacity < perOperation) {
                    return FeedResult.retryable("order.recursivecraft.machine_input_full");
                }
            }
            operations = Math.min(operations, capacity / perOperation);
        }
        if (operations < 1) return FeedResult.retryable("order.recursivecraft.waiting_inputs");

        Map<CraftResource, Long> perOperation = new LinkedHashMap<>();
        inputs.forEach((key, amount) -> perOperation.put(CraftResource.item(key.toStack()), amount));
        var plan = new CapabilityInputBatch(level, binding.position(), perOperation, operations);
        if (plan.operations() < 1 || !plan.valid()) return FeedResult.retryable("order.recursivecraft.machine_input_full");
        operations = plan.operations();
        return MachineSupplyBatch.acquire(player, grid, binding, spec.id(), plan.transfers(), adopted,
                safeMultiply(spec.outputCount(), operations), baseline, operations);

    }

    static CollectResult collect(ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        return collect(player, grid, wait, List.of());
    }

    static ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        if(ModList.get().isLoaded("productivebees")&&ProductiveBeeExecutor.owns(player,wait.dimension(),wait.position()))
            return ProductiveBeeExecutor.reclaim(player,grid,net.minecraft.core.GlobalPos.of(wait.dimension(),wait.position()));
        if (wait.supply() != null && !wait.supply().refund(player, grid))
            return new ReclaimResult(false, wait.supply().message(), 0);
        if (WorldInteractionExecutor.owns(player, net.minecraft.core.GlobalPos.of(wait.dimension(), wait.position())))
            return WorldInteractionExecutor.reclaim(player, grid, net.minecraft.core.GlobalPos.of(wait.dimension(), wait.position()));
        if (dev.recursivecraft.minecraft.GuiOnlyRecipes.family(wait.blockId().toString()))
            return new ReclaimResult(true, "", 0);
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position())) {
            return new ReclaimResult(false, "order.recursivecraft.machine_offline", 0);
        }
        if (ModList.get().isLoaded("occultism") && wait.blockId().toString().equals("occultism:spirit_fire"))
            return SpiritFireExecutor.reclaim(player, grid, net.minecraft.core.GlobalPos.of(wait.dimension(), wait.position()));
        ResourceLocation current = BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(wait.position()).getBlock());
        if (!wait.blockId().equals(current)) return new ReclaimResult(true, "", 0);
        return reclaimAll(player, grid, level, wait.position());
    }

    static ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, MachineBinding binding) {
        return reclaimAll(player, grid, binding, true);
    }

    static ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, MachineBinding binding, boolean force) {
        if(ModList.get().isLoaded("productivebees")&&ProductiveBeeExecutor.owns(player,binding.dimension(),binding.position()))
            return force?ProductiveBeeExecutor.reclaim(player,grid,net.minecraft.core.GlobalPos.of(binding.dimension(),binding.position()))
                    :new ReclaimResult(false,"order.recursivecraft.clear_machine_output",0);
        if (WorldInteractionExecutor.owns(player, net.minecraft.core.GlobalPos.of(binding.dimension(), binding.position())))
            return force ? WorldInteractionExecutor.reclaim(player, grid, net.minecraft.core.GlobalPos.of(binding.dimension(), binding.position()))
                    : new ReclaimResult(false, "order.recursivecraft.clear_machine_output", 0);
        if (dev.recursivecraft.minecraft.GuiOnlyRecipes.family(binding.blockId().toString()))
            return new ReclaimResult(true, "", 0);
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())) {
            return new ReclaimResult(false, "order.recursivecraft.machine_offline", 0);
        }
        return reclaimAll(player, grid, level, binding.position(), force);
    }

    private static ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        return reclaimAll(player, grid, level, position, true);
    }

    /**
     * @param force {@code true} for an explicit reclaim/abort. The cleanup that runs before a feed
     *              passes {@code false} so machines that are already mid-cycle are left alone.
     */
    private static ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position, boolean force) {
        if(NativeOperationJobs.reserved(level,position)){if(force)return MachineMaterialAccess.reclaim(player,grid,level,position);return new ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);}
        ReclaimResult adapted = MachineCompatibilityBindings.RECLAIM.dispatch(
                new MachineCompatibilityBindings.ReclaimContext(player, grid, level, position, force));
        if (adapted != null) return adapted;
        MachineAccess.ReclaimResult items = MachineAccess.reclaimItems(
                player, grid, level, position);
        long returned = items.returned();
        boolean complete = items.complete();
        if (OptionalPacketCraftingSupport.isCapabilityMachine(level, position)) {
            MachineAccess.ReclaimResult fluids = CapabilityMachineAccess.reclaimFluids(
                    player, grid, level, position);
            complete &= fluids.complete();
            returned = safeAdd(returned, fluids.returned());
        }
        if (ModList.get().isLoaded("mekanism")
                && MekanismMachineAccess.isMekanismMachine(level, position)) {
            MachineAccess.ReclaimResult mekanism = MekanismMachineAccess.reclaimAll(
                    player, grid, level, position, force);
            complete &= mekanism.complete();
            returned = safeAdd(returned, mekanism.returned());
        }
        return new ReclaimResult(complete,
                complete ? "" : "order.recursivecraft.network_full", returned);
    }

    static FeedResult cleanupBeforeFeed(
            ServerPlayer player, IGrid grid, MachineBinding binding) {
        ReclaimResult cleanup = reclaimAll(player, grid, binding, false);
        if (cleanup.complete()) return null;
        return FeedResult.retryable(cleanup.message());
    }

    static CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts) {
        return collect(player, grid, wait, byproducts, Long.MAX_VALUE);
    }

    /**
     * @param returnLimit 本次最多从这台机器回传多少**物品**（工作机器每刻回传上限，已按逻辑矩阵放大）；
     *                    通用及专用物品输出共用该预算；单次接口限流时在预算内继续回传。
     */
    static CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts, long returnLimit) {
        if (wait.blockId().equals(net.minecraft.resources.ResourceLocation.parse("recursivecraft:manual_pattern_provider")))
            return ManualPatternExecutor.collect(player, grid, wait, returnLimit);
        if (wait.output().kind() != CraftResource.Kind.ITEM) return collectOnce(player, grid, wait, byproducts, returnLimit);
        long total = 0, limit = Math.max(1, returnLimit);
        CraftOrder.MachineWait pending = wait;
        for (int pass = 0; pass < 4096; pass++) {
            CollectResult result = collectOnce(player, grid, pending, byproducts, limit - total);
            if (!result.success()) return total == 0 ? result : CollectResult.collected(total, false);
            total += result.collected();
            if (result.complete()) return CollectResult.collected(total, true);
            if (result.collected() == 0 || total >= limit || total >= wait.expectedAmount()) break;
            pending = new CraftOrder.MachineWait(wait.dimension(), wait.position(), wait.blockId(), wait.output(),
                    wait.expectedAmount() - total, wait.baseline(), wait.operations(), wait.stepIndex());
        }
        return CollectResult.collected(total, false);
    }

    private static CollectResult collectOnce(ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts, long returnLimit) {
        CollectResult adapted = MachineCompatibilityBindings.COLLECT.dispatch(
                new MachineCompatibilityBindings.CollectContext(player, grid, wait, byproducts,
                        returnLimit, player.server.getLevel(wait.dimension())));
        if (adapted != null) return adapted;
        ServerLevel level = player.server.getLevel(wait.dimension());
        ItemStack output = wait.output().itemStack(player.registryAccess());
        if (level == null
                || !level.isLoaded(wait.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(wait.position()).getBlock()).equals(wait.blockId())
                || !MachineAccess.isAutomatable(level, wait.position())
                || output.isEmpty()) {
            return CollectResult.failed("order.recursivecraft.machine_offline");
        }
        if (OrderSandbox.ignoreItemComponents() && ItemComponentMode.canIgnore(wait.output()) && wait.output().variant().isEmpty()) {
            for (ItemStack actual : MachineAccess.snapshotSlots(level, wait.position())) {
                if (actual.isEmpty() || actual.getItem() != output.getItem()) continue;
                if (MachineAccess.countCollectable(level, wait.position(), actual) > 0) {
                    output = actual.copyWithCount(1);
                    break;
                }
            }
        }
        // Fluid and chemical side-products are collected by the optional
        // Mekanism route above. Do not link its integration classes while this
        // ordinary item-machine path is executing.
        long current = MachineAccess.countCollectable(level, wait.position(), output);
        long available = Math.max(0, current - wait.baseline());
        long requested = Math.min(available, Math.min(wait.expectedAmount(), Math.max(1, returnLimit)));
        if (requested <= 0) return CollectResult.waiting();
        ItemStack template = output;
        AEItemKey key = AEItemKey.of(template);
        long accepted = key == null ? 0 : AeStorageAccess.insert(grid, key, requested, true, player);
        if (accepted <= 0) {
            return CollectResult.failed("order.recursivecraft.network_full");
        }
        requested = Math.min(requested, accepted);
        List<ItemStack> extracted = MachineAccess.extractBatch(level, wait.position(), output, requested);
        long total = extracted.stream().mapToLong(ItemStack::getCount).sum();
        if (total <= 0) return CollectResult.waiting();
        long inserted = AeStorageAccess.insert(grid, key, total, false, player);
        if (inserted != total) {
            long rollback = inserted;
            if (rollback > 0) AeStorageAccess.extract(grid, key, rollback, false, player);
            extracted.forEach(stack -> MachineAccess.insert(level, wait.position(), stack, stack.getCount()));
            return CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        return CollectResult.collected(total, total >= wait.expectedAmount());
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        if (left > Long.MAX_VALUE / right) return Long.MAX_VALUE;
        return left * right;
    }
    private static long countOutputsByItem(ServerLevel level, BlockPos position, ItemStack template) {
        long total = 0;
        var seen = new java.util.HashSet<AEItemKey>();
        for (ItemStack visible : MachineAccess.snapshotSlots(level, position)) {
            if (visible.isEmpty() || visible.getItem() != template.getItem()) continue;
            AEItemKey key = AEItemKey.of(visible);
            if (key != null && seen.add(key))
                total = safeAdd(total, MachineAccess.countExtractable(level, position, visible));
        }
        return total;
    }

    private static long safeAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    record FeedResult(
            boolean success, boolean retryable, String message,
            long expected, long baseline, long operations, MachineSupplyBatch supply) {
        FeedResult(boolean success, boolean retryable, String message, long expected, long baseline, long operations) {
            this(success, retryable, message, expected, baseline, operations, null);
        }
        static FeedResult succeeded(long expected, long baseline, long operations) {
            return new FeedResult(true, false, "", expected, baseline, operations);
        }

        static FeedResult retryable(String message) {
            return new FeedResult(false, true, message, 0, 0, 0);
        }

        static FeedResult fatal(String message) {
            return new FeedResult(false, false, message, 0, 0, 0);
        }
    }

    record CollectResult(boolean success, boolean complete, String message, long collected) {
        static CollectResult waiting() {
            return new CollectResult(true, false, "order.recursivecraft.machine_processing", 0);
        }
        static CollectResult collected(long amount, boolean complete) {
            return new CollectResult(true, complete,
                    complete ? "" : "order.recursivecraft.machine_processing", amount);
        }
        static CollectResult failed(String message) { return new CollectResult(false, false, message, 0); }
    }

    record ReclaimResult(boolean complete, String message, long returned) {
    }
}
