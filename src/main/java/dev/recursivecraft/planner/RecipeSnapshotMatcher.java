package dev.recursivecraft.planner;

import java.util.HashSet;
import java.util.List;

/** Conservatively reconciles a display snapshot with authoritative recipes. */
public final class RecipeSnapshotMatcher {
    private RecipeSnapshotMatcher() { }

    public static <K> RecipeSpec<K> match(RecipeSpec<K> snapshot, List<RecipeSpec<K>> candidates) {
        List<RecipeSpec<K>> compatible = candidates.stream()
                .filter(value -> snapshot.output().equals(value.output()))
                .filter(value -> ingredientsMatch(snapshot, value, false)).toList();
        List<RecipeSpec<K>> exact = compatible.stream()
                .filter(value -> snapshot.outputCount() == value.outputCount())
                .filter(value -> snapshot.byproducts().equals(value.byproducts()))
                .filter(value -> ingredientsMatch(snapshot, value, true)).toList();
        if (!exact.isEmpty()) return exact.getFirst(); // Equivalent contents; caller keeps snapshot identity.
        // Only unambiguous quantities can be repaired. Never choose the first of
        // multiple recipes sharing inputs, or silently drop display-only outputs.
        return compatible.size() == 1 && snapshot.byproducts().equals(compatible.getFirst().byproducts())
                ? compatible.getFirst() : null;
    }

    private static <K> boolean ingredientsMatch(RecipeSpec<K> left, RecipeSpec<K> right, boolean quantities) {
        if (left.ingredients().size() != right.ingredients().size()) return false;
        boolean[] used = new boolean[right.ingredients().size()];
        for (var input : left.ingredients()) {
            int found = -1;
            for (int i = 0; i < used.length; i++) {
                var candidate = right.ingredients().get(i);
                if (!used[i] && (!quantities || input.alternatives().stream().allMatch(value -> input.usesFor(value) == candidate.usesFor(value)))
                        && (!quantities || input.amount() == candidate.amount())
                        && new HashSet<>(input.alternatives()).equals(new HashSet<>(candidate.alternatives()))) {
                    found = i;
                    break;
                }
            }
            if (found < 0) return false;
            used[found] = true;
        }
        return true;
    }
}
