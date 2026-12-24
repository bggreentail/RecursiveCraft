package dev.recursivecraft.planner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Builds a bounded target-local recipe graph without expanding every member of
 * very large tags. The recipes retain their complete alternative lists; only
 * recursive dependency discovery is sampled.
 */
public final class TargetRecipeSlicer {
    private TargetRecipeSlicer() {
    }

    public static final class SliceLimitException extends RuntimeException {
        public SliceLimitException() { super("closure expansion did not converge within 96 passes"); }
        public SliceLimitException(int recipes, int limit) { super("closure recipes=" + recipes + " limit=" + limit); }
    }

    /** Keep direct choices for the UI, but descend only along permitted routes.
     * Unknown manual nodes retain their producers and stop before their inputs.
     * Stock must not truncate this closure: it can be consumed by another branch.
     */
    public static <K> List<RecipeSpec<K>> selectedSlice(Map<K,List<RecipeSpec<K>>> primary,
            Map<K,List<RecipeSpec<K>>> secondary, K target, Map<K,String> selections,
            boolean manual, int limit) {
        return selectedSlice(primary,secondary,target,selections,manual,limit,Map.of());
    }

    private static <K> List<RecipeSpec<K>> selectedSlice(Map<K,List<RecipeSpec<K>>> primary,
            Map<K,List<RecipeSpec<K>>> secondary,K target,Map<K,String> selections,
            boolean manual,int limit,Map<K,List<RecipeSpec<K>>> changes) {
        var pending = new ArrayDeque<K>();
        var visited = new HashSet<K>();
        var result = new java.util.LinkedHashMap<String,RecipeSpec<K>>();
        pending.add(target); visited.add(target);
        while (!pending.isEmpty()) {
            K output=pending.removeFirst();
            List<RecipeSpec<K>> candidates=changes.get(output);
            if(candidates==null)candidates=primary.getOrDefault(output,List.of());
            var more=secondary.getOrDefault(output,List.of());
            if(!more.isEmpty()){
                candidates=new ArrayList<>(candidates);
                candidates.addAll(more);
            }
            String selected=selections.get(output);
            // Moss pattern ids are content hashes. A replaced pattern cannot keep its
            // old saved choice as a gate for discovering the new pattern's inputs.
            if (selected != null && selected.startsWith("recursivecraft:manual/")) {
                String selectedId = selected;
                if (candidates.stream().noneMatch(recipe -> selectedId.equals(recipe.id()))) selected = null;
            }
            for (var recipe:candidates) {
                result.putIfAbsent(recipe.id(),recipe);
                if (result.size()>limit) throw new SliceLimitException(result.size(), limit);
                if (selected!=null && !selected.equals(recipe.id())) continue;
                if (manual && !output.equals(target) && selected==null) continue;
                for (var input:recipe.ingredients()) for (K alternative:input.alternatives())
                    if (visited.add(alternative)) pending.addLast(alternative);
            }
        }
        return List.copyOf(result.values());
    }

    /** Expand native ingredient predicates before deciding that a component variant has no producer. */
    public static <K> List<RecipeSpec<K>> selectedSliceExpanded(Map<K,List<RecipeSpec<K>>> primary,
            Map<K,List<RecipeSpec<K>>> secondary, K target, Map<K,String> selections,
            boolean manual, int limit, Function<List<RecipeSpec<K>>,List<RecipeSpec<K>>> expand) {
        return selectedSliceExpanded(primary, secondary, target, selections, manual, limit, expand, Function.identity());
    }
    public static <K> List<RecipeSpec<K>> selectedSliceExpanded(Map<K,List<RecipeSpec<K>>> primary,
            Map<K,List<RecipeSpec<K>>> secondary, K target, Map<K,String> selections,
            boolean manual, int limit, Function<List<RecipeSpec<K>>,List<RecipeSpec<K>>> expand,
            Function<Map<K,List<RecipeSpec<K>>>,Map<K,List<RecipeSpec<K>>>> lookup) {
        return selectedSliceExpanded(primary,secondary,target,selections,manual,limit,expand,lookup,false);
    }

