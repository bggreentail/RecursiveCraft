package dev.recursivecraft.planner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Unit-conserving variant components with one raw origin. RecipeSpec-native proof;
 * no arbitrary representative is chosen for a closed cycle or multiple origins.
 */
public final class VariantSetPruning {
    private VariantSetPruning() {}
    public record Use<K>(RecipeSpec<K> recipe,RecipeSpec.IngredientSpec<K> input) {}
    public record Index<K>(Map<K,List<RecipeSpec<K>>> producers,Map<K,List<Use<K>>> consumers,Set<K> sides) {}
    public record Elimination<K>(Set<K> zeroStock,K retained) {}

    public static <K> Index<K> index(List<RecipeSpec<K>> recipes,BooleanSupplier expired) {
        if(recipes.size()>8192)return null;
        var producers=new HashMap<K,List<RecipeSpec<K>>>();var consumers=new HashMap<K,List<Use<K>>>();
        var sides=new HashSet<K>();int slots=0;
        for(var recipe:recipes) {
            if(expired.getAsBoolean() || recipe.byproducts().size()>65536-slots)return null;
            slots+=recipe.byproducts().size();
            for(var side:recipe.byproducts())sides.add(side.resource());
            producers.computeIfAbsent(recipe.output(),k->new ArrayList<>()).add(recipe);
            for(var input:recipe.ingredients()) {
                if(expired.getAsBoolean() || input.alternatives().size()>65536-slots)return null;
                slots+=input.alternatives().size();
                var use=new Use<>(recipe,input);
                for(var resource:Set.copyOf(input.alternatives()))consumers.computeIfAbsent(resource,k->new ArrayList<>()).add(use);
            }
        }
        producers.replaceAll((key,value)->List.copyOf(value));consumers.replaceAll((key,value)->List.copyOf(value));
        return expired.getAsBoolean()?null:new Index<>(Map.copyOf(producers),Map.copyOf(consumers),Set.copyOf(sides));
    }

    public static <K> List<Elimination<K>> analyze(Index<K> index,Set<K> group,BooleanSupplier expired) {
        if(index==null || group.size()<2 || group.size()>64)return List.of();
        var edges=new HashMap<K,Set<K>>();
        // Uses retain the exact catalog objects. Avoid repeatedly hashing every
        // ingredient of a large consumer recipe when checking internal edges.
        Set<RecipeSpec<K>> conversions=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        var blocked=new HashSet<K>();
        for(var member:group) {
            if(expired.getAsBoolean())return List.of();
            edges.computeIfAbsent(member,k->new HashSet<>());
            var producers=index.producers().getOrDefault(member,List.of());
            if(index.sides().contains(member) || producers.size()>64){blocked.add(member);continue;}
            for(var recipe:producers) {
                if(expired.getAsBoolean())return List.of();
                K source=source(recipe,index,group);
                if(source==null){blocked.add(member);continue;}
                conversions.add(recipe);
                edges.get(member).add(source);edges.computeIfAbsent(source,k->new HashSet<>()).add(member);
            }
        }
        var seen=new HashSet<K>();var result=new ArrayList<Elimination<K>>();
        for(var member:group) {
            if(!seen.add(member))continue;
            var component=new HashSet<K>();var pending=new ArrayDeque<K>();pending.add(member);
            while(!pending.isEmpty()) {
                if(expired.getAsBoolean())return List.of();
                K next=pending.removeFirst();component.add(next);
                for(var neighbor:edges.get(next))if(seen.add(neighbor))pending.addLast(neighbor);
            }
            if(component.size()<2 || component.stream().anyMatch(blocked::contains))continue;
            var origins=component.stream().filter(k->!index.producers().containsKey(k)).toList();
            if(origins.size()!=1)continue;
            K retained=origins.getFirst();component.remove(retained);
            boolean exclusive=true;
            for(var variant:component) {
                for(var use:index.consumers().getOrDefault(variant,List.of())) {
                    if(expired.getAsBoolean())return List.of();
                    // A conversion inside this component is its own legitimate
                    // exact consumer. All other uses must accept the entire group.
                    if(conversions.contains(use.recipe()))continue;
                    var input=use.input();
                    if(input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty()
                            || !group.equals(Set.copyOf(input.alternatives()))) {exclusive=false;break;}
                }
                if(!exclusive)break;
            }
            if(exclusive)result.add(new Elimination<>(Set.copyOf(component),retained));
        }
        return expired.getAsBoolean()?List.of():List.copyOf(result);
    }

    /** Exactly one unit of one member enters; exactly one member leaves.
     * Optional extra inputs are non-produced raw resources outside the group.
     */
    private static <K> K source(RecipeSpec<K> recipe,Index<K> index,Set<K> group) {
        if(recipe.outputCount()!=1 || !recipe.byproducts().isEmpty() || recipe.ingredients().isEmpty()
                || recipe.ingredients().size()>32)return null;
        K source=null;var extra=new HashMap<K,Long>();
        for(var input:recipe.ingredients()) {
            if(input.alternatives().size()!=1 || input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty())return null;
            K key=input.alternatives().getFirst();
            if(group.contains(key)) {
                if(source!=null || input.amount()!=1)return null;
                source=key;
            } else {
                if(index.producers().containsKey(key) || index.sides().contains(key))return null;
                try {extra.merge(key,input.amount(),Math::addExact);}
                catch(ArithmeticException overflow){return null;}
            }
        }
        return source;
    }
}
