package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.planner.StronglyConnectedComponents;
import java.util.List;
import java.util.Set;

/** Cached iterative SCC preprocessing for the resource dependency graph. */
public final class RecipeGraphScc {
    private record Cached(List<RecipeSpec<CraftResource>> recipes, StronglyConnectedComponents.Components<CraftResource> analysis) {}
    private static final java.util.ArrayDeque<Cached> CACHE = new java.util.ArrayDeque<>();
    private RecipeGraphScc() {
    }

    // Only reuse the cyclic set, never stale membership or condensation edges.
    // If nobody consumes a changed output in either graph, no changed edge
    // can lie on any directed cycle. Anything else uses the original analysis.
    private record Fringe(List<RecipeSpec<CraftResource>> specs, Set<CraftResource> cyclic) {}
    private static volatile Fringe last;
    public static Set<CraftResource> cyclicResources(List<RecipeSpec<CraftResource>> recipes) {
        if(recipes.size()<128)return analyze(recipes).cyclic();
        var prior=last;
        if(prior!=null && prior.specs()==recipes)return prior.cyclic();
        Set<CraftResource> cyclic=prior!=null && unchangedCore(prior.specs(),recipes)
                ?prior.cyclic():analyze(recipes).cyclic();
        last=new Fringe(List.copyOf(recipes),cyclic);
        return cyclic;
    }
    private static boolean unchangedCore(List<RecipeSpec<CraftResource>> a,List<RecipeSpec<CraftResource>> b) {
        int from=0,i=a.size(),j=b.size();
        while(from<i && from<j && sameEdges(a.get(from),b.get(from)))from++;
        while(i>from && j>from && sameEdges(a.get(i-1),b.get(j-1))){i--;j--;}
        if(i==from && j==from)return true;
        if(i+j-2*from>256)return false;
        var changed=new java.util.HashSet<CraftResource>();
        for(int k=from;k<i;k++)changed.add(a.get(k).output());
        for(int k=from;k<j;k++)changed.add(b.get(k).output());
        return excludes(a,0,a.size(),changed) && excludes(b,from,j,changed);
    }
    private static boolean sameEdges(RecipeSpec<CraftResource> a,RecipeSpec<CraftResource> b) {
        return a==b || a.output().equals(b.output()) && a.ingredients().equals(b.ingredients());
    }
    private static boolean excludes(List<RecipeSpec<CraftResource>> list,int lo,int hi,Set<CraftResource> keys) {
        for(int k=lo;k<hi;k++){
            if((k&255)==0 && Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            for(var slot:list.get(k).ingredients())for(var x:slot.alternatives())if(keys.contains(x))return false;
        }
        return true;
    }

    static StronglyConnectedComponents.Components<CraftResource> analyze(List<RecipeSpec<CraftResource>> recipes) {
        synchronized (CACHE) {
            for (var entry : CACHE) if (entry.recipes().equals(recipes)) return entry.analysis();
        }
        var cycles = StronglyConnectedComponents.analyze(recipes);
        synchronized (CACHE) {
            CACHE.addFirst(new Cached(List.copyOf(recipes), cycles));
            while (CACHE.size() > 4) CACHE.removeLast();
        }
        return cycles;
    }
}
