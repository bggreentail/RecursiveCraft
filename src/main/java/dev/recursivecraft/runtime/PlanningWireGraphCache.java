package dev.recursivecraft.runtime;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;

/** Connection-owned recipe DTO memo; never retains quantities or executable results. */
final class PlanningWireGraphCache {
    record Encoded(List<CraftlinePayloads.ExternalRecipeView> recipes, Set<CraftResource> resources,
            Set<CraftResource> componentInsensitive) {}
    private record Key(List<RecipeSpec<CraftResource>> recipes, Set<CraftResource> stocked, Set<CraftResource> preferred) {}
    private final dev.recursivecraft.planner.StructuralMemo<Key,Encoded> entries=new dev.recursivecraft.planner.StructuralMemo<>(4);

    // Only one previous encoding per connection. Compare the actual recipe
    // and membership bits of all multi-choice inputs, not the entire ME stock.
    private record Row(RecipeSpec<CraftResource> spec,CraftlinePayloads.ExternalRecipeView view,
                       List<CraftResource> members) {}
    private Map<String,Row> previous=Map.of();
    private Set<CraftResource> lastStock=Set.of(),lastPreferred=Set.of();
    private boolean compatible(Row row, RecipeSpec<CraftResource> spec,Key now) {
        if(row==null || !row.spec().equals(spec))return false;
        for(var slot:spec.ingredients())if(slot.alternatives().size()>1)
            for(var x:slot.alternatives())
                if(lastStock.contains(x)!=now.stocked().contains(x)
                        || lastPreferred.contains(x)!=now.preferred().contains(x))return false;
        return true;
    }

    static List<CraftlinePayloads.ResourceAmount> stock(Encoded encoded, CraftResource target,
            Map<CraftResource, Long> liveStock, boolean ignoreComponents) {
        CraftResource targetKey = ItemComponentMode.key(target);
        return liveStock.entrySet().stream().filter(entry -> entry.getValue() > 0
                && (entry.getKey().equals(target) || encoded.resources().contains(entry.getKey())
                || ignoreComponents && (targetKey.equals(ItemComponentMode.key(entry.getKey()))
                || encoded.componentInsensitive().contains(ItemComponentMode.key(entry.getKey())))))
                .map(entry -> new CraftlinePayloads.ResourceAmount(entry.getKey().wire(), entry.getValue())).toList();
    }

    Encoded get(List<RecipeSpec<CraftResource>> specs, Set<CraftResource> stocked, Set<CraftResource> preferred) {
        var key = new Key(List.copyOf(specs), Set.copyOf(stocked), Set.copyOf(preferred));
        return entries.get(key,()->encode(key));
    }

    private Encoded encode(Key now) {
        var resources=new HashSet<CraftResource>();
        var recipes=new ArrayList<CraftlinePayloads.ExternalRecipeView>(now.recipes().size());
        var next=new HashMap<String,Row>();
        int reused=0;
        for(var spec:now.recipes()){
            var row=previous.get(spec.id());
            if(compatible(row,spec,now))reused++;
            else {
                var members=new ArrayList<CraftResource>();
                var slots=new ArrayList<CraftlinePayloads.ExternalIngredientView>();
                for(var input:spec.ingredients()){
                    var alts=input.alternatives().size()==1 ? input.alternatives()
                            :ClientPlanningService.wireAlternatives(input.alternatives(),now.stocked(),now.preferred());
                    members.addAll(alts);
                    slots.add(new CraftlinePayloads.ExternalIngredientView(alts.stream().map(CraftResource::wire).toList(),
                            input.amount(),input.usesPerUnit(),alts.stream().map(input::usesFor).toList()));
                }
                var view=new CraftlinePayloads.ExternalRecipeView(spec.id(),"planning",spec.output().wire(),
                        spec.outputCount(),List.copyOf(slots),spec.byproducts().stream().map(output ->
                            new CraftlinePayloads.ExternalOutputView(output.resource().wire(),output.amount(),output.probabilityPpm())).toList());
                row=new Row(spec,view,List.copyOf(members));
            }
            resources.add(spec.output());
            resources.addAll(row.members());
            recipes.add(row.view());
            next.put(spec.id(),row);
        }
        previous=next;lastStock=now.stocked();lastPreferred=now.preferred();
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC wire rows={} reused={} rebuilt={}",
                recipes.size(),reused,recipes.size()-reused);
        var encoded = new Encoded(List.copyOf(recipes), Set.copyOf(resources), resources.stream()
                .map(ItemComponentMode::key).collect(java.util.stream.Collectors.toUnmodifiableSet()));
        return encoded;
    }
}
