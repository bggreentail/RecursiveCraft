package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Maps one visible first-level tree branch to its validated postorder steps. */
final class BranchOrderSelection {
    private BranchOrderSelection() { }

    static List<OrderStep> select(RecipeTreePlanning.Result plan, CraftResource resource, int occurrence) {
        if (plan == null || resource == null || occurrence < 0) return List.of();
        var children = new HashMap<Integer, List<RecipeTreePlanning.Node>>();
        for (var node : plan.nodes()) children.computeIfAbsent(node.parent(), ignored -> new ArrayList<>()).add(node);
        List<RecipeTreePlanning.Node> ordered = new ArrayList<>();
        for (var root : children.getOrDefault(-1, List.of())) visit(root, children, ordered);
        // The full tree may still be searching another branch or its root. In
        // that case its visible recipe nodes outnumber executable steps. Match
        // the completed nodes to the steps in postorder instead of requiring
        // the entire plan to be executable before selecting one ready branch.
        var indexedSteps = new HashMap<Integer, OrderStep>();
        int cursor = 0;
        for (var node : ordered) {
            if (cursor >= plan.steps().size()) break;
            if (hasDeferredDescendant(node, children)) continue;
            var step = plan.steps().get(cursor);
            if (matches(node, step)) {
                indexedSteps.put(node.id(), step);
                cursor++;
            }
        }
        int seen = 0; RecipeTreePlanning.Node branch = null;
        for (var node : plan.nodes()) if (node.depth() == 1 && node.item().equals(resource)) {
            if (seen++ == occurrence) { branch = node; break; }
        }
        if (branch == null || branch.recipe().isBlank() || branch.operations() <= 0) return List.of();
        var branchSteps = new ArrayList<RecipeTreePlanning.Node>();
        visit(branch, children, branchSteps);
        if (branchSteps.isEmpty() || !branchSteps.getLast().item().equals(resource)) return List.of();
        var result = new ArrayList<OrderStep>();
        for (var node : branchSteps) {
            var step = indexedSteps.get(node.id());
            if (step == null) return List.of();
            result.add(step);
        }
        return List.copyOf(result);
    }

    private static boolean matches(RecipeTreePlanning.Node node, OrderStep step) {
        var nodeRecipe = net.minecraft.resources.ResourceLocation.tryParse(node.recipe());
        var physical = dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(nodeRecipe);
        return node.item().equals(step.output()) && node.operations() == step.operations()
                && (node.recipe().equals(step.recipeId().toString())
                || physical != null && physical.equals(step.recipeId()));
    }

    private static boolean hasDeferredDescendant(RecipeTreePlanning.Node node,
            Map<Integer, List<RecipeTreePlanning.Node>> children) {
        if (node.deferred()) return true;
        for (var child : children.getOrDefault(node.id(), List.of()))
            if (hasDeferredDescendant(child, children)) return true;
        return false;
    }

    private static void visit(RecipeTreePlanning.Node node,
            Map<Integer, List<RecipeTreePlanning.Node>> children, List<RecipeTreePlanning.Node> output) {
        for (var child : children.getOrDefault(node.id(), List.of())) visit(child, children, output);
        if (!node.recipe().isBlank() && node.operations() > 0
                && !node.recipe().equals(RecipeTreePlanner.CYCLE_SEED_RECIPE.toString())) output.add(node);
    }
}
