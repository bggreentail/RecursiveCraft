package dev.recursivecraft.planner;

import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Reload-scoped, main-thread structural memo. Live world state and stock quantities never enter its value. */
public final class PreparedRecipeStructureCache<K, E, V> {
    private record Key<K, E>(K target, Map<String, E> external, Map<K, String> choices,
            Map<String, Long> amounts, boolean manual, boolean conversions, Set<K> componentKinds) {}
    private final StructuralMemo<Key<K,E>,V> entries;
    public PreparedRecipeStructureCache(){this(4);}
    public PreparedRecipeStructureCache(int capacity){entries=new StructuralMemo<>(capacity);}

    public V get(K target, Map<String, E> external, Map<K, String> choices, Map<String, Long> amounts,
            boolean manual, boolean conversions, Set<K> componentKinds, Supplier<V> compute) {
        var key = new Key<>(target, Map.copyOf(external), Map.copyOf(choices), Map.copyOf(amounts),
                manual, conversions, Set.copyOf(componentKinds));
        return entries.get(key,compute);
    }
}
