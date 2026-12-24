package dev.recursivecraft.planner;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bulk transaction for deterministic recipes with a single output and no returned containers/tools. */
public final class BatchCrafting {
    private BatchCrafting() {}
    public interface Storage<K> {
        long extract(K key, long amount, boolean simulate);
        long insert(K key, long amount, boolean simulate);
    }
    public record Result(long operations, String error) {}

    public static <K> Result execute(Map<K, Long> inputs, K output, long perCraft,
            long requested, Storage<K> storage) {
        if (requested <= 0 || perCraft <= 0 || inputs.containsKey(output)) return new Result(0, "recipe_failed");
        long operations = Math.min(512, requested);
        operations = Math.min(operations, Long.MAX_VALUE / perCraft);
        for (long amount : inputs.values()) {
            if (amount <= 0) return new Result(0, "recipe_failed");
            operations = Math.min(operations, Long.MAX_VALUE / amount);
        }
        for (var input : inputs.entrySet()) {
            long available = storage.extract(input.getKey(), input.getValue() * operations, true);
            operations = Math.min(operations, available / input.getValue());
        }
        if (operations <= 0) return new Result(0, "waiting_inputs");
        operations = Math.min(operations, storage.insert(output, perCraft * operations, true) / perCraft);
        if (operations <= 0) return new Result(0, "network_full");
        Map<K, Long> extracted = new LinkedHashMap<>();
        for (var input : inputs.entrySet()) {
            long wanted = input.getValue() * operations;
            long taken = storage.extract(input.getKey(), wanted, false);
            if (taken > 0) extracted.put(input.getKey(), taken);
            if (taken != wanted) {
                extracted.forEach((key, amount) -> storage.insert(key, amount, false));
                return new Result(0, "inputs_changed");
            }
        }
        long expected = perCraft * operations;
        long inserted = storage.insert(output, expected, false);
        if (inserted != expected) {
            if (inserted > 0) storage.extract(output, inserted, false);
            extracted.forEach((key, amount) -> storage.insert(key, amount, false));
            return new Result(0, "transaction_rolled_back");
        }
        return new Result(operations, "");
    }
}
