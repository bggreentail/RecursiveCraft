package dev.recursivecraft.runtime;

import java.util.function.BooleanSupplier;
import java.util.function.LongUnaryOperator;

/** Account for the actual insertion, after world removal succeeds. */
final class FluidPickup {
    record Result(boolean removed, long remaining) { }
    static Result collect(long sourceAmount, BooleanSupplier removeBlock, LongUnaryOperator insert) {
        if (!removeBlock.getAsBoolean()) return new Result(false, 0);
        long accepted = sourceAmount == 0 ? 0 : insert.applyAsLong(sourceAmount);
        return new Result(true, Math.max(0, sourceAmount - accepted));
    }
}
