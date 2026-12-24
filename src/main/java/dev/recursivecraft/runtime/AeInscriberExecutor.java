package dev.recursivecraft.runtime;

import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.blockentity.misc.InscriberBlockEntity;
import appeng.recipes.handlers.InscriberProcessType;
import appeng.recipes.handlers.InscriberRecipe;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Exact-slot adapter for AE2's inscriber (top, bottom, middle, output). */
final class AeInscriberExecutor {
    private static final int TOP = 0;
    private static final int BOTTOM = 1;
    private static final int MIDDLE = 2;
    private static final int OUTPUT = 3;

    private AeInscriberExecutor() {
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            CraftResource outputResource, List<CraftResource> preferredResources,
            long requestedOperations) {
        if (!(holder.value() instanceof InscriberRecipe recipe)
                || outputResource.kind() != CraftResource.Kind.ITEM || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !(level.getBlockEntity(binding.position()) instanceof InscriberBlockEntity inscriber)
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        InternalInventory inventory = inscriber.getInternalInventory();
        ItemStack output = recipe.getResultItem();
        if (output.isEmpty() || !inventory.getStackInSlot(OUTPUT).isEmpty()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }

        boolean reusablePlates = recipe.getProcessType() == InscriberProcessType.INSCRIBE;
        List<SlotInput> inputs = new ArrayList<>();
        int preferred = 0;
        preferred = addInput(inputs, TOP, recipe.getTopOptional(), reusablePlates,
                preferredResources, preferred, grid);
        preferred = addInput(inputs, MIDDLE, recipe.getMiddleInput(), false,
                preferredResources, preferred, grid);
        addInput(inputs, BOTTOM, recipe.getBottomOptional(), reusablePlates,
                preferredResources, preferred, grid);
        if (inputs.stream().anyMatch(input -> input.key() == null)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }

        long operations = requestedOperations;
        for (SlotInput input : inputs) {
            ItemStack present = inventory.getStackInSlot(input.slot());
            if (!present.isEmpty()) {
                if (input.reusable() && input.ingredient().test(present)) continue;
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_input");
            }
            long perBatch = input.reusable() ? 1 : operations;
            long available = AeStorageAccess.extract(grid, input.key(), perBatch, true, player);
            if (available < 1) return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            if (!input.reusable()) operations = Math.min(operations, available);
            int capacity = acceptedBySlot(inventory, input.slot(), input.key().toStack(),
                    input.reusable() ? 1 : operations);
            if (capacity < 1) return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");
            if (!input.reusable()) operations = Math.min(operations, capacity);
        }
        // The output slot rejects external insertion even when empty.
        int outputCapacity = OutputSlotCapacity.available(inventory.getSlotLimit(OUTPUT),
                output.getMaxStackSize(), inventory.getStackInSlot(OUTPUT).getCount(), true);
        if (outputCapacity < output.getCount()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        operations = Math.min(operations, outputCapacity / output.getCount());
        if (operations < 1) return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_input_full");

        List<Inserted> inserted = new ArrayList<>();
        for (SlotInput input : inputs) {
            if (!inventory.getStackInSlot(input.slot()).isEmpty()) continue;
            long amount = input.reusable() ? 1 : operations;
            long taken = AeStorageAccess.extract(grid, input.key(), amount, false, player);
            if (taken != amount) {
                rollback(player, grid, inventory, inserted);
                if (taken > 0) returnToNetwork(player, grid, input.key().toStack((int) taken));
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
            }
            ItemStack remainder = inventory.insertItem(
                    input.slot(), input.key().toStack((int) amount), false);
            int placed = (int) amount - remainder.getCount();
            if (placed != amount) {
                if (!remainder.isEmpty()) returnToNetwork(player, grid, remainder);
                if (placed > 0) inserted.add(new Inserted(input.slot(), input.key(), placed));
                rollback(player, grid, inventory, inserted);
                return MachineExecutor.FeedResult.fatal("order.recursivecraft.machine_changed");
            }
            inserted.add(new Inserted(input.slot(), input.key(), placed));
        }
        dev.recursivecraft.mycelium.MycelialService.pulse(level,binding.position(),binding.networkAnchor(),false);
        return MachineExecutor.FeedResult.succeeded(
                safeMultiply(output.getCount(), operations), 0, operations);
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position())
                || !(level.getBlockEntity(wait.position()) instanceof InscriberBlockEntity inscriber)) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        InternalInventory inventory = inscriber.getInternalInventory();
        ItemStack stack = inventory.getStackInSlot(OUTPUT);
        if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(wait.output().id())) {
            return MachineExecutor.CollectResult.waiting();
        }
        int requested = (int) Math.min(stack.getCount(), wait.expectedAmount());
        ItemStack sample = stack.copyWithCount(requested);
        long accepted = AeStorageAccess.insert(grid, sample, requested, true, player);
        if (accepted < 1) return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        requested = (int) Math.min(requested, accepted);
        ItemStack extracted = inventory.extractItem(OUTPUT, requested, false);
        if (extracted.isEmpty()) return MachineExecutor.CollectResult.waiting();
        long inserted = AeStorageAccess.insert(grid, extracted, extracted.getCount(), false, player);
        if (inserted != extracted.getCount()) {
            restoreRemoved(player, inventory, OUTPUT,
                    extracted.copyWithCount((int) (extracted.getCount() - inserted)));
            if (inserted == 0) return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        return MachineExecutor.CollectResult.collected(inserted, inserted >= wait.expectedAmount());
    }

