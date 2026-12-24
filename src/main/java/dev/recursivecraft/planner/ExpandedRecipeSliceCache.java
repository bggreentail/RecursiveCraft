package dev.recursivecraft.planner;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Main-thread structural memo, owned by one reload-scoped catalog. Never caches stock quantities. */
public final class ExpandedRecipeSliceCache<K> {
    private record Key<K>(K target, Map<K, List<RecipeSpec<K>>> external,
            Map<K, String> choices, boolean manual, Set<K> componentCandidates) { }
    private final StructuralMemo<Key<K>,List<RecipeSpec<K>>> entries=new StructuralMemo<>(4);

    public List<RecipeSpec<K>> get(K target, Map<K, List<RecipeSpec<K>>> external,
            Map<K, String> choices, boolean manual, Set<K> componentCandidates,
            Supplier<List<RecipeSpec<K>>> compute) {
        var copied = new HashMap<K, List<RecipeSpec<K>>>();
        external.forEach((resource, recipes) -> copied.put(resource, List.copyOf(recipes)));
        var key = new Key<>(target, Map.copyOf(copied), Map.copyOf(choices), manual,
                Set.copyOf(componentCandidates));
        // Failed/truncated closures are never admitted. Catalog invalidation discards this instance.
        return entries.get(key,()->List.copyOf(compute.get()));
    }
}
