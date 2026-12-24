package dev.recursivecraft.planner;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/** A bounded startup opportunity, not another executor or a hard limit on provider calls. */
public final class StartupPreloadWindow {
    private static final long MAX_SLICE_NANOS = 50_000_000L;

    private StartupPreloadWindow() { }

    /**
     * Wait briefly for opaque cache IO, then advance only on the caller's thread.
     * The total soft budget includes IO waiting. A provider which overruns its slice
     * cannot be interrupted here, but no further slice starts after the deadline.
     *
     * @return true when {@code unfinished} becomes false (completion or caller
     * cancellation); false when the window or bounded IO wait expires
     */
    public static boolean run(CompletableFuture<?> ready, BooleanSupplier unfinished,
            LongConsumer advance, long budgetNanos, long ioWaitNanos, LongSupplier clock)
            throws InterruptedException, ExecutionException {
        Objects.requireNonNull(ready);
        Objects.requireNonNull(unfinished);
        Objects.requireNonNull(advance);
        Objects.requireNonNull(clock);
        long started = clock.getAsLong();
        checkInterrupted();
        if (!unfinished.getAsBoolean()) return true;
        long remaining = remaining(started, budgetNanos, clock);
        if (remaining <= 0) return false;
        try {
            ready.get(Math.min(Math.max(0, ioWaitNanos), remaining), TimeUnit.NANOSECONDS);
        } catch (TimeoutException notReady) {
            return false;
        }
        while (true) {
            checkInterrupted();
            if (!unfinished.getAsBoolean()) return true;
            remaining = remaining(started, budgetNanos, clock);
            if (remaining <= 0) return false;
            advance.accept(Math.min(MAX_SLICE_NANOS, remaining));
        }
    }

    private static long remaining(long started, long budgetNanos, LongSupplier clock) {
        if (budgetNanos <= 0) return 0;
        // Subtract nanoTime readings rather than comparing absolute deadlines:
        // the subtraction remains valid across the signed nanoTime wraparound.
        long elapsed = clock.getAsLong() - started;
        return elapsed >= budgetNanos ? 0 : budgetNanos - Math.max(0, elapsed);
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException("Startup recipe preload interrupted");
    }
}
