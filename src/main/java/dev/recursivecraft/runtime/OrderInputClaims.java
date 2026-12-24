package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Protects unfinished earlier consumers of the same order-owned material. */
final class OrderInputClaims {
    private record Demand(long amount, long usesPerUnit) { }
    private final List<Map<CraftResource, List<Demand>>> steps;
    private final java.util.Set<Integer> growingSteps;
    private final List<CraftResource> outputs;

    private OrderInputClaims(List<Map<CraftResource, List<Demand>>> steps,
            java.util.Set<Integer> growingSteps, List<CraftResource> outputs) {
        this.steps = List.copyOf(steps);
        this.growingSteps = java.util.Set.copyOf(growingSteps);
        this.outputs = List.copyOf(outputs);
    }

    static OrderInputClaims of(List<OrderStep> orderSteps, List<RecipeSpec<CraftResource>> specs) {
        return of(orderSteps,specs,false);
    }
    static OrderInputClaims of(List<OrderStep> orderSteps, List<RecipeSpec<CraftResource>> specs,
            boolean ignoreComponents) {
        var claims = new ArrayList<Map<CraftResource, List<Demand>>>(orderSteps.size());
        var growing = new java.util.HashSet<Integer>();
        for (int index = 0; index < orderSteps.size(); index++) {
            OrderStep step = orderSteps.get(index);
            var spec = specs.get(index);
            Map<CraftResource, List<Demand>> inputs = new LinkedHashMap<>();
            if (!step.family().equals(JeiSelectionPlanning.FAMILY)) {
                if (spec == null) {
                    for (CraftResource resource : step.preferredIngredients())
                        inputs.computeIfAbsent(ignoreComponents ? ItemComponentMode.key(resource) : resource,
                                ignored -> new ArrayList<>()).add(new Demand(1, 1));
                } else for (int slot = 0; slot < spec.ingredients().size(); slot++) {
                    var ingredient = spec.ingredients().get(slot);
                    CraftResource chosen = slot < step.preferredIngredients().size()
                            ? step.preferredIngredients().get(slot) : null;
                    CraftResource preferred = chosen;
                    if (chosen == null || ingredient.alternatives().stream().noneMatch(value ->
                            ItemComponentMode.matches(value, preferred, ignoreComponents))) {
                        if (ingredient.alternatives().size() != 1) continue;
                        chosen = ingredient.alternatives().getFirst();
                    }
                    inputs.computeIfAbsent(ignoreComponents ? ItemComponentMode.key(chosen) : chosen,
                            ignored -> new ArrayList<>())
                            .add(new Demand(ingredient.amount(), ingredient.usesFor(chosen)));
                }
            }
            claims.add(inputs);
            long consumedPerOperation = inputs.getOrDefault(ignoreComponents
                    ? ItemComponentMode.key(step.output()) : step.output(), List.of()).stream()
                    .mapToLong(demand -> demand.usesPerUnit() == 1 ? demand.amount() : 0).sum();
            if (step.outputPerCraft() > consumedPerOperation && consumedPerOperation > 0)
                growing.add(index);
        }
        return new OrderInputClaims(claims, growing,
                orderSteps.stream().map(step -> ignoreComponents
                        ? ItemComponentMode.key(step.output()) : step.output()).toList());
    }

    boolean grows(int stepIndex, CraftResource resource) {
        return stepIndex >= 0 && stepIndex < steps.size()
                && growingSteps.contains(stepIndex)
                && outputs.get(stepIndex).equals(resource);
    }

    /** Allocate overlapping adult/any-bee predicates once against the real, exact cages. */
    Map<appeng.api.stacks.AEKey,Long> protectedBees(CraftOrder order,int activeStep) {
        var result=new LinkedHashMap<appeng.api.stacks.AEKey,Long>();
        var demands=new LinkedHashMap<CraftResource,Long>();
        for(int index=0;index<Math.min(activeStep,steps.size());index++) {
            long remaining=Math.max(0,order.steps().get(index).operations()-order.completedOperations(index)-order.inFlightOperations(index));
            if(remaining==0)continue;
            for(var entry:steps.get(index).entrySet())if(BeeResources.predicate(entry.getKey())||BeeResources.cage(entry.getKey()))for(var demand:entry.getValue()) {
                long units=remaining/demand.usesPerUnit()+(remaining%demand.usesPerUnit()==0?0:1);
                long count=units>Long.MAX_VALUE/demand.amount()?Long.MAX_VALUE:units*demand.amount();
                demands.merge(entry.getKey(),count,(a,b)->a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b);
            }
        }
        var actual=order.sandbox().entrySet().stream().filter(e->e.getKey() instanceof appeng.api.stacks.AEItemKey)
                .sorted(java.util.Comparator.comparing(e->dev.recursivecraft.integration.ae2.AeStorageAccess.resource(e.getKey()).wire())).toList();
        for(var demand:demands.entrySet().stream().sorted(java.util.Comparator.comparingInt(e->BeeResources.specificity(e.getKey()))).toList()) {
            long remaining=demand.getValue();
            for(var entry:actual)if(ItemComponentMode.matches(demand.getKey(),dev.recursivecraft.integration.ae2.AeStorageAccess.resource(entry.getKey()),false)) {
                long take=Math.min(remaining,Math.max(0,entry.getValue()-result.getOrDefault(entry.getKey(),0L)));
                if(take>0)result.merge(entry.getKey(),take,Long::sum);remaining-=take;if(remaining==0)break;
            }
        }return result;
    }

    long protectedAmount(CraftOrder order, int activeStep, CraftResource resource) {
        if (activeStep <= 0 || resource == null) return 0;
        long total = 0;
        for (int index = 0; index < Math.min(activeStep, steps.size()); index++) {
            List<Demand> demands = steps.get(index).get(resource);
            if (demands == null) continue;
            long remaining = Math.max(0, order.steps().get(index).operations()
                    - order.completedOperations(index) - order.inFlightOperations(index));
            if (remaining == 0) continue;
            for (Demand demand : demands) {
                long units = remaining / demand.usesPerUnit()
                        + (remaining % demand.usesPerUnit() == 0 ? 0 : 1);
                long amount = units > Long.MAX_VALUE / demand.amount()
                        ? Long.MAX_VALUE : units * demand.amount();
                total = total > Long.MAX_VALUE - amount ? Long.MAX_VALUE : total + amount;
            }
        }
        return total;
    }
}
