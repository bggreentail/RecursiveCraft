package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.PlanExecutionVerifier.Step;
import dev.recursivecraft.planner.PlanningWorkSession;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;

/**
 * Small residual integer problem, not a replacement for the tree search.
 * A column is one recipe with one concrete choice per slot. Columns can split
 * across operations but never inside a slot. Signed balances include all sibling
 * demands. A feasible balance is only a candidate: an ordered witness is mandatory.
 */
final class JointBatchPlan {
    static final String FLOW_TREE = "conversion_program:integer_flow_v1";
    static final String FLOW_KEY = ConversionPlan.PREFIX+"integer_flow/v1";
    static final String FORWARD_TREE = "conversion_program:forward_v1";
    static final String FORWARD_KEY = ConversionPlan.PREFIX+"forward/v1";
    static final String TREE = "conversion_program:v2";
    static final String PREFIX = ConversionPlan.PREFIX + "v2/";
    private static final String INPUT = ConversionPlan.INPUT + "v2/";
    private static final ResourceLocation MARKER = ResourceLocation.parse("recursivecraft:conversion_v2");
    private static final int MAX_BATCHES = 96, MAX_SLOTS = 24;
    static final int MAX_CHOICES = 512, PROGRAM_LIMIT = 128;
    private static final class Limit extends RuntimeException {
        Limit() { super(null, null, false, false); }
    }
    private record Column(RecipeSpec<CraftResource> recipe, List<CraftResource> choices,
                          Map<CraftResource, Long> inputs) {}
    private final RecipeTreePlanner host;
    private final Map<CraftResource, List<RecipeSpec<CraftResource>>> producers;
    private final BooleanSupplier expired;
    private final Map<CraftResource, List<Column>> columns = new HashMap<>();
    private final LinkedHashMap<Column, Long> counts = new LinkedHashMap<>();
    private final Set<Map<CraftResource, Long>> active = new HashSet<>();
    private int work;

    JointBatchPlan(RecipeTreePlanner host, Map<CraftResource,List<RecipeSpec<CraftResource>>> producers,
                   BooleanSupplier expired) {
        this.host = host;
        this.producers = producers;
        this.expired = expired;
    }

    private void tick() {
        PlanningWorkSession.checkpoint();
        if (++work > 8192 || expired.getAsBoolean()) throw new Limit();
    }

    static boolean supported(RecipeSpec<CraftResource> recipe) {
        if (!recipe.byproducts().isEmpty() || recipe.ingredients().isEmpty()
                || recipe.ingredients().size() > MAX_SLOTS || ResourceLocation.tryParse(recipe.id()) == null)
            return false;
        for (var slot : recipe.ingredients())
            if (slot.alternatives().size() > 128 || slot.reusable()) return false;
        return true;
    }

    // The joint enumerator retains its smaller bounds and single-output assumption.
    // Exact replay does not enumerate candidates and can account for guaranteed sides.
    static boolean replayable(RecipeSpec<CraftResource> recipe) {
        if (recipe.ingredients().isEmpty() || recipe.ingredients().size()>MAX_SLOTS
                || ResourceLocation.tryParse(recipe.id())==null) return false;
        for(var side:recipe.byproducts())if(side.probabilityPpm()!=1_000_000)return false;
        for(var slot:recipe.ingredients())if(slot.reusable() || slot.alternatives().size()>4096)return false;
        return true;
    }

    private List<Column> expand(CraftResource output) {
        var result = new ArrayList<Column>();
        var pin = host.recipeChoices().get(output);
        for (var recipe : producers.getOrDefault(output, List.of())) {
            tick();
            if (pin != null && !pin.toString().equals(recipe.id()) || !supported(recipe)) continue;
            // Identical groups have a single public selection key in the existing order contract.
            var groups = new LinkedHashMap<String,List<CraftResource>>();
            var keys = new ArrayList<String>();
            for (var slot : recipe.ingredients()) {
                String key = RecipeTreePlanner.ingredientKey(slot.alternatives());
                keys.add(key);
                groups.computeIfAbsent(key, ignored -> {
                    var selected = host.ingredientChoices().get(key);
                    return slot.alternatives().stream().distinct()
                            .filter(k -> selected == null || selected.equals(k))
                            .filter(k -> host.baseStock().getOrDefault(k,0L) >= slot.amount() || producers.containsKey(k))
                            .sorted(Comparator.<CraftResource>comparingLong(k -> host.baseStock().getOrDefault(k,0L))
                                    .reversed().thenComparing(CraftResource::wire)).toList();
                });
            }
            if (groups.values().stream().anyMatch(List::isEmpty)) continue;
            var order = List.copyOf(groups.keySet());
            int[] indices = new int[order.size()];
            for (int variant = 0; variant < 64; variant++) {
                tick();
                var selection = new HashMap<String,CraftResource>();
                for (int i=0; i<indices.length; i++)
                    selection.put(order.get(i),groups.get(order.get(i)).get(indices[i]));
                var choices = keys.stream().map(selection::get).toList();
                var inputs = new LinkedHashMap<CraftResource,Long>();
                for (int i=0; i<choices.size(); i++)
                    inputs.merge(choices.get(i),recipe.ingredients().get(i).amount(),Math::addExact);
                result.add(new Column(recipe,choices,inputs));
                if (result.size() >= 128) return result;
                int i = indices.length - 1;
                while (i >= 0 && ++indices[i] == groups.get(order.get(i)).size()) indices[i--] = 0;
                if (i < 0) break;
            }
        }
        return result;
    }

