package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.PlanExecutionVerifier.Step;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Bounded constructive integer flow for bulk orders. Collapse repeated slots into
 * arcs; lift a multi-input junction into simultaneous integer demands. Each branch
 * owns its material ledger. Only an ordered, debit-before-credit witness escapes;
 * exhaustion is unknown, never a proof of infeasibility.
 */
final class LocalIntegerFlow {
    private final Map<CraftResource,List<RecipeSpec<CraftResource>>> producers;
    private final Map<CraftResource,Long> stock;
    private final Set<CraftResource> reachable;
    private final BooleanSupplier stopped;
    private final Set<CraftResource> active=new HashSet<>();
    private final boolean keepSeeds;
    private int work;
    private static final class Limit extends RuntimeException {
        Limit(){super(null,null,false,false);}
    }

    LocalIntegerFlow(Map<CraftResource,List<RecipeSpec<CraftResource>>> producers,
            Map<CraftResource,Long> stock,Set<CraftResource> reachable,boolean keepSeeds,BooleanSupplier stopped) {
        this.producers=producers;this.stock=stock;this.reachable=reachable;
        this.keepSeeds=keepSeeds;this.stopped=stopped;
    }
    private void tick() {
        if(++work>65536 || (work%8==1 && stopped.getAsBoolean()))throw new Limit();
    }
    private static long ceil(long a,long b){return 1+(a-1)/b;}

    record Program(List<Step<CraftResource>> batches,Map<CraftResource,Long> reserves) {}
    private final class Ledger {
        final Map<CraftResource,Long> free=new HashMap<>(),floors=new HashMap<>();
        final List<Step<CraftResource>> batches=new ArrayList<>();
        int slots;
        Ledger(){}
        Ledger(Ledger prior){
            free.putAll(prior.free);floors.putAll(prior.floors);batches.addAll(prior.batches);slots=prior.slots;
        }
        long available(CraftResource x){return free.getOrDefault(x,stock.getOrDefault(x,0L));}
        void credit(CraftResource x,long n){free.put(x,Math.addExact(available(x),n));}
        boolean reserve(CraftResource x,long n) {
            long extra=n-floors.getOrDefault(x,0L);
            if(extra<=0)return true;
            if(available(x)<extra)return false;
            credit(x,-extra);floors.put(x,n);return true;
        }
        boolean fire(RecipeSpec<CraftResource> r,List<CraftResource> selected,long times){
            tick();
            if(times<=0 || batches.size()>=JointBatchPlan.PROGRAM_LIMIT
                    || (slots+=selected.size())>JointBatchPlan.MAX_CHOICES)return false;
            for(int i=0;i<selected.size();i++){
                var x=selected.get(i);
                long cost=Math.multiplyExact(times,r.ingredients().get(i).amount());
                if(available(x)<cost)return false;
                credit(x,-cost);
            }
            long produced=Math.multiplyExact(times,r.outputCount());
            credit(r.output(),produced);
            for(var b:r.byproducts())credit(b.resource(),Math.multiplyExact(times,b.amount()));
            batches.add(new Step<>(r,times,produced,List.copyOf(selected)));
            return true;
        }
    }
    Program propose(CraftResource target,long amount,Map<CraftResource,Long> floors){
        if(amount<1 || stock.getOrDefault(target,0L)>0)return null;
        try {
            Ledger start=new Ledger();
            for(var e:floors.entrySet())if(!start.reserve(e.getKey(),e.getValue()))return null;
            var result=supply(target,amount,start,0);
            if(result==null || result.available(target)<amount || stopped.getAsBoolean())return null;
            return new Program(List.copyOf(result.batches),Map.copyOf(result.floors));
        } catch(Limit | ArithmeticException ex){return null;}
    }