    static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        if (!(level.getBlockEntity(position) instanceof InscriberBlockEntity inscriber)) {
            return new MachineExecutor.ReclaimResult(true, "", 0);
        }
        InternalInventory inventory = inscriber.getInternalInventory();
        long returned = 0;
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack present = inventory.getStackInSlot(slot).copy();
            if (present.isEmpty()) continue;
            if (AeStorageAccess.insert(grid, present, present.getCount(), true, player)
                    != present.getCount()) {
                return new MachineExecutor.ReclaimResult(
                        false, "order.recursivecraft.network_full", returned);
            }
            ItemStack removed = inventory.extractItem(slot, present.getCount(), false);
            long inserted = AeStorageAccess.insert(grid, removed, removed.getCount(), false, player);
            if (inserted != removed.getCount()) {
                restoreRemoved(player, inventory, slot,
                        removed.copyWithCount((int) (removed.getCount() - inserted)));
                return new MachineExecutor.ReclaimResult(
                        false, "order.recursivecraft.network_full", returned + inserted);
            }
            returned += inserted;
        }
        return new MachineExecutor.ReclaimResult(true, "", returned);
    }

    private static int addInput(
            List<SlotInput> result, int slot, Ingredient ingredient, boolean reusable,
            List<CraftResource> preferredResources, int preferredIndex, IGrid grid) {
        if (ingredient.isEmpty()) return preferredIndex;
        ResourceLocation preferred = preferredIndex < preferredResources.size()
                ? preferredResources.get(preferredIndex).id() : null;
        AEItemKey key = AeStorageAccess.matching(grid, ingredient).stream()
                .filter(candidate -> preferred == null
                        || BuiltInRegistries.ITEM.getKey(candidate.key().getItem()).equals(preferred))
                .filter(candidate -> candidate.amount() > 0)
                .map(AeStorageAccess.AvailableItem::key).findFirst().orElse(null);
        result.add(new SlotInput(slot, ingredient, key, reusable));
        return preferredIndex + 1;
    }

    private static int acceptedBySlot(
            InternalInventory inventory, int slot, ItemStack stack, long amount) {
        if (amount <= 0) return 0;
        int requested = (int) Math.min(Integer.MAX_VALUE, amount);
        return requested - inventory.insertItem(slot, stack.copyWithCount(requested), true).getCount();
    }

    private static void rollback(
            ServerPlayer player, IGrid grid, InternalInventory inventory, List<Inserted> inserted) {
        for (Inserted value : inserted.reversed()) {
            ItemStack removed = inventory.extractItem(value.slot(), value.amount(), false);
            if (!removed.isEmpty()) returnToNetwork(player, grid, removed);
        }
    }

    private static void returnToNetwork(ServerPlayer player, IGrid grid, ItemStack stack) {
        long inserted = AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
        stack.shrink((int) inserted);
        if (!stack.isEmpty()) player.getInventory().placeItemBackInInventory(stack);
    }

    /** Restore only our uncommitted extraction; output slots deliberately reject insertItem. */
    private static void restoreRemoved(ServerPlayer player, InternalInventory inventory, int slot, ItemStack stack) {
        ItemStack current = inventory.getStackInSlot(slot);
        int capacity = OutputSlotCapacity.available(inventory.getSlotLimit(slot), stack.getMaxStackSize(),
                current.getCount(), current.isEmpty() || ItemStack.isSameItemSameComponents(current, stack));
        int restored = Math.min(capacity, stack.getCount());
        if (restored > 0) {
            inventory.setItemDirect(slot, stack.copyWithCount(current.getCount() + restored));
            stack.shrink(restored);
        }
        if (!stack.isEmpty()) player.getInventory().placeItemBackInInventory(stack);
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private record SlotInput(int slot, Ingredient ingredient, AEItemKey key, boolean reusable) {
    }

    private record Inserted(int slot, AEItemKey key, int amount) {
    }
}