    List<Step<CraftResource>> propose(CraftResource target, long amount, Map<CraftResource,Long> floors) {
        try {
            // Store deltas from initial stock, not copies of a large ME inventory.
            var delta = new LinkedHashMap<CraftResource,Long>();
            for (var e : floors.entrySet()) delta.put(e.getKey(),Math.negateExact(e.getValue()));
            delta.put(target,Math.negateExact(Math.addExact(amount,
                    Math.max(host.baseStock().getOrDefault(target,0L),floors.getOrDefault(target,0L)))));
            return solve(delta,0);
        } catch (Limit | ArithmeticException unknown) {
            return null;
        }
    }

    private long available(Map<CraftResource,Long> delta, CraftResource key) {
        return Math.addExact(host.baseStock().getOrDefault(key,0L),delta.getOrDefault(key,0L));
    }

    private List<Step<CraftResource>> solve(Map<CraftResource,Long> delta, int depth) {
        tick();
        if (depth > 64 || delta.size() > 128) return null;
        CraftResource need = null;
        long missing = 0;
        for (var key : delta.keySet()) {
            long left = available(delta,key);
            if (left >= 0) continue;
            if (!producers.containsKey(key)) return null;
            if (need == null || producers.get(key).size() < producers.get(need).size()) {
                need = key;
                missing = Math.negateExact(left);
            }
        }
        if (need == null) return realize(delta,depth);
        if (!active.add(delta)) return null;
        try {
            var routes = columns.computeIfAbsent(need,this::expand);
            for (var col : routes) {
                tick();
                long yield = col.recipe().outputCount();
                long max = 1 + (missing-1)/yield;
                long stocked = max;
                for (var e : col.inputs().entrySet()) {
                    long fit = Math.max(0,available(delta,e.getKey())) / e.getValue();
                    if (!producers.containsKey(e.getKey())) max = Math.min(max,fit);
                    stocked = Math.min(stocked,fit);
                }
                if (max == 0) continue;
                // Exact small splits; for large requests also branch at actual stock boundaries.
                var splits = new LinkedHashSet<Long>();
                if (stocked > 0) splits.add(stocked);
                splits.add(max);
                if (routes.size() > 1) {
                    if (max <= 32) for (long n=max-1; n>0; n--) splits.add(n);
                    else { splits.add(max/2); splits.add(1L); }
                }
                for (long n : splits) {
                    var next = new LinkedHashMap<>(delta);
                    next.merge(need,Math.multiplyExact(n,yield),Math::addExact);
                    col.inputs().forEach((k,q) -> next.merge(k,-Math.multiplyExact(n,q),Math::addExact));
                    Long old = counts.get(col);
                    counts.merge(col,n,Math::addExact);
                    var result = solve(next,depth+1);
                    if (result != null) return result;
                    if (old == null) counts.remove(col); else counts.put(col,old);
                }
            }
            return null;
        } finally { active.remove(delta); }
    }