    /** Exact lookup can keep the native pack read-only and overlay only
     * changed outputs. Component-relaxed lookup still needs the full index. */
    public static <K> List<RecipeSpec<K>> selectedSliceExpanded(Map<K,List<RecipeSpec<K>>> primary,
            Map<K,List<RecipeSpec<K>>> secondary,K target,Map<K,String> selections,boolean manual,int limit,
            Function<List<RecipeSpec<K>>,List<RecipeSpec<K>>> expand,
            Function<Map<K,List<RecipeSpec<K>>>,Map<K,List<RecipeSpec<K>>>> lookup,boolean exact) {
        var changes=new java.util.HashMap<K,List<RecipeSpec<K>>>();
        Map<K,List<RecipeSpec<K>>> byOutput=exact?primary:new java.util.HashMap<>(primary);
        var writable=exact?changes:byOutput;
        secondary.forEach((key,value)->{
            var combined=new ArrayList<>(primary.getOrDefault(key,List.of()));
            combined.addAll(value);writable.put(key,combined);
        });
        // Each pass can expose the producer of an ingredient accepted by a native
        // component predicate. The next pass then expands that producer's inputs.
        for(int pass=0;pass<96;pass++) {
            var sliced=selectedSlice(lookup.apply(byOutput),Map.of(),target,selections,manual,limit,changes);
            var expanded=expand.apply(sliced);
            if(expanded.size()!=sliced.size())throw new IllegalArgumentException("Ingredient expansion changed recipe count");
            if(expanded.equals(sliced))return sliced;
            for(int i=0;i<sliced.size();i++) {
                var oldRecipe=sliced.get(i);var newRecipe=expanded.get(i);
                if(oldRecipe.equals(newRecipe))continue;
                var recipes=new ArrayList<>(changes.getOrDefault(oldRecipe.output(),byOutput.get(oldRecipe.output())));
                for(int j=0;j<recipes.size();j++)if(recipes.get(j).id().equals(oldRecipe.id())){
                    recipes.set(j,newRecipe);writable.put(oldRecipe.output(),recipes);break;
                }
            }
        }
        throw new SliceLimitException();
    }

    /** Complete closure or an explicit complexity error; omitted producers are never raw leaves. */
    public static <K> List<RecipeSpec<K>> completeSlice(Map<K,List<RecipeSpec<K>>> primary,
            Map<K,List<RecipeSpec<K>>> secondary,K target,Set<K> stocked,Set<K> preferred,int limit) {
        var result=slice(primary,secondary,target,stocked,preferred,Integer.MAX_VALUE,Integer.MAX_VALUE,limit+1);
        if(result.size()>limit)throw new SliceLimitException();
        return result;
    }

    public static <K> List<RecipeSpec<K>> slice(
            Map<K, List<RecipeSpec<K>>> primaryByOutput,
            Map<K, List<RecipeSpec<K>>> secondaryByOutput,
            K target,
            Set<K> stocked,
            Set<K> preferred,
            int expandAllThreshold,
            int maxAlternatives,
            int maxRecipes) {
        if (target == null || maxRecipes < 1 || maxAlternatives < 1) return List.of();
        ArrayDeque<K> pending = new ArrayDeque<>();
        Set<K> visited = new HashSet<>();
        Set<String> recipeIds = new HashSet<>();
        List<RecipeSpec<K>> result = new ArrayList<>();
        pending.add(target);
        visited.add(target);
        while (!pending.isEmpty() && result.size() < maxRecipes) {
            K output = pending.removeFirst();
            List<RecipeSpec<K>> candidates = new ArrayList<>(
                    primaryByOutput.getOrDefault(output, List.of()));
            candidates.addAll(secondaryByOutput.getOrDefault(output, List.of()));
            for (RecipeSpec<K> recipe : candidates) {
                if (recipeIds.add(recipe.id())) {
                    result.add(recipe);
                    if (result.size() >= maxRecipes) break;
                }
                for (RecipeSpec.IngredientSpec<K> ingredient : recipe.ingredients()) {
                    for (K alternative : dependencies(
                            ingredient.alternatives(), primaryByOutput, secondaryByOutput,
                            stocked, preferred, expandAllThreshold, maxAlternatives)) {
                        if (visited.add(alternative)) pending.addLast(alternative);
                    }
                }
            }
        }
        return List.copyOf(result);
    }

    private static <K> List<K> dependencies(
            List<K> alternatives,
            Map<K, List<RecipeSpec<K>>> primaryByOutput,
            Map<K, List<RecipeSpec<K>>> secondaryByOutput,
            Set<K> stocked,
            Set<K> preferred,
            int expandAllThreshold,
            int maxAlternatives) {
        if (alternatives.size() <= expandAllThreshold) return alternatives;

        LinkedHashSet<K> selected = new LinkedHashSet<>();
        addMatching(selected, alternatives, preferred, maxAlternatives);
        addMatching(selected, alternatives, stocked, maxAlternatives);
        for (K alternative : alternatives) {
            if (selected.size() >= maxAlternatives) break;
            if (primaryByOutput.containsKey(alternative) || secondaryByOutput.containsKey(alternative)) {
                selected.add(alternative);
            }
        }
        if (selected.isEmpty() && !alternatives.isEmpty()) selected.add(alternatives.getFirst());
        return List.copyOf(selected);
    }

    private static <K> void addMatching(
            Set<K> result, List<K> alternatives, Set<K> candidates, int limit) {
        if (candidates.isEmpty()) return;
        for (K alternative : alternatives) {
            if (result.size() >= limit) return;
            if (candidates.contains(alternative)) result.add(alternative);
        }
    }
}
