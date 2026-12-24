package dev.recursivecraft.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plans a bounded transaction without withdrawing any stock. Shared inputs spend one budget. */
final class VirtualRecipeBatch {
    static final int MAX_OPERATIONS = 512;

    record Demand<K>(List<K> alternatives, long amount) {
        Demand {
            alternatives = List.copyOf(alternatives);
            if (amount <= 0) throw new IllegalArgumentException("Nonpositive input amount");
        }
    }
    record Plan<K>(int operations, Map<K, Long> inputs, long experience) {}

    static <K> Plan<K> plan(List<Demand<K>> demands, Map<K, Long> stock,
            long experiencePerOperation, long experienceAvailable, long requested) {
        if (requested < 1 || experiencePerOperation < 0 || experienceAvailable < 0) return null;
        long maximum = Math.min(requested, MAX_OPERATIONS);
        if (experiencePerOperation > 0)
            maximum = Math.min(maximum, experienceAvailable / experiencePerOperation);
        for (var demand : demands) maximum = Math.min(maximum, Long.MAX_VALUE / demand.amount());
        int low = 1, high = (int) maximum;
        Plan<K> best = null;
        while (low <= high) {
            int operations = low + (high - low) / 2;
            var available = new LinkedHashMap<>(stock);
            var inputs = new LinkedHashMap<K, Long>();
            boolean affordable = true;
            for (var demand : demands) {
                long left = demand.amount() * operations;
                for (K key : demand.alternatives()) {
                    long amount = Math.min(left, Math.max(0, available.getOrDefault(key, 0L)));
                    if (amount == 0) continue;
                    inputs.merge(key, amount, Math::addExact);
                    available.put(key, available.get(key) - amount);
                    left -= amount;
                    if (left == 0) break;
                }
                if (left > 0) { affordable = false; break; }
            }
            if (affordable) {
                best = new Plan<>(operations, Map.copyOf(inputs), experiencePerOperation * operations);
                low = operations + 1;
            } else high = operations - 1;
        }
        return best;
    }
    private VirtualRecipeBatch() {}
}
