package dev.recursivecraft.planner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Independent, conservative raw-cost lower bounds over every producer in a DAG.
 * Bounds are proofs only: executable recipes and their identities are untouched.
 */
public final class ReplacementRecipeDominance {
    private ReplacementRecipeDominance() {}
    public record Replacement<K>(String recipeId, Set<K> zeroStock) {}
    private record Bound<K>(Map<K,Long> raw, Set<K> guards, boolean multipleRoutes) {}

    public static <K> Map<String,List<Replacement<K>>> analyze(List<RecipeSpec<K>> candidates,
            Map<K,List<RecipeSpec<K>>> producers, Set<K> sideOutputs, BooleanSupplier expired) {
        if(sideOutputs==null || candidates.size()<2 || candidates.size()>128)return Map.of();
        var scan=new Scan<K>(producers,sideOutputs,expired);
        var bounds=new HashMap<String,Bound<K>>();var ids=new HashSet<String>();
        for(var recipe:candidates) {
            if(expired.getAsBoolean() || !ids.add(recipe.id()))return Map.of();
            var bound=scan.recipe(recipe,0);
            if(bound!=null)bounds.put(recipe.id(),bound);
        }
        if(scan.exhausted)return Map.of();
        var result=new HashMap<String,List<Replacement<K>>>();
        for(var worse:candidates) {
            var lower=bounds.get(worse.id());
            // Single-producer chains remain the responsibility of inline pruning.
            if(lower==null || !lower.multipleRoutes() || lower.guards().isEmpty())continue;
            var replacements=new ArrayList<Replacement<K>>();
            for(var better:candidates) {
                if(expired.getAsBoolean())return Map.of();
                var exact=bounds.get(better.id());
                if(exact==null || !exact.guards().isEmpty() || !better.output().equals(worse.output())
                        || better.outputCount()!=worse.outputCount())continue;
                if(exact.raw().entrySet().stream().allMatch(e->e.getValue()<=lower.raw().getOrDefault(e.getKey(),0L)))
                    replacements.add(new Replacement<>(better.id(),lower.guards()));
            }
            if(!replacements.isEmpty())result.put(worse.id(),List.copyOf(replacements));
        }
        return expired.getAsBoolean()?Map.of():Map.copyOf(result);
    }

    private static final class Scan<K> {
        private final Map<K,List<RecipeSpec<K>>> producers;
        private final Set<K> sideOutputs;
        private final BooleanSupplier expired;
        private final Map<K,Bound<K>> memo=new HashMap<>();
        private final Set<K> visiting=new HashSet<>(),rejected=new HashSet<>();
        private int visits;
        private boolean exhausted;
        Scan(Map<K,List<RecipeSpec<K>>> producers,Set<K> sideOutputs,BooleanSupplier expired) {
            this.producers=producers;this.sideOutputs=sideOutputs;this.expired=expired;
        }
        private boolean stop(int depth) {
            if(exhausted || depth>32 || ++visits>4096 || expired.getAsBoolean())exhausted=true;
            return exhausted;
        }
        private Bound<K> resource(K key,int depth) {
            if(stop(depth) || sideOutputs.contains(key) || rejected.contains(key))return null;
            var known=memo.get(key);if(known!=null)return known;
            var routes=producers.getOrDefault(key,List.of());
            if(routes.isEmpty())return new Bound<>(Map.of(key,1L),Set.of(),false);
            if(routes.size()>64 || !visiting.add(key))return null;
            try {
                Map<K,Long> common=null;var guards=new HashSet<K>();guards.add(key);
                boolean multiple=routes.size()>1;var ids=new HashSet<String>();
                for(var route:routes) {
                    if(route.outputCount()!=1 || !route.output().equals(key) || !ids.add(route.id())) {
                        rejected.add(key);return null;
                    }
                    var bound=recipe(route,depth);
                    if(bound==null){rejected.add(key);return null;}
                    // A resource is guaranteed only if ALL producers require it.
                    // Componentwise minima need not describe an actual recipe.
                    if(common==null)common=new HashMap<>(bound.raw());
                    else {
                        common.keySet().retainAll(bound.raw().keySet());
                        common.replaceAll((raw,amount)->Math.min(amount,bound.raw().get(raw)));
                    }
                    guards.addAll(bound.guards());multiple|=bound.multipleRoutes();
                    if(guards.size()>128){rejected.add(key);return null;}
                }
                var bound=new Bound<>(Map.copyOf(common),Set.copyOf(guards),multiple);
                memo.put(key,bound);return bound;
            } finally {visiting.remove(key);}
        }
        private Bound<K> recipe(RecipeSpec<K> recipe,int depth) {
            if(stop(depth) || !recipe.byproducts().isEmpty() || recipe.ingredients().isEmpty()
                    || recipe.ingredients().size()>32)return null;
            var raw=new HashMap<K,Long>();var guards=new HashSet<K>();boolean multiple=false;
            for(var input:recipe.ingredients()) {
                if(input.alternatives().size()!=1 || input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty())return null;
                var key=input.alternatives().getFirst();if(key.equals(recipe.output()))return null;
                var supply=resource(key,depth+1);if(supply==null)return null;
                try {
                    for(var e:supply.raw().entrySet())
                        raw.merge(e.getKey(),Math.multiplyExact(input.amount(),e.getValue()),Math::addExact);
                } catch(ArithmeticException overflow) {return null;}
                guards.addAll(supply.guards());multiple|=supply.multipleRoutes();
                if(raw.size()>128 || guards.size()>128)return null;
            }
            return new Bound<>(Map.copyOf(raw),Set.copyOf(guards),multiple);
        }
    }
}
