package dev.recursivecraft.planner;

import java.math.BigInteger;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Nonnegative resource potentials. A certificate covers the FULL catalog, including
 * side outputs. Construction is heuristic; only exact verification grants a certificate.
 * All failures mean UNKNOWN, never infeasibility. No stock or seed decisions are cached. */
public final class ResourcePotentialBounds<K> {
    public record Rational(BigInteger numerator,BigInteger denominator) implements Comparable<Rational> {
        public static final Rational ZERO=new Rational(BigInteger.ZERO,BigInteger.ONE);
        public static final Rational ONE=new Rational(BigInteger.ONE,BigInteger.ONE);
        public Rational {
            if(numerator.signum()<0||denominator.signum()<=0)throw new IllegalArgumentException();
            var gcd=numerator.gcd(denominator);numerator=numerator.divide(gcd);denominator=denominator.divide(gcd);
            if(numerator.bitLength()>512||denominator.bitLength()>512)throw new Limit("arithmetic_limit");
        }
        public Rational add(Rational b){if(b.numerator.signum()==0)return this;if(numerator.signum()==0)return b;return new Rational(numerator.multiply(b.denominator).add(b.numerator.multiply(denominator)),denominator.multiply(b.denominator));}
        public Rational subtract(Rational b){return new Rational(numerator.multiply(b.denominator).subtract(b.numerator.multiply(denominator)),denominator.multiply(b.denominator));}
        public Rational multiply(BigInteger n){if(numerator.signum()==0||n.signum()==0)return ZERO;return new Rational(numerator.multiply(n),denominator);}
        public Rational multiply(long n){return multiply(BigInteger.valueOf(n));}
        public Rational divide(BigInteger n){return new Rational(numerator,denominator.multiply(n));}
        @Override public int compareTo(Rational b){return numerator.multiply(b.denominator).compareTo(b.numerator.multiply(denominator));}
    }
    public static final class Certificate<K> {
        private final Map<K,Rational> weights;
        private Certificate(Map<K,Rational> weights){this.weights=Map.copyOf(weights);}
        public Map<K,Rational> weights(){return weights;}
        /** Lower bound on additional units of one raw resource, spending even reserved
         * stock optimistically. No rounding until all existing intermediates are credited. */
        public Optional<BigInteger> rawDeficit(K target,long amount,K raw,Map<K,Long> stock) {
            if(amount<=0 || !weights.containsKey(target) || weights.getOrDefault(raw,Rational.ZERO).numerator().signum()==0)return Optional.empty();
            try {
                Rational available=Rational.ZERO;
                for(var entry:stock.entrySet()) {
                    if(entry.getValue()<0)return Optional.empty();
                    available=available.add(weights.getOrDefault(entry.getKey(),Rational.ZERO).multiply(entry.getValue()));
                }
                var required=weights.get(target).multiply(BigInteger.valueOf(amount).add(BigInteger.valueOf(stock.getOrDefault(target,0L))));
                if(required.compareTo(available)<=0)return Optional.of(BigInteger.ZERO);
                var rawWeight=weights.get(raw);
                var gap=required.subtract(available).multiply(rawWeight.denominator()).divide(rawWeight.numerator());
                return Optional.of(gap.numerator().add(gap.denominator()).subtract(BigInteger.ONE).divide(gap.denominator()));
            } catch(Limit overflow){return Optional.empty();}
        }
        /** Ignore seed floors, tools and ordering: a relaxation can reject only if
         * even spending every stocked unit cannot supply the requested NEW output. */
        public boolean excludes(K target,long amount,Map<K,Long> stock) {
            if(amount<=0||!weights.containsKey(target))return false;
            try {
                Rational available=Rational.ZERO;
                for(var e:weights.entrySet()) {
                    long n=stock.getOrDefault(e.getKey(),0L);if(n<0)return false;
                    available=available.add(e.getValue().multiply(n));
                }
                long old=stock.getOrDefault(target,0L);if(old<0)return false;
                var required=weights.get(target).multiply(BigInteger.valueOf(amount).add(BigInteger.valueOf(old)));
                return available.compareTo(required)<0;
            } catch(Limit overflow){return false;}
        }
    }
    public record Analysis<K>(Certificate<K> certificate,String reason,boolean cached) {}
    private static final class Limit extends RuntimeException {
        final String reason;
        Limit(String reason){super(reason,null,false,false);this.reason=reason;}
    }
    private final List<RecipeSpec<K>> recipes;
    private final Predicate<K> exactResource;
    private volatile Map<K,List<RecipeSpec<K>>> producers;
    private final Map<K,Certificate<K>> certificates=new ConcurrentHashMap<>();
    private final Map<K,Certificate<K>> rawCertificates=new ConcurrentHashMap<>();
    private record RawTarget<K>(K target,K raw) {}
    private final Map<RawTarget<K>,Map<K,Certificate<K>>> rawTargets=new ConcurrentHashMap<>();
    private final java.util.function.BiFunction<K,BooleanSupplier,Optional<List<RecipeSpec<K>>>> consumerLookup;
    public ResourcePotentialBounds(List<RecipeSpec<K>> recipes,Predicate<K> exactResource) {
        this(recipes,exactResource,new RecipeRankIndex<K>(recipes)::consumingRecipes);
    }
    public ResourcePotentialBounds(List<RecipeSpec<K>> recipes,Predicate<K> exactResource,
            java.util.function.BiFunction<K,BooleanSupplier,Optional<List<RecipeSpec<K>>>> consumerLookup) {
        this.recipes=List.copyOf(recipes);this.exactResource=exactResource;this.consumerLookup=consumerLookup;
    }
    private static void checkpoint(BooleanSupplier expired) {
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        if(expired.getAsBoolean())throw new Limit("budget");
    }
    private Set<K> downstream(K resource,BooleanSupplier expired) {
        var rows=consumerLookup.apply(resource,expired).orElseThrow(()->new Limit("budget"));
        var outputs=new LinkedHashSet<K>();for(var recipe:rows)outputs.add(recipe.output());
        checkpoint(expired);return outputs;
    }
    /** Propagate a raw-unit lower bound through ALL alternative producers. Starting
     * from zero keeps unresolved cycles optimistic. Side-produced resources stay
     * free, reusable inputs cost zero, and full-catalog verification is mandatory. */
    public Analysis<K> analyzeRaw(K raw,BooleanSupplier expired) {
        String phase="lookup";
        try {
            checkpoint(expired);
            var cached=rawCertificates.get(raw);if(cached!=null)return new Analysis<>(cached,"verified",true);
            if(!exactResource.test(raw))return new Analysis<>(null,"unsupported_resource",false);
            phase="producers";var producerIndex=producers(expired);
            if(!producerIndex.getOrDefault(raw,List.of()).isEmpty())return new Analysis<>(null,"raw_has_producer",false);
            phase="dependencies";
            var weights=new HashMap<K,Rational>();weights.put(raw,Rational.ONE);
            var queue=new ArrayDeque<K>();var queued=new HashSet<K>();
            for(K k:downstream(raw,expired))if(queued.add(k))queue.add(k);
            phase="propagation";
            int work=0;
            while(!queue.isEmpty()) {
                checkpoint(expired);if(++work>4096)throw new Limit("work_limit");
                K output=queue.removeFirst();queued.remove(output);
                if(!exactResource.test(output))continue;
                var producing=producerIndex.getOrDefault(output,List.of());
                if(producing.stream().anyMatch(r->r.byproducts().stream().anyMatch(b->b.probabilityPpm()>0&&b.resource().equals(output))))continue;
                Rational minimum=null;
                for(var recipe:producing) {
                    checkpoint(expired);
                    var value=inputValue(recipe,weights).divide(BigInteger.valueOf(recipe.outputCount()));
                    if(minimum==null||value.compareTo(minimum)<0)minimum=value;
                    if(minimum.numerator().signum()==0)break;
                }
                if(minimum==null || minimum.compareTo(weights.getOrDefault(output,Rational.ZERO))<=0)continue;
                weights.put(output,minimum);if(weights.size()>256)throw new Limit("resource_limit");
                for(K next:downstream(output,expired))if(queued.add(next))queue.add(next);
            }
            phase="verification";var checked=verify(weights,expired);checkpoint(expired);
            if(checked.isEmpty())return new Analysis<>(null,"verification_failed",false);
            var certificate=checked.get();if(rawCertificates.size()<16)rawCertificates.putIfAbsent(raw,certificate);
            return new Analysis<>(certificate,"verified",false);
        } catch(Limit unknown){return new Analysis<>(null,unknown.reason+"_"+phase,false);}
    }
    private Map<K,List<RecipeSpec<K>>> producers(BooleanSupplier expired) {
        if(producers!=null)return producers;
        var pending=new HashMap<K,List<RecipeSpec<K>>>();int n=0;
        for(var r:recipes) {
            if((n++&255)==0)checkpoint(expired);
            var outputs=new LinkedHashSet<K>();outputs.add(r.output());
            for(var side:r.byproducts())if(side.probabilityPpm()>0)outputs.add(side.resource());
            for(var output:outputs)pending.computeIfAbsent(output,k->new ArrayList<>()).add(r);
        }
        pending.replaceAll((k,v)->List.copyOf(v));
        // Keep exact key semantics without dense Map.copyOf probe chains on large
        // modded catalogs. Lists are frozen above and the backing map never escapes.
        var complete=Collections.unmodifiableMap(pending);checkpoint(expired);
        producers=complete;return complete;
    }
    private record Group<K>(List<K> alternatives,BigInteger amount) {}
    private List<Group<K>> groups(RecipeSpec<K> recipe) {
        var groups=new LinkedHashMap<Set<K>,Group<K>>();
        for(var slot:recipe.ingredients()) {
            // Reusable inputs are optimistically free, including finite durability.
            // This weakens the proof rather than charging a catalyst on every use.
            if(slot.reusable()||slot.alternatives().size()>64)continue;
            var alts=new LinkedHashSet<>(slot.alternatives());
            if(alts.stream().anyMatch(k->!exactResource.test(k)))continue;
            var key=Set.copyOf(alts);var old=groups.get(key);
            groups.put(key,new Group<>(List.copyOf(alts),BigInteger.valueOf(slot.amount()).add(old==null?BigInteger.ZERO:old.amount())));
        }
        return List.copyOf(groups.values());
    }
    private Rational outputValue(RecipeSpec<K> recipe,Map<K,Rational> weights) {
        Rational total=weights.getOrDefault(recipe.output(),Rational.ZERO).multiply(recipe.outputCount());
        // Maximum possible side output, NOT probability-weighted expected output.
        for(var b:recipe.byproducts())if(b.probabilityPpm()>0)
            total=total.add(weights.getOrDefault(b.resource(),Rational.ZERO).multiply(b.amount()));
        return total;
    }
    private Rational inputValue(RecipeSpec<K> recipe,Map<K,Rational> weights) {
        Rational total=Rational.ZERO;
        for(var slot:recipe.ingredients()) {
            Rational minimum=null;
            for(K k:slot.alternatives()) {
                var value=slot.usesFor(k)>1?Rational.ZERO:weights.getOrDefault(k,Rational.ZERO);
                if(minimum==null||value.compareTo(minimum)<0)minimum=value;
                if(minimum.numerator().signum()==0)break;
            }
            total=total.add(minimum.multiply(slot.amount()));
        }
        return total;
    }
    /** Public for independent candidate tests; only this full-catalog pass can
     * create a certificate. Missing weights are zero, so omitted producers leak
     * positive potential and fail verification rather than disappearing. */
    public Optional<Certificate<K>> verify(Map<K,Rational> proposed,BooleanSupplier expired) {
        try {
            checkpoint(expired);
            if(proposed.isEmpty()||proposed.size()>256||proposed.keySet().stream().anyMatch(k->!exactResource.test(k)))return Optional.empty();
            var weights=Map.copyOf(proposed);int n=0;
            for(var recipe:recipes) {
                if((n++&127)==0)checkpoint(expired);
                var out=outputValue(recipe,weights);
                if(out.numerator().signum()!=0 && inputValue(recipe,weights).compareTo(out)<0)return Optional.empty();
            }
            checkpoint(expired);return Optional.of(new Certificate<>(weights));
        } catch(Limit unknown){return Optional.empty();}
    }
    /** Family preference only guides construction; it grants no semantic shortcut. */
    public Analysis<K> analyze(K target,Predicate<K> preferred,BooleanSupplier expired) {
        return analyze(target,preferred,k->true,expired,certificates);
    }
    /** Backward candidate construction for mutually converting intermediates. The
     * chosen raw is the only producer-less resource allowed positive input weight;
     * a full-catalog certificate, not this heuristic, authorizes rejection. */
    public Analysis<K> analyzeRawTarget(K target,K raw,BooleanSupplier expired) {
        try {
            checkpoint(expired);
            if(!exactResource.test(raw)||!exactResource.test(target))return new Analysis<>(null,"unsupported_resource",false);
            if(!producers(expired).getOrDefault(raw,List.of()).isEmpty())return new Analysis<>(null,"raw_has_producer",false);
            var key=new RawTarget<>(target,raw);var cache=rawTargets.get(key);
            if(cache==null)cache=new ConcurrentHashMap<>();
            var result=analyze(target,raw::equals,raw::equals,expired,cache);
            if(result.certificate()!=null && rawTargets.size()<16)rawTargets.putIfAbsent(key,cache);
            return result;
        } catch(Limit unknown){return new Analysis<>(null,unknown.reason,false);}
    }
    private Analysis<K> analyze(K target,Predicate<K> preferred,Predicate<K> allowedLeaf,
            BooleanSupplier expired,Map<K,Certificate<K>> cache) {
        try {
            checkpoint(expired);
            var ready=cache.get(target);if(ready!=null)return new Analysis<>(ready,"verified",true);
            if(!exactResource.test(target))return new Analysis<>(null,"unsupported_resource",false);
            var index=producers(expired);
            var weights=new LinkedHashMap<K,Rational>();weights.put(target,Rational.ONE);
            var queue=new ArrayDeque<RecipeSpec<K>>();
            var queued=Collections.newSetFromMap(new IdentityHashMap<RecipeSpec<K>,Boolean>());
            for(var r:index.getOrDefault(target,List.of()))if(queued.add(r))queue.add(r);
            int work=0;
            while(!queue.isEmpty()) {
                checkpoint(expired);if(++work>4096)throw new Limit("work_limit");
                var recipe=queue.removeFirst();queued.remove(recipe);
                Rational out=outputValue(recipe,weights),in=inputValue(recipe,weights);
                if(out.compareTo(in)<=0)continue;
                Rational gap=out.subtract(in),floor=null;Group<K> chosen=null;long penalty=Long.MAX_VALUE;int width=Integer.MAX_VALUE;
                for(var group:groups(recipe)) {
                    if(group.alternatives().stream().anyMatch(k->!allowedLeaf.test(k)&&!index.containsKey(k)))continue;
                    Rational min=group.alternatives().stream().map(k->weights.getOrDefault(k,Rational.ZERO)).min(Rational::compareTo).orElseThrow();
                    var next=min.add(gap.divide(group.amount()));
                    if(group.alternatives().contains(target)&&next.compareTo(Rational.ONE)>0)continue;
                    long score=group.alternatives().stream().filter(k->!preferred.test(k)).count();
                    if(score<penalty||score==penalty&&group.alternatives().size()<width) {
                        chosen=group;floor=next;penalty=score;width=group.alternatives().size();
                    }
                }
                if(chosen==null)return new Analysis<>(null,"no_candidate",false);
                for(K k:chosen.alternatives()) {
                    if(weights.getOrDefault(k,Rational.ZERO).compareTo(floor)>=0)continue;
                    weights.put(k,floor);if(weights.size()>256)throw new Limit("resource_limit");
                    for(var r:index.getOrDefault(k,List.of()))if(queued.add(r))queue.add(r);
                }
            }
            var checked=verify(weights,expired);checkpoint(expired);
            if(checked.isEmpty())return new Analysis<>(null,"verification_failed",false);
            var certificate=checked.get();if(cache.size()<16)cache.putIfAbsent(target,certificate);
            return new Analysis<>(certificate,"verified",false);
        } catch(Limit unknown){return new Analysis<>(null,unknown.reason,false);}
    }
}
