package dev.recursivecraft.runtime;

import java.util.*;

/** Inventory amounts, not availability promises: the server checks competing branches. */
public final class PlanningAlternativeStock {
    private PlanningAlternativeStock() { }
    public static Map<String,Long> amounts(Map<CraftResource,Long> stock,List<String> choices,boolean ignoreComponents) {
        var totals = new HashMap<CraftResource,Long>();
        stock.forEach((resource,amount) -> totals.merge(ignoreComponents ? ItemComponentMode.key(resource) : resource,
                Math.max(0,amount),(a,b) -> Long.MAX_VALUE-a < b ? Long.MAX_VALUE : a+b));
        var result = new HashMap<String,Long>();
        for (String choice : choices) {
            CraftResource resource = CraftResource.parse(choice);
            result.put(choice,resource == null ? 0 : ignoreComponents && resource.variant().isEmpty() && ItemComponentMode.canIgnore(resource)
                    ? totals.getOrDefault(ItemComponentMode.key(resource),0L) : BeeResources.amount(stock,resource));
        }
        return Map.copyOf(result);
    }
    public static List<String> sorted(List<String> choices,Map<String,Long> amounts) {
        // Stable ties keep the existing recipe/catalogue order.
        return choices.stream().sorted(Comparator.comparingLong((String id) -> amounts.getOrDefault(id,0L)).reversed()).toList();
    }
}
