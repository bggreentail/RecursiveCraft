package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Minimum external stock needed before a fixed order can run in its own inventory. */
final class OrderMaterialRequirements {
    private OrderMaterialRequirements() { }

    static Map<CraftResource,Long> branchSeeds(Map<CraftResource,Long> seeds,List<OrderStep> steps) {
        var used=new HashSet<CraftResource>();
        steps.forEach(step->{used.add(step.output());used.addAll(step.preferredIngredients());});
        var result=new LinkedHashMap<CraftResource,Long>();
        seeds.forEach((resource,amount)->{if(used.contains(resource))result.put(resource,amount);});
        return Map.copyOf(result);
    }

    static Map<CraftResource,Long> completionStock(CraftResource target,long count,
            Map<CraftResource,Long> seeds,RecipeSpec<CraftResource> selection) {
        var result=new LinkedHashMap<>(seeds);
        if(result.containsKey(target))result.merge(target,count,Math::addExact);
        if(selection!=null)for(var input:selection.ingredients()) {
            var resource=input.alternatives().getFirst();
            if(result.containsKey(resource))result.merge(resource,Math.multiplyExact(count,input.amount()),Math::addExact);
        }
        return Map.copyOf(result);
    }

    static Map<CraftResource, Long> calculate(List<OrderStep> steps, long[] completed,
            Map<CraftResource, Long> alreadyHeld,
            Function<OrderStep, RecipeSpec<CraftResource>> specs) {
        return calculate(steps,completed,alreadyHeld,specs,false);
    }
    static Map<CraftResource, Long> calculate(List<OrderStep> steps, long[] completed,
            Map<CraftResource, Long> alreadyHeld,
            Function<OrderStep, RecipeSpec<CraftResource>> specs, boolean ignoreComponents) {
        return calculate(steps,completed,alreadyHeld,specs,ignoreComponents,Map.of());
    }
    static Map<CraftResource, Long> calculate(List<OrderStep> steps, long[] completed,
            Map<CraftResource, Long> alreadyHeld,
            Function<OrderStep, RecipeSpec<CraftResource>> specs, boolean ignoreComponents,
            Map<CraftResource,Long> completionStock) {
        var resolved=new ArrayList<RecipeSpec<CraftResource>>(steps.size());
        var exactIngredients=new HashSet<CraftResource>();
        for(int index=0;index<steps.size();index++){
            var step=steps.get(index);
            var spec=(step.operations()-(completed==null?0:completed[index])>0
                    &&!step.family().equals(JeiSelectionPlanning.FAMILY))?specs.apply(step):null;
            resolved.add(spec);
            if(ignoreComponents&&spec!=null)for(var ingredient:spec.ingredients())
                if(!ingredient.alternatives().isEmpty()&&ingredient.alternatives().stream().allMatch(
                        value->value.kind()==CraftResource.Kind.ITEM&&!value.variant().isEmpty()))
                    exactIngredients.addAll(ingredient.alternatives());
        }
        Map<CraftResource, Long> balance = new LinkedHashMap<>();
        alreadyHeld.forEach((resource,amount)->balance.merge(identity(resource,ignoreComponents,exactIngredients),
                amount,Math::addExact));
        Map<CraftResource, Long> needed = new LinkedHashMap<>();
        var finiteUses = new FiniteUsePool();
        for (int index = 0; index < steps.size(); index++) {
            OrderStep step = steps.get(index);
            long remaining = step.operations() - (completed == null ? 0 : completed[index]);
            if (remaining <= 0) continue;
            if (step.family().equals(JeiSelectionPlanning.FAMILY)) continue;
            RecipeSpec<CraftResource> spec = resolved.get(index);
            // A live trade may charge multiple items per operation. Missing quotes
            // cannot use the legacy one-item-per-selected-slot fallback.
            if (spec == null && step.family().equals("recursivecraft:trade"))
                throw new IllegalStateException("error.recursivecraft.recipe_unavailable");
            Map<CraftResource, Long> perOperation = new LinkedHashMap<>();
            Map<CraftResource, Long> upfront = new LinkedHashMap<>();
            Map<CraftResource, Long> retained = new LinkedHashMap<>();
            Map<CraftResource, Long> returned = new LinkedHashMap<>();
            Map<FiniteUsePool.Key, Long> finiteSlots = new LinkedHashMap<>();
            if (spec != null) {
                for (int slot = 0; slot < spec.ingredients().size(); slot++) {
                    var ingredient = spec.ingredients().get(slot);
                    CraftResource chosen = slot < step.preferredIngredients().size()
                            ? step.preferredIngredients().get(slot) : null;
                    CraftResource preferred = chosen;
                    boolean exact=ingredient.alternatives().stream().allMatch(exactIngredients::contains);
                    boolean allowed = chosen != null && ingredient.alternatives().stream().anyMatch(
                            value -> ItemComponentMode.matches(value, preferred, ignoreComponents&&!exact));
                    if (!allowed) {
                        if (ingredient.alternatives().size() != 1)
                            throw new IllegalStateException("error.recursivecraft.recipe_unavailable");
                        chosen = ingredient.alternatives().getFirst();
                    }
                    long uses = ingredient.usesFor(chosen);
                    CraftResource key = identity(chosen,ignoreComponents,exactIngredients);
                    if (uses == 1) perOperation.merge(key, ingredient.amount(), Math::addExact);
                    else if (uses < Long.MAX_VALUE)
                        finiteSlots.merge(new FiniteUsePool.Key(key, uses), ingredient.amount(), Math::addExact);
                    else {
                        long units = Math.multiplyExact(ingredient.amount(), ceilDiv(remaining, uses));
                        upfront.merge(key, units, Math::addExact);
                        // An unlimited catalyst must be present before execution,
                        // but remains available to subsequent steps. Return it once
                        // per step, not once per operation (which would create stock).
                        if (uses == Long.MAX_VALUE) retained.merge(key, units, Math::addExact);
                    }
                }
            } else {
                // Older and virtual recipe families still expose the selected inputs.
                for (CraftResource input : step.preferredIngredients())
                    perOperation.merge(identity(input,ignoreComponents,exactIngredients), 1L, Math::addExact);
            }
            finiteSlots.forEach((key, slots) -> upfront.merge(key.resource(),
                    finiteUses.acquire(key.resource(), key.capacity(), slots, remaining), Math::addExact));
            returned.merge(identity(step.output(),ignoreComponents,exactIngredients),
                    step.outputPerCraft(), Math::addExact);
            if (spec != null) for (var output : spec.byproducts())
                if (output.probabilityPpm() == 1_000_000)
                    returned.merge(identity(output.resource(),ignoreComponents,exactIngredients),
                            output.amount(), Math::addExact);
            var affected = new java.util.LinkedHashSet<CraftResource>();
            affected.addAll(perOperation.keySet());
            affected.addAll(upfront.keySet());
            affected.addAll(returned.keySet());
            for (CraftResource resource : affected) {
                long stock = balance.getOrDefault(resource, 0L);
                long initial = upfront.getOrDefault(resource, 0L);
                long consumed = perOperation.getOrDefault(resource, 0L);
                long produced = returned.getOrDefault(resource, 0L);
                // An operation consumes before it returns output. The largest
                // prefix deficit is either the first or the final operation.
                long first = Math.addExact(initial, consumed);
                long last = Math.subtractExact(Math.addExact(initial,
                        Math.multiplyExact(remaining, consumed)),
                        Math.multiplyExact(remaining - 1, produced));
                long shortage = Math.max(0, Math.max(first, last) - stock);
                if (shortage > 0) needed.merge(resource, shortage, Math::addExact);
                long finalStock = Math.addExact(Math.addExact(stock, shortage),
                        Math.subtractExact(Math.multiplyExact(remaining, produced),
                                Math.addExact(initial, Math.multiplyExact(remaining, consumed))));
                balance.put(resource, Math.addExact(finalStock, retained.getOrDefault(resource, 0L)));
            }
        }
        var normalizedCompletion=new LinkedHashMap<CraftResource,Long>();
        completionStock.forEach((resource,amount)->normalizedCompletion.merge(
                identity(resource,ignoreComponents,exactIngredients),amount,Math::addExact));
        normalizedCompletion.forEach((key,amount)->{
            long deficit=Math.max(0,Math.subtractExact(amount,balance.getOrDefault(key,0L)));
            if(deficit>0)needed.merge(key,deficit,Math::addExact);
        });
        return Map.copyOf(needed);
    }

    private static long ceilDiv(long value, long divisor) {
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }

    private static CraftResource identity(CraftResource resource,boolean ignoreComponents,
            java.util.Set<CraftResource> exactIngredients){
        return ignoreComponents&&!exactIngredients.contains(resource)?ItemComponentMode.key(resource):resource;
    }
}
