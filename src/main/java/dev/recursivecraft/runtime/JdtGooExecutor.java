package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.JdtGooRecipeSupport;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Distributed-input executor for Just Dire Things goo blocks — the "gel" in the design notes.
 *
 * <p>A goo block works on all six faces in parallel: each face converts the block placed against it
 * into the recipe's output block after its own countdown, and a conversion can take minutes. So the
 * "slots" are simply the faces whose neighbour is free, and a single gel is its own six-way pool.
 *
 * <p>Nothing per-slot is persisted, because the world already carries the state: a face holding the
 * recipe's input is still converting, a face holding the output block is finished, and a face whose
 * neighbour is neither is not ours. That also means routine cleanup must never clear a face - doing
 * so would cancel a running conversion (JDT drops the counter when the input disappears).
 */
final class JdtGooExecutor {
    private JdtGooExecutor() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return JdtGooRecipeSupport.supports(holder);
    }

    static boolean isMachine(ServerLevel level, BlockPos position) {
        return JustDireGooCompat.isGoo(level, position);
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, CraftResource outputResource,
            List<CraftResource> preferredResources, long requestedOperations) {
        if (!isRecipe(holder) || spec == null || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        BlockPos goo = binding.position();
        if (level == null || !level.isLoaded(goo) || !isMachine(level, goo)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        if (!JustDireGooCompat.alive(level.getBlockState(goo))) {
            // JDT 放下凝胶时默认是「未激活」，要喂一次复活物才会开跑；力竭后也是同一个状态。
            // 开了「自动喂食凝胶」就当场喂（不等 40 tick 的巡检），否则给出可照做的指引。
            boolean autoFeed = dev.recursivecraft.data.CraftlineSavedData.get(player.server).gooAutoRefillGlobal();
            if (autoFeed) {
                if (!JdtGooReviveService.feed(player, grid, level, goo)) {
                    return MachineExecutor.FeedResult.retryable(
                            "order.recursivecraft.jdt_goo_no_revival_item");
                }
            } else {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.jdt_goo_not_fed");
            }
        }
        int tier = JustDireGooCompat.tier(level, goo);
        int required = JdtGooRecipeSupport.tierRequirement(holder);
        if (tier > 0 && required > 0 && tier < required) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.jdt_goo_tier_too_low");
        }
        BlockState inputState = JdtGooRecipeSupport.inputState(holder);
        ItemStack input = JdtGooRecipeSupport.inputStack(holder);
        if (inputState == null || input.isEmpty()) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        AEItemKey key = AEItemKey.of(input);
        if (key == null) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");

        // Slot registration, re-validated on every feed: only a face whose neighbour is free and idle
        // is a slot. Solid blocks, other mods' machines and anything already running are skipped.
        List<Direction> slots = new ArrayList<>(JustDireGooCompat.FACES);
        for (Direction face : Direction.values()) {
            if (!level.getBlockState(goo.relative(face)).isAir()) continue;
            if (JustDireGooCompat.remaining(level, goo, face) >= 0) continue;
            slots.add(face);
        }
        if (slots.isEmpty()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_processing");
        }

        long want = Math.min(requestedOperations, slots.size());
        if (AeStorageAccess.extract(grid, key, want, true, player) < want) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        long taken = AeStorageAccess.extract(grid, key, want, false, player);
        if (taken < 1) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        long placed = 0;
        for (Direction face : slots) {
            if (placed >= taken) break;
            BlockPos target = goo.relative(face);
            // Second check on purpose: the face may have been taken since the scan.
            if (!level.getBlockState(target).isAir()) continue;
            if (JustDireGooCompat.remaining(level, goo, face) >= 0) continue;
            level.setBlockAndUpdate(target, inputState);
            placed++;
        }
        long remainder = taken - placed;
        if (remainder > 0) AeStorageAccess.insert(grid, key, remainder, false, player);
        if (placed == 0) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_processing");
        }
        return MachineExecutor.FeedResult.succeeded(spec.outputCount() * placed, 0, placed);
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        BlockPos goo = wait.position();
        if (level == null || !level.isLoaded(goo) || !isMachine(level, goo)) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        ItemStack expected = wait.output().itemStack(player.registryAccess());
        if (expected.isEmpty()) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.recipe_unavailable");
        }
        // 规划产物是「破坏产物方块后的掉落」，而世界里站着的是产物方块本身，所以要反查。
        BlockState productBlock = JdtGooRecipeSupport.outputBlockDropping(level, expected);
        if (productBlock == null) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.recipe_unavailable");
        }
        List<BlockState> inputs = JdtGooRecipeSupport.inputsProducing(level, expected);
        List<Direction> finished = new ArrayList<>(JustDireGooCompat.FACES);
        boolean working = false;
        for (Direction face : Direction.values()) {
            BlockState at = level.getBlockState(goo.relative(face));
            if (at.isAir()) continue;
            if (at.getBlock() == productBlock.getBlock()) {
                finished.add(face);
            } else if (inputs.contains(at)) {
                working = true;
            }
        }
        long produced = 0;
        for (Direction face : finished) {
            BlockPos target = goo.relative(face);
            BlockState at = level.getBlockState(target);
            if (at.getBlock() != productBlock.getBlock()) continue;
            List<ItemStack> drops = Block.getDrops(at, level, target, null, player, ItemStack.EMPTY);
            if (!canInsert(player, grid, drops)) {
                return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
            }
            level.removeBlock(target, false);
            for (ItemStack drop : drops) {
                AeStorageAccess.insert(grid, drop, drop.getCount(), false, player);
                produced += drop.getCount();
            }
        }
        boolean complete = !working && finished.isEmpty() && produced == 0;
        return MachineExecutor.CollectResult.collected(produced, produced >= wait.expectedAmount() || complete);
    }

    /**
     * @param force {@code true} for an explicit reclaim/abort only. Routine cleanup must leave a gel
     *              completely alone: clearing an input mid-conversion makes JDT cancel that face and
     *              the material would be lost, which is exactly the failure this mod already had with
     *              the Ars machines.
     */
    static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position, boolean force) {
        if (!isMachine(level, position)) {
            return new MachineExecutor.ReclaimResult(true, "", 0);
        }
        if (!force) return new MachineExecutor.ReclaimResult(true, "", 0);

        List<BlockState> ours = new ArrayList<>();
        for (RecipeHolder<?> holder : JdtGooRecipeSupport.gooRecipes(level)) {
            BlockState in = JdtGooRecipeSupport.inputState(holder);
            if (in != null && !ours.contains(in)) ours.add(in);
            BlockState out = JdtGooRecipeSupport.outputState(holder);
            if (out != null && ours.stream().noneMatch(state -> state.getBlock() == out.getBlock())) {
                ours.add(out);
            }
        }
        long returned = 0;
        for (Direction face : Direction.values()) {
            BlockPos target = position.relative(face);
            BlockState at = level.getBlockState(target);
            if (at.isAir()) continue;
            if (ours.stream().noneMatch(state -> state.getBlock() == at.getBlock())) continue;
            List<ItemStack> drops = Block.getDrops(at, level, target, null, player, ItemStack.EMPTY);
            if (!canInsert(player, grid, drops)) {
                return new MachineExecutor.ReclaimResult(false, "order.recursivecraft.network_full", returned);
            }
            level.removeBlock(target, false);
            for (ItemStack drop : drops) {
                returned += AeStorageAccess.insert(grid, drop, drop.getCount(), false, player);
            }
        }
        return new MachineExecutor.ReclaimResult(true, "", returned);
    }

    /** Simulate the whole drop set before breaking anything, so a full network never eats a block. */
    private static boolean canInsert(ServerPlayer player, IGrid grid, List<ItemStack> drops) {
        if (drops.isEmpty()) return false;
        Map<AEItemKey, Long> counts = new LinkedHashMap<>();
        for (ItemStack drop : drops) {
            AEItemKey key = AEItemKey.of(drop);
            if (key == null || drop.isEmpty()) continue;
            counts.merge(key, (long) drop.getCount(), Long::sum);
        }
        if (counts.isEmpty()) return false;
        for (var entry : counts.entrySet()) {
            if (AeStorageAccess.insert(grid, entry.getKey(), entry.getValue(), true, player)
                    != entry.getValue()) {
                return false;
            }
        }
        return true;
    }
}