    // A homogeneous arc always selects the same alternative for all identical slots.
    private static boolean unary(RecipeSpec<CraftResource> r) {
        var a=r.ingredients().getFirst().alternatives();
        for(var slot:r.ingredients())if(!a.equals(slot.alternatives()))return false;
        return true;
    }
    private static long units(RecipeSpec<CraftResource> r) {
        long n=0;
        for(var slot:r.ingredients())n=Math.addExact(n,slot.amount());
        return n;
    }
    private static List<CraftResource> repeated(RecipeSpec<CraftResource> r,CraftResource x) {
        return Collections.nCopies(r.ingredients().size(),x);
    }
    private Ledger supply(CraftResource x,long required,Ledger base,int depth){
        tick();
        long shortage=required-base.available(x);
        if(shortage<=0)return base;
        if(depth>=20 || !active.add(x))return null;
        try {
            var packs=new ArrayList<RecipeSpec<CraftResource>>();
            var joins=new ArrayList<RecipeSpec<CraftResource>>();
            int unaryCount=0;
            for(var r:producers.getOrDefault(x,List.of())){
                tick();
                if(!JointBatchPlan.replayable(r))continue;
                if(!unary(r)){joins.add(r);continue;}
                var opts=r.ingredients().getFirst().alternatives();
                if(opts.stream().allMatch(active::contains))continue;
                unaryCount++;
                if(r.ingredients().size()>1 && units(r)>r.outputCount())packs.add(r);
            }
            // Unwrap bulk pack layers, including tag alternatives, without enumerating units.
            if(!packs.isEmpty() && joins.isEmpty()){
                for(var pack:packs) {
                    long times=ceil(shortage,pack.outputCount());
                    long demand=Math.multiplyExact(times,units(pack));
                    for(var y:pack.ingredients().getFirst().alternatives()) {
                        tick();
                        if(!reachable.contains(y) || active.contains(y))continue;
                        var next=supply(y,demand,new Ledger(base),depth+1);
                        if(next!=null && next.fire(pack,repeated(pack,y),times))return next;
                    }
                }
            }
            if(unaryCount>0){
                var linear=route(x,required,base);
                if(linear!=null)return linear;
            }
            // Prefer high output per input. Floating point is only a search order,
            // never a capacity, batch count, or feasibility test.
            joins.sort(Comparator.comparingDouble(r->(double)units(r)/r.outputCount()));
            for(var r:joins){
                tick();
                long times=ceil(shortage,r.outputCount());
                var chosen=new ArrayList<CraftResource>();
                var totals=new LinkedHashMap<CraftResource,Long>();
                for(var slot:r.ingredients()){
                    CraftResource best=null;
                    for(var y:slot.alternatives()){
                        tick();
                        if(!reachable.contains(y) || active.contains(y))continue;
                        if(best==null || base.available(y)>base.available(best))best=y;
                    }
                    if(best==null)break;
                    totals.merge(best,Math.multiplyExact(times,slot.amount()),Math::addExact);
                    chosen.add(best);
                }
                if(chosen.size()!=r.ingredients().size())continue;
                var keys=new ArrayList<>(totals.keySet());
                for(int pass=0;pass<Math.min(keys.size(),2);pass++){
                    Ledger next=new Ledger(base);
                    for(var y:keys){
                        long n=totals.get(y);
                        if(next.available(y)<n)next=route(y,n,next);
                        if(next==null)break;
                        // Earmark the full sibling demand before routing the next material.
                        next.credit(y,-n);
                    }
                    if(next!=null){
                        totals.forEach(next::credit);
                        if(next.fire(r,chosen,times))return next;
                    }
                    Collections.reverse(keys);
                }
            }
            return null;
        } finally {active.remove(x);}
    }