    // S20: continuous support test for this fixed, balanced firing vector.
    // A positive amount, even a fraction, can enable a transition. Both the
    // forward support and the reverse support from the *undelivered* final
    // marking must close. Neither test certifies a discrete schedule.
    private Set<CraftResource> blockedSupport(boolean reverse) {
        var stock=new HashMap<CraftResource,Long>();
        var support=new HashSet<CraftResource>();
        for(var e:counts.entrySet()) {
            tick();
            var c=e.getKey();
            var out=c.recipe().output();
            stock.putIfAbsent(out,host.baseStock().getOrDefault(out,0L));
            if(reverse)stock.merge(out,Math.multiplyExact(c.recipe().outputCount(),e.getValue()),Math::addExact);
            for(var a:c.inputs().entrySet()) {
                stock.putIfAbsent(a.getKey(),host.baseStock().getOrDefault(a.getKey(),0L));
                if(reverse)stock.merge(a.getKey(),-Math.multiplyExact(a.getValue(),e.getValue()),Math::addExact);
            }
        }
        stock.forEach((x,q)->{if(q>0)support.add(x);});
        var rest=new ArrayList<>(counts.keySet());
        boolean changed;
        do {
            changed=false;
            for(var it=rest.iterator();it.hasNext();) {
                tick();
                var c=it.next();
                var out=c.recipe().output();
                if(reverse) {
                    if(!support.contains(out))continue;
                    changed|=support.addAll(c.inputs().keySet());
                } else {
                    if(!support.containsAll(c.inputs().keySet()))continue;
                    changed|=support.add(out);
                }
                it.remove();
            }
        } while(changed && !rest.isEmpty());
        var blocked=new LinkedHashSet<CraftResource>();
        for(var c:rest) {
            if(reverse)blocked.add(c.recipe().output());
            else for(var x:c.inputs().keySet())if(!support.contains(x))blocked.add(x);
        }
        return blocked;
    }

    // S21: learn only exact failed count vectors inside this proposal. A
    // stalled greedy schedule alone cannot reject a vector or a recipe.
    private Set<Map<Column,Long>> unsupported;
    private int refinements;
    private List<Step<CraftResource>> realize(Map<CraftResource,Long> delta,int depth) {
        if(counts.size()>32)return schedule();
        // Avoid doing any support work on a plain stock-to-target plan.
        boolean linked=false;
        for(var c:counts.keySet())if(c.inputs().keySet().stream().anyMatch(producers::containsKey)) {
            linked=true;break;
        }
        if(!linked)return schedule();
        if(unsupported!=null && unsupported.contains(counts))return null;
        var blocked=blockedSupport(false);
        if(blocked.isEmpty())blocked=blockedSupport(true);
        if(blocked.isEmpty()) {
            var fast=schedule();
            if(fast!=null)return fast;
            if(counts.size()>12)return null;
            // Try a different firing order before seeking an external seed.
            var ordered=reorder(new LinkedHashMap<>(counts),new HashMap<>(),new ArrayList<>(),0,new int[]{96});
            if(ordered!=null)return ordered;
            for(var c:counts.keySet())for(var a:c.inputs().entrySet())
                if(host.baseStock().getOrDefault(a.getKey(),0L)<a.getValue())blocked.add(a.getKey());
        } else {
            if(unsupported==null)unsupported=new HashSet<>();
            if(unsupported.size()<32)unsupported.add(Map.copyOf(counts));
        }
        if(depth>=60 || refinements>=8)return null;
        // A missing startup resource can require an extra producer even when
        // its net balance is already zero. Insert one batch and solve its
        // actual input deficits. No global exclusion or synthetic free seed.
        for(var x:blocked) {
            if(!producers.containsKey(x))continue;
            for(var add:columns.computeIfAbsent(x,this::expand)) {
                tick();
                if(counts.containsKey(add) || !Collections.disjoint(add.inputs().keySet(),blocked))continue;
                if(++refinements>8)return null;
                var next=new LinkedHashMap<>(delta);
                next.merge(x,add.recipe().outputCount(),Math::addExact);
                add.inputs().forEach((k,q)->next.merge(k,-q,Math::addExact));
                // When an imported seed replaces part of a self-growth loop,
                // cancel redundant operations rather than overproducing.
                Column reduced=null;
                long removed=0;
                for(var e:counts.entrySet()) {
                    var c=e.getKey();
                    if(!c.recipe().output().equals(x) || !c.inputs().containsKey(x))continue;
                    long gain=c.recipe().outputCount()-c.inputs().get(x);
                    if(gain<=0 || e.getValue()<2)continue;
                    removed=Math.min(e.getValue()-1,available(next,x)/gain);
                    if(removed<=0)continue;
                    reduced=c;
                    e.setValue(e.getValue()-removed);
                    next.merge(x,-Math.multiplyExact(gain,removed),Math::addExact);
                    for(var a:c.inputs().entrySet())if(!a.getKey().equals(x))
                        next.merge(a.getKey(),Math.multiplyExact(a.getValue(),removed),Math::addExact);
                    break;
                }
                counts.put(add,1L);
                try {
                    var repaired=solve(next,depth+1);
                    if(repaired!=null)return repaired;
                } finally {
                    counts.remove(add);
                    if(reduced!=null)counts.merge(reduced,removed,Math::addExact);
                }
            }
        }
        return null;
    }

