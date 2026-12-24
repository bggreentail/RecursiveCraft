package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;

/** Relax discovery without changing a recipe's actual output or explicit input components. */
final class ComponentRecipeSelection {
    private ComponentRecipeSelection() { }
    /** A recipe-button requests its declared product, not a mutable JEI display stack.
     * Never use this for inventory goals or for an unbound item search. */
    static CraftResource recipeButtonGoal(CraftResource display, List<RecipeSpec<CraftResource>> selected) {
        if (selected.stream().anyMatch(spec -> spec.output().equals(display))) return display;
        var outputs = selected.stream().map(RecipeSpec::output)
                .filter(output -> output.kind() == display.kind() && output.id().equals(display.id()))
                .distinct().toList();
        return outputs.size() == 1 ? outputs.getFirst() : display;
    }
    static Map<CraftResource,List<RecipeSpec<CraftResource>>> index(
            Map<CraftResource,List<RecipeSpec<CraftResource>>> exact, boolean ignore) {
        if (!ignore) return exact;
        var grouped = new HashMap<CraftResource,List<RecipeSpec<CraftResource>>>();
        exact.forEach((output, recipes) -> grouped.computeIfAbsent(ItemComponentMode.key(output),
                unused -> new ArrayList<>()).addAll(recipes));
        var result = new HashMap<>(exact);
        grouped.forEach((key, recipes) -> result.putIfAbsent(key, recipes.stream().distinct()
                .sorted(Comparator.comparing(RecipeSpec::id)).toList()));
        return Map.copyOf(result);
    }
    static CraftResource goal(CraftResource target, Set<CraftResource> exactOutputs, boolean ignore) {
        return ignore && !exactOutputs.contains(target) ? ItemComponentMode.key(target) : target;
    }
    static Map<CraftResource,net.minecraft.resources.ResourceLocation> choices(
            Map<CraftResource,net.minecraft.resources.ResourceLocation> source, CraftResource root,
            List<RecipeSpec<CraftResource>> recipes, boolean ignore) {
        if(!ignore)return source;
        var goals=new HashSet<CraftResource>();goals.add(root);
        var outputs=new HashSet<CraftResource>();
        for(var recipe:recipes) {
            outputs.add(recipe.output());
            if(JeiSelectionPlanning.isTarget(recipe.output()))
                recipe.ingredients().forEach(input->goals.addAll(input.alternatives()));
        }
        var result=new HashMap<>(source);
        source.forEach((key,id)->{
            var relaxed=goal(key,outputs,true);
            if(!key.equals(relaxed)&&goals.contains(relaxed))result.putIfAbsent(relaxed,id);
        });
        return Map.copyOf(result);
    }
    static ExternalRecipeSnapshot goals(ExternalRecipeSnapshot selection, Set<CraftResource> exactOutputs, boolean ignore) {
        if (!ignore || !selection.family().equals(JeiSelectionPlanning.FAMILY)) return selection;
        return new ExternalRecipeSnapshot(selection.id(), selection.family(), selection.output(), selection.outputCount(),
                selection.ingredients().stream().map(input -> new ExternalRecipeSnapshot.Ingredient(
                        input.alternatives().stream().map(r -> goal(r, exactOutputs, true)).distinct().toList(),
                        input.amount(), input.usesPerUnit(), input.alternativeUses())).toList(), selection.byproducts());
    }
}
