package dev.recursivecraft.runtime;

import java.util.*;

/** Decide only within the exact recipe footprint. Unknown inventories and unbreakable blocks stay put. */
final class RitualClearance {
    enum Action { KEEP, PLACE, RECOVER, BLOCKED }
    private RitualClearance(){}
    static Action action(boolean matches,boolean air,boolean blockEntity,boolean permitted,
            float hardness,boolean fluid){
        if(!permitted||blockEntity)return Action.BLOCKED;
        if(matches)return Action.KEEP;
        if(air)return Action.PLACE;
        return hardness<0||!Float.isFinite(hardness)||fluid?Action.BLOCKED:Action.RECOVER;
    }
    interface Site<P,S>{S state(P position);boolean restore(P position,S state,boolean owned);}
    record Rollback<P,S>(Map<P,S> refundable,Set<P> removed){}
    /** Refund a paid placement only after it was really removed, and never also refund a restored old block. */
    static <P,S> Rollback<P,S> rollback(Map<P,S> previous,Map<P,S> placed,Site<P,S> site){
        var refundable=new LinkedHashMap<P,S>();var removed=new LinkedHashSet<P>();
        for(var entry:previous.entrySet()){
            var pos=entry.getKey();var before=entry.getValue();var paid=placed.get(pos);var actual=site.state(pos);
            boolean owned=paid!=null&&Objects.equals(actual,paid);
            boolean restored=Objects.equals(actual,before)||site.restore(pos,before,owned);
            if(restored){placed.remove(pos);if(owned)refundable.put(pos,paid);}
            else{removed.add(pos);if(!owned)placed.remove(pos);}
        }
        return new Rollback<>(Map.copyOf(refundable),Set.copyOf(removed));
    }
}
