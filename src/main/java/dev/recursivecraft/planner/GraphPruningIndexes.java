package dev.recursivecraft.planner;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.Function;

/** Lazy, immutable catalog indexes and structural proofs. The owner bounds catalog lifetime;
 * stocks, choices, ranks and pruning decisions never enter this cache.
 */
public final class GraphPruningIndexes<K> {
    private final List<RecipeSpec<K>> recipes;
    private final AtomicReference<TagExclusivePruning.Index<K>> tags=new AtomicReference<>();
    private final AtomicReference<VariantSetPruning.Index<K>> variants=new AtomicReference<>();
    private final AtomicReference<Set<K>> sides=new AtomicReference<>();
    private final Proofs<K,InlineRecipeDominance.Replacement<K>> inlineProofs=new Proofs<>();
    private final Proofs<K,ReplacementRecipeDominance.Replacement<K>> replacementProofs=new Proofs<>();

    public GraphPruningIndexes(List<RecipeSpec<K>> recipes) {this.recipes=List.copyOf(recipes);}
    public record Access<T>(T value,boolean built) {}

    public Access<TagExclusivePruning.Index<K>> tags(BooleanSupplier expired) {
        return obtain(tags,()->TagExclusivePruning.index(recipes,expired),expired);
    }
    public Access<VariantSetPruning.Index<K>> variants(BooleanSupplier expired) {
        return obtain(variants,()->VariantSetPruning.index(recipes,expired),expired);
    }
    public Access<Set<K>> sides(BooleanSupplier expired) {
        return obtain(sides,()->InlineRecipeDominance.sideOutputs(recipes,expired),expired);
    }

    /** Builders must use this catalog and immutable proof records only; never stock or selections. */
    public Access<Map<String,List<InlineRecipeDominance.Replacement<K>>>> inlineProofs(K target,
            BooleanSupplier expired,Function<BooleanSupplier,Map<String,List<InlineRecipeDominance.Replacement<K>>>> build) {
        return inlineProofs.obtain(target,expired,build);
    }
    public Access<Map<String,List<ReplacementRecipeDominance.Replacement<K>>>> replacementProofs(K target,
            BooleanSupplier expired,Function<BooleanSupplier,Map<String,List<ReplacementRecipeDominance.Replacement<K>>>> build) {
        return replacementProofs.obtain(target,expired,build);
    }

    private static final class Proofs<K,P> {
        private record Snapshot<K,P>(Map<K,Map<String,List<P>>> entries,int weight) {}
        private final AtomicReference<Snapshot<K,P>> snapshot=new AtomicReference<>(new Snapshot<>(Map.of(),0));
        private Access<Map<String,List<P>>> obtain(K target,BooleanSupplier expired,
                Function<BooleanSupplier,Map<String,List<P>>> build) {
            if(expired.getAsBoolean())return new Access<>(null,false);
            var ready=snapshot.get().entries().get(target);
            if(ready!=null)return new Access<>(ready,false);
            boolean[] stopped={false};
            BooleanSupplier checked=()->{
                if(expired.getAsBoolean())stopped[0]=true;
                return stopped[0];
            };
            var result=build.apply(checked);
            if(checked.getAsBoolean() || result==null)return new Access<>(null,true);
            // Existing analyzers return empty for both unsupported graphs and
            // local work limits. Neither is a reusable positive certificate.
            if(result.isEmpty())return new Access<>(Map.of(),true);
            var copy=new HashMap<String,List<P>>();
            result.forEach((id,proofs)->copy.put(id,List.copyOf(proofs)));
            var complete=Map.copyOf(copy);
            long weight=complete.values().stream().mapToLong(List::size).sum();
            for(;;) {
                if(checked.getAsBoolean())return new Access<>(null,true);
                var current=snapshot.get();
                var winner=current.entries().get(target);
                if(winner!=null)return new Access<>(winner,true);
                // Capacity never evicts a proof being used by another request.
                // At capacity the caller still receives its local analysis.
                if(current.entries().size()>=64 || weight>4096-current.weight())return new Access<>(complete,true);
                var next=new HashMap<>(current.entries());next.put(target,complete);
                if(snapshot.compareAndSet(current,new Snapshot<>(Map.copyOf(next),current.weight()+(int)weight)))
                    return new Access<>(complete,true);
            }
        }
    }

    private static <T> Access<T> obtain(AtomicReference<T> cache,Supplier<T> build,BooleanSupplier expired) {
        // Even a warm hit must honor this request's checkpoint/cancellation.
        if(expired.getAsBoolean())return new Access<>(null,false);
        T ready=cache.get();if(ready!=null)return new Access<>(ready,false);
        T result=build.get();
        if(result==null || expired.getAsBoolean())return new Access<>(null,true);
        // No waiting on another request's budget. Concurrent cold requests may
        // build twice, but only one complete immutable index is published.
        cache.compareAndSet(null,result);
        return new Access<>(cache.get(),true);
    }
}
