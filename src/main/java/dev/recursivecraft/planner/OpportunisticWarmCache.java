package dev.recursivecraft.planner;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Bounded immutable-value prefetch. Reads never wait for background work; clear fences old work. */
public final class OpportunisticWarmCache<K,V> {
    private final int maximum;
    private final LinkedHashMap<K,Future<V>> entries=new LinkedHashMap<>(16,.75F,true);
    public OpportunisticWarmCache(int maximum) {
        if(maximum<1)throw new IllegalArgumentException("Invalid cache bound");
        this.maximum=maximum;
    }
    public synchronized void warm(K key,Supplier<V> immutableComputation,ExecutorService executor) {
        if(entries.containsKey(key))return;
        try {put(key,executor.submit(()->Objects.requireNonNull(immutableComputation.get())));}
        catch(RejectedExecutionException busy) { /* Optional work; foreground retains the original path. */ }
    }
    public synchronized V get(K key,Supplier<V> fallback) {
        var pending=entries.get(key);
        if(pending!=null && pending.isDone()) {
            try {return pending.get();}
            catch(CancellationException|ExecutionException unavailable) {entries.remove(key);}
            catch(InterruptedException interrupted) {Thread.currentThread().interrupt();throw new CancellationException();}
        }
        // A late warm result must never overwrite the foreground result.
        if(pending!=null)pending.cancel(true);
        entries.remove(key);
        V value=Objects.requireNonNull(fallback.get());
        put(key,CompletableFuture.completedFuture(value));
        return value;
    }
    public synchronized void clear() {entries.values().forEach(f->f.cancel(true));entries.clear();}
    private void put(K key,Future<V> value) {
        entries.put(key,value);
        while(entries.size()>maximum) {
            var iterator=entries.entrySet().iterator();var oldest=iterator.next();iterator.remove();oldest.getValue().cancel(true);
        }
    }
}