    private List<Step<CraftResource>> reorder(LinkedHashMap<Column,Long> todo,
            Map<CraftResource,Long> stock,ArrayList<Step<CraftResource>> prefix,int slots,int[] budget) {
        tick();
        if(todo.isEmpty())return List.copyOf(prefix);
        if(prefix.size()>=MAX_BATCHES || --budget[0]<0)return null;
        for(var e:todo.entrySet()) {
            var c=e.getKey();
            int used=slots+c.choices().size();
            if(used>MAX_CHOICES)continue;
            long fit=e.getValue();
            for(var a:c.inputs().entrySet())fit=Math.min(fit,available(stock,a.getKey())/a.getValue());
            for(long n=fit;n>0;n=n>1?1:0) {
                if(budget[0]<=0)return null;
                var next=new LinkedHashMap<>(todo);
                if(n==e.getValue())next.remove(c);else next.put(c,e.getValue()-n);
                var after=new HashMap<>(stock);
                for(var a:c.inputs().entrySet())after.merge(a.getKey(),-Math.multiplyExact(a.getValue(),n),Math::addExact);
                long produced=Math.multiplyExact(c.recipe().outputCount(),n);
                after.merge(c.recipe().output(),produced,Math::addExact);
                prefix.add(new Step<>(c.recipe(),n,produced,c.choices()));
                var result=reorder(next,after,prefix,used,budget);
                prefix.removeLast();
                if(result!=null)return result;
            }
        }
        return null;
    }


    private List<Step<CraftResource>> schedule() {
        var result = new ArrayList<Step<CraftResource>>();
        var pending = new LinkedHashMap<>(counts);
        var stock = new HashMap<CraftResource,Long>();
        int slots = 0;
        while (!pending.isEmpty()) {
            int before = result.size();
            for (var iter = pending.entrySet().iterator(); iter.hasNext();) {
                tick();
                var e = iter.next();
                var col = e.getKey();
                long n = e.getValue();
                for (var demand : col.inputs().entrySet())
                    n = Math.min(n,available(stock,demand.getKey())/demand.getValue());
                if (n <= 0) continue;
                if (result.size() >= MAX_BATCHES || (slots += col.choices().size()) > MAX_CHOICES) return null;
                for (var demand : col.inputs().entrySet())
                    stock.merge(demand.getKey(),-Math.multiplyExact(n,demand.getValue()),Math::addExact);
                long produced = Math.multiplyExact(n,col.recipe().outputCount());
                stock.merge(col.recipe().output(),produced,Math::addExact);
                result.add(new Step<>(col.recipe(),n,produced,col.choices()));
                if (n == e.getValue()) iter.remove(); else e.setValue(e.getValue()-n);
            }
            if (before == result.size()) return null;
        }
        return List.copyOf(result);
    }

    // Wire v2: retain v1 unchanged; bind every original slot, batch size and recipe fingerprint.
    static RecipeTreePlanner.Node tree(RecipeTreePlanner host, CraftResource target, long amount,
                                        List<Step<CraftResource>> program, Map<CraftResource,Long> missing, boolean forward, boolean flow) {
        var children = new ArrayList<RecipeTreePlanner.Node>();
        var shortages = new LinkedHashMap<>(missing);
        for (var batch : program) {
            var recipe = batch.recipe();
            var leaves = new ArrayList<RecipeTreePlanner.Node>();
            for (int i=0; i<batch.choices().size(); i++) {
                var key = batch.choices().get(i);
                var slot = recipe.ingredients().get(i);
                long used = Math.multiplyExact(batch.operations(),slot.amount());
                long lack = Math.min(used,shortages.getOrDefault(key,0L));
                if (lack > 0) shortages.compute(key,(k,n) -> n == lack ? null : n-lack);
                leaves.add(new RecipeTreePlanner.Node(key,used,host.baseStock().getOrDefault(key,0L),used-lack,
                        lack,0,0,"",RecipeTreePlanner.ingredientKey(slot.alternatives()),slot.alternatives(),
                        host.recipeOptions(key),List.of(),false,false,false));
            }
            children.add(new RecipeTreePlanner.Node(recipe.output(),batch.produced(),
                    host.baseStock().getOrDefault(recipe.output(),0L),0,0,batch.operations(),recipe.outputCount(),
                    recipe.id(),"batch:v2/"+ConversionPlan.fingerprint(recipe),List.of(),
                    host.recipeOptions(recipe.output()),List.copyOf(leaves),false,false,false));
        }
        shortages.forEach((key,n) -> children.add(new RecipeTreePlanner.Node(key,n,host.baseStock().getOrDefault(key,0L),
                0,n,0,0,"","",List.of(),host.recipeOptions(key),List.of(),false,false,false)));
        return new RecipeTreePlanner.Node(target,amount,host.baseStock().getOrDefault(target,0L),0,0,0,0,"",
                flow?FLOW_TREE:forward?FORWARD_TREE:TREE,List.of(),host.recipeOptions(target),List.copyOf(children),false,false,false);
    }

