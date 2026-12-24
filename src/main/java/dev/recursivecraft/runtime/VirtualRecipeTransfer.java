package dev.recursivecraft.runtime;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.LongFunction;
import java.util.function.ToLongBiFunction;

/** Bounded storage IO: a partial transfer is owned immediately, never assumed to be complete. */
final class VirtualRecipeTransfer {
    static final int MAX_CALLS = 128;

    /** Keep retries small until the provider has demonstrated sustained successful transfers. */
    static final class BatchWindow {
        private int maximum=VirtualRecipeBatch.MAX_OPERATIONS, successes;
        long request(long requested) { return Math.min(requested,maximum); }
        void failed(long requested) {
            if(requested>1) {maximum=1;successes=0;}
        }
        void succeeded(int operations) {
            if(maximum<VirtualRecipeBatch.MAX_OPERATIONS&&operations==maximum&&++successes>=8) {
                maximum=Math.min(VirtualRecipeBatch.MAX_OPERATIONS,maximum*2);successes=0;
            }
        }
    }

    static <K> boolean extract(Map<K, Long> inputs, ToLongBiFunction<K, Long> extract,
            BiConsumer<K, Long> retain) {
        int calls = 0;
        for (var entry : inputs.entrySet()) {
            long left = entry.getValue();
            while (left > 0) {
                if (++calls > MAX_CALLS) return false;
                long taken = extract.applyAsLong(entry.getKey(), left);
                if (taken > 0) retain.accept(entry.getKey(), taken);
                if (taken <= 0 || taken > left) return false;
                left -= taken;
            }
        }
        return true;
    }

    static <T> T reserve(long requested, BooleanSupplier clearAborted, LongFunction<T> attempt) {
        // Includes abandoned refunds persisted by a previous version or an earlier tick.
        if (!clearAborted.getAsBoolean()) return null;
        T result = attempt.apply(requested);
        if (result != null || requested <= 1 || !clearAborted.getAsBoolean()) return result;
        // A large request may exceed the storage/XP provider's per-call transfer capacity.
        // The scheduler will retain and dispatch the rest after this whole recipe completes.
        return attempt.apply(1);
    }
    private VirtualRecipeTransfer() {}
}
