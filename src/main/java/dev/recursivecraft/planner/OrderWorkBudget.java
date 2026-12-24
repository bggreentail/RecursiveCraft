package dev.recursivecraft.planner;

import java.util.function.LongSupplier;

/** Shared soft deadline and hard operation cap. An individual transaction is never interrupted. */
public final class OrderWorkBudget {
    private final LongSupplier clock;
    private final long deadline;
    private long remaining;
    private int dispatches;
    private OrderWorkBudget parent;
    private boolean admittedTransaction;

    public OrderWorkBudget(long nanos, long operations, int dispatches, LongSupplier clock) {
        this.clock = clock;
        deadline = clock == null ? 0 : clock.getAsLong() + nanos;
        remaining = Math.max(0, operations);
        this.dispatches = Math.max(0, dispatches);
    }
    /** Run by operation and dispatch limits only, without a wall-clock cutoff. */
    public static OrderWorkBudget withoutDeadline(long operations, int dispatches) {
        return new OrderWorkBudget(0, operations, dispatches, null);
    }
    public OrderWorkBudget child(long operations, int dispatches) {
        var child = clock == null ? withoutDeadline(operations, dispatches)
                : new OrderWorkBudget(Math.max(0,deadline-clock.getAsLong()),operations,dispatches,clock);
        child.parent=this;
        return child;
    }
    public boolean hasTime() { return (clock == null || clock.getAsLong() < deadline) && (parent==null || parent.hasTime()); }
    /** Admit before recipe/capability preparation. That preparation is part of
     * the first atomic transaction, not a reason to restart it next tick. */
    public OrderWorkBudget admitStep() {
        if (!hasTime()) return null;
        var step = child(Long.MAX_VALUE, Integer.MAX_VALUE);
        step.admittedTransaction = true;
        return step;
    }
    private long hardAllowance(long requested) {
        return Math.min(remaining, parent == null ? Math.max(0, requested) : parent.hardAllowance(requested));
    }
    public long allowance(long requested) {
        return admittedTransaction || hasTime() ? hardAllowance(requested) : 0;
    }
    public boolean beginOperation() {
        if (hardAllowance(1) == 0 || !(admittedTransaction || hasTime())) return false;
        admittedTransaction = false;
        return true;
    }
    public void used(long operations) { remaining -= Math.min(remaining, Math.max(0, operations)); if(parent!=null)parent.used(operations); }
    public boolean dispatch() {
        if (!(admittedTransaction || hasTime()) || !reserveDispatch()) return false;
        admittedTransaction = false;
        return true;
    }
    private boolean reserveDispatch() {
        if (dispatches <= 0 || parent != null && !parent.reserveDispatch()) return false;
        dispatches--;
        return true;
    }
    public boolean hasDispatchCapacity() {
        return dispatches > 0 && (parent == null || parent.hasDispatchCapacity());
    }
    public void releaseDispatch() {
        if (dispatches < Integer.MAX_VALUE) dispatches++;
        if (parent != null) parent.releaseDispatch();
    }
}