    private static String header(CraftResource target,long amount) {
        return PREFIX+"target/"+amount+"/"+ConversionPlan.digest(target.wire());
    }
    static void collect(RecipeTreePlanner.Node root,Map<String,ResourceLocation> recipes,Map<String,CraftResource> inputs) {
        if(FLOW_TREE.equals(root.ingredientKey()))recipes.put(FLOW_KEY,MARKER);
        if(FORWARD_TREE.equals(root.ingredientKey()))recipes.put(FORWARD_KEY,MARKER);
        recipes.put(header(root.item(),root.required()),MARKER);
        int index=0;
        for (var node : root.children()) {
            if (!node.ingredientKey().startsWith("batch:v2/")) continue;
            recipes.put(PREFIX+index+"/"+node.operations()+"/"+node.ingredientKey().substring("batch:v2/".length()),
                    ResourceLocation.parse(node.recipeId()));
            for (int i=0; i<node.children().size(); i++) inputs.put(INPUT+index+"/"+i,node.children().get(i).item());
            index++;
        }
    }

    static List<Step<CraftResource>> read(CraftResource target,long amount, Map<String,ResourceLocation> selected,
            Map<String,CraftResource> inputs,List<RecipeSpec<CraftResource>> catalog) {
        String header = header(target,amount);
        if (!MARKER.equals(selected.get(header)) || selected.size()<2 || selected.size()>MAX_BATCHES+1
                || inputs.size()>MAX_CHOICES) return null;
        record Encoded(int index,long count,String key) {}
        var rows = new ArrayList<Encoded>();
        var ids = new HashSet<String>();
        try {
            for (var e : selected.entrySet()) {
                if (header.equals(e.getKey())) continue;
                if (!e.getKey().startsWith(PREFIX)) return null;
                var parts = e.getKey().substring(PREFIX.length()).split("/",-1);
                if (parts.length!=3 || !parts[2].matches("[0-9a-f]{64}")) return null;
                int index = Integer.parseInt(parts[0]);
                long n = Long.parseLong(parts[1]);
                if (index<0 || index>=MAX_BATCHES || n<=0 || !parts[0].equals(""+index) || !parts[1].equals(""+n)) return null;
                rows.add(new Encoded(index,n,e.getValue()+"/"+parts[2]));
                ids.add(e.getValue().toString());
            }
            rows.sort(Comparator.comparingInt(Encoded::index));
            var byId = new HashMap<String,RecipeSpec<CraftResource>>();
            for (var r : catalog) if (ids.contains(r.id()) && supported(r))
                byId.put(r.id()+"/"+ConversionPlan.fingerprint(r),r);
            int used=0;
            var program = new ArrayList<Step<CraftResource>>();
            for (var row : rows) {
                var recipe = byId.get(row.key());
                if (recipe==null || row.index()!=program.size()) return null;
                var choices = new ArrayList<CraftResource>();
                var groups = new HashMap<String,CraftResource>();
                for (var slot : recipe.ingredients()) {
                    var key = inputs.get(INPUT+row.index()+"/"+choices.size());
                    if (key==null || !slot.alternatives().contains(key)) return null;
                    var prior = groups.putIfAbsent(RecipeTreePlanner.ingredientKey(slot.alternatives()),key);
                    if (prior!=null && !prior.equals(key)) return null;
                    choices.add(key);
                    used++;
                }
                program.add(new Step<>(recipe,row.count(),Math.multiplyExact(row.count(),recipe.outputCount()),List.copyOf(choices)));
            }
            return used==inputs.size() ? List.copyOf(program) : null;
        } catch (IllegalArgumentException | ArithmeticException malformed) { return null; }
    }
}
