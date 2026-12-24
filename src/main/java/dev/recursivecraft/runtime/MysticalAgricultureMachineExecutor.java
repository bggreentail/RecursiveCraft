package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import com.blakebr0.cucumber.inventory.BaseItemStackHandler;
import com.blakebr0.mysticalagriculture.api.crafting.IAwakeningRecipe;
import com.blakebr0.mysticalagriculture.api.crafting.IInfusionRecipe;
import com.blakebr0.mysticalagriculture.tileentity.AwakeningAltarTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.AwakeningPedestalTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.EssenceVesselTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.InfusionAltarTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.InfusionPedestalTileEntity;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Optional executor for Mystical Agriculture infusion and awakening multiblocks. */
final class MysticalAgricultureMachineExecutor {
    private MysticalAgricultureMachineExecutor() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && (holder.value() instanceof IInfusionRecipe
                || holder.value() instanceof IAwakeningRecipe);
    }

    static boolean isAltar(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return false;
        BlockEntity blockEntity = level.getBlockEntity(position);
        return blockEntity instanceof InfusionAltarTileEntity
                || blockEntity instanceof AwakeningAltarTileEntity;
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, CraftResource outputResource,
            List<CraftResource> preferredResources, long requestedOperations) {
        if (!isRecipe(holder) || spec == null || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }

        List<Target> targets = new ArrayList<>();
        Recipe<?> recipe = holder.value();
        BaseItemStackHandler altarInventory;
        Runnable activate;
        java.util.function.Supplier<Recipe<?>> activeRecipe;
        java.util.function.BooleanSupplier active;

        if (recipe instanceof IInfusionRecipe infusion
                && level.getBlockEntity(binding.position()) instanceof InfusionAltarTileEntity altar) {
            altarInventory = altar.getInventory();
            List<BaseItemStackHandler> pedestals = new ArrayList<>();
            for (BlockPos position : altar.getPedestalPositions()) {
                if (level.getBlockEntity(position) instanceof InfusionPedestalTileEntity pedestal) {
                    pedestals.add(pedestal.getInventory());
                }
            }
            if (!populateTargets(targets, altarInventory, infusion.getAltarIngredient(),
                    recipe.getIngredients(), pedestals)) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            }
            activate = altar::activate;
            activeRecipe = altar::getActiveRecipe;
            active = () -> true;
        } else if (recipe instanceof IAwakeningRecipe awakening
                && level.getBlockEntity(binding.position()) instanceof AwakeningAltarTileEntity altar) {
            altarInventory = altar.getInventory();
            List<BaseItemStackHandler> pedestals = new ArrayList<>();
            List<BaseItemStackHandler> vessels = new ArrayList<>();
            for (BlockPos position : altar.getPedestalPositions()) {
                BlockEntity part = level.getBlockEntity(position);
                if (part instanceof AwakeningPedestalTileEntity pedestal) {
                    pedestals.add(pedestal.getInventory());
                } else if (part instanceof EssenceVesselTileEntity vessel) {
                    vessels.add(vessel.getInventory());
                }
            }
            if (!populateTargets(targets, altarInventory, awakening.getAltarIngredient(),
                    recipe.getIngredients(), pedestals)
                    || vessels.size() < awakening.getEssences().size()) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            }
            for (int index = 0; index < awakening.getEssences().size(); index++) {
                ItemStack essence = awakening.getEssences().get(index);
                if (!essence.isEmpty()) targets.add(Target.exact(vessels.get(index), essence));
            }
            activate = altar::activate;
            activeRecipe = altar::getActiveRecipe;
            active = () -> awakening.hasRequiredEssences(altar.getEssenceItems());
        } else {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }

        if (!altarInventory.getStackInSlot(0).isEmpty()
                || !altarInventory.getStackInSlot(1).isEmpty()
                || targets.stream().anyMatch(target -> !target.inventory().getStackInSlot(0).isEmpty())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }

        Map<AEItemKey, Long> reserved = new LinkedHashMap<>();
        List<Placement> placements = new ArrayList<>();
        for (int index = 0; index < targets.size(); index++) {
            Target target = targets.get(index);
            CraftResource preferred = index < preferredResources.size()
                    ? preferredResources.get(index) : null;
            ItemStack chosen = choose(grid, player, target, preferred, reserved);
            if (chosen.isEmpty()) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            AEItemKey key = AEItemKey.of(chosen);
            reserved.merge(key, (long) chosen.getCount(), Long::sum);
            placements.add(new Placement(target.inventory(), key, chosen));
        }

        Map<AEItemKey, Long> extracted = new LinkedHashMap<>();
        for (var entry : reserved.entrySet()) {
            long taken = AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), false, player);
            if (taken != entry.getValue()) {
                if (taken > 0) extracted.put(entry.getKey(), taken);
                extracted.forEach((key, amount) ->
                        AeStorageAccess.insert(grid, key, amount, false, player));
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
            }
            extracted.put(entry.getKey(), taken);
        }
        for (Placement placement : placements) {
            placement.inventory().setStackInSlot(0, placement.stack().copy());
        }

        if (activeRecipe.get() != recipe || !active.getAsBoolean()) {
            rollback(player, grid, placements);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
        }
        activate.run();
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(), 0, 1);
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position())) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        BaseItemStackHandler inventory;
        BlockEntity blockEntity = level.getBlockEntity(wait.position());
        if (blockEntity instanceof InfusionAltarTileEntity altar) {
            inventory = altar.getInventory();
        } else if (blockEntity instanceof AwakeningAltarTileEntity altar) {
            inventory = altar.getInventory();
        } else {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        ItemStack available = inventory.getStackInSlot(1);
        if (available.isEmpty()) return MachineExecutor.CollectResult.waiting();
        long requested = Math.min(wait.expectedAmount(), available.getCount());
        AEItemKey key = AEItemKey.of(available);
        long accepted = key == null ? 0 : AeStorageAccess.insert(grid, key, requested, true, player);
        if (accepted < 1) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        int amount = (int) Math.min(requested, accepted);
        ItemStack original = available.copy();
        ItemStack extracted = inventory.extractItem(1, amount, false);
        if (extracted.getCount() != amount) {
            inventory.setStackInSlot(1, original);
            return MachineExecutor.CollectResult.waiting();
        }
        long inserted = AeStorageAccess.insert(grid, extracted, amount, false, player);
        if (inserted != amount) {
            if (inserted > 0) AeStorageAccess.extract(grid, key, inserted, false, player);
            inventory.setStackInSlot(1, original);
            return MachineExecutor.CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        return MachineExecutor.CollectResult.collected(amount, amount >= wait.expectedAmount());
    }

    static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        List<BaseItemStackHandler> inventories = new ArrayList<>();
        BlockEntity machine = level.getBlockEntity(position);
        List<BlockPos> parts;
        if (machine instanceof InfusionAltarTileEntity altar) {
            inventories.add(altar.getInventory());
            parts = altar.getPedestalPositions();
        } else if (machine instanceof AwakeningAltarTileEntity altar) {
            inventories.add(altar.getInventory());
            parts = altar.getPedestalPositions();
        } else {
            return new MachineExecutor.ReclaimResult(true, "", 0);
        }
        for (BlockPos partPos : parts) {
            BlockEntity part = level.getBlockEntity(partPos);
            if (part instanceof InfusionPedestalTileEntity pedestal) inventories.add(pedestal.getInventory());
            else if (part instanceof AwakeningPedestalTileEntity pedestal) inventories.add(pedestal.getInventory());
            else if (part instanceof EssenceVesselTileEntity vessel) inventories.add(vessel.getInventory());
        }
        long returned = 0;
        for (BaseItemStackHandler inventory : inventories) {
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
                ItemStack stack = inventory.getStackInSlot(slot).copy();
                if (stack.isEmpty()) continue;
                if (AeStorageAccess.insert(grid, stack, stack.getCount(), true, player)
                        != stack.getCount()) return reclaimFailed(returned);
                ItemStack removed = inventory.extractItem(slot, stack.getCount(), false);
                long inserted = AeStorageAccess.insert(grid, removed, removed.getCount(), false, player);
                if (inserted != removed.getCount()) {
                    AEItemKey key = AEItemKey.of(removed);
                    if (inserted > 0 && key != null) AeStorageAccess.extract(grid, key, inserted, false, player);
                    inventory.insertItem(slot, removed, false);
                    return reclaimFailed(returned);
                }
                returned += inserted;
            }
        }
        return new MachineExecutor.ReclaimResult(true, "", returned);
    }

    private static MachineExecutor.ReclaimResult reclaimFailed(long returned) {
        return new MachineExecutor.ReclaimResult(
                false, "order.recursivecraft.network_full", returned);
    }

    private static boolean populateTargets(
            List<Target> targets, BaseItemStackHandler altar, Ingredient center,
            List<Ingredient> ingredients, List<BaseItemStackHandler> pedestals) {
        targets.add(Target.ingredient(altar, center, 1));
        List<Ingredient> nonEmpty = ingredients.stream().filter(value -> !value.isEmpty()).toList();
        if (pedestals.size() < nonEmpty.size()) return false;
        for (int index = 0; index < nonEmpty.size(); index++) {
            targets.add(Target.ingredient(pedestals.get(index), nonEmpty.get(index), 1));
        }
        return true;
    }

    private static ItemStack choose(
            IGrid grid, ServerPlayer player, Target target, CraftResource preferred,
            Map<AEItemKey, Long> reserved) {
        for (var entry : AeStorageAccess.snapshotItemKeys(grid).entrySet()) {
            ItemStack candidate=entry.getKey().getReadOnlyStack();
            if (candidate.isEmpty()) continue;
            ItemStack requested = candidate.copyWithCount(target.amount());
            if(!target.ingredient().test(requested))continue;
            CraftResource resource = CraftResource.item(requested);
            if (preferred != null && !preferred.equals(resource)) continue;
            AEItemKey key = AEItemKey.of(requested);
            long needed = reserved.getOrDefault(key, 0L) + target.amount();
            if (AeStorageAccess.extract(grid, key, needed, true, player) >= needed) return requested;
        }
        return ItemStack.EMPTY;
    }

    private static void rollback(
            ServerPlayer player, IGrid grid, List<Placement> placements) {
        for (Placement placement : placements) {
            ItemStack stack = placement.inventory().getStackInSlot(0).copy();
            placement.inventory().setStackInSlot(0, ItemStack.EMPTY);
            if (!stack.isEmpty()) AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
        }
    }

    private record Target(BaseItemStackHandler inventory, Ingredient ingredient, int amount) {
        static Target ingredient(BaseItemStackHandler inventory, Ingredient ingredient, int amount) {
            return new Target(inventory, ingredient, amount);
        }

        static Target exact(BaseItemStackHandler inventory, ItemStack stack) {
            return new Target(inventory, net.neoforged.neoforge.common.crafting.DataComponentIngredient.of(true,stack.copy()), Math.max(1, stack.getCount()));
        }
    }

    private record Placement(BaseItemStackHandler inventory, AEItemKey key, ItemStack stack) {
    }
}
