package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.PlanExecutionVerifier.Step;
import dev.recursivecraft.planner.RecipeReachability.Origin;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Reconstruct an acyclic, ordered proposal on demand. The server still validates every batch. */
final class ForwardPlan {
    private ForwardPlan() {}
    static List<Step<CraftResource>> build(List<RecipeSpec<CraftResource>> recipes,
            Map<CraftResource,Origin> sources, Map<CraftResource,Long> stock,
            CraftResource target, long amount, Map<CraftResource,Long> floors, BooleanSupplier expired) {
        try {
            var demand=new HashMap<CraftResource,Long>(floors);
            demand.merge(target,amount,Math::addExact);
            if(!sources.keySet().containsAll(demand.keySet()) || sources.get(target).recipe()<0)return null;
            var pending=new TreeSet<CraftResource>(Comparator.comparingInt(k -> sources.get(k).order()));
            pending.addAll(demand.keySet());
            var reverse=new ArrayList<Step<CraftResource>>();
            int slots=0;
            while(!pending.isEmpty()) {
                if(expired.getAsBoolean())return null;
                var item=pending.pollLast();
                var origin=sources.get(item);
                long need=demand.get(item);
                if(origin.recipe()<0) {
                    if(stock.getOrDefault(item,0L)<need)return null;
                    continue;
                }
                var r=recipes.get(origin.recipe());
                long yieldCount=r.output().equals(item)?r.outputCount():0;
                for(var side:r.byproducts())if(side.resource().equals(item))
                    yieldCount=Math.addExact(yieldCount,side.amount());
                if(need<=0 || yieldCount<=0 || reverse.size()>=JointBatchPlan.PROGRAM_LIMIT
                        || (slots+=r.ingredients().size())>JointBatchPlan.MAX_CHOICES)return null;
                long times=1+(need-1)/yieldCount;
                var choices=new ArrayList<CraftResource>();
                // Only credit the output that caused this batch: a side output of
                // a later batch must never finance an earlier dependency.
                for(var input:r.ingredients()) {
                    CraftResource first=null;
                    int order=origin.order();
                    for(var alt:input.alternatives()) {
                        Origin source=sources.get(alt);
                        if(source!=null && source.order()<order) {
                            order=source.order();
                            first=alt;
                        }
                    }
                    if(first==null)return null;
                    choices.add(first);
                    demand.merge(first,Math.multiplyExact(times,input.amount()),Math::addExact);
                    pending.add(first);
                }
                reverse.add(new Step<>(r,times,Math.multiplyExact(times,r.outputCount()),List.copyOf(choices)));
            }
            Collections.reverse(reverse);
            return List.copyOf(reverse);
        } catch(ArithmeticException overflow) {return null;}
    }
}
