package dev.recursivecraft.planner;

import java.util.function.LongSupplier;

/** Cooperative budget: one provider call cannot be preempted, but no second call starts after expiry. */
public final class PreloadBudget {
    private final LongSupplier clock;
    private final long deadline;
    private final int maximum;
    private int started;
    public PreloadBudget(int maximum,long nanos,LongSupplier clock) {
        this.clock=clock;this.maximum=Math.max(1,maximum);deadline=clock.getAsLong()+Math.max(1,nanos);
    }
    public boolean next() {
        if(started>=maximum || started>0 && clock.getAsLong()>=deadline)return false;
        started++;return true;
    }
    // Startup tick averages include world loading and this preloader's own work.
    // Feeding that average back into the budget starves cold indexing precisely at startup.
    public static long allowance(boolean playersPresent) {
        return playersPresent ? 30_000_000L : 50_000_000L;
    }
}
