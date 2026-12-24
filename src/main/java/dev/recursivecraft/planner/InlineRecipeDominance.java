package dev.recursivecraft.planner;

import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Independent RecipeSpec implementation of a restricted composite-input proof.
 * Only direct raw recipes replace expanded chains. No executable recipe is rewritten.
 */
public final class InlineRecipeDominance {
    private InlineRecipeDominance() {}
    public record Replacement<K>(String recipeId, Set<K> zeroStock) {}
    private record Profile<K>(Map<K,Long> raw, Set<K> intermediates, long operations) {}

    /** Null means the side-output scan was incomplete; callers must not use it. */
    public static <K> Set<K> sideOutputs(List<RecipeSpec<K>> recipes,BooleanSupplier expired) {
        if(recipes.size()>8192)return null;
        var outputs=new HashSet<K>();int scanned=0;
        for(var recipe:recipes) {
            if(expired.getAsBoolean() || recipe.byproducts().size()>65536-scanned)return null;
            scanned+=recipe.byproducts().size();
            for(var output:recipe.byproducts())outputs.add(output.resource());
        }
        return expired.getAsBoolean()?null:Set.copyOf(outputs);
    }

    public static <K> Map<String,List<Replacement<K>>> analyze(List<RecipeSpec<K>> recipes,
            Map<K,List<RecipeSpec<K>>> byOutput,Set<K> sideOutputs,BooleanSupplier expired) {
        if(sideOutputs==null || recipes.size()<2 || recipes.size()>128)return Map.of();
        var expansion=new Expansion<K>(byOutput,sideOutputs,expired);
        var profiles=new HashMap<String,Profile<K>>();var ids=new HashSet<String>();
        for(var recipe:recipes) {
            if(expired.getAsBoolean() || !ids.add(recipe.id()))return Map.of();
            var profile=expansion.recipe(recipe,0);
            if(profile!=null)profiles.put(recipe.id(),profile);
        }
        if(expansion.exhausted)return Map.of();
        var result=new HashMap<String,List<Replacement<K>>>();
        for(var worse:recipes) {
            var consumed=profiles.get(worse.id());
            if(consumed==null || consumed.intermediates().isEmpty())continue;
            var replacements=new ArrayList<Replacement<K>>();
            for(var better:recipes) {
                if(expired.getAsBoolean())return Map.of();
                var needed=profiles.get(better.id());
                if(needed==null || !needed.intermediates().isEmpty()
                        || !better.output().equals(worse.output()) || better.outputCount()!=worse.outputCount()
                        || needed.operations()>=consumed.operations())continue;
                if(needed.raw().entrySet().stream().allMatch(e->e.getValue()<=consumed.raw().getOrDefault(e.getKey(),0L)))
                    replacements.add(new Replacement<>(better.id(),consumed.intermediates()));
            }
            if(!replacements.isEmpty())result.put(worse.id(),List.copyOf(replacements));
        }
        return expired.getAsBoolean()?Map.of():Map.copyOf(result);
    }

    private static final class Expansion<K> {
        private final Map<K,List<RecipeSpec<K>>> byOutput;
        private final Set<K> sideOutputs;
        private final BooleanSupplier expired;
        private final Map<K,Profile<K>> memo=new HashMap<>();
        private final Set<K> visiting=new HashSet<>(),rejected=new HashSet<>();
        private int visits;
        private boolean exhausted;
        private Expansion(Map<K,List<RecipeSpec<K>>> byOutput,Set<K> sideOutputs,BooleanSupplier expired) {
            this.byOutput=byOutput;this.sideOutputs=sideOutputs;this.expired=expired;
        }
        private boolean stop(int depth) {
            if(exhausted || depth>32 || ++visits>2048 || expired.getAsBoolean())exhausted=true;
            return exhausted;
        }
        private Profile<K> resource(K key,int depth) {
            if(stop(depth) || sideOutputs.contains(key) || rejected.contains(key))return null;
            var known=memo.get(key);if(known!=null)return known;
            var producers=byOutput.getOrDefault(key,List.of());
            if(producers.isEmpty())return new Profile<>(Map.of(key,1L),Set.of(),0);
            if(producers.size()!=1 || producers.getFirst().outputCount()!=1
                    || !producers.getFirst().output().equals(key) || !visiting.add(key))return null;
            var profile=recipe(producers.getFirst(),depth);
            visiting.remove(key);
            if(profile==null){rejected.add(key);return null;}
            var intermediates=new HashSet<>(profile.intermediates());intermediates.add(key);
            if(intermediates.size()>128){rejected.add(key);return null;}
            var result=new Profile<>(profile.raw(),Set.copyOf(intermediates),profile.operations());
            memo.put(key,result);return result;
        }
        private Profile<K> recipe(RecipeSpec<K> recipe,int depth) {
            if(stop(depth) || !recipe.byproducts().isEmpty() || recipe.ingredients().isEmpty()
                    || recipe.ingredients().size()>32)return null;
            var raw=new HashMap<K,Long>();var intermediates=new HashSet<K>();long operations=1;
            for(var input:recipe.ingredients()) {
                if(input.alternatives().size()!=1 || input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty())return null;
                K key=input.alternatives().getFirst();if(key.equals(recipe.output()))return null;
                var supply=resource(key,depth+1);if(supply==null)return null;
                try {
                    for(var entry:supply.raw().entrySet())
                        raw.merge(entry.getKey(),Math.multiplyExact(input.amount(),entry.getValue()),Math::addExact);
                    operations=Math.addExact(operations,Math.multiplyExact(input.amount(),supply.operations()));
                } catch(ArithmeticException overflow) {return null;}
                intermediates.addAll(supply.intermediates());
                if(raw.size()>128 || intermediates.size()>128)return null;
            }
            return new Profile<>(Map.copyOf(raw),Set.copyOf(intermediates),operations);
        }
    }
}
