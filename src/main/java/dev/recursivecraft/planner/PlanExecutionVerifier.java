package dev.recursivecraft.planner;

import java.math.BigInteger;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Independent check of concrete, deterministic, consumable-resource steps.
 * No saturation, recipe-ID merging, solver state, or assumption of a complete greedy scheduler.
 * Reuse and probabilistic recipes must use their own semantic validation path.
 */
public final class PlanExecutionVerifier {
    private PlanExecutionVerifier() { }
    public enum Status { VALID, INVALID, UNVERIFIED, UNSUPPORTED }
    public record Step<K>(RecipeSpec<K> recipe,long operations,long produced,List<K> choices) { }
    public record Result<K>(Status status,Map<K,Long> deficits) { }
    private record Flow<K>(Map<K,BigInteger> inputs,Map<K,BigInteger> outputs,long count) { }
    private static final BigInteger MAX=BigInteger.valueOf(Long.MAX_VALUE);

    public static <K> Result<K> verify(List<Step<K>> steps,Map<K,Long> stock,
            Map<K,Long> required,BooleanSupplier expired) {
        var flows=new ArrayList<Flow<K>>();
        var balance=new HashMap<K,BigInteger>();
        // Sparse exact deltas. Untouched positive stock never affects a deficit.
        // Preserve the public verifier's treatment of unrelated negative balances.
        stock.forEach((k,v)->{ if(v<0)balance.put(k,BigInteger.ZERO); });
        for(var step:steps) {
            if(expired.getAsBoolean())return result(Status.UNVERIFIED);
            var recipe=step.recipe();
            if(recipe==null||step.operations()<=0||step.choices().size()!=recipe.ingredients().size())
                return result(Status.INVALID);
            if(!BigInteger.valueOf(recipe.outputCount()).multiply(BigInteger.valueOf(step.operations()))
                    .equals(BigInteger.valueOf(step.produced())))return result(Status.INVALID);
            var inputs=new LinkedHashMap<K,BigInteger>();
            var outputs=new LinkedHashMap<K,BigInteger>();
            outputs.put(recipe.output(),BigInteger.valueOf(recipe.outputCount()));
            for(int i=0;i<recipe.ingredients().size();i++) {
                var input=recipe.ingredients().get(i);K chosen=step.choices().get(i);
                if(!input.alternatives().contains(chosen))return result(Status.INVALID);
                if(input.usesFor(chosen)!=1)return result(Status.UNSUPPORTED);
                inputs.merge(chosen,BigInteger.valueOf(input.amount()),BigInteger::add);
            }
            for(var side:recipe.byproducts()) {
                if(side.probabilityPpm()!=1_000_000)return result(Status.UNSUPPORTED);
                outputs.merge(side.resource(),BigInteger.valueOf(side.amount()),BigInteger::add);
            }
            BigInteger count=BigInteger.valueOf(step.operations());
            inputs.forEach((k,v)->balance.merge(k,v.multiply(count).negate(),BigInteger::add));
            outputs.forEach((k,v)->balance.merge(k,v.multiply(count),BigInteger::add));
            flows.add(new Flow<>(inputs,outputs,step.operations()));
        }
        var deficits=new LinkedHashMap<K,Long>();
        for(K key:required.keySet())balance.putIfAbsent(key,BigInteger.ZERO);
        // Keep original quantities, not final balances, for the separate ordering proof.
        var available=new HashMap<K,BigInteger>();
        for(var entry:balance.entrySet()) {
            K key=entry.getKey();
            BigInteger initial=BigInteger.valueOf(stock.getOrDefault(key,0L));
            if(initial.signum()!=0)available.put(key,initial);
            BigInteger shortage=BigInteger.valueOf(required.getOrDefault(key,0L))
                    .subtract(initial.add(entry.getValue()));
            if(shortage.signum()>0)deficits.put(key,shortage.min(MAX).longValueExact());
        }
        if(!deficits.isEmpty())return new Result<>(Status.INVALID,Map.copyOf(deficits));
        long[] remaining=flows.stream().mapToLong(Flow::count).toArray();
        int left=flows.size(),work=0;
        while(left>0) {
            boolean progressed=false;
            for(int i=0;i<flows.size();i++) {
                if(remaining[i]==0)continue;
                if(++work>100_000||expired.getAsBoolean())return result(Status.UNVERIFIED);
                var flow=flows.get(i);
                BigInteger batch=BigInteger.valueOf(remaining[i]);
                for(var input:flow.inputs().entrySet()) {
                    BigInteger have=available.getOrDefault(input.getKey(),BigInteger.ZERO);
                    if(have.compareTo(input.getValue())<0){batch=BigInteger.ZERO;break;}
                    BigInteger consumed=input.getValue().subtract(flow.outputs().getOrDefault(input.getKey(),BigInteger.ZERO));
                    if(consumed.signum()>0)batch=batch.min(have.subtract(input.getValue()).divide(consumed).add(BigInteger.ONE));
                }
                if(batch.signum()==0)continue;
                final BigInteger n=batch;
                flow.inputs().forEach((k,v)->available.merge(k,v.multiply(n).negate(),BigInteger::add));
                flow.outputs().forEach((k,v)->available.merge(k,v.multiply(n),BigInteger::add));
                remaining[i]-=batch.longValueExact();if(remaining[i]==0)left--;
                progressed=true;
            }
            // A stalled greedy ordering is NOT a proof of infeasibility.
            if(!progressed)return result(Status.UNVERIFIED);
        }
        return result(Status.VALID);
    }
    private static <K> Result<K> result(Status status){return new Result<>(status,Map.of());}
}
