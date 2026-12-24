package dev.recursivecraft.replenishment;

import dev.recursivecraft.runtime.CraftOrder;
import java.util.List;

/** Actual own orders and rejected output returns gate all new work, including after a reload. */
public final class ReplenishmentCraftingState {
    public record Demand(int current, int inFlight, int missing, boolean busy) {}
    private ReplenishmentCraftingState() {}
    public static Demand measure(int target, long stock, List<CraftOrder> orders, boolean returning) {
        return measure(target,stock,orders,0,returning);
    }
    public static Demand measure(int target, long stock, List<CraftOrder> orders, long returnedOutput, boolean returning) {
        int current=(int)Math.min(Integer.MAX_VALUE,Math.max(0,stock));
        long inFlight=Math.min(Integer.MAX_VALUE,Math.max(0,returnedOutput));
        for(var order:orders) inFlight=Math.min(Integer.MAX_VALUE,inFlight+order.requested());
        return new Demand(current,(int)inFlight,(int)Math.max(0,(long)target-current-inFlight),
                returning || !orders.isEmpty());
    }
}
