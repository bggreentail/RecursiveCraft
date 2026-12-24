package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.blockentity.SacrificialBowlBlockEntity;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.phys.AABB;

/** Optional distributed-input executor for inventory-only Occultism rituals. */
final class OccultismMachineExecutor {
    private OccultismMachineExecutor() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof RitualRecipe;
    }

    static boolean isMachine(ServerLevel level, BlockPos position) {
        return level != null && level.isLoaded(position)
                && level.getBlockEntity(position) instanceof GoldenSacrificialBowlBlockEntity;
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, CraftResource outputResource,
            List<CraftResource> preferredResources, long requestedOperations) {
        if (!(holder.value() instanceof RitualRecipe recipe) || spec == null
                || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !(level.getBlockEntity(binding.position())
                        instanceof GoldenSacrificialBowlBlockEntity central)
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        if (central.getCurrentRitualRecipe() != null
                || OccultismRitualOutcomes.get(player.server).pending(
                        net.minecraft.core.GlobalPos.of(binding.dimension(), binding.position()))
                || !central.itemStackHandler.getStackInSlot(0).isEmpty()
                || outputBowls(level, binding.position()).stream()
                        .anyMatch(value -> !value.itemStackHandler.getStackInSlot(0).isEmpty())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        if (!OccultismRitualSupport.matchesCircle(level, binding.position(), recipe)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
        }
        List<SacrificialBowlBlockEntity> bowls = recipe.getRitual()
                .getSacrificialBowls(level, binding.position()).stream()
                .filter(value -> !isOutputBowl(binding.position(), value.getBlockPos())).toList();
        if (bowls.size() < recipe.getIngredients().size()) {
            return MachineExecutor.FeedResult.retryable(net.minecraft.network.chat.Component.translatable(
                    "order.recursivecraft.ritual_input_bowl_count", recipe.getIngredients().size(), bowls.size()).getString());
        }
        if (bowls.stream().anyMatch(value -> !value.itemStackHandler.getStackInSlot(0).isEmpty())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        if (recipe.getCondition() != null && !recipe.getCondition().test(
                com.klikli_dev.occultism.crafting.recipe.conditionextension.RitualRecipeConditionContext.of(central))) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_conditions");
        }

        List<Ingredient> inputs = new ArrayList<>();
        inputs.add(recipe.getActivationItem());
        inputs.addAll(recipe.getIngredients());
        List<Chosen> chosen = chooseAll(grid, inputs, preferredResources);
        if (chosen == null) return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        if (!extractAll(player, grid, binding.networkAnchor(), chosen)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        }
        // Fill the surrounding bowls before the native ingredient check. Never select a
        // different ritual merely because it shares the same activation item and circle.
        List<SacrificialBowlBlockEntity> filled = new ArrayList<>();
        for (int index = 1; index < chosen.size(); index++) {
            var bowl = bowls.get(index - 1);
            ItemStack remainder = bowl.itemStackHandler.insertItem(0, chosen.get(index).stack().copy(), false);
            if (!remainder.isEmpty()) {
                for (int pending = index; pending < chosen.size(); pending++) {
                    refund(player, grid, binding.networkAnchor(), chosen.get(pending).stack());
                }
                refund(player, grid, binding.networkAnchor(), chosen.getFirst().stack());
                rollback(player, grid, binding.networkAnchor(), central, filled);
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
            }
            filled.add(bowl);
        }
        ItemStack activation = chosen.getFirst().stack().copy();
        if (!recipe.getRitual().isValid(level, binding.position(), central, player,
                activation, recipe.getIngredients())) {
            refund(player, grid, binding.networkAnchor(), activation);
            rollback(player, grid, binding.networkAnchor(), central, filled);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
        }
        central.itemStackHandler.setStackInSlot(0, activation);
        @SuppressWarnings("unchecked")
        var selected = (RecipeHolder<RitualRecipe>) holder;
        var outcomePos = net.minecraft.core.GlobalPos.of(binding.dimension(), binding.position());
        var outcomes = OccultismRitualOutcomes.get(player.server);
        outcomes.begin(player, outcomePos, selected, spec.outputCount());
        outcomes.reserveBowls(outcomePos, filled.stream().map(SacrificialBowlBlockEntity::getBlockPos).toList());
        if (!central.startRitual(player, activation, selected)) {
            outcomes.remove(outcomePos);
            // Native stopRitual returns the activation item to the world on failure.
            rollback(player, grid, binding.networkAnchor(), central, filled);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_conditions");
        }
        if (recipe.requiresSacrifice()) player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.ritual_sacrifice", net.minecraft.network.chat.Component.translatable(recipe.getEntityToSacrificeDisplayName())));
        if (recipe.requiresItemUse() && recipe.getItemToUse().getItems().length > 0) player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.ritual_use_item", recipe.getItemToUse().getItems()[0].getHoverName()));
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(), 0, 1);
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position())
                || !(level.getBlockEntity(wait.position())
                        instanceof GoldenSacrificialBowlBlockEntity central)) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        if (central.getCurrentRitualRecipe() != null || central.ritualActive) {
            // Attach evidence tracking when upgrading an already-running legacy order.
            var pos = net.minecraft.core.GlobalPos.of(wait.dimension(), wait.position());
            var outcomes = OccultismRitualOutcomes.get(player.server);
            if (!outcomes.pending(pos) && central.getCurrentRitualRecipe() != null) {
                outcomes.begin(player, pos, central.getCurrentRitualRecipe(), wait.expectedAmount());
            }
            if (!central.sacrificeFulfilled()) return MachineExecutor.CollectResult.failed("order.recursivecraft.ritual_wait_sacrifice");
            if (!central.itemUseFulfilled()) return MachineExecutor.CollectResult.failed("order.recursivecraft.ritual_wait_item_use");
            return MachineExecutor.CollectResult.waiting();
        }
        var outcome = OccultismRitualOutcomes.get(player.server).collect(player, grid, wait);
        if (outcome != null) return outcome;
        if (wait.output().itemStack(player.registryAccess()).getItem() instanceof net.minecraft.world.item.SpawnEggItem) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.ritual_no_entity");
        }
        Source source = outputSource(level, wait);
        if (source == null) return MachineExecutor.CollectResult.waiting();
        ItemStack stack = source.stack();
        long requested = Math.min(wait.expectedAmount(), stack.getCount());
        long accepted = AeStorageAccess.insert(grid, stack, requested, true, player);
        if (accepted < requested) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        ItemStack extracted = source.extract((int) requested);
        if (extracted.getCount() != requested) return MachineExecutor.CollectResult.waiting();
        long inserted = AeStorageAccess.insert(grid, extracted, extracted.getCount(), false, player);
        if (inserted != extracted.getCount()) {
            source.restore(extracted.copyWithCount((int) (extracted.getCount() - inserted)));
            return MachineExecutor.CollectResult.collected(inserted, false);
        }
        return MachineExecutor.CollectResult.collected(inserted, inserted >= wait.expectedAmount());
    }

    static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        if (!(level.getBlockEntity(position) instanceof GoldenSacrificialBowlBlockEntity central)) {
            return new MachineExecutor.ReclaimResult(true, "", 0);
        }
        if (central.getCurrentRitualRecipe() != null || central.ritualActive) {
            return new MachineExecutor.ReclaimResult(false, "order.recursivecraft.machine_processing", 0);
        }
        java.util.LinkedHashSet<SacrificialBowlBlockEntity> bowls = new java.util.LinkedHashSet<>();
        bowls.add(central);
        RecipeHolder<RitualRecipe> active = central.getCurrentRitualRecipe();
        if (active != null) {
            bowls.addAll(active.value().getRitual().getSacrificialBowls(level, position));
        }
        bowls.addAll(outputBowls(level, position));
        var recovered = OccultismRitualOutcomes.get(player.server).reclaim(player, grid,
                net.minecraft.core.GlobalPos.of(level.dimension(), position));
        if (!recovered.complete()) return recovered;
        long returned = recovered.returned();
        for (SacrificialBowlBlockEntity bowl : bowls) {
            ItemStack stack = bowl.itemStackHandler.getStackInSlot(0).copy();
            if (stack.isEmpty()) continue;
            if (AeStorageAccess.insert(grid, stack, stack.getCount(), true, player)
                    != stack.getCount()) return reclaimFailed(returned);
            ItemStack removed = bowl.itemStackHandler.extractItem(0, stack.getCount(), false);
            long inserted = AeStorageAccess.insert(grid, removed, removed.getCount(), false, player);
            if (inserted != removed.getCount()) {
                AEItemKey key = AEItemKey.of(removed);
                if (inserted > 0 && key != null) AeStorageAccess.extract(grid, key, inserted, false, player);
                bowl.itemStackHandler.insertItem(0, removed, false);
                return reclaimFailed(returned);
            }
            returned += inserted;
        }
        return new MachineExecutor.ReclaimResult(true, "", returned);
    }

    private static MachineExecutor.ReclaimResult reclaimFailed(long returned) {
        return new MachineExecutor.ReclaimResult(
                false, "order.recursivecraft.network_full", returned);
    }

    private static Source outputSource(ServerLevel level, CraftOrder.MachineWait wait) {
        for (SacrificialBowlBlockEntity bowl : outputBowls(level, wait.position())) {
            ItemStack stack = bowl.itemStackHandler.getStackInSlot(0);
            if (!stack.isEmpty() && wait.output().equals(CraftResource.item(stack))) {
                return new BowlSource(bowl);
            }
        }
        return level.getEntitiesOfClass(ItemEntity.class,
                        new AABB(wait.position()).inflate(3.0),
                        entity -> !entity.getItem().isEmpty()
                                && wait.output().equals(CraftResource.item(entity.getItem())))
                .stream().findFirst().<Source>map(EntitySource::new).orElse(null);
    }

    private static List<SacrificialBowlBlockEntity> outputBowls(
            ServerLevel level, BlockPos center) {
        List<SacrificialBowlBlockEntity> result = new ArrayList<>();
        for (int offset = 1; offset <= 3; offset++) {
            if (level.getBlockEntity(center.above(offset)) instanceof SacrificialBowlBlockEntity bowl
                    && !(bowl instanceof GoldenSacrificialBowlBlockEntity)) result.add(bowl);
        }
        return result;
    }

    private static boolean isOutputBowl(BlockPos center, BlockPos candidate) {
        return candidate.equals(center.above()) || candidate.equals(center.above(2))
                || candidate.equals(center.above(3));
    }

    private static List<Chosen> chooseAll(
            IGrid grid, List<Ingredient> inputs, List<CraftResource> preferred) {
        Map<AEItemKey, Long> allocated = new LinkedHashMap<>();
        List<Chosen> result = new ArrayList<>();
        for (int index = 0; index < inputs.size(); index++) {
            CraftResource wanted = index < preferred.size() ? preferred.get(index) : null;
            AEItemKey selected = AeStorageAccess.matching(grid, inputs.get(index)).stream()
                    .filter(value -> wanted == null || wanted.equals(CraftResource.item(value.key().getReadOnlyStack())))
                    .filter(value -> value.amount() > allocated.getOrDefault(value.key(), 0L))
                    .map(AeStorageAccess.AvailableItem::key).findFirst().orElse(null);
            if (selected == null) return null;
            allocated.merge(selected, 1L, Long::sum);
            result.add(new Chosen(selected, selected.toStack().copyWithCount(1)));
        }
        return result;
    }

    private static boolean extractAll(
            ServerPlayer player, IGrid grid, net.minecraft.core.GlobalPos anchor, List<Chosen> chosen) {
        Map<AEItemKey, Long> counts = new LinkedHashMap<>();
        chosen.forEach(value -> counts.merge(value.key(), 1L, Long::sum));
        for (var entry : counts.entrySet()) {
            if (AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), true, player)
                    != entry.getValue()) return false;
        }
        Map<AEItemKey, Long> extracted = new LinkedHashMap<>();
        for (var entry : counts.entrySet()) {
            long taken = AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), false, player);
            if (taken != entry.getValue()) {
                if (taken > 0) extracted.put(entry.getKey(), taken);
                extracted.forEach((key, amount) -> MachineRefunds.giveBack(player, grid, anchor, key, amount));
                return false;
            }
            extracted.put(entry.getKey(), taken);
        }
        return true;
    }

    private static void rollback(
            ServerPlayer player, IGrid grid, net.minecraft.core.GlobalPos anchor, GoldenSacrificialBowlBlockEntity central,
            List<SacrificialBowlBlockEntity> bowls) {
        ItemStack activation = central.itemStackHandler.extractItem(0, 1, false);
        refund(player, grid, anchor, activation);
        for (SacrificialBowlBlockEntity bowl : bowls) {
            ItemStack stack = bowl.itemStackHandler.extractItem(0, 1, false);
            refund(player, grid, anchor, stack);
        }
    }

    private static void refund(ServerPlayer player, IGrid grid, net.minecraft.core.GlobalPos anchor, ItemStack stack) {
        if (!stack.isEmpty()) MachineRefunds.giveBack(player, grid, anchor, AEItemKey.of(stack), stack.getCount());
    }

    private interface Source {
        ItemStack stack();
        ItemStack extract(int amount);
        void restore(ItemStack stack);
    }

    private record BowlSource(SacrificialBowlBlockEntity bowl) implements Source {
        @Override public ItemStack stack() { return bowl.itemStackHandler.getStackInSlot(0); }
        @Override public ItemStack extract(int amount) {
            return bowl.itemStackHandler.extractItem(0, amount, false);
        }
        @Override public void restore(ItemStack stack) {
            bowl.itemStackHandler.insertItem(0, stack, false);
        }
    }

    private record EntitySource(ItemEntity entity) implements Source {
        @Override public ItemStack stack() { return entity.getItem(); }
        @Override public ItemStack extract(int amount) {
            ItemStack result = entity.getItem().split(amount);
            return result;
        }
        @Override public void restore(ItemStack stack) {
            entity.getItem().grow(stack.getCount());
        }
    }

    private record Chosen(AEItemKey key, ItemStack stack) {
        private Chosen { stack = stack.copy(); }
    }
}
