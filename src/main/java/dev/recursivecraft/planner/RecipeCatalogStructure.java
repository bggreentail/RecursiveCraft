package dev.recursivecraft.planner;

import java.util.*;
import java.util.concurrent.CancellationException;

/** Registry-free catalog assembly; the same computation serves prefetch and foreground fallback. */
public record RecipeCatalogStructure<K>(List<RecipeSpec<K>> recipes,Set<K> cycles,long epoch) {
    public RecipeCatalogStructure {recipes=List.copyOf(recipes);cycles=Set.copyOf(cycles);}
    public static <K> RecipeCatalogStructure<K> build(List<RecipeSpec<K>> recipes) {
        long epoch=0xcbf29ce484222325L;
        for(var recipe:recipes.stream().sorted(Comparator.comparing(RecipeSpec::id)).toList()) {
            if(Thread.currentThread().isInterrupted())throw new CancellationException();
            epoch=(epoch^recipe.hashCode())*0x100000001b3L;
        }
        return new RecipeCatalogStructure<>(recipes,StronglyConnectedComponents.analyze(recipes).cyclic(),epoch);
    }
}
