package dev.recursivecraft.runtime;

import dev.recursivecraft.network.CraftlinePayloads;
import java.util.IdentityHashMap;
import java.util.List;

/** Local immutable wire-view reuse; serialization and segmentation retain their existing contracts. */
final class PlanningPreviewNodes {
    private PlanningPreviewNodes() { }

    static List<CraftlinePayloads.TreeNodeView> encode(List<RecipeTreePlanning.Node> nodes) {
        var choices = new IdentityHashMap<RecipeTreePlanning.RecipeChoice, CraftlinePayloads.RecipeChoiceView>();
        return nodes.stream().map(node -> new CraftlinePayloads.TreeNodeView(
                node.id(), node.parent(), node.depth(), node.item().wire(),
                node.required(), node.available(), node.stockUsed(), node.missing(),
                node.operations(), node.outputPerCraft(), node.recipe(), node.family(),
                node.ingredientKey(), node.alternatives().stream().map(CraftResource::wire).toList(),
                node.recipes().stream().map(choice -> choices.computeIfAbsent(choice, ignored ->
                        new CraftlinePayloads.RecipeChoiceView(choice.recipe(), choice.family(),
                                choice.inputs().stream().map(CraftResource::wire).toList(), choice.inputAmounts(),
                                choice.outputCount(), choice.byproducts().stream().map(value ->
                                        new CraftlinePayloads.ExternalOutputView(value.resource().wire(), value.amount(),
                                                value.probabilityPpm())).toList()))).toList(),
                node.cycle(), node.pruned(), node.deferred())).toList();
    }
}
