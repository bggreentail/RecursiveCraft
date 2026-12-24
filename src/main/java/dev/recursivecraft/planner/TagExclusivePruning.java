package dev.recursivecraft.planner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Conservative, catalog-local proofs for bypassing an exclusively tagged conversion.
 * Independently implemented for RecipeSpec; no virtual tag nodes or catalog mutation.
 */
public final class TagExclusivePruning {
    private TagExclusivePruning() {}

    public record Index<K>(Map<K,List<RecipeSpec<K>>> producers, Map<K,Set<K>> exclusive,
            Set<K> sideOutputs) {}

    /** Null means unproved (budget/size), never a partially indexed catalog. */
    public static <K> Index<K> index(List<RecipeSpec<K>> recipes, BooleanSupplier expired) {
        if(recipes.size()>8192)return null;
        var producers=new HashMap<K,List<RecipeSpec<K>>>();
        var exclusive=new HashMap<K,Set<K>>();var blocked=new HashSet<K>();var sides=new HashSet<K>();
        int slots=0;
        for(var recipe:recipes) {
            if(expired.getAsBoolean())return null;
            if(recipe.byproducts().size()>65536-slots)return null;
            slots+=recipe.byproducts().size();
            for(var side:recipe.byproducts())sides.add(side.resource());
            producers.computeIfAbsent(recipe.output(),k->new ArrayList<>()).add(recipe);
            for(var input:recipe.ingredients()) {
                if(expired.getAsBoolean() || input.alternatives().size()>65536-slots)return null;
                slots+=input.alternatives().size();
                var group=Set.copyOf(input.alternatives());
                boolean unsupported=group.size()<2 || group.size()>64 || input.usesPerUnit()!=1
                        || !input.alternativeUses().isEmpty();
                for(var resource:group) {
                    var prior=exclusive.putIfAbsent(resource,group);
                    if(unsupported || prior!=null && !prior.equals(group))blocked.add(resource);
                }
            }
        }
        blocked.forEach(exclusive::remove);
        producers.replaceAll((key,value)->List.copyOf(value));
        return expired.getAsBoolean()?null:new Index<>(Map.copyOf(producers),Map.copyOf(exclusive),Set.copyOf(sides));
    }

    /** Each producer must have a retained raw member that can replace its conversion.
     * The caller also checks zero initial/current stock and explicit choices.
     */
    public static <K> Map<K,List<Set<K>>> analyze(Index<K> index, Set<K> group, BooleanSupplier expired) {
        if(index==null || group.size()<2 || group.size()>64)return Map.of();
        var result=new HashMap<K,List<Set<K>>>();
        for(var resource:group) {
            if(expired.getAsBoolean())return Map.of();
            if(!group.equals(index.exclusive().get(resource)) || index.sideOutputs().contains(resource))continue;
            var producers=index.producers().getOrDefault(resource,List.of());
            if(producers.isEmpty() || producers.size()>64)continue;
            var witnesses=new ArrayList<Set<K>>();
            for(var recipe:producers) {
                if(expired.getAsBoolean())return Map.of();
                if(recipe.outputCount()!=1 || !recipe.byproducts().isEmpty()
                        || recipe.ingredients().isEmpty() || recipe.ingredients().size()>32)break;
                var raw=new HashMap<K,Long>();boolean safe=true;
                for(var input:recipe.ingredients()) {
                    if(input.alternatives().size()!=1 || input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty()) {safe=false;break;}
                    K key=input.alternatives().getFirst();
                    if(index.producers().containsKey(key) || index.sideOutputs().contains(key)) {safe=false;break;}
                    try { raw.merge(key,input.amount(),Math::addExact); }
                    catch(ArithmeticException overflow) {safe=false;break;}
                }
                if(!safe)break;
                var retained=new HashSet<>(raw.keySet());retained.retainAll(group);
                if(retained.isEmpty())break;
                witnesses.add(Set.copyOf(retained));
            }
            if(witnesses.size()==producers.size())result.put(resource,List.copyOf(witnesses));
        }
        return expired.getAsBoolean()?Map.of():Map.copyOf(result);
    }
}