    // Arc chains point from a source toward the sink. Capacity uses floor at
    // every conversion, and assigned flow uses ceil in reverse at every arc.
    private static final class Arc {
        final CraftResource input;
        final RecipeSpec<CraftResource> recipe;
        final Arc next;
        final int length;
        final long cost;
        final double ratio;
        Arc(CraftResource input,RecipeSpec<CraftResource> recipe,Arc next) {
            this.input=input;this.recipe=recipe;this.next=next;
            length=next==null?1:next.length+1;cost=units(recipe);
            ratio=(next==null?1:next.ratio)*recipe.outputCount()/cost;
        }
        long capacity(long inputCount){
            for(Arc a=this;a!=null;a=a.next)
                inputCount=Math.multiplyExact(inputCount/a.cost,a.recipe.outputCount());
            return inputCount;
        }
        long assign(long demand,Map<Arc,Long> operations) {
            long needed=next==null?demand:next.assign(demand,operations);
            long count=ceil(needed,recipe.outputCount());
            operations.merge(this,count,Math::addExact);
            return Math.multiplyExact(count,cost);
        }
        boolean contains(CraftResource y){
            for(Arc a=this;a!=null;a=a.next)if(a.input.equals(y))return true;
            return false;
        }
    }
    private record Source(Arc path,long capacity) {}
    private Ledger route(CraftResource sink,long required,Ledger base) {
        var best=new LinkedHashMap<CraftResource,Arc>();
        best.put(sink,null);
        var frontier=List.of(sink);
        Arc cycle=null;
        for(int level=0;level<5 && !frontier.isEmpty();level++){
            var update=new LinkedHashMap<CraftResource,Arc>();
            for(var y:frontier){
                Arc suffix=best.get(y);
                for(var recipe:producers.getOrDefault(y,List.of())){
                    tick();
                    if(!JointBatchPlan.replayable(recipe)||!unary(recipe))continue;
                    for(var x:recipe.ingredients().getFirst().alternatives()){
                        tick();
                        if(!reachable.contains(x) || suffix!=null && suffix.contains(x))continue;
                        var arc=new Arc(x,recipe,suffix);
                        if(x.equals(sink)){
                            if(arc.ratio>1 && (cycle==null || cycle.ratio<arc.ratio))cycle=arc;
                            continue;
                        }
                        if(active.contains(x))continue;
                        var prior=update.getOrDefault(x,best.get(x));
                        if(prior==null || prior.ratio<arc.ratio)update.put(x,arc);
                    }
                }
            }
            best.putAll(update);
            frontier=new ArrayList<>(update.keySet());
            var sources=new ArrayList<Source>();
            long missing=required-base.available(sink);
            for(var path:best.values())if(path!=null && base.available(path.input)>0){
                tick();
                long cap=path.capacity(base.available(path.input));
                if(cap>0){sources.add(new Source(path,cap));missing-=Math.min(cap,missing);}
            }
            if(missing>0 && cycle==null)continue;
            sources.sort(Comparator.comparingLong(Source::capacity).reversed());
            if(missing==0) {
                var direct=dispatch(sources,required-base.available(sink),new Ledger(base));
                if(direct!=null)return direct;
            }
            if(cycle!=null && (!sources.isEmpty() || base.available(sink)>0)) {
                Ledger seed=new Ledger(base);
                if(!sources.isEmpty())seed=dispatch(sources,Math.min(required-base.available(sink),
                        sources.getFirst().capacity()),seed);
                if(seed!=null && grow(sink,required,cycle,seed))return seed;
            }
        }
        return null;
    }
    private Ledger dispatch(List<Source> sources,long demand,Ledger state){
        var counts=new LinkedHashMap<Arc,Long>();
        for(var source:sources){
            tick();
            long n=Math.min(demand,source.capacity());
            if(source.path().assign(n,counts)>state.available(source.path().input))return null;
            demand-=n;
            if(demand==0)break;
        }
        if(demand>0)return null;
        var arcs=new ArrayList<>(counts.keySet());
        arcs.sort(Comparator.comparingInt((Arc a)->a.length).reversed());
        for(Arc a:arcs)if(!state.fire(a.recipe,repeated(a.recipe,a.input),counts.get(a)))return null;
        return state;
    }
    // Execute positive cycles in waves. Only actual inventory may start a
    // wave; a positive net balance alone is never accepted as a seed.
    private boolean grow(CraftResource x,long required,Arc path,Ledger state) {
        long floor=keepSeeds?path.cost:0;
        long goal=Math.addExact(required,floor);
        while(state.available(x)<goal){
            long start=state.available(x);
            long produced=path.capacity(start);
            if(produced<=start)return false;
            if(produced>=goal){
                // Retain a feasible upper endpoint. Integer rounding makes gain
                // discontinuous; only a tested endpoint may be dispatched.
                long lo=0,hi=start;
                while(hi-lo>1) {
                    tick();
                    long mid=lo+(hi-lo)/2;
                    if(path.capacity(mid)-mid>=goal-start)hi=mid;
                    else lo=mid;
                }
                produced=path.capacity(hi);
            }
            var counts=new LinkedHashMap<Arc,Long>();
            path.assign(produced,counts);
            for(Arc a=path;a!=null;a=a.next)
                if(!state.fire(a.recipe,repeated(a.recipe,a.input),counts.get(a)))return false;
            if(state.available(x)<=start)return false;
        }
        return state.reserve(x,floor);
    }
}
