package dev.recursivecraft.planner;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.function.Supplier;

/** Small exact LRU for large immutable keys. Avoids recursively hashing entire recipe catalogs. */
public final class StructuralMemo<K,V> {
    private record Entry<K,V>(K key,V value) {}
    private final ArrayDeque<Entry<K,V>> entries=new ArrayDeque<>();
    private final int maximum;
    public StructuralMemo(int maximum) {if(maximum<1)throw new IllegalArgumentException();this.maximum=maximum;}
    public V get(K key,Supplier<V> compute) {
        var iterator=entries.iterator();
        while(iterator.hasNext()) {
            var entry=iterator.next();
            if(entry.key().equals(key)) {iterator.remove();entries.addFirst(entry);return entry.value();}
        }
        V value=Objects.requireNonNull(compute.get());entries.addFirst(new Entry<>(key,value));
        while(entries.size()>maximum)entries.removeLast();return value;
    }
}
