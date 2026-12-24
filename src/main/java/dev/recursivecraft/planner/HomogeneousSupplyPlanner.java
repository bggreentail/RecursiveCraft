package dev.recursivecraft.planner;

import java.util.*;
import java.util.function.*;

/** Bounded constructive proposal for homogeneous, consumable, single-output conversions.
 * Failure is UNKNOWN. No candidate, quantity bound or cycle edge is removed from the caller's search.
 * A batch chooses one actual material for every slot; tag members are never pooled inside a slot.
 */
public final class HomogeneousSupplyPlanner<K> {
    public record Conversion<K>(RecipeSpec<K> recipe,List<K> alternatives,long inputCount) {}
    public record Batch<K>(RecipeSpec<K> recipe,long operations,K input) {
        public PlanExecutionVerifier.Step<K> witness() {
            return new PlanExecutionVerifier.Step<>(recipe,operations,Math.multiplyExact(operations,recipe.outputCount()),
                    Collections.nCopies(recipe.ingredients().size(),input));
        }
    }
    private final Function<K,List<RecipeSpec<K>>> producers;
    private final ToIntFunction<K> rank;
    private final Comparator<K> order;
    private final Predicate<K> supported;
    private final BooleanSupplier expired;
    private final Map<K,Long> stock;
    private final Set<K> active=new HashSet<>();
    private final List<Batch<K>> batches=new ArrayList<>();
    private int work;
    private static final class Limit extends RuntimeException { Limit(){super(null,null,false,false);} }

    public HomogeneousSupplyPlanner(Function<K,List<RecipeSpec<K>>> producers,Map<K,Long> stock,
            ToIntFunction<K> rank,Comparator<K> order,Predicate<K> supported,BooleanSupplier expired) {
        this.producers=producers;this.stock=new HashMap<>(stock);this.rank=rank;
        this.order=order;this.supported=supported;this.expired=expired;
    }
    public static <K> Conversion<K> conversion(RecipeSpec<K> recipe) {
        if(!recipe.byproducts().isEmpty() || recipe.ingredients().isEmpty() || recipe.ingredients().size()>64)return null;
        var first=recipe.ingredients().getFirst();
        if(first.alternatives().size()>256)return null;
        var alternatives=new LinkedHashSet<>(first.alternatives());long count=0;
        try {
            for(var input:recipe.ingredients()) {
                if(input.alternatives().size()>256 || input.reusable()
                        || !alternatives.equals(new HashSet<>(input.alternatives())))return null;
                count=Math.addExact(count,input.amount());
            }
        } catch(ArithmeticException overflow){return null;}
        return new Conversion<>(recipe,List.copyOf(alternatives),count);
    }
    public Optional<List<Batch<K>>> propose(K target,long amount) {
        if(amount<=0)return Optional.empty();
        try {
            long required=Math.addExact(stock.getOrDefault(target,0L),amount);
            produce(target,amount);
            if(stock.getOrDefault(target,0L)<required || batches.isEmpty())return Optional.empty();
            return Optional.of(List.copyOf(batches));
        } catch(Limit | ArithmeticException unknown){return Optional.empty();}
    }
    private void tick() {
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        if(++work>4096 || expired.getAsBoolean())throw new Limit();
    }
    private void produce(K output,long amount) {
        tick();
        if(!supported.test(output) || active.contains(output))return;
        if(active.size()>=32)throw new Limit();
        long desired=Math.addExact(stock.getOrDefault(output,0L),amount);
        var routes=new ArrayList<Conversion<K>>();
        for(var recipe:producers.apply(output)) {
            tick();var route=conversion(recipe);
            if(route!=null)routes.add(route);
        }
        routes.sort(Comparator.comparingInt((Conversion<K> c)->c.alternatives().stream().mapToInt(rank).min().orElse(Integer.MAX_VALUE))
                .thenComparing(c->c.recipe().id()));
        active.add(output);
        try {
            for(var route:routes) {
                var alternatives=new ArrayList<>(route.alternatives());
                alternatives.sort(Comparator.<K>comparingInt(k->stock.getOrDefault(k,0L)>0?0:1)
                        .thenComparingInt(rank).thenComparing(order));
                for(K input:alternatives) {
                    tick();
                    if(active.contains(input) || !supported.test(input))continue;
                    long remaining=desired-stock.getOrDefault(output,0L);
                    if(remaining<=0)return;
                    long per=route.recipe().outputCount();
                    long count=remaining/per+(remaining%per==0?0:1);
                    long need=Math.multiplyExact(count,route.inputCount());
                    long have=stock.getOrDefault(input,0L);
                    if(have<need)produce(input,need-have);
                    count=Math.min(count,stock.getOrDefault(input,0L)/route.inputCount());
                    if(count<=0)continue;
                    if(batches.size()>=128)throw new Limit();
                    stock.put(input,Math.subtractExact(stock.getOrDefault(input,0L),Math.multiplyExact(count,route.inputCount())));
                    stock.put(output,Math.addExact(stock.getOrDefault(output,0L),Math.multiplyExact(count,per)));
                    batches.add(new Batch<>(route.recipe(),count,input));
                }
                if(stock.getOrDefault(output,0L)>=desired)return;
            }
        } finally {active.remove(output);}
    }
}
