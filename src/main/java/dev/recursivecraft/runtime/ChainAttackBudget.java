package dev.recursivecraft.runtime;

import java.util.HashSet;
import java.util.Set;

/** One attack owns one shared target set and launch budget; there is no generation limit. */
public final class ChainAttackBudget<T> {
    private final int limit;
    private int launched;
    private final boolean repeat;
    private final java.util.Map<T,Integer> flying = new java.util.HashMap<>();
    private final Set<T> claimed = new HashSet<>(), completed = new HashSet<>();
    public ChainAttackBudget(T root, int limit) { this(root,Math.max(0,limit),false); }
    public ChainAttackBudget(T root, int limit, boolean repeat) { this.limit=limit; this.repeat=repeat; markHit(root); }
    public boolean available(T target) { return repeat || !claimed.contains(target); }
    public boolean reserve(T target) {
        if (!available(target) || !launch()) return false;
        return claim(target);
    }
    /** Spend a launch before its hovering effect has selected a target. */
    public boolean launch() {
        if (limit >= 0 && launched >= limit) return false;
        if (launched < Integer.MAX_VALUE) launched++; return true;
    }
    /** A launched effect acquires one target without charging a second launch. */
    public boolean claim(T target) {
        if(repeat){flying.merge(target,1,Integer::sum);return true;}
        return claimed.add(target);
    }
    public int priority(T target) { return flying.containsKey(target)?2:completed.contains(target)?1:0; }
    public boolean retarget(T previous, T replacement) {
        if(repeat){release(previous);return claim(replacement);}
        if (completed.contains(previous) || !claimed.contains(previous) || claimed.contains(replacement)) return false;
        claimed.remove(previous); claimed.add(replacement); return true;
    }
    public void markHit(T target) {
        if (repeat) { release(target); completed.add(target); }
        else { claimed.add(target); completed.add(target); }
    }
    public void release(T target) { if (repeat) flying.computeIfPresent(target,(key,count)->count>1?count-1:null); }
    public int launched() { return launched; }
    public int remaining() { return limit < 0 ? Integer.MAX_VALUE : limit - launched; }
}
