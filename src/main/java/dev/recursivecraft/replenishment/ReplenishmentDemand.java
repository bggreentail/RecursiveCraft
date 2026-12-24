package dev.recursivecraft.replenishment;

/** Shared bounded settings and historical delivery accounting. New crafting uses ReplenishmentCraftingState. */
public final class ReplenishmentDemand {
    public static final int MAX_AMOUNT = 4096;
    public static final int RULE_CAPACITY = 64;
    public int low = 16, target = 64, delivered;
    public boolean enabled, armed, once, checkNow = true;
    public long revision = 1;
    public String state = "monitoring";

    public void configure(int low, int target, boolean enabled) {
        if (low < 0 || low > target || target < 1 || target > MAX_AMOUNT)
            throw new IllegalArgumentException("0 <= L <= T <= 4096 required");
        this.low = low; this.target = target; this.enabled = enabled;
        revision++; armed = false; checkNow = true;
        state = enabled ? "monitoring" : "paused";
    }
    public int uncovered(int current, int inFlight) {
        return Math.max(0, target - (once ? delivered : current) - inFlight);
    }
    /** Stock triggers a cycle; outstanding work prevents prematurely clearing its latch. */
    public boolean craftingArmed(long stock,boolean busy) {
        if(!enabled){armed=false;return false;}
        if(stock<low)armed=true;
        if(stock>=target&&!busy)armed=false;
        return armed;
    }
    public boolean update(int current, int inFlight) {
        if (!enabled) { state = "paused"; return false; }
        if (once) {
            if (delivered >= target && inFlight == 0) { state = "completed"; return false; }
            armed = true;
        } else {
            // Initial/resume checks obey the same strict low water trigger; L=0 never auto-arms.
            if (current < low) armed = true;
            checkNow = false;
            if (current >= target && inFlight == 0) armed = false;
        }
        state = armed ? "replenishing" : "monitoring";
        return armed;
    }
    public void accept(int actual) {
        if (actual < 0 || actual > uncovered(0, 0) && once)
            throw new IllegalArgumentException("Invalid committed delivery");
        if (once) delivered += actual;
    }
}
