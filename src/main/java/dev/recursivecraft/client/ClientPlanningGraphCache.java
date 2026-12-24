package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.planner.ResidentRecipeGraphs;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;

/** Main-thread transport state; graph decoding is lazy and runs exclusively on the planner worker. */
final class ClientPlanningGraphCache {
    private Object connection;
    private final Map<String,CraftResource> parsedResources=Collections.synchronizedMap(new LinkedHashMap<>(16,.75F,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,CraftResource> entry){return size()>131_072;}
    });
    private final ResidentRecipeGraphs<CraftlinePayloads.ExternalRecipeView, RecipeSpec<CraftResource>> graphs =
            ResidentRecipeGraphs.incremental(CraftlinePayloads.ExternalRecipeView::id,
                    value->value.toSpec(wire->parsedResources.computeIfAbsent(wire,CraftResource::parse)),
                    dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES);
    private final ResidentRecipeGraphs<CraftlinePayloads.ResourceAmount, CraftlinePayloads.ResourceAmount> stocks =
            new ResidentRecipeGraphs<>(CraftlinePayloads.ResourceAmount::resource, java.util.function.Function.identity(), 65_536);
    record Resolved(CraftlinePayloads.PlanningSnapshot snapshot,
            ResidentRecipeGraphs<CraftlinePayloads.ExternalRecipeView, RecipeSpec<CraftResource>>.Graph graph) {}

    Resolved resolve(CraftlinePayloads.PlanningSnapshot snapshot, Object currentConnection) {
        if (connection != currentConnection) { clear(); connection = currentConnection; }
        var graph = snapshot.graphId().equals(ResidentRecipeGraphs.NONE) ? graphs.prepare(snapshot.recipes())
                : graphs.accept(new ResidentRecipeGraphs.Update<>(snapshot.graphId(), snapshot.graphBase(),
                        snapshot.recipes(), snapshot.removedRecipes(), snapshot.recipeOrder()));
        var stock = snapshot.stockId().equals(ResidentRecipeGraphs.NONE) ? stocks.prepare(snapshot.stock())
                : stocks.accept(new ResidentRecipeGraphs.Update<>(snapshot.stockId(), snapshot.stockBase(),
                        snapshot.stock(), snapshot.removedStock(), snapshot.stockOrder()));
        if (graph == null || stock == null) return null;
        return new Resolved(snapshot.materialized(graph.values(), stock.values()), graph);
    }

    void clear() { graphs.clear(); stocks.clear();parsedResources.clear(); connection = null; }

}
