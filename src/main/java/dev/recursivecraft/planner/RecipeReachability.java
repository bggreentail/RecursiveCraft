package dev.recursivecraft.planner;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Quantity-relaxed reachability. A reachable resource is not a feasible quantity proof. */
public final class RecipeReachability<K> {
    private final List<List<K>> outputs = new ArrayList<>();
    private final List<Integer> slotRecipes = new ArrayList<>();
    private final Map<K,List<Integer>> consumers = new HashMap<>();
    private final int[] requirements;
    private final Set<K> optimisticSeeds=new HashSet<>();

    public RecipeReachability(List<RecipeSpec<K>> recipes) {
        this(recipes,ignored->false);
    }

    /** Resources with non-exact matching are assumed available, never rejected.
     * This weakens negative proofs without enumerating live predicate matches. */
    public RecipeReachability(List<RecipeSpec<K>> recipes,java.util.function.Predicate<K> optimistic) {
        requirements = new int[recipes.size()];
        for (int r=0;r<recipes.size();r++) {
            var recipe=recipes.get(r);
            var produced=new LinkedHashSet<K>();
            produced.add(recipe.output());
            // Optimistic reachability includes possible outputs. It must never prove a
            // probabilistic route impossible merely because that route is not guaranteed.
            for(var side:recipe.byproducts())if(side.probabilityPpm()>0)produced.add(side.resource());
            outputs.add(List.copyOf(produced));
            for(K output:produced)if(optimistic.test(output))optimisticSeeds.add(output);
            requirements[r]=recipe.ingredients().size();
            for(var input:recipe.ingredients()) {
                int slot=slotRecipes.size();slotRecipes.add(r);
                for(K alternative:new HashSet<>(input.alternatives())) {
                    if(optimistic.test(alternative))optimisticSeeds.add(alternative);
                    consumers.computeIfAbsent(alternative,k->new ArrayList<>()).add(slot);
                }
            }
        }
    }

    /** Empty optional means interrupted analysis, never an unreachable proof to cache. */
    public Optional<Set<K>> calculate(Set<K> stocked,BooleanSupplier expired) {
        int[] pending=requirements.clone();
        boolean[] settled=new boolean[slotRecipes.size()];
        var reachable=new HashSet<>(stocked);
        reachable.addAll(optimisticSeeds);
        var queue=new ArrayDeque<>(reachable);
        for(int r=0;r<pending.length;r++)if(pending[r]==0)
            for(K output:outputs.get(r))if(reachable.add(output))queue.add(output);
        while(!queue.isEmpty()) {
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(expired.getAsBoolean())return Optional.empty();
            K resource=queue.removeFirst();
            for(int slot:consumers.getOrDefault(resource,List.of())) {
                if(settled[slot])continue;
                settled[slot]=true;
                int recipe=slotRecipes.get(slot);
                if(--pending[recipe]==0)
                    for(K output:outputs.get(recipe))if(reachable.add(output))queue.add(output);
            }
        }
        return expired.getAsBoolean()?Optional.empty():Optional.of(Set.copyOf(reachable));
    }

    /** A second, lazy pass for route suggestions only. No optimistic predicate seeds.
     * Slots are dispatched in FIFO order, so each selected input precedes its output.
     * A negative result here must never be used as an impossibility proof. */
    public record Origin(int order, int recipe) {}
    public Optional<Map<K,Origin>> firstSources(List<K> stock, java.util.function.IntPredicate eligible,
                                               BooleanSupplier expired) {
        int[] pending=requirements.clone();
        boolean[] settled=new boolean[slotRecipes.size()];
        var origins=new HashMap<K,Origin>();
        var queue=new ArrayDeque<K>();
        for(K key:stock) if(origins.putIfAbsent(key,new Origin(origins.size(),-1))==null)queue.add(key);
        int checks=0;
        while(!queue.isEmpty()) {
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(expired.getAsBoolean())return Optional.empty();
            for(int slot:consumers.getOrDefault(queue.removeFirst(),List.of())) {
                if((++checks&1023)==0 && expired.getAsBoolean())return Optional.empty();
                if(settled[slot])continue;
                settled[slot]=true;
                int r=slotRecipes.get(slot);
                if(--pending[r]!=0 || !eligible.test(r))continue;
                for(K key:outputs.get(r))if(!origins.containsKey(key)) {
                    origins.put(key,new Origin(origins.size(),r));
                    queue.addLast(key);
                }
            }
        }
        return expired.getAsBoolean()?Optional.empty():Optional.of(Collections.unmodifiableMap(origins));
    }

}
