package dev.recursivecraft.search;

import java.util.concurrent.*;
import java.util.function.Supplier;

/** Poll-only publication: an unfinished or obsolete generation can never block a GUI frame. */
public final class DeferredGenerationSnapshot<T> {
    private long generation = Long.MIN_VALUE;
    private CompletableFuture<T> future;
    public boolean requested(long value) { return future != null && generation == value; }
    public void request(long value, Supplier<T> builder, Executor executor) {
        if (requested(value)) return;
        generation = value;
        future = CompletableFuture.supplyAsync(builder, executor);
    }
    public T ready(long value) {
        return requested(value) && future.isDone() && !future.isCompletedExceptionally() ? future.getNow(null) : null;
    }
    public boolean failed(long value) { return requested(value) && future.isCompletedExceptionally(); }
    public void clear() { generation = Long.MIN_VALUE; future = null; }
}
