package dev.recursivecraft.client;

import java.util.*;
import java.util.function.Function;

/** Values belong to the current scene. No fixed-size LRU churn while traversing that scene. */
final class TreeSceneCache<T> {
    private final Map<String,T> values=new HashMap<>();
    private Set<String> keys=Set.of();
    void retain(Set<String> next) { keys=Set.copyOf(next); values.keySet().retainAll(keys); }
    T get(String key, Function<String,T> factory) {
        return keys.contains(key)?values.computeIfAbsent(key,factory):factory.apply(key);
    }
    boolean contains(String key) { return keys.contains(key); }
    void clearValues() { values.clear(); }
    void clear() { values.clear(); keys=Set.of(); }
    int size() { return values.size(); }
}
