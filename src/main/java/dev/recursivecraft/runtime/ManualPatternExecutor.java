package dev.recursivecraft.runtime;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import appeng.helpers.patternprovider.PatternProviderTarget;
import dev.recursivecraft.content.*;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;

/** Same adjacent-storage adapter as AE's provider; RC owns withdrawal and actual output receipts. */
final class ManualPatternExecutor {
    static MachineExecutor.FeedResult feed(ServerPlayer player, IGrid grid, MachineBinding binding, RecipeSpec<CraftResource> spec,
            List<CraftResource> preferredResources, long requestedOperations) {
        var level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position()) || !(level.getBlockEntity(binding.position()) instanceof ManualPatternProviderBlockEntity be)
                || !be.online() || be.getMainNode().getGrid() != grid) return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        if (spec == null || !spec.id().startsWith(ManualPatternItem.PREFIX)) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        if (!be.returns.isEmpty() || be.awaitingReturns()) return MachineExecutor.FeedResult.retryable("order.recursivecraft.manual_return_not_empty");
        long operations = Math.min(Math.max(1, requestedOperations), be.batchLimit());
        var amounts = new LinkedHashMap<CraftResource, Long>();
        for (int i = 0; i < spec.ingredients().size(); i++) {
            var ingredient = spec.ingredients().get(i);
            var selected = i < preferredResources.size() && ingredient.alternatives().contains(preferredResources.get(i))
                    ? preferredResources.get(i) : ingredient.alternatives().getFirst();
            amounts.merge(selected, ingredient.amount(), Math::addExact);
        }
        for (var entry : amounts.entrySet()) {
            var selectedKey = AeStorageAccess.key(entry.getKey(), player.registryAccess());
            if (selectedKey == null) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            long desired = Math.multiplyExact(entry.getValue(), operations);
            operations = Math.min(operations, AeStorageAccess.extract(grid, selectedKey, desired, true, player) / entry.getValue());
        }
        if (operations < 1) return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        var batchAmounts = new LinkedHashMap<CraftResource, Long>();
        final long batchOperations = operations;
        amounts.forEach((resource, amount) -> batchAmounts.put(resource, Math.multiplyExact(amount, batchOperations)));
        var keys = new HashSet<AEKey>();
        for (var entry : amounts.entrySet()) {
            var key = AeStorageAccess.key(entry.getKey(), player.registryAccess());
            if (key == null) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            keys.add(key.dropSecondary());
        }
        // AE's default provider tries every adjacent side in round-robin order.
        // The first side accepting at least some of every
        // ingredient owns all later retries, even if only a partial batch fits initially.
        var sides = Arrays.asList(Direction.values());
        for (int offset = 0; offset < sides.size(); offset++) {
            int index = (be.roundRobin() + offset) % sides.size();
            var side = sides.get(index);
            var targetPos = binding.position().relative(side);
            if (!level.isLoaded(targetPos)) continue;
            var adjacentNode = AeNetworkLink.gridNode(level, targetPos);
            if (adjacentNode != null && adjacentNode.getGrid() == grid) continue;
            var target = PatternProviderTarget.get(level, targetPos, level.getBlockEntity(targetPos), side.getOpposite(), IActionSource.ofPlayer(player));
            if (target == null || be.blocking() && target.containsPatternInput(keys)) continue;
            boolean accepts = true;
            for (var entry : amounts.entrySet()) {
                var key = AeStorageAccess.key(entry.getKey(), player.registryAccess());
                if (target.insert(key, entry.getValue(), Actionable.SIMULATE) <= 0) { accepts = false; break; }
            }
            if (!accepts) continue;
            String address = "manual/" + side.get3DDataValue() + "/" + BuiltInRegistries.BLOCK.getKey(level.getBlockState(targetPos).getBlock());
            var transfers = batchAmounts.entrySet().stream().map(e -> new MachineSupplyBatch.Transfer(e.getKey(), address, 0, 0, e.getValue())).toList();
            var result = MachineSupplyBatch.acquire(player, grid, binding, spec.id(), transfers, Map.of(),
                    Math.multiplyExact(spec.outputCount(), operations), 0, operations);
            if (result.success()) { be.awaitingReturns(true); be.nextTarget(side.get3DDataValue()); }
            if (result.supply() != null) for (var output : spec.byproducts()) result.supply().manualReturns.merge(output.resource(), Math.multiplyExact(output.amount(), operations), Math::addExact);
            return result;
        }
        return MachineExecutor.FeedResult.retryable("order.recursivecraft.supply_blocked");
    }
    static long send(ServerLevel level, BlockPos pos, MachineSupplyBatch.Transfer transfer) {
        if (!(level.getBlockEntity(pos) instanceof ManualPatternProviderBlockEntity be) || !be.online()) return 0;
        var parts = transfer.address.split("/", 3);
        var side = Direction.from3DDataValue(Integer.parseInt(parts[1]));
        var targetPos = pos.relative(side);
        if (!level.isLoaded(targetPos)) return 0;
        if (!BuiltInRegistries.BLOCK.getKey(level.getBlockState(targetPos).getBlock()).toString().equals(parts[2])) throw new IllegalStateException("External machine replaced during delivery");
        // A formerly external interface may have joined this network while delivery was blocked.
        // Keep the pending stock owned by the batch instead of feeding it back into our own ME.
        var adjacentNode = AeNetworkLink.gridNode(level, targetPos);
        if (adjacentNode != null && adjacentNode.getGrid() == be.getMainNode().getGrid()) return 0;
        var target = PatternProviderTarget.get(level, targetPos, level.getBlockEntity(targetPos), side.getOpposite(), be.source());
        var key = AeStorageAccess.key(transfer.resource, level.registryAccess());
        return target == null || key == null ? 0 : target.insert(key, transfer.remaining, Actionable.MODULATE);
    }
    static MachineExecutor.CollectResult collect(ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait, long limit) {
        var level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position()) || !(level.getBlockEntity(wait.position()) instanceof ManualPatternProviderBlockEntity be)) return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        var batch = wait.supply();
        if (batch == null || batch.uncertain || batch.pending()) return MachineExecutor.CollectResult.waiting();
        long budget = Math.max(1, limit);
        // Declared secondary outputs must also return. A partial main output never releases the machine early.
        for (var entry : batch.manualReturns.entrySet()) {
            if (entry.getValue() <= 0) continue;
            long moved = drain(player, grid, be, AeStorageAccess.key(entry.getKey(), player.registryAccess()), Math.min(budget, entry.getValue()));
            entry.setValue(entry.getValue() - moved); budget -= moved;
            if (budget <= 0) return MachineExecutor.CollectResult.waiting();
        }
        if (batch.manualReturns.values().stream().anyMatch(n -> n > 0)) return MachineExecutor.CollectResult.waiting();
        long moved = drain(player, grid, be, AeStorageAccess.key(wait.output(), player.registryAccess()), Math.min(budget, wait.expectedAmount()));
        if (moved >= wait.expectedAmount()) be.awaitingReturns(false);
        return MachineExecutor.CollectResult.collected(moved, moved >= wait.expectedAmount());
    }
    static long drain(ServerPlayer player, IGrid grid, ManualPatternProviderBlockEntity be, AEKey key, long maximum) {
        if (key == null || maximum <= 0) return 0;
        long moved = 0;
        for (int i = 0; i < be.returns.size() && moved < maximum; i++) {
            var stack = be.returns.getStack(i); if (stack == null || !key.equals(stack.what())) continue;
            // This owned internal buffer cannot be extracted by automation. Debit exactly what storage accepted.
            long n = AeStorageAccess.insert(grid, key, Math.min(maximum - moved, stack.amount()), false, player);
            if (n > 0) { be.returns.setStack(i, n == stack.amount() ? null : new GenericStack(key, stack.amount() - n)); moved += n; }
        }
        return moved;
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player, IGrid grid, ManualPatternProviderBlockEntity be) {
        long total = 0;
        for (var s : be.returns.toList()) if (s != null) total += drain(player, grid, be, s.what(), s.amount());
        return new MachineExecutor.ReclaimResult(be.returns.isEmpty(), be.returns.isEmpty() ? "" : "order.recursivecraft.network_full", total);
    }
}
