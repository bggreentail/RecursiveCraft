package dev.recursivecraft.runtime;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Validate each distinct drawn circle once; discovery must not require stocked bowls. */
final class RitualCircleRecipes {
    static <T, K> List<T> select(Collection<T> recipes, Function<T, K> circle,
            Predicate<T> automatable, Predicate<T> shapeMatches) {
        var shapes = new HashMap<K, Boolean>();
        return recipes.stream().filter(automatable)
                .filter(recipe -> shapes.computeIfAbsent(circle.apply(recipe), ignored -> shapeMatches.test(recipe)))
                .toList();
    }
}
