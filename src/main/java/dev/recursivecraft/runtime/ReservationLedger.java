package dev.recursivecraft.runtime;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Books each confirmed withdrawal before attempting the next provider call. */
final class ReservationLedger {
    @FunctionalInterface interface Transfer<K> { long move(K key, long amount); }
    private ReservationLedger() { }

    static <K> void reserve(Map<K, Long> requirements, Transfer<K> withdraw,
            BiConsumer<K, Long> credit, Supplier<Map<K, Long>> balances,
            Transfer<K> refund, BiConsumer<K, Long> debit, Runnable changed) {
        try {
            for (var entry : requirements.entrySet()) {
                long amount = withdraw.move(entry.getKey(), entry.getValue());
                if (amount > 0) {
                    credit.accept(entry.getKey(), amount);
                    changed.run();
                }
                if (amount != entry.getValue())
                    throw new IllegalStateException("order.recursivecraft.inputs_changed");
            }
        } catch (RuntimeException failure) {
            for (var entry : balances.get().entrySet()) {
                try {
                    long returned = refund.move(entry.getKey(), entry.getValue());
                    if (returned < 0 || returned > entry.getValue())
                        throw new IllegalStateException("Invalid reservation refund amount");
                    debit.accept(entry.getKey(), returned);
                    changed.run();
                } catch (RuntimeException refundFailure) {
                    if (refundFailure != failure) failure.addSuppressed(refundFailure);
                }
            }
            throw failure;
        }
    }
}
