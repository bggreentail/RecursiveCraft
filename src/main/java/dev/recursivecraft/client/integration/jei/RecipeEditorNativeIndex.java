package dev.recursivecraft.client.integration.jei;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/** Identity lookup for owned native recipes; old objects remain identifiable until disconnect. */
final class RecipeEditorNativeIndex<H, R, I> {
    private final Map<R, I> ids = new IdentityHashMap<>();
    private List<H> current = List.of();

    void rebuild(Iterable<H> holders, Function<H, R> recipe, Function<H, I> id, Predicate<I> owned) {
        var selected = new ArrayList<H>();
        for (H holder : holders) {
            I key = id.apply(holder);
            if (owned.test(key)) {
                ids.put(recipe.apply(holder),key);
                selected.add(holder);
            }
        }
        current = List.copyOf(selected);
    }
    I id(R recipe) { return ids.get(recipe); }
    List<H> current() { return current; }
    void clear() { ids.clear(); current = List.of(); }
}
