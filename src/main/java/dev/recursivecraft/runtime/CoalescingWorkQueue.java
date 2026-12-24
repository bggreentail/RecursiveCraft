package dev.recursivecraft.runtime;

import java.util.LinkedHashMap;
import java.util.function.LongSupplier;

/** Main-thread FIFO: replacing pending work never moves its owner to the back. */
public final class CoalescingWorkQueue<K> {
    private final LinkedHashMap<K, Runnable> pending = new LinkedHashMap<>();

    public void submit(K owner, Runnable work) { pending.put(owner, work); }
    public void cancel(K owner) { pending.remove(owner); }
    public int size() { return pending.size(); }
    public void clear() { pending.clear(); }

    public int drain(int maximum, long deadline, LongSupplier clock) {
        int limit = Math.min(maximum, pending.size());
        int completed = 0;
        while (completed < limit && clock.getAsLong() < deadline && !pending.isEmpty()) {
            var iterator = pending.entrySet().iterator();
            Runnable work = iterator.next().getValue();
            iterator.remove();
            work.run();
            completed++;
        }
        return completed;
    }
}
