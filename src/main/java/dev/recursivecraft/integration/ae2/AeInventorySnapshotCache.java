package dev.recursivecraft.integration.ae2;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import dev.recursivecraft.runtime.CraftResource;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Versioned AE inventory snapshots used by recursive planning.
 *
 * <p>A planner block registers an all-stack watcher with its grid. Once the first
 * full snapshot has been built, changes are applied to that snapshot instead of
 * walking the complete AE inventory for every terminal refresh. Grids without a
 * watcher deliberately fall back to a live snapshot so correctness never depends
 * on the cache being present.</p>
 */
@net.neoforged.fml.common.EventBusSubscriber(modid = "recursivecraft")
public final class AeInventorySnapshotCache {
    private static final Map<IGrid, Entry> ENTRIES = new WeakHashMap<>();
    private static long epoch;

    @net.neoforged.bus.api.SubscribeEvent
    public static synchronized void beforeTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Pre event) {
        epoch++;
        for (Entry entry : ENTRIES.values()) {
            if (entry.forceReadTicks > 0) entry.forceReadTicks--;
        }
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static synchronized void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        ENTRIES.clear(); epoch++;
    }

    private AeInventorySnapshotCache() {
    }

    static synchronized long trackedAmount(IGrid grid, AEKey key) {
        var entry = ENTRIES.get(grid);
        return entry == null || !entry.initialized ? -1 : entry.keyAmounts.getOrDefault(key, 0L);
    }

    /** Native watchers may already have delivered the absolute value during the call. */
    static synchronized void transferred(IGrid grid, AEKey key, long before, long delta) {
        if (before < 0 || delta == 0) return;
        var entry = ENTRIES.get(grid);
        if (entry == null || !entry.initialized) return;
        if (entry.keyAmounts.getOrDefault(key, 0L) == before)
            onStackChange(grid, key, delta > 0 ? saturatedAdd(before, delta) : Math.max(0, before + delta));
    }

    public static synchronized Map<AEKey, Long> keys(IGrid grid) {
        capture(grid);
        return Map.copyOf(ENTRIES.get(grid).keyAmounts);
    }

    public static synchronized void watch(IGrid grid) {
        if (grid == null) return;
        ENTRIES.computeIfAbsent(grid, ignored -> new Entry()).watchers++;
    }

    public static synchronized void unwatch(IGrid grid) {
        if (grid == null) return;
        Entry entry = ENTRIES.get(grid);
        if (entry != null && entry.watchers > 0) entry.watchers--;
    }

    public static synchronized void onStackChange(IGrid grid, AEKey key, long newAmount) {
        if (grid == null || key == null) return;
        Entry entry = ENTRIES.computeIfAbsent(grid, ignored -> new Entry());
        if (!entry.initialized) return;
        CraftResource resource = AeStorageAccess.resource(key);
        if (resource == null) return;
        long normalized = Math.max(0, newAmount);
        long previousKeyAmount = entry.keyAmounts.getOrDefault(key, 0L);
        if (previousKeyAmount == normalized) return;
        if (normalized == 0) entry.keyAmounts.remove(key);
        else entry.keyAmounts.put(key, normalized);
        long previousResourceAmount = entry.resources.getOrDefault(resource, 0L);
        long withoutOldKey = Math.max(0, previousResourceAmount - previousKeyAmount);
        long updatedResourceAmount = saturatedAdd(withoutOldKey, normalized);
        if (updatedResourceAmount == 0) entry.resources.remove(resource);
        else entry.resources.put(resource, updatedResourceAmount);
        entry.revision++;
        entry.snapshot = null;
    }

    /** Marks topology/provider changes; recheck on this and the next tick for deferred provider updates. */
    public static synchronized void invalidate(IGrid grid) {
        Entry entry = ENTRIES.get(grid);
        if (entry == null) return;
        entry.initialized = false;
        entry.forceReadTicks = FORCE_READ_TICKS;
    }

    /** Include the next tick when a changed storage provider settles asynchronously. */
    private static final int FORCE_READ_TICKS = 2;

    public static synchronized Snapshot capture(IGrid grid) {
        Entry entry = ENTRIES.computeIfAbsent(grid, ignored -> new Entry());
        // Unwatched grids refresh once each server tick. Our actual transfers update this
        // view immediately; watched grids also receive native absolute stack notifications.
        if (!entry.initialized || entry.forceReadTicks > 0
                || entry.watchers == 0 && entry.epoch != epoch) {
            LiveSnapshot fresh = readLive(grid);
            if (!entry.initialized || !entry.resources.equals(fresh.resources())) entry.revision++;
            entry.resources.clear();
            entry.resources.putAll(fresh.resources());
            entry.keyAmounts.clear();
            entry.keyAmounts.putAll(fresh.keyAmounts());
            entry.initialized = true;
            entry.epoch = epoch;
            entry.snapshot = null;
        }
        if (entry.snapshot == null)
            entry.snapshot = new Snapshot(Map.copyOf(entry.resources), entry.revision, entry.watchers > 0);
        return entry.snapshot;
    }

    private static LiveSnapshot readLive(IGrid grid) {
        Map<CraftResource, Long> result = new LinkedHashMap<>();
        Map<AEKey, Long> keyAmounts = new LinkedHashMap<>();
        for (var stack : grid.getStorageService().getInventory().getAvailableStacks()) {
            if (stack.getLongValue() <= 0) continue;
            keyAmounts.put(stack.getKey(), stack.getLongValue());
            CraftResource resource = AeStorageAccess.resource(stack.getKey());
            if (resource != null) result.merge(resource, stack.getLongValue(),
                    AeInventorySnapshotCache::saturatedAdd);
        }
        return new LiveSnapshot(result, keyAmounts);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    public record Snapshot(Map<CraftResource, Long> resources, long revision, boolean incremental) {
    }

    private record LiveSnapshot(
            Map<CraftResource, Long> resources, Map<AEKey, Long> keyAmounts) {
    }

    private static final class Entry {
        private final Map<CraftResource, Long> resources = new LinkedHashMap<>();
        private final Map<AEKey, Long> keyAmounts = new LinkedHashMap<>();
        private long revision;
        private int watchers;
        private boolean initialized;
        private long epoch = Long.MIN_VALUE;
        /** {@link #invalidate} 之后仍需强制重读的 tick 数。 */
        private int forceReadTicks;
        private Snapshot snapshot;
    }
}
