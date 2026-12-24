package dev.recursivecraft.storage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToLongFunction;

/** Bounded resource counts. Charge accumulated quantities, never individual transfers. */
public final class CellAmounts<K> {
    private final long capacity;
    private final ToLongFunction<K> unitsPerByte;
    private final Map<K, Long> amounts = new LinkedHashMap<>();
    public CellAmounts(long capacity, ToLongFunction<K> unitsPerByte) {
        this.capacity = capacity; this.unitsPerByte = unitsPerByte;
    }
    public Map<K, Long> snapshot() { return Map.copyOf(amounts); }
    public long amount(K key) { return amounts.getOrDefault(key, 0L); }
    public long usedBytes() {
        long used = 0;
        for (var entry : amounts.entrySet()) {
            long bytes = bytes(entry.getKey(), entry.getValue());
            used = used > Long.MAX_VALUE - bytes ? Long.MAX_VALUE : used + bytes;
        }
        return used;
    }
    public long insert(K key, long amount, boolean simulate) {
        if (key == null || amount <= 0) return 0;
        long old = this.amount(key), unit = Math.max(1, unitsPerByte.applyAsLong(key));
        long free = Math.max(0, capacity - usedBytes());
        long own = bytes(key, old), allowedBytes = free > Long.MAX_VALUE - own ? Long.MAX_VALUE : free + own;
        long max = allowedBytes > Long.MAX_VALUE / unit ? Long.MAX_VALUE : allowedBytes * unit;
        long accepted = Math.min(amount, Math.max(0, max - old));
        if (!simulate && accepted > 0) amounts.put(key, old + accepted);
        return accepted;
    }
    public long extract(K key, long amount, boolean simulate) {
        long taken = Math.min(Math.max(0, amount), this.amount(key));
        if (!simulate && taken > 0) {
            long left = this.amount(key) - taken;
            if (left == 0) amounts.remove(key); else amounts.put(key, left);
        }
        return taken;
    }
    /** Saved counts are authoritative even if capacity rules changed. Never truncate on load. */
    public void restore(K key, long amount) {
        if (amount > 0) amounts.merge(key, amount, (a, b) -> Math.addExact(a, b));
    }
    public long bytes(K key, long amount) {
        long unit = Math.max(1, unitsPerByte.applyAsLong(key));
        return amount / unit + (amount % unit == 0 ? 0 : 1);
    }
}
