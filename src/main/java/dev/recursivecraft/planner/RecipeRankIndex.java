package dev.recursivecraft.planner;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Catalog-only AND/OR rank index. Each calculation owns all counters and ranks. */
public final class RecipeRankIndex<K> {
    private final List<RecipeSpec<K>> recipes;
    private volatile Structure<K> structure;
    public RecipeRankIndex(List<RecipeSpec<K>> recipes){this.recipes=List.copyOf(recipes);}
    public record Result<K>(Map<K,Integer> resources,Map<RecipeSpec<K>,Integer> recipes) {}
    /** Catalog-only consumers for other analyses; never exposes rank counters. */
    public Optional<List<RecipeSpec<K>>> consumingRecipes(K resource,BooleanSupplier expired) {
        var ready=index(expired);if(ready==null)return Optional.empty();
        int[] slots=ready.consumers().get(resource);if(slots==null)return Optional.of(List.of());
        var seen=new HashSet<Integer>();var result=new ArrayList<RecipeSpec<K>>();int checks=0;
        for(int slot:slots) {
            if((checks++&127)==0 && stopped(expired))return Optional.empty();
            int owner=ready.owners()[slot];if(seen.add(owner))result.add(recipes.get(owner));
        }
        return stopped(expired)?Optional.empty():Optional.of(List.copyOf(result));
    }
    private record Structure<K>(Set<K> outputs,Map<K,int[]> consumers,int[] owners,int[] requirements) {}
    private record Rank<K>(K resource,int value) {}

    private static boolean stopped(BooleanSupplier expired) {
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        return expired.getAsBoolean();
    }
    private Structure<K> index(BooleanSupplier expired) {
        if(stopped(expired))return null;
        var ready=structure;if(ready!=null)return ready;
        var outputs=new HashSet<K>();var consumers=new HashMap<K,List<Integer>>();
        var owners=new ArrayList<Integer>();int[] requirements=new int[recipes.size()];
        for(int i=0;i<recipes.size();i++) {
            if(stopped(expired))return null;
            var recipe=recipes.get(i);outputs.add(recipe.output());requirements[i]=recipe.ingredients().size();
            for(var input:recipe.ingredients()) {
                if(stopped(expired))return null;
                int slot=owners.size();owners.add(i);
                for(K alternative:new HashSet<>(input.alternatives()))
                    consumers.computeIfAbsent(alternative,k->new ArrayList<>()).add(slot);
            }
        }
        var frozen=new HashMap<K,int[]>();
        for(var entry:consumers.entrySet()) {
            if(stopped(expired))return null;
            frozen.put(entry.getKey(),entry.getValue().stream().mapToInt(Integer::intValue).toArray());
        }
        ready=new Structure<>(Collections.unmodifiableSet(outputs),Collections.unmodifiableMap(frozen),
                owners.stream().mapToInt(Integer::intValue).toArray(),requirements);
        if(stopped(expired))return null;
        // Duplicate concurrent builds are harmless; only complete immutable structures escape.
        structure=ready;return ready;
    }
    public Optional<Result<K>> calculate(Set<K> stocked,int unreachable,BooleanSupplier expired) {
        return calculate(stocked,unreachable,expired,true);
    }
    /** Stock-rooted ordering hint only; absence is not an infeasibility proof. */
    public Optional<Result<K>> calculateStockRooted(Set<K> stocked,int unreachable,BooleanSupplier expired) {
        return calculate(stocked,unreachable,expired,false);
    }
    private Optional<Result<K>> calculate(Set<K> stocked,int unreachable,BooleanSupplier expired,boolean rawLeaves) {
        if(unreachable<1)throw new IllegalArgumentException("unreachable rank must be positive");
        var index=index(expired);if(index==null)return Optional.empty();
        int[] pending=index.requirements().clone(),maximum=new int[recipes.size()],recipeRanks=new int[recipes.size()];
        Arrays.fill(recipeRanks,unreachable);boolean[] settled=new boolean[index.owners().length];
        var ranks=new HashMap<K,Integer>();var queue=new PriorityQueue<Rank<K>>(Comparator.comparingInt(Rank::value));
        for(int i=0;i<pending.length;i++)if(pending[i]==0) {
            recipeRanks[i]=1;offer(recipes.get(i).output(),1,ranks,queue);
        }
        // As in RecipeReachabilityRanks, raw inputs are optimistic rank-zero leaves.
        // This table orders routes; it never proves current inventory sufficient.
        for(K resource:index.consumers().keySet()) {
            if(stopped(expired))return Optional.empty();
            if(stocked.contains(resource)||rawLeaves&&!index.outputs().contains(resource))offer(resource,0,ranks,queue);
        }
        for(K output:index.outputs())if(stocked.contains(output))offer(output,0,ranks,queue);
        while(!queue.isEmpty()) {
            if(stopped(expired))return Optional.empty();
            var rank=queue.poll();if(ranks.get(rank.resource())!=rank.value())continue;
            int[] slots=index.consumers().get(rank.resource());if(slots==null)continue;
            for(int slot:slots) {
                if(settled[slot])continue;
                settled[slot]=true;int recipe=index.owners()[slot];
                maximum[recipe]=Math.max(maximum[recipe],rank.value());
                if(--pending[recipe]==0) {
                    recipeRanks[recipe]=Math.min(unreachable,maximum[recipe]+1);
                    offer(recipes.get(recipe).output(),maximum[recipe]+1,ranks,queue);
                }
            }
        }
        Map<RecipeSpec<K>,Integer> byRecipe=rawLeaves?new HashMap<>():new IdentityHashMap<>();
        for(int i=0;i<recipes.size();i++) {
            if(stopped(expired))return Optional.empty();
            byRecipe.put(recipes.get(i),recipeRanks[i]);
        }
        if(stopped(expired))return Optional.empty();
        return Optional.of(new Result<>(Collections.unmodifiableMap(ranks),Collections.unmodifiableMap(byRecipe)));
    }
    private static <K> void offer(K resource,int rank,Map<K,Integer> ranks,PriorityQueue<Rank<K>> queue) {
        if(rank>=ranks.getOrDefault(resource,Integer.MAX_VALUE))return;
        ranks.put(resource,rank);queue.add(new Rank<>(resource,rank));
    }
}
