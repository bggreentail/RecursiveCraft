package dev.recursivecraft.planner;

import java.util.Map;

/** No conversion between unrelated resource units or assumed machine processing speeds. */
public final class PlanQuality {
    private PlanQuality() {}

    public static <K> int compareMissing(Map<K,Long> left,Map<K,Long> right) {
        int kinds=Integer.compare(left.size(),right.size());
        if(kinds!=0)return kinds;
        if(!left.keySet().equals(right.keySet()))return 0;
        boolean less=false,more=false;
        for(K key:left.keySet()) {
            int cmp=Long.compare(left.get(key),right.get(key));
            less|=cmp<0;more|=cmp>0;
        }
        // Pareto dominance: one plan is better only when no resource shortage grows.
        return less==more?0:less?-1:1;
    }
}
