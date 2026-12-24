package dev.recursivecraft.runtime;

import dev.recursivecraft.data.CraftlineSavedData;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Keep a live order's material in complete recipe groups when an optional sorter cannot resolve it. */
public final class MekanismFactoryInputGroups {
    private static final Map<MinecraftServer, Snapshot> CACHE = new WeakHashMap<>();
    private record Snapshot(long tick, Map<GlobalPos, CraftOrder.MachineWait> waits) { }
    private MekanismFactoryInputGroups() { }

    public static int minimum(Object factory, Object sortedItem, int nativeMinimum) {
        if (nativeMinimum > 1 || !(factory instanceof BlockEntity tile)
                || !(tile.getLevel() instanceof ServerLevel level) || !(sortedItem instanceof ItemStack stack)
                || stack.isEmpty()) return nativeMinimum;
        var wait = ownedWait(tile);
        if (wait == null) return nativeMinimum;
        return minimum(wait.supply(), CraftResource.item(stack), wait.operations(), nativeMinimum);
    }

    /** Receipts are also used by the optional dissolver's per-tick material accounting. */
    public static CraftOrder.MachineWait ownedWait(BlockEntity tile) {
        if (!(tile.getLevel() instanceof ServerLevel level)) return null;
        var server = level.getServer();
        var data = CraftlineSavedData.get(server);
        long tick = server.getTickCount();
        var cached = CACHE.get(server);
        if (cached == null || cached.tick() != tick) {
            var waits = new HashMap<GlobalPos, CraftOrder.MachineWait>();
            for (var order : data.ordersToTick()) if (!order.terminal())
                for (var wait : order.machineWaits()) waits.put(GlobalPos.of(wait.dimension(), wait.position()), wait);
            cached = new Snapshot(tick, waits); CACHE.put(server, cached);
        }
        var wait = cached.waits().get(GlobalPos.of(level.dimension(), tile.getBlockPos()));
        if (wait == null || !BuiltInRegistries.BLOCK.getKey(tile.getBlockState().getBlock()).equals(wait.blockId()))
            return null;
        var supply = wait.supply();
        var binding = supply == null ? null : data.binding(supply.bindingId);
        if (supply == null || !supply.matches(binding) || supply.returning() || supply.uncertain) return null;
        return wait;
    }

    static int minimum(MachineSupplyBatch supply, CraftResource item, long operations, int nativeMinimum) {
        if (operations < 1 || supply.returning() || supply.uncertain) return nativeMinimum;
        long total = supply.adopted.getOrDefault(item, 0L);
        for (var transfer : supply.transfers) if (transfer.resource.equals(item))
            total = Math.addExact(total, transfer.total - transfer.returned);
        // Never infer a larger recipe from a partial/malformed receipt.
        if (total == 0 || total % operations != 0) return nativeMinimum;
        return (int) Math.max(nativeMinimum, Math.min(Integer.MAX_VALUE, total / operations));
    }
}
