package dev.recursivecraft.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Request-local, compressed remaining-use ledger. Each lane is a simultaneous input slot. */
final class FiniteUsePool {
    record Key(CraftResource resource, long capacity) { }
    private final Map<Key, TreeMap<Long, Long>> pools = new HashMap<>();
    private final Map<String,Map<Key,TreeMap<Long,Long>>> pending = new HashMap<>();
    record Snapshot(Map<Key,Map<Long,Long>> available, Map<String,Map<Key,Map<Long,Long>>> pending) { }

    FiniteUsePool() { }
    FiniteUsePool(FiniteUsePool source) {
        source.pools.forEach((key, values) -> pools.put(key, new TreeMap<>(values)));
        source.pending.forEach((batch, values) -> {
            var copy=new HashMap<Key,TreeMap<Long,Long>>();
            values.forEach((key, uses) -> copy.put(key,new TreeMap<>(uses)));
            pending.put(batch,copy);
        });
    }
    Snapshot snapshot() {
        var result = new HashMap<Key, Map<Long, Long>>();
        pools.forEach((key, values) -> result.put(key, Map.copyOf(values)));
        var deferred=new HashMap<String,Map<Key,Map<Long,Long>>>();
        pending.forEach((batch, values) -> {
            var copy=new HashMap<Key,Map<Long,Long>>();values.forEach((key, uses)->copy.put(key,Map.copyOf(uses)));
            deferred.put(batch,Map.copyOf(copy));
        });
        return new Snapshot(Map.copyOf(result),Map.copyOf(deferred));
    }

    /** Returns additional whole units; leftovers become available only after this batch. */
    long acquire(CraftResource resource, long capacity, long slots, long operations) {
        long fresh=acquire(resource,capacity,slots,operations,"");
        finishBatch("");
        return fresh;
    }
    long acquire(CraftResource resource, long capacity, long slots, long operations, String batch) {
        if (capacity <= 1 || capacity == Long.MAX_VALUE || slots <= 0 || operations <= 0)
            throw new IllegalArgumentException("finite-use demand");
        // A paid lightning strike is consumed by this batch. Its unused 32-round
        // capacity is not a durable tool that a later recipe can borrow.
        if (capacity == 32 && (resource.equals(LightningConditions.HIGH)
                || resource.equals(LightningConditions.CHARGED_SNOWBALL)))
            return Math.multiplyExact(slots, ceilDiv(operations, capacity));
        var pool = pools.computeIfAbsent(new Key(resource, capacity), ignored -> new TreeMap<>());
        var leftovers = new TreeMap<Long, Long>();
        long fresh = 0;
        long lanes = slots;
        long demand = operations;
        // Process equal lanes in batches; never iterate once per operation or per item.
        var pending = new TreeMap<Long, Long>();
        pending.put(demand, lanes);
        while (!pending.isEmpty()) {
            var work = pending.pollFirstEntry();
            demand = work.getKey(); lanes = work.getValue();
            if (pool.isEmpty()) {
                fresh = Math.addExact(fresh, Math.multiplyExact(lanes, ceilDiv(demand, capacity)));
                long remainder = demand % capacity;
                if (remainder != 0) leftovers.merge(capacity - remainder, lanes, Math::addExact);
                continue;
            }
            var tools = pool.firstEntry();
            long count = Math.min(lanes, tools.getValue());
            long uses = tools.getKey();
            if (count == tools.getValue()) pool.pollFirstEntry();
            else pool.put(uses, tools.getValue() - count);
            if (lanes > count) pending.merge(demand, lanes - count, Math::addExact);
            if (uses < demand) pending.merge(demand - uses, count, Math::addExact);
            else if (uses > demand) leftovers.merge(uses - demand, count, Math::addExact);
        }
        var deferred=this.pending.computeIfAbsent(batch,ignored->new HashMap<>())
                .computeIfAbsent(new Key(resource,capacity),ignored->new TreeMap<>());
        leftovers.forEach((uses,count)->deferred.merge(uses,count,Math::addExact));
        return fresh;
    }
    void finishBatch(String batch) {
        var values=pending.remove(batch);
        if(values!=null)values.forEach((key, uses)->{
            var pool=pools.computeIfAbsent(key,ignored->new TreeMap<>());
            uses.forEach((remaining,count)->pool.merge(remaining,count,Math::addExact));
        });
    }
    private static long ceilDiv(long value, long divisor) {
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }
}
