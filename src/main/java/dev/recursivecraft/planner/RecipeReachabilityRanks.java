package dev.recursivecraft.planner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** AND/OR Dijkstra: settle each ingredient on its cheapest alternative once. */
public final class RecipeReachabilityRanks {
    private RecipeReachabilityRanks() {}

    public static <K> Map<K, Integer> calculate(List<RecipeSpec<K>> recipes, Set<K> stocked) {
        return calculate(recipes,stocked,() -> false);
    }

    public static <K> Map<K,Integer> calculate(List<RecipeSpec<K>> recipes,Set<K> stocked,java.util.function.BooleanSupplier expired) {
        Set<K> outputs = new HashSet<>();
        recipes.forEach(recipe -> outputs.add(recipe.output()));
        Map<K, List<Ingredient<K>>> dependents = new HashMap<>();
        Map<K, Integer> ranks = new HashMap<>();
        PriorityQueue<Rank<K>> queue = new PriorityQueue<>(java.util.Comparator.comparingInt(Rank::value));
        for (RecipeSpec<K> recipe : recipes) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            if(expired.getAsBoolean())return Map.of();
            var pending = new Pending<>(recipe.output(), recipe.ingredients().size());
            if (pending.remaining == 0) offer(pending.output, 1, ranks, queue);
            for (var input : recipe.ingredients()) {
                var ingredient = new Ingredient<>(pending);
                for (K alternative : new HashSet<>(input.alternatives()))
                    dependents.computeIfAbsent(alternative, ignored -> new ArrayList<>()).add(ingredient);
            }
        }
        for (K resource : dependents.keySet())
            if (stocked.contains(resource) || !outputs.contains(resource)) offer(resource, 0, ranks, queue);
        for (K output : outputs) if (stocked.contains(output)) offer(output, 0, ranks, queue);
        while (!queue.isEmpty()) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            if(expired.getAsBoolean())return Map.of();
            Rank<K> rank = queue.poll();
            if (ranks.get(rank.resource()) != rank.value()) continue;
            for (var ingredient : dependents.getOrDefault(rank.resource(), List.of())) {
                if (ingredient.settled) continue;
                ingredient.settled = true;
                var recipe = ingredient.recipe;
                recipe.maximum = Math.max(recipe.maximum, rank.value());
                if (--recipe.remaining == 0) offer(recipe.output, recipe.maximum + 1, ranks, queue);
            }
        }
        return Map.copyOf(ranks);
    }
    private static <K> void offer(K resource, int rank, Map<K, Integer> ranks, PriorityQueue<Rank<K>> queue) {
        if (rank >= ranks.getOrDefault(resource, Integer.MAX_VALUE)) return;
        ranks.put(resource, rank);
        queue.add(new Rank<>(resource, rank));
    }
    private record Rank<K>(K resource, int value) {}
    private static final class Pending<K> {
        final K output;
        int remaining, maximum;
        Pending(K output, int remaining) { this.output=output; this.remaining=remaining; }
    }
    private static final class Ingredient<K> {
        final Pending<K> recipe;
        boolean settled;
        Ingredient(Pending<K> recipe) { this.recipe=recipe; }
    }
}
