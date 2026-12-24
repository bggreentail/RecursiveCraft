package dev.recursivecraft.integration.ae2;

import java.util.function.LongUnaryOperator;

/** Keeps unstackable outputs within a provider's physical stack size. */
final class AeInsertionBatch {
    static final int MAX_CALLS = 128;

    static long insert(long amount, boolean singleItems, boolean simulate, LongUnaryOperator insert) {
        if (amount <= 0) return 0;
        // A simulation must probe total capacity once, not repeatedly count the same free slot.
        if (!singleItems || simulate || amount == 1) return insert.applyAsLong(amount);
        long returned = 0;
        for (int calls = 0; calls < MAX_CALLS && returned < amount; calls++) {
            long accepted;
            try {
                accepted = insert.applyAsLong(1);
            } catch (RuntimeException failure) {
                // Report already delivered books so the durable outbox cannot resend them.
                if (returned == 0) throw failure;
                break;
            }
            if (accepted <= 0) break;
            if (accepted != 1) throw new IllegalStateException("Invalid single-item insertion amount");
            returned++;
        }
        return returned;
    }

    private AeInsertionBatch() { }
}
