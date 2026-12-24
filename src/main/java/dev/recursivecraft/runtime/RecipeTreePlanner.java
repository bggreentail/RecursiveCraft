package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.AncestorSeedBoundary;
import dev.recursivecraft.planner.ProductiveSelfLoop;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.planner.PlanExecutionVerifier.Step;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** Builds the interactive, server-authoritative recipe tree used by the terminal. */
public final class RecipeTreePlanner {
    public static final String RECIPE_OCCURRENCE_PREFIX = "recipe_occurrence:";
    public static final String BOOTSTRAP_PREFIX = RECIPE_OCCURRENCE_PREFIX+"bootstrap/";
    public static final String INGREDIENT_OCCURRENCE_PREFIX = "ingredient_occurrence:";
    public static final ResourceLocation CYCLE_SEED_RECIPE = ResourceLocation.parse("recursivecraft:cycle_seed_boundary");
    private static final int MAX_DEPTH = 96;
    private static final int MAX_VISITS = 65_536;
    private static final int MAX_ALTERNATIVE_BRANCHES = 64;
    private static final int UNREACHABLE_RANK = 1_000_000;

    private final Map<CraftResource, List<RecipeSpec<CraftResource>>> recipesByOutput;
    private final CompiledGraph graph;
    private final Map<CraftResource, Long> initialStock;
    private final Map<CraftResource, ResourceLocation> recipeOverrides;
    private final Map<String, CraftResource> ingredientOverrides;
    private final Map<String, ResourceLocation> occurrenceRecipeOverrides;
    private final Map<String, CraftResource> occurrenceIngredientOverrides;
    private final Set<CraftResource> prunedResources;
    private final Options options;
    private Map<CraftResource, Integer> resourceRanks;
    private Map<RecipeSpec<CraftResource>, Integer> recipeRanks;
    private final Map<CraftResource, List<String>> recipeOptionsByOutput;
    private final Map<CraftResource, Boolean> closedPreferredSubtrees;
    private final Map<SubtreeKey, Attempt> subtreeResults;
    private final int[] subtreeHits;
    private boolean combinedOptimizations;
    // A catalog containing any bee disables quantity pruning. This must not
    // disable exact snapshot replay for unrelated ordinary resources.
    private boolean orderReuseRequested;
    private boolean repairAttempted;
    private int[] quantityBoundPruned=new int[1],deepReplayHits=new int[1],mergedStateHits=new int[1];
    private Map<String,Boolean> rejectedReplayOccurrences=boundedMap(256);
    private int recordingReplayDelta;
    private Map<RecipeSpec<CraftResource>,List<List<RawDemand>>> rawDemandBounds=new java.util.IdentityHashMap<>();
    private boolean equivalentLeafPruning = true;
    private boolean rawDominancePruning = true;
    private boolean graphDominancePruning = true;
    private boolean sharedPruningIndexes=true;
    private boolean sharedStructuralProofs=true;
    private boolean stockedRecipePreflight=true;
    private int[] stockedPreflightChecks=new int[1],stockedPreflightHits=new int[1];
    private int[] structuralProofBuilds=new int[1],structuralProofReuses=new int[1];
    private int[] pruningIndexBuilds=new int[1],pruningIndexReuses=new int[1];
    private boolean inlineDominancePruning=true,inlineSideOutputsIndexed;
    private Set<CraftResource> inlineSideOutputs;
    private Map<CraftResource,Map<String,List<dev.recursivecraft.planner.InlineRecipeDominance.Replacement<CraftResource>>>> inlineDominance=boundedMap(64);
    private int[] inlineDominancePruned=new int[1];
    private boolean replacementDominancePruning=true;
    private Map<CraftResource,Map<String,List<dev.recursivecraft.planner.ReplacementRecipeDominance.Replacement<CraftResource>>>> replacementDominance=boundedMap(64);
    private int[] replacementDominancePruned=new int[1];
    private boolean tagExclusivePruning = true, tagExclusiveIndexed;
    private dev.recursivecraft.planner.TagExclusivePruning.Index<CraftResource> tagExclusiveIndex;
    private Map<Set<CraftResource>,Map<CraftResource,List<Set<CraftResource>>>> tagExclusiveProofs=boundedMap(128);
    private int[] tagExclusivePruned=new int[1];
    private boolean variantSetPruning=true,variantSetIndexed;
    private dev.recursivecraft.planner.VariantSetPruning.Index<CraftResource> variantSetIndex;
    private Map<Set<CraftResource>,List<dev.recursivecraft.planner.VariantSetPruning.Elimination<CraftResource>>> variantSetProofs=boundedMap(128);
    private int[] variantSetPruned=new int[1];
    private int[] rawDominancePruned = new int[1];
    private Map<CraftResource,Map<String,Set<String>>> rawDominance = boundedMap(128);
    private Map<CraftResource,Map<String,Set<String>>> graphDominance = boundedMap(128);
    private int[] equivalentLeafReplaysPruned = new int[1];
    private final Map<CraftResource,Map<String,String>> equivalentLeafClasses;
    private boolean rawQuantityPruning = true;
    private int[] rawQuantityCandidatesPruned = new int[1];
    private final Map<RecipeSpec<CraftResource>,RawTailReservation> rawTailReservations;
    private boolean failureMemory = true;
    private boolean candidateReplay;
    private final Map<String, ReplayProfile> replayProfiles;
    private final Map<CraftResource,Boolean> replayEligibility;
    private final Map<ReplayKey, ReplayDelta> failureResults;
    private int[] failureMemoryHits = new int[1];
    private boolean localReplayReuse = true;
    private final Map<ReplayKey,ReplayDelta> localReplayResults;
    private int[] localReplayReuseHits = new int[1];
    private boolean cycleStructureReuse = true;
    private final Map<CycleStructureKey,CycleStructureMemo> cycleStructures;
    private int[] cycleStructureReuseHits = new int[1];
    private boolean seedDescriptorReuse=!"0".equals(System.getProperty("recursivecraft.planner.seedDescriptorReuse","1"));
    // Only productive, fully explored seed candidates. No trees, state allocations or
    // failed searches enter this request/unchanged-stock replay cache.
    private Map<SeedDescriptorKey,SeedDescriptor> seedDescriptors=boundedMap(64);
    private int[] seedDescriptorHits=new int[1];
    private boolean negativeCycleReuse=!"0".equals(System.getProperty("recursivecraft.planner.negativeCycleReuse","1"));
    private int[] negativeCycleReuseHits=new int[1];
    private boolean cycleOrderingReuse=!"0".equals(System.getProperty("recursivecraft.planner.cycleOrderingReuse","1"));
    private boolean incrementalOccurrencePaths=!"0".equals(System.getProperty("recursivecraft.planner.incrementalOccurrencePaths","1"));
    private int[] cycleOrderingHits=new int[1];
    private CraftResource orderedCycleRoot;
    private final Map<List<CraftResource>,List<CraftResource>> cycleIngredientOrder=new java.util.IdentityHashMap<>();
    private boolean indexedCycleOrdering=!"0".equals(System.getProperty("recursivecraft.planner.indexedCycleOrdering","1"));
    // Stock is immutable for a planner and its replay copies, but not for bootstrap planners.
    // Only ordering is cached: no seed, feasibility or recursion-budget result is reused.
    private Map<List<CraftResource>,List<CraftResource>> cycleBaseOrder=new java.util.IdentityHashMap<>();
    private Map<CraftResource,Long> cycleStockLookup;
    private boolean bootstrapModelReuse=!"0".equals(System.getProperty("recursivecraft.planner.bootstrapModelReuse","1"));
    private boolean bootstrapReachability=!"0".equals(System.getProperty("recursivecraft.planner.bootstrapReachability","1"));
    private boolean bootstrapIndexReuse=!"0".equals(System.getProperty("recursivecraft.planner.bootstrapIndexReuse","1"));
    private int[] bootstrapUnreachableSkipped=new int[1];
    public int bootstrapUnreachableSkipped(){return bootstrapUnreachableSkipped[0];}
    private BootstrapModels bootstrapModels=new BootstrapModels();
    private static final class BootstrapModels {
        List<RecipeSpec<CraftResource>> catalog;
        RecipeTreePlanner template;
        int reused;
    }
    public int bootstrapModelReuseHits(){return bootstrapModels.reused;}
    private boolean conversionSupplyAccepted;
    public boolean conversionSupplyAccepted(){return conversionSupplyAccepted;}
    private boolean resourceBoundRejected;
    private String resourceBoundStatus="not_attempted";
    private dev.recursivecraft.planner.ResourcePotentialBounds.Certificate<CraftResource> resourceBoundCertificate;
    public boolean resourceBoundRejected(){return resourceBoundRejected;}
    public String resourceBoundStatus(){return resourceBoundStatus;}
    public Map<CraftResource,dev.recursivecraft.planner.ResourcePotentialBounds.Rational> resourceBoundWeights(){
        return resourceBoundCertificate==null?Map.of():resourceBoundCertificate.weights();
    }
    // Pure catalog preprocessing only: never cache a stock allocation, shortage,
    // seed floor or execution result. Serial replays have the same recipe objects.
    private boolean tailReuse=!"0".equals(System.getProperty("recursivecraft.planner.tailReuse","1"));
    private Map<String,RecipeSpec<CraftResource>> bootstrapSpecs;
    private CycleChoiceGuards collectingCycleGuards;
    private int parallelReplayHelpers;
    private int parallelMinimumVisits=128;
    private long parallelMinimumNanos=500_000L;
    private volatile int parallelReplayTasks,parallelReplayAccepted;
    private volatile ReplayBudget replayBudget;
    private int visits;
    private boolean budgetExhausted;
    /**
     * Stall policy: the automatic path stops when no better plan has been found for this long, so
     * a hopeless request costs a fraction of its budget instead of all of it. Manual/partial
     * modes and jvm override {@code -Drecursivecraft.planner.stallMs} take precedence.
     */
    private long stallNanos;
    private long lastProgressNanos;
    private long lastDeficitScalar=Long.MAX_VALUE;
    /** Consecutive best-plan checkpoints whose deficit sits on a producer-less resource. */
    private boolean stalledOut;
    private long deadlineNanos;

    public RecipeTreePlanner(
            List<RecipeSpec<CraftResource>> recipes,
            Map<CraftResource, Long> initialStock,
            Map<CraftResource, ResourceLocation> recipeOverrides,
            Map<String, CraftResource> ingredientOverrides,
            Set<CraftResource> prunedResources) {
        this(recipes, initialStock, recipeOverrides, ingredientOverrides, prunedResources,
                Options.automatic(RecipeGraphScc.cyclicResources(recipes)));
    }

    public RecipeTreePlanner(
            List<RecipeSpec<CraftResource>> recipes,
            Map<CraftResource, Long> initialStock,
            Map<CraftResource, ResourceLocation> recipeOverrides,
            Map<String, CraftResource> ingredientOverrides,
            Set<CraftResource> prunedResources,
            Options options) {
        this(recipes, initialStock, recipeOverrides, ingredientOverrides,
                Map.of(), Map.of(), prunedResources, options);
    }

    public RecipeTreePlanner(
            List<RecipeSpec<CraftResource>> recipes,
            Map<CraftResource, Long> initialStock,
            Map<CraftResource, ResourceLocation> recipeOverrides,
            Map<String, CraftResource> ingredientOverrides,
            Map<String, ResourceLocation> occurrenceRecipeOverrides,
            Map<String, CraftResource> occurrenceIngredientOverrides,
            Set<CraftResource> prunedResources,
            Options options) {
        resourceRanks=new HashMap<>();recipeRanks=new java.util.IdentityHashMap<>();
        // -Drecursivecraft.planner.budgetMs=<ms> overrides the per-request budget without a rebuild,
        // so the latency/coverage trade-off can be chosen per pack (2000 = measured default).
        long budgetOverride=Long.getLong("recursivecraft.planner.budgetMs",-1L);
        long budgetNanos=budgetOverride>0?budgetOverride*1_000_000L:options.maxNanos();
        deadlineNanos = budgetNanos <= 0 ? Long.MAX_VALUE : System.nanoTime() + budgetNanos;
        long stallOverride=Long.getLong("recursivecraft.planner.stallMs",-1L);
        // Off by default: on the 400-target corpus every window we measured (300/500/800 ms) cost two
        // solvable targets while saving no measurable time, because the hopeless targets keep shrinking
        // their deficit and therefore look productive. Opt in when a much larger budget makes idling
        // visible: -Drecursivecraft.planner.stallMs=<ms>.
        stallNanos = stallOverride>0L ? stallOverride*1_000_000L : 0L;
        lastProgressNanos=System.nanoTime();
        graph = compile(recipes,deadlineNanos);
        budgetExhausted = System.nanoTime()>=deadlineNanos;
        if (options.ignoreComponents()) {
            // Ignore components when matching stock, but never replace an exact
            // recipe output with another component variant of the same item.
            // Some mods use one item ID for every upgrade stage; treating every
            // stage's recipe as a candidate for every other stage skips required
            // upgrades and can turn the base recipe into a false self-cycle.
            // Keep the old same-ID fallback only when no exact output exists.
            var grouped = new HashMap<CraftResource, List<RecipeSpec<CraftResource>>>();
            for (var recipe : graph.recipes())
                grouped.computeIfAbsent(ItemComponentMode.key(recipe.output()), ignored -> new ArrayList<>()).add(recipe);
            var compatible = new HashMap<>(graph.byOutput());
            grouped.forEach((key, values) -> compatible.putIfAbsent(key, values.stream()
                    .sorted(Comparator.comparing(RecipeSpec::id)).toList()));
            recipesByOutput = Map.copyOf(compatible);
            var compatibleOptions = new HashMap<CraftResource, List<String>>();
            compatible.forEach((key, values) -> compatibleOptions.put(key,
                    values.stream().map(RecipeSpec::id).toList()));
            recipeOptionsByOutput = Map.copyOf(compatibleOptions);
        } else {
            recipesByOutput = graph.byOutput();
            recipeOptionsByOutput = graph.options();
        }
        // Only a read-only snapshot may cross requests. The caller's map can change
        // in place between requests; never key on its identity or on a hash alone.
        StockSnapshot snapshot=graph.snapshots().capture(initialStock);
        this.initialStock=snapshot.stock();
        this.positiveStock=snapshot.support();
        this.cycleStockLookup=snapshot.lookup();
        var resolved = new HashMap<>(resolveReboundPreferences(recipeOverrides, recipesByOutput));
        // Saved overrides still win over the catalog's manual-pattern default (putIfAbsent semantics).
        manualPatternDefaults(graph, options.ignoreComponents(), recipesByOutput).forEach(resolved::putIfAbsent);
        this.recipeOverrides = Map.copyOf(resolved);
        this.ingredientOverrides = Map.copyOf(ingredientOverrides);
        this.occurrenceRecipeOverrides = Map.copyOf(occurrenceRecipeOverrides);
        this.occurrenceIngredientOverrides = Map.copyOf(occurrenceIngredientOverrides);
        this.prunedResources = Set.copyOf(prunedResources);
        this.options = options;
        closedPreferredSubtrees = new HashMap<>();
        subtreeResults = new LinkedHashMap<>(64, 0.75F, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<SubtreeKey, Attempt> eldest) {
                return size() > 64;
            }
        };
        subtreeHits = new int[1];
        equivalentLeafClasses = new HashMap<>();
        rawTailReservations = new java.util.IdentityHashMap<>();
        replayProfiles = boundedMap(64);
        replayEligibility = boundedMap(256);
        failureResults = boundedMap(64);
        localReplayResults = boundedMap(64);
        cycleStructures = boundedMap(64);
        if (!options.fixed() && !options.manual() && !options.partial() && System.nanoTime() < deadlineNanos) {
            var stockedKeys=snapshot.support();
            loadOrComputeRanks(graph, stockedKeys);
            loadOrComputeReachability(graph, stockedKeys);
        }
    }

    // Small bounded cache of catalog structure with lazy immutable ingredient values.
    // Mutable ingredient maps synchronize publication; stock and choices remain request-local.
    private record CompiledGraph(Domains domains,List<RecipeSpec<CraftResource>> recipes,
            Map<CraftResource,List<RecipeSpec<CraftResource>>> byOutput, Map<CraftResource,List<String>> options,
            Map<RecipeSpec<CraftResource>,List<IngredientGroup>> groups,Map<RecipeSpec<CraftResource>,List<String>> inputKeys,
            dev.recursivecraft.planner.GraphPruningIndexes<CraftResource> pruningIndexes,
            dev.recursivecraft.planner.RecipeReachability<CraftResource> reachability,
            dev.recursivecraft.planner.RecipeRankIndex<CraftResource> rankIndex,
            dev.recursivecraft.planner.ResourcePotentialBounds<CraftResource> potentialBounds,
            BootstrapRecipeIndex bootstrapIndex, StockSnapshots snapshots, boolean beeOutputs) {}

    private record StockSnapshot(Map<CraftResource,Long> stock,
            Map<CraftResource,Long> lookup, Set<CraftResource> support) {
        boolean matches(Map<CraftResource,Long> source) {
            if(source==stock)return true;
            if(source.size()!=stock.size())return false;
            for(var e:source.entrySet())
                if(!e.getValue().equals(lookup.get(e.getKey())))return false;
            return true;
        }
    }
    // Exact stock generations are scoped to their immutable compiled catalog.
    private static final class StockSnapshots {
        private volatile StockSnapshot last;
        private Orders recent;
        synchronized Orders orders(Map<CraftResource,Long> stock,Options options) {
            if(recent==null || !recent.options.equals(options)
                    || (recent.inventory!=stock && !recent.inventory.equals(stock)))
                recent=new Orders(stock,options);
            else recent.inventory=stock; // equal immutable content after a transient bootstrap stock
            return recent;
        }
        StockSnapshot capture(Map<CraftResource,Long> source) {
            StockSnapshot prior=last;
            if(prior!=null && prior.matches(source))return prior;
            var frozen=Map.copyOf(source);
            var keys=new HashSet<CraftResource>();
            frozen.forEach((k,n)->{if(n>0)keys.add(k);});
            // Ranks and reachability depend only on positive support; candidate
            // ordering and actual planning always read the exact new quantities.
            var support=prior!=null && keys.equals(prior.support())?prior.support():Set.copyOf(keys);
            var lookup=java.util.Collections.unmodifiableMap(new HashMap<>(frozen));
            var result=new StockSnapshot(frozen,lookup,support);
            if(frozen.size()<=65536)last=result;
            return result;
        }
    }
    /** Catalog-only lookup, built on demand, bounded by the compiled-graph cache.
     * Preserve the exact output-map traversal (including duplicate-ID overwrite
     * order). No quantities, stocks, choices or failed searches are stored here. */
    private static final class BootstrapRecipeIndex {
        private Map<String,RecipeSpec<CraftResource>> snapshot;
        synchronized Map<String,RecipeSpec<CraftResource>> get(Map<CraftResource,List<RecipeSpec<CraftResource>>> view) {
            if(snapshot==null) {
                var specs=new HashMap<String,RecipeSpec<CraftResource>>();
                for(var list:view.values())for(var recipe:list)specs.put(recipe.id(),recipe);
                snapshot=Map.copyOf(specs);
            }
            return snapshot;
        }
    }
    private static final java.util.ArrayDeque<CompiledGraph> GRAPHS = new java.util.ArrayDeque<>();
    private static CompiledGraph compile(List<RecipeSpec<CraftResource>> recipes,long deadline) {
        synchronized (GRAPHS) {
            for (var graph : GRAPHS) if (graph.recipes().equals(recipes)) return graph;
        }
        Map<CraftResource,List<RecipeSpec<CraftResource>>> index = new HashMap<>();
        for (var recipe : recipes) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(System.nanoTime()>=deadline)return new CompiledGraph(new Domains(),List.of(),Map.of(),Map.of(),Map.of(),Map.of(),
                    new dev.recursivecraft.planner.GraphPruningIndexes<>(List.of()),
                    new dev.recursivecraft.planner.RecipeReachability<>(List.of()),
                    new dev.recursivecraft.planner.RecipeRankIndex<>(List.of()),
                    new dev.recursivecraft.planner.ResourcePotentialBounds<>(List.of(),RecipeTreePlanner::potentialResource),new BootstrapRecipeIndex(),new StockSnapshots(),false);
            index.computeIfAbsent(recipe.output(), ignored -> new ArrayList<>()).add(recipe);
        }
        Map<CraftResource,List<String>> choices = new HashMap<>();
        index.replaceAll((key, values) -> values.stream().sorted(Comparator.comparing(RecipeSpec::id)).toList());
        index.forEach((key, values) -> choices.put(key, values.stream().map(RecipeSpec::id).toList()));
        Map<RecipeSpec<CraftResource>,List<IngredientGroup>> groups=java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());
        Map<RecipeSpec<CraftResource>,List<String>> inputs=java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());
        // Compile only the output index. Grouping/hash work for unrelated tag-heavy
        // recipes must not consume the entire first-preview budget.
        var frozen=List.copyOf(recipes);
        var rankIndex=new dev.recursivecraft.planner.RecipeRankIndex<>(frozen);
        var graph = new CompiledGraph(new Domains(),frozen,Map.copyOf(index),Map.copyOf(choices),groups,inputs,
                new dev.recursivecraft.planner.GraphPruningIndexes<>(frozen),
                new dev.recursivecraft.planner.RecipeReachability<>(frozen,BeeResources::predicate),
                rankIndex,
                new dev.recursivecraft.planner.ResourcePotentialBounds<>(frozen,RecipeTreePlanner::potentialResource,rankIndex::consumingRecipes),new BootstrapRecipeIndex(),
                new StockSnapshots(),index.keySet().stream().anyMatch(BeeResources::predicate));
        synchronized (GRAPHS) { GRAPHS.addFirst(graph); while(GRAPHS.size()>4)GRAPHS.removeLast(); }
        return graph;
    }

    /**
     * Reachability and recipe ranks are facts about the catalog (plus, for reachability, the
     * stocked key set) — not about the target. Recomputing them inside every request used to
     * dominate first-preview latency: measured 534 ms for the reachability pass and about 160 ms
     * for the 95k recipe ranks on the lightning pack, against ~22 ms of actual planning.
     * Analytical results that ran out of budget are never cached.
     */
    private record RankEntry(CompiledGraph graph, Set<CraftResource> stocked,
            Map<CraftResource, Integer> resourceRanks,
            Map<RecipeSpec<CraftResource>, Integer> recipeRanks) {}
    // A seed bootstrap commonly alternates the original stock with several exact
    // post-bootstrap supports. Two FIFO entries evicted these tables every replay.
    private static final int RANK_CACHE_LIMIT = 8;
    private static final java.util.ArrayDeque<RankEntry> RANK_CACHE = new java.util.ArrayDeque<>();
    // Diagnostic old/new modes keep separate equal-size result caches for fair comparisons.
    private static final java.util.ArrayDeque<RankEntry> LEGACY_RANK_CACHE = new java.util.ArrayDeque<>();
    private static final java.util.ArrayDeque<RankEntry> STOCK_ROOTED_RANK_CACHE = new java.util.ArrayDeque<>();
    private boolean stockRootedAccepted;
    private boolean earlyStockRooted=!"0".equals(System.getProperty("recursivecraft.planner.earlyStockRooted","1"));
    private boolean earlyStockRootedAccepted;
    public boolean earlyStockRootedAccepted(){return earlyStockRootedAccepted;}
    private boolean acyclicProposal;
    public boolean stockRootedAccepted(){return stockRootedAccepted;}
    /** Immutable optimistic resource support; never a quantity or execution proof. */
    private Set<CraftResource> cycleReachable = Set.of();
    private boolean reachabilityComplete;
    private boolean stockReplayPruning=!"0".equals(System.getProperty("recursivecraft.planner.stockReplayPruning","1"));
    private boolean stockReplayPruned;
    public boolean stockReplayPruned(){return stockReplayPruned;}
    private boolean stockUnreachable(CraftResource resource) {
        return stockReplayPruning && reachabilityComplete
                && initialAllocation==null && !options.fixed() && !options.manual()
                && !options.partial() && !options.ignoreComponents() && options.expandedResources().isEmpty()
                && !BeeResources.predicate(resource) && !JeiSelectionPlanning.isTarget(resource)
                && !cycleReachable.contains(resource);
    }

    private void loadOrComputeReachability(CompiledGraph graph, Set<CraftResource> stockedKeys) {
        synchronized (REACH_CACHE) {
            for (var entry : REACH_CACHE) {
                if (entry.graph() == graph && (entry.stocked()==stockedKeys || entry.stocked().equals(stockedKeys))) {
                    cycleReachable=entry.reachable();
                    reachabilityComplete=true;
                    return;
                }
            }
        }
        var computed=graph.reachability().calculate(stockedKeys,()->System.nanoTime()>=deadlineNanos);
        if(computed.isEmpty()){budgetExhausted=true;return;}
        cycleReachable=computed.get();
        reachabilityComplete=true;
        synchronized (REACH_CACHE) {
            REACH_CACHE.addFirst(new ReachEntry(graph, Set.copyOf(stockedKeys), cycleReachable));
            while (REACH_CACHE.size() > 2) REACH_CACHE.removeLast();
        }
    }

    private record ReachEntry(CompiledGraph graph, Set<CraftResource> stocked, Set<CraftResource> reachable) {}
    private static final java.util.ArrayDeque<ReachEntry> REACH_CACHE = new java.util.ArrayDeque<>();

    private void loadOrComputeRanks(CompiledGraph graph, Set<CraftResource> stockedKeys) {
        // The shared rank cache belongs to the trial: by default the ranks are computed per request
        // exactly as before, so the released behaviour and its test contract stay untouched.
        if(!trialEnabled()) {
            resourceRanks.putAll(dev.recursivecraft.planner.RecipeReachabilityRanks.calculate(graph.recipes(),
                    stockedKeys, () -> {dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
                        return System.nanoTime()>=deadlineNanos;}));
            if(System.nanoTime()<deadlineNanos) for (var recipe : graph.recipes())
                recipeRanks.put(recipe, calculateRecipeRank(recipe));
            else budgetExhausted=true;
            return;
        }
        boolean indexed=!"0".equals(System.getProperty("recursivecraft.planner.rankIndex","1"));
        var cache=indexed?RANK_CACHE:LEGACY_RANK_CACHE;
        synchronized (cache) {
            for (var iterator=cache.iterator();iterator.hasNext();) {
                var entry=iterator.next();
                if (entry.graph() == graph && (entry.stocked()==stockedKeys || entry.stocked().equals(stockedKeys))) {
                    // Reference the cached immutable snapshots directly. Copying 60k + 95k entries
                    // into fresh per-request maps cost 14-16 ms on every request; the tables are
                    // only ever read after construction, so sharing them is safe.
                    resourceRanks=entry.resourceRanks();
                    recipeRanks=entry.recipeRanks();
                    iterator.remove();cache.addFirst(entry);
                    return;
                }
            }
        }
        if(indexed) {
            var computed=graph.rankIndex().calculate(stockedKeys,UNREACHABLE_RANK,()->{
                dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=deadlineNanos;
            });
            if(computed.isEmpty()){budgetExhausted=true;return;}
            var result=computed.get();
            resourceRanks=result.resources();recipeRanks=result.recipes();
            if(resourceRanks.isEmpty())return;
            var snapshot=new RankEntry(graph,Set.copyOf(stockedKeys),resourceRanks,recipeRanks);
            synchronized(cache){cache.addFirst(snapshot);while(cache.size()>RANK_CACHE_LIMIT)cache.removeLast();}
            return;
        }
        var computedResources = dev.recursivecraft.planner.RecipeReachabilityRanks.calculate(graph.recipes(),
                stockedKeys, () -> {dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
                    return System.nanoTime()>=deadlineNanos;});
        if (System.nanoTime()>=deadlineNanos) { budgetExhausted=true; return; }
        computedResources=new HashMap<>(computedResources);
        var computedRecipes = new java.util.IdentityHashMap<RecipeSpec<CraftResource>, Integer>();
        for (var recipe : graph.recipes()) computedRecipes.put(recipe, calculateRecipeRank(recipe, computedResources));
        // An empty analysis means "expired"; it must not become a shared proof.
        if (computedResources.isEmpty()) { resourceRanks.putAll(computedResources); return; }
        // Both paths hand out the same immutable snapshots, so no instance ever mutates them.
        // Keep equals-based lookups, but avoid the dense immutable map's probe
        // chains and repeated deep RecipeSpec hashing. Only these unmodifiable
        // wrappers escape; their backing copies are never mutated or exposed.
        var snapshot = new RankEntry(graph, Set.copyOf(stockedKeys),
                java.util.Collections.unmodifiableMap(computedResources),
                java.util.Collections.unmodifiableMap(new HashMap<>(computedRecipes)));
        resourceRanks=snapshot.resourceRanks();
        recipeRanks=snapshot.recipeRanks();
        synchronized (cache) { cache.addFirst(snapshot); while(cache.size()>RANK_CACHE_LIMIT)cache.removeLast(); }
    }
    /**
     * The catalog's manual-pattern default (one id per output) depends only on the compiled graph,
     * so it is computed once per graph instead of scanning all 54k outputs on every request.
     */
    private record ManualDefaults(CompiledGraph graph, boolean ignoreComponents,
            Map<CraftResource,ResourceLocation> defaults) {}
    private static final java.util.ArrayDeque<ManualDefaults> MANUAL_DEFAULTS = new java.util.ArrayDeque<>();
    private static Map<CraftResource,ResourceLocation> manualPatternDefaults(CompiledGraph graph,
            boolean ignoreComponents, Map<CraftResource,List<RecipeSpec<CraftResource>>> byOutput) {
        // The component-ignoring mode indexes outputs differently, so it must not share an entry with
        // the plain view: the defaults are derived from whichever view is in use.
        synchronized (MANUAL_DEFAULTS) {
            for (var entry : MANUAL_DEFAULTS)
                if (entry.graph() == graph && entry.ignoreComponents() == ignoreComponents)
                    return entry.defaults();
        }
        Map<CraftResource,ResourceLocation> defaults = new HashMap<>();
        byOutput.forEach((output, candidates) -> candidates.stream()
                .filter(r -> r.id().startsWith(dev.recursivecraft.content.ManualPatternItem.PREFIX))
                .min(Comparator.comparing(RecipeSpec::id))
                .ifPresent(r -> defaults.put(output, ResourceLocation.parse(r.id()))));
        var snapshot = Map.copyOf(defaults);
        synchronized (MANUAL_DEFAULTS) {
            MANUAL_DEFAULTS.addFirst(new ManualDefaults(graph, ignoreComponents, snapshot));
            while (MANUAL_DEFAULTS.size() > 4) MANUAL_DEFAULTS.removeLast();
        }
        return snapshot;
    }
    private int calculateRecipeRank(RecipeSpec<CraftResource> recipe, Map<CraftResource,Integer> ranks) {        int maximum = 0;
        for (RecipeSpec.IngredientSpec<CraftResource> ingredient : recipe.ingredients()) {
            int alternative = ingredient.alternatives().stream()
                    .mapToInt(value -> ranks.getOrDefault(value, UNREACHABLE_RANK))
                    .min().orElse(UNREACHABLE_RANK);
            if (alternative >= UNREACHABLE_RANK) return UNREACHABLE_RANK;
            maximum = Math.max(maximum, alternative);
        }
        return maximum >= UNREACHABLE_RANK - 1 ? UNREACHABLE_RANK : maximum + 1;
    }

    private RecipeTreePlanner(RecipeTreePlanner parent,Choices choices,Options options) {
        this(parent,choices,options,false);
    }
    private RecipeTreePlanner(RecipeTreePlanner parent,Choices choices,Options options,boolean isolated) {
        this.graph=parent.graph;this.recipesByOutput=parent.recipesByOutput;this.recipeOptionsByOutput=parent.recipeOptionsByOutput;
        this.positiveStock=parent.positiveStock;
        this.initialStock=parent.initialStock;this.recipeOverrides=parent.recipeOverrides;this.ingredientOverrides=parent.ingredientOverrides;
        this.occurrenceRecipeOverrides=choices.recipes();this.occurrenceIngredientOverrides=choices.ingredients();
        this.prunedResources=parent.prunedResources;this.options=options;this.deadlineNanos=parent.deadlineNanos;
        this.resourceRanks=parent.resourceRanks;this.recipeRanks=parent.recipeRanks;
        this.cycleReachable=parent.cycleReachable;this.reachabilityComplete=parent.reachabilityComplete;
        this.stockReplayPruning=parent.stockReplayPruning;
        this.stallNanos=parent.stallNanos;this.lastProgressNanos=parent.lastProgressNanos;
        this.closedPreferredSubtrees=isolated?new HashMap<>(parent.closedPreferredSubtrees):parent.closedPreferredSubtrees;
        this.subtreeResults=isolated?copyBounded(parent.subtreeResults,64):parent.subtreeResults;
        this.subtreeHits=isolated?new int[1]:parent.subtreeHits;
        this.equivalentLeafPruning=parent.equivalentLeafPruning;
        this.rawDominancePruning=parent.rawDominancePruning;
        this.graphDominancePruning=parent.graphDominancePruning;
        this.sharedPruningIndexes=parent.sharedPruningIndexes;
        this.sharedStructuralProofs=parent.sharedStructuralProofs;
        this.stockedRecipePreflight=parent.stockedRecipePreflight;
        this.stockedPreflightChecks=isolated?new int[1]:parent.stockedPreflightChecks;
        this.stockedPreflightHits=isolated?new int[1]:parent.stockedPreflightHits;
        this.structuralProofBuilds=isolated?new int[1]:parent.structuralProofBuilds;
        this.structuralProofReuses=isolated?new int[1]:parent.structuralProofReuses;
        this.pruningIndexBuilds=isolated?new int[1]:parent.pruningIndexBuilds;
        this.pruningIndexReuses=isolated?new int[1]:parent.pruningIndexReuses;
        this.inlineDominancePruning=parent.inlineDominancePruning;this.inlineSideOutputsIndexed=parent.inlineSideOutputsIndexed;
        this.inlineSideOutputs=parent.inlineSideOutputs;
        this.inlineDominance=isolated?copyBounded(parent.inlineDominance,64):parent.inlineDominance;
        this.inlineDominancePruned=isolated?new int[1]:parent.inlineDominancePruned;
        this.replacementDominancePruning=parent.replacementDominancePruning;
        this.replacementDominance=isolated?copyBounded(parent.replacementDominance,64):parent.replacementDominance;
        this.replacementDominancePruned=isolated?new int[1]:parent.replacementDominancePruned;
        this.tagExclusivePruning=parent.tagExclusivePruning;this.tagExclusiveIndexed=parent.tagExclusiveIndexed;
        this.tagExclusiveIndex=parent.tagExclusiveIndex;
        this.tagExclusiveProofs=isolated?copyBounded(parent.tagExclusiveProofs,128):parent.tagExclusiveProofs;
        this.tagExclusivePruned=isolated?new int[1]:parent.tagExclusivePruned;
        this.variantSetPruning=parent.variantSetPruning;this.variantSetIndexed=parent.variantSetIndexed;
        this.variantSetIndex=parent.variantSetIndex;
        this.variantSetProofs=isolated?copyBounded(parent.variantSetProofs,128):parent.variantSetProofs;
        this.variantSetPruned=isolated?new int[1]:parent.variantSetPruned;
        this.rawDominancePruned=isolated?new int[1]:parent.rawDominancePruned;
        this.rawDominance=isolated?copyBounded(parent.rawDominance,128):parent.rawDominance;
        this.graphDominance=isolated?copyBounded(parent.graphDominance,128):parent.graphDominance;
        this.equivalentLeafReplaysPruned=isolated?new int[1]:parent.equivalentLeafReplaysPruned;
        this.equivalentLeafClasses=isolated?new HashMap<>(parent.equivalentLeafClasses):parent.equivalentLeafClasses;
        this.rawQuantityPruning=parent.rawQuantityPruning;
        this.rawQuantityCandidatesPruned=isolated?new int[1]:parent.rawQuantityCandidatesPruned;
        this.rawTailReservations=isolated?new HashMap<>(parent.rawTailReservations):parent.rawTailReservations;
        this.failureMemory=parent.failureMemory;
        this.candidateReplay=true;
        this.combinedOptimizations=parent.combinedOptimizations;
        this.quantityBoundPruned=isolated?new int[1]:parent.quantityBoundPruned;
        this.deepReplayHits=isolated?new int[1]:parent.deepReplayHits;
        this.mergedStateHits=isolated?new int[1]:parent.mergedStateHits;
        this.rejectedReplayOccurrences=isolated?copyBounded(parent.rejectedReplayOccurrences,256):parent.rejectedReplayOccurrences;
        if(isolated)rawDemandBounds.putAll(parent.rawDemandBounds);else rawDemandBounds=parent.rawDemandBounds;
        this.replayProfiles=isolated?copyBounded(parent.replayProfiles,64):parent.replayProfiles;
        this.replayEligibility=isolated?copyBounded(parent.replayEligibility,256):parent.replayEligibility;
        this.failureResults=isolated?copyBounded(parent.failureResults,64):parent.failureResults;
        this.failureMemoryHits=isolated?new int[1]:parent.failureMemoryHits;
        this.localReplayReuse=parent.localReplayReuse;
        this.localReplayResults=isolated?copyBounded(parent.localReplayResults,64):parent.localReplayResults;
        this.localReplayReuseHits=isolated?new int[1]:parent.localReplayReuseHits;
        this.cycleStructureReuse=parent.cycleStructureReuse;
        this.cycleStructures=isolated?copyBounded(parent.cycleStructures,64):parent.cycleStructures;
        this.cycleStructureReuseHits=isolated?new int[1]:parent.cycleStructureReuseHits;
        this.seedDescriptorReuse=parent.seedDescriptorReuse;
        this.seedDescriptors=isolated?copyBounded(parent.seedDescriptors,64):parent.seedDescriptors;
        this.seedDescriptorHits=isolated?new int[1]:parent.seedDescriptorHits;
        this.negativeCycleReuse=parent.negativeCycleReuse;
        this.negativeCycleReuseHits=isolated?new int[1]:parent.negativeCycleReuseHits;
        this.cycleOrderingReuse=parent.cycleOrderingReuse;
        this.indexedCycleOrdering=parent.indexedCycleOrdering;
        this.cycleBaseOrder=isolated?new java.util.IdentityHashMap<>(parent.cycleBaseOrder):parent.cycleBaseOrder;
        this.cycleStockLookup=parent.cycleStockLookup; // read-only after publication
        this.sharedIngredientStructure=parent.sharedIngredientStructure;
        this.incrementalOccurrencePaths=parent.incrementalOccurrencePaths;
        this.cycleOrderingHits=isolated?new int[1]:parent.cycleOrderingHits;
        this.bootstrapModelReuse=parent.bootstrapModelReuse;
        this.bootstrapReachability=parent.bootstrapReachability;
        this.bootstrapIndexReuse=parent.bootstrapIndexReuse;
        this.bootstrapUnreachableSkipped=isolated?new int[1]:parent.bootstrapUnreachableSkipped;
        this.earlyStockRooted=parent.earlyStockRooted;
        this.tailReuse=parent.tailReuse;
        this.bootstrapSpecs=parent.bootstrapSpecs; // published immutable map
        // Parallel lookahead owns a separate mutable model cache. Serial occurrence
        // replays share only the unchanged bootstrap problem, never its solution.
        this.bootstrapModels=isolated?new BootstrapModels():parent.bootstrapModels;
        if(negativeCycleReuse)this.components=parent.components;
        this.replayBudget=parent.replayBudget;
        if(isolated) {
            lazyGroups.putAll(parent.lazyGroups);lazyInputKeys.putAll(parent.lazyInputKeys);
            components=parent.components;
        } else if(tailReuse) {
            lazyGroups=parent.lazyGroups;lazyInputKeys=parent.lazyInputKeys;
        }
    }
    private boolean sharedIngredientStructure=!"0".equals(System.getProperty("recursivecraft.planner.sharedIngredientStructure","1"));
    private Map<RecipeSpec<CraftResource>,List<IngredientGroup>> lazyGroups=new java.util.IdentityHashMap<>();
    private Map<RecipeSpec<CraftResource>,List<String>> lazyInputKeys=new java.util.IdentityHashMap<>();
    private int cyclePatternRemaining, totalCyclePatternVisits;
    private boolean cycleSearchTruncated;
    private String stopReason="";
    private int replayCount;
    private Result checkpointResult;
    private java.util.function.Consumer<Result> progress = ignored -> {};
    public RecipeTreePlanner onProgress(java.util.function.Consumer<Result> listener) {
        progress=java.util.Objects.requireNonNull(listener);return this;
    }
    private void publish(Result result) { if(result.successful() && result.complete())progress.accept(result); }
    public String stopReason(){return stopReason;}
    public int visits(){return visits;}
    public int replayCount(){return replayCount;}
    public int equivalentLeafReplaysPruned(){return equivalentLeafReplaysPruned[0];}
    public int rawDominancePruned(){return rawDominancePruned[0];}
    RecipeTreePlanner withRawDominancePruning(boolean enabled){rawDominancePruning=enabled;return this;}
    RecipeTreePlanner withGraphDominancePruning(boolean enabled){graphDominancePruning=enabled;return this;}
    RecipeTreePlanner withInlineDominancePruning(boolean enabled){inlineDominancePruning=enabled;return this;}
    public int inlineDominancePruned(){return inlineDominancePruned[0];}
    RecipeTreePlanner withReplacementDominancePruning(boolean enabled){replacementDominancePruning=enabled;return this;}
    public int replacementDominancePruned(){return replacementDominancePruned[0];}
    RecipeTreePlanner withTagExclusivePruning(boolean enabled){tagExclusivePruning=enabled;return this;}
    public int tagExclusivePruned(){return tagExclusivePruned[0];}
    RecipeTreePlanner withVariantSetPruning(boolean enabled){variantSetPruning=enabled;return this;}
    public int variantSetPruned(){return variantSetPruned[0];}
    RecipeTreePlanner withSharedPruningIndexes(boolean enabled){sharedPruningIndexes=enabled;return this;}
    RecipeTreePlanner withSharedStructuralProofs(boolean enabled){sharedStructuralProofs=enabled;return this;}
    RecipeTreePlanner withStockedRecipePreflight(boolean enabled){stockedRecipePreflight=enabled;return this;}
    public int stockedPreflightChecks(){return stockedPreflightChecks[0];}
    public int stockedPreflightHits(){return stockedPreflightHits[0];}
    public int structuralProofBuilds(){return structuralProofBuilds[0];}
    public int structuralProofReuses(){return structuralProofReuses[0];}
    public int pruningIndexBuilds(){return pruningIndexBuilds[0];}
    public int pruningIndexReuses(){return pruningIndexReuses[0];}
    /** Package-local control for differential accuracy and performance tests. */
    RecipeTreePlanner withEquivalentLeafPruning(boolean enabled) {
        equivalentLeafPruning=enabled;
        return this;
    }
    public int rawQuantityCandidatesPruned(){return rawQuantityCandidatesPruned[0];}
    /** Package-local baseline control, independent of equivalent-leaf pruning. */
    RecipeTreePlanner withRawQuantityPruning(boolean enabled) {
        rawQuantityPruning=enabled;
        return this;
    }
    int reusedPreferredSubtrees(){return subtreeHits[0];}
    public int failureMemoryHits(){return failureMemoryHits[0];}
    RecipeTreePlanner withFailureMemory(boolean enabled){failureMemory=enabled;return this;}
    public int localReplayReuseHits(){return localReplayReuseHits[0];}
    RecipeTreePlanner withLocalReplayReuse(boolean enabled){localReplayReuse=enabled;return this;}
    public int cycleStructureReuseHits(){return cycleStructureReuseHits[0];}
    public int negativeCycleReuseHits(){return negativeCycleReuseHits[0];}
    public int cycleOrderingReuseHits(){return cycleOrderingHits[0];}
    RecipeTreePlanner withCycleStructureReuse(boolean enabled){cycleStructureReuse=enabled;return this;}
    /** Enable only from a background coordinator; auxiliary workers never touch live MC state. */
    public RecipeTreePlanner withParallelReplay(int helpers) {
        if(helpers<0||helpers>2)throw new IllegalArgumentException("invalid replay helpers");
        parallelReplayHelpers=helpers;return this;
    }
    RecipeTreePlanner withParallelReplayThreshold(int minimumVisits,long minimumNanos) {
        if(minimumVisits<0||minimumNanos<0)throw new IllegalArgumentException("invalid parallel threshold");
        parallelMinimumVisits=minimumVisits;parallelMinimumNanos=minimumNanos;return this;
    }
    /** Conservative quantity bounds, replay ordering and deterministic deep state reuse. */
    public RecipeTreePlanner withCombinedOptimizations(boolean enabled) {
        orderReuseRequested=enabled;
        combinedOptimizations=enabled && !(recipesByOutput==graph.byOutput()
                ?graph.beeOutputs():recipesByOutput.keySet().stream().anyMatch(BeeResources::predicate));
        return this;
    }
    public int seedDescriptorReuseHits(){return seedDescriptorHits[0];}
    public int quantityBoundPruned(){return quantityBoundPruned[0];}
    public int deepReplayHits(){return deepReplayHits[0];}
    public int mergedStateHits(){return mergedStateHits[0];}
    /** Copy only immutable preprocessing from a completed phase on this coordinator.
     * Results, stock, choices, ranks and budgets always belong to the new planner. */
    public RecipeTreePlanner withPreprocessingFrom(RecipeTreePlanner previous) {
        if(visits!=0)throw new IllegalStateException("planning already started");
        if(graph==previous.graph && options.ignoreComponents()==previous.options.ignoreComponents()) {
            lazyGroups.putAll(previous.lazyGroups);lazyInputKeys.putAll(previous.lazyInputKeys);
        }
        return this;
    }
    int preprocessedRecipes(){return lazyGroups.size();}
    public int parallelReplayTasks(){return parallelReplayTasks;}
    public int parallelReplayAccepted(){return parallelReplayAccepted;}
    public int parallelReplayVisits(){return replayBudget==null?0:replayBudget.used.get();}
    public int parallelReplayPeak(){return replayBudget==null?0:replayBudget.peak.get();}
    int parallelReplayRunning(){return replayBudget==null?0:replayBudget.running.get();}
    private static <K,V> Map<K,V> copyBounded(Map<K,V> source,int limit) {
        Map<K,V> copy=boundedMap(limit);copy.putAll(source);return copy;
    }
    private boolean choiceSearchTruncated;
    private record Choices(Map<String,ResourceLocation> recipes, Map<String,CraftResource> ingredients) {
        Choices { recipes=Map.copyOf(recipes); ingredients=Map.copyOf(ingredients); }
    }

    /** Retain the fast greedy pass; revisit occurrence choices when later consumers conflict. */
    private final boolean jointEnabled = !"0".equals(System.getProperty("recursivecraft.planner.joint","1"));
    private int residualVisits = Integer.MAX_VALUE;
    private final boolean forwardRecovery=!"0".equals(System.getProperty("recursivecraft.planner.forwardRecovery","1"));
    private boolean structuralMiss,forwardAccepted;
    private Result forwardBasis;
    // Explanation-only prefix reuse. Never export partial evidence to the
    // feasibility caches. With no pins the traversal order is independent of
    // the UI path, but DOES depend on the catalog and exact stock counts.
    private record DiagnosticPrefixes(CompiledGraph graph, Map<CraftResource,Long> stock,
            boolean indexed, boolean periods, Set<RecipeSpec<CraftResource>> cuts) {}
    private static volatile DiagnosticPrefixes lastDiagnostic;
    private Set<RecipeSpec<CraftResource>> cutPrefixes;
    private void openDiagnostics() {
        var cached=lastDiagnostic;
        if(cached==null || cached.graph()!=graph || cached.indexed()!=indexedCycleOrdering
                || cached.periods()!=jointEnabled || !cached.stock().equals(initialStock)) {
            var cuts=java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(
                    new java.util.IdentityHashMap<RecipeSpec<CraftResource>,Boolean>()));
            cached=new DiagnosticPrefixes(graph,initialStock,indexedCycleOrdering,jointEnabled,cuts);
            lastDiagnostic=cached;
        }
        cutPrefixes=cached.cuts();
    }

    public boolean structuralMiss(){return structuralMiss;}
    public boolean forwardAccepted(){return forwardAccepted;}

    private boolean automaticSnapshot() {
        return forwardRecovery && reachabilityComplete && !options.fixed() && !options.manual()
                && !options.partial() && !options.ignoreComponents() && options.expandedResources().isEmpty()
                && !candidateReplay && !acyclicProposal && initialAllocation==null && !hasOccurrencePins()
                && recipeOverrides.isEmpty() && ingredientOverrides.isEmpty() && prunedResources.isEmpty();
    }

    // One immutable snapshot. Reachability sets alone are not keys: two stocks
    // with the same closure can have completely different starting resources.
    private record ForwardEntry(CompiledGraph graph,Set<CraftResource> stocked,
            Map<CraftResource,dev.recursivecraft.planner.RecipeReachability.Origin> sources) {}
    private static volatile ForwardEntry lastForward;
    private final Set<CraftResource> positiveStock;

    // A forward marker is not a user-supplied program. Rebuild from the actual
    // inventory and require exact agreement on the goal, fingerprints, counts and slots.
    private Result replayForward(CraftResource target,long amount) {
        if(!forwardRecovery || amount<=0 || options.ignoreComponents() || options.partial() || options.manual()
                || !recipeOverrides.isEmpty() || !ingredientOverrides.isEmpty() || !prunedResources.isEmpty()
                || initialAllocation!=null || occurrenceRecipeOverrides.size()>JointBatchPlan.PROGRAM_LIMIT+2
                || occurrenceIngredientOverrides.size()>JointBatchPlan.MAX_CHOICES)return null;
        long remaining=deadlineNanos-System.nanoTime();
        if(remaining<=0)return null;
        var opts=new Options(options.maxDepth(),options.maxVisits(),remaining,false,
                options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withSeedReservation(options.reserveSeeds());
        var probe=new RecipeTreePlanner(graph.recipes(),initialStock,Map.of(),Map.of(),Set.of(),opts)
                .withCombinedOptimizations(true);
        probe.deadlineNanos=deadlineNanos;
        try {
            if(!probe.automaticSnapshot() || probe.stockUnreachable(target))return null;
            var first=probe.planOnce(target,amount);
            if(!first.complete() || first.missing().isEmpty())return null;
            var result=occurrenceRecipeOverrides.containsKey(JointBatchPlan.FLOW_KEY)
                    ?probe.flowProposal(target,amount,first):probe.forwardProposal(target,amount,first);
            if(result==null || System.nanoTime()>=deadlineNanos)return null;
            var rc=new HashMap<String,ResourceLocation>();
            var ic=new HashMap<String,CraftResource>();
            JointBatchPlan.collect(result.root(),rc,ic);
            return rc.equals(occurrenceRecipeOverrides) && ic.equals(occurrenceIngredientOverrides)?result:null;
        } finally {visits+=probe.visits;}
    }


    private Result forwardProposal(CraftResource target,long amount,Result previous) {
        if(!automaticSnapshot() || amount<=0 || !conversionResource(target)
                || !cycleReachable.contains(target) || initialStock.getOrDefault(target,0L)>0
                || budgetExhausted || visits>=options.maxVisits() || residualVisits<=0)return null;
        long until=Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos());
        if(until-System.nanoTime()<10_000_000L)return null;
        long end=Math.min(until,System.nanoTime()+350_000_000L);
        java.util.function.BooleanSupplier expired=()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            return System.nanoTime()>=end;
        };
        var stocked=positiveStock;
        ForwardEntry entry=lastForward;
        if(entry==null || entry.graph()!=graph || !entry.stocked().equals(stocked)) {
            record Ordered(CraftResource key,String wire) {}
            var keys=stocked.stream().filter(RecipeTreePlanner::conversionResource)
                    .map(r->new Ordered(r,r.wire())).sorted(Comparator.comparing(Ordered::wire))
                    .map(Ordered::key).toList();
            var sources=graph.reachability().firstSources(keys,
                    i->JointBatchPlan.replayable(graph.recipes().get(i)),expired);
            if(sources.isEmpty())return null;
            entry=new ForwardEntry(graph,stocked,sources.get());
            lastForward=entry;
        }
        int left=Math.min(residualVisits,options.maxVisits()-visits);
        int start=visits,ceiling=visits+Math.min(2048,left);
        var program=ForwardPlan.build(graph.recipes(),entry.sources(),initialStock,target,amount,
                previous.seedReserves(),()->{
                    if(expired.getAsBoolean() || visits>=ceiling)return true;
                    visits++;
                    return false;
                });
        if(program==null || expired.getAsBoolean())return null;
        residualVisits=left-(visits-start);
        // Unlike joint search, every batch is rooted in a strictly earlier source.
        // Carry the first full tree's seed floors. Never use a pre-existing cyclic
        // input in this mode: only the normal seed-aware solver may spend one.
        if(options.reserveSeeds())for(var batch:program)for(var key:batch.choices())
            if(options.cyclicResources().contains(key) && initialStock.getOrDefault(key,0L)>0)return null;
        var result=validateProgram(target,amount,program,previous.seedReserves(),false,null,true,false);
        if(result==null || !result.missing().isEmpty() || !previous.seedReserves().entrySet().stream()
                .allMatch(e->result.seedReserves().getOrDefault(e.getKey(),0L)>=e.getValue()))return null;
        return result;
    }


    private final boolean integerFlow=!"0".equals(System.getProperty("recursivecraft.planner.integerFlow","1"));
    private boolean flowAccepted;
    public boolean flowAccepted(){return flowAccepted;}

    private Result flowProposal(CraftResource target,long amount,Result first) {
        if(!integerFlow || !automaticSnapshot() || !conversionResource(target) || amount<=0
                || !cycleReachable.contains(target) || initialStock.getOrDefault(target,0L)>0
                || budgetExhausted || visits>=options.maxVisits() || residualVisits<=0)return null;
        // Avoid indexing or searching on small shortages, normal successes and
        // structural misses. Large requests can also arise from a single packed item.
        if(amount<1024 && first.missing().values().stream().noneMatch(n->n>=1024))return null;
        long end=Math.min(Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos()),
                System.nanoTime()+250_000_000L);
        if(end-System.nanoTime()<5_000_000L)return null;
        int start=visits,limit=start+Math.min(8192,Math.min(residualVisits,options.maxVisits()-start));
        var solver=new LocalIntegerFlow(recipesByOutput,initialStock,cycleReachable,options.reserveSeeds(),()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(visits>=limit || System.nanoTime()>=end)return true;
            visits++;
            return false;
        });
        var program=solver.propose(target,amount,first.seedReserves());
        residualVisits-=visits-start;
        if(program==null)return null;
        // Cyclic input already present in storage needs the normal seed-aware
        // search. This path can only grow a cycle after it makes its own start.
        if(options.reserveSeeds())for(var batch:program.batches())for(var key:batch.choices())
            if(options.cyclicResources().contains(key) && initialStock.getOrDefault(key,0L)>0)return null;
        var result=validateProgram(target,amount,program.batches(),program.reserves(),false,null,true,true);
        if(result==null || !result.missing().isEmpty() || System.nanoTime()>=deadlineNanos)return null;
        return result;
    }


    private boolean jointAccepted;
    private int integerPeriods;
    public boolean jointAccepted() { return jointAccepted; }
    public int integerPeriods() { return integerPeriods; }

    // S4/S5. One bounded generation per compiled catalog. StockSnapshots
    // interns only after matching every quantity; never use caller identity.
    private record Order(long amount, Result result, int weight, boolean forward,
            boolean flow, boolean joint, boolean conversion, boolean rooted,
            boolean early, int periods) {}
    private static final class Orders {
        private Map<CraftResource,Long> inventory;
        private final Options options;
        private final LinkedHashMap<CraftResource,Order> recent=new LinkedHashMap<>(32,.75f,true);
        private int weight;
        // Replay a deterministic, full-length failed seed probe only under the
        // very same logical limits. Not a proof of unreachability.
        final Set<RecipeSpec<CraftResource>> seedCuts=java.util.Collections.synchronizedSet(
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
        final Map<List<CraftResource>,List<CraftResource>> stockOrder=java.util.Collections.synchronizedMap(
                new java.util.IdentityHashMap<>());
        private int slots;
        synchronized void saveOrder(IngredientGroup group,List<CraftResource> values) {
            if(slots+values.size()<=65536 && stockOrder.putIfAbsent(group.alternatives(),values)==null)slots+=values.size();
        }
        Orders(Map<CraftResource,Long> inventory,Options options) {
            this.inventory=inventory;this.options=options;
        }
        synchronized Order get(CraftResource item){return recent.get(item);}
        synchronized void remember(CraftResource target,Order order) {
            var previous=recent.put(target,order);
            weight+=order.weight()-(previous==null?0:previous.weight());
            while(weight>131072 || recent.size()>1024)weight-=recent.pollFirstEntry().getValue().weight();
        }
    }
    private static int treeCost(Node node,int remaining) {
        int cost=1+node.alternatives().size()+node.recipeOptions().size();
        for(var child:node.children()) {
            if(cost>remaining)break;
            cost+=treeCost(child,remaining-cost);
        }
        return cost;
    }
    private boolean limitedPreview;
    private Orders generation;
    private boolean historyHit,templateHit,executionVerified,diagnosticFloor;
    public boolean historyHit(){return historyHit;}
    public boolean templateHit(){return templateHit;}
    public boolean diagnosticFloor(){return diagnosticFloor;}
    private boolean interactive;
    private int stalledReplays;
    public RecipeTreePlanner interactiveSearch(){interactive=true;return this;}
    // S28. The relaxed reachable set ignores preferences and overestimates
    // supply. A global one-unit minimum is sound even with pinned producers.
    private boolean attainedFloor(CraftResource target, Result result) {
        return result.successful() && result.complete() && result.missing().size()==1
                && result.missing().containsValue(1L) && stockUnreachable(target);
    }
    // S29/34. A route is only a suggestion; replay it at the new quantity
    // with this inventory. Unsupported witnesses and incomplete runs fall back.
    public Result verifiedTemplate(CraftResource target,long amount,
            Map<String,ResourceLocation> recipes,Map<String,CraftResource> inputs) {
        if(amount<=0 || recipes.isEmpty() || recipes.size()+inputs.size()>8192
                || options.ignoreComponents() || options.manual() || options.fixed()
                || ConversionPlan.hasMarkers(recipes,inputs)
                || recipes.keySet().stream().anyMatch(k->k.startsWith(BOOTSTRAP_PREFIX)))return null;
        var opts=new Options(options.maxDepth(),16384,18_000_000L,true,options.cyclicResources(),
                false,Integer.MAX_VALUE,Set.of()).withSeedReservation(options.reserveSeeds());
        var probe=new RecipeTreePlanner(this,new Choices(recipes,inputs),opts,true);
        probe.deadlineNanos=Math.min(deadlineNanos,System.nanoTime()+18_000_000L);
        probe.replayBudget=null;
        var checked=probe.plan(target,amount);
        return probe.executionVerified && checked.successful() && checked.complete()
                && checked.missing().isEmpty() && historyBudget()?checked:null;
    }

    private boolean reusableRequest(CraftResource target,long amount) {
        return amount>0 && orderReuseRequested && automaticSnapshot() && !budgetExhausted
                && visits==0 && replayBudget==null && stallNanos==0 && initialStock.size()<=65536
                && !BeeResources.predicate(target) && !JeiSelectionPlanning.isTarget(target)
                && jointEnabled && integerFlow && stockReplayPruning && indexedCycleOrdering
                && bootstrapReachability && earlyStockRooted && trialEnabled()
                && Integer.getInteger("recursivecraft.planner.aggregate",0)==0
                && Long.getLong("recursivecraft.planner.budgetMs",-1L)<=0
                && Integer.getInteger("recursivecraft.planner.history",1)!=0;
    }
    private boolean historyBudget() {
        dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        return System.nanoTime()<Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos());
    }
    private void remember(Orders orders,CraftResource target,long amount,Result r) {
        if(budgetExhausted || Thread.currentThread().isInterrupted()
                || System.nanoTime()>=Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos()))return;
        if(!r.missing().isEmpty()) {
            // Preview only: require the independent reachability proof, not
            // a timeout, search limit or partial result as evidence of failure.
            if(!structuralMiss || limitedPreview || !r.stopReason().equals("unreachable") || choiceSearchTruncated)return;
        } else if(!executionVerified || !r.complete() || !r.successful() || r.steps().isEmpty())return;
        int weight=8+r.seedReserves().size()+r.missing().size()+treeCost(r.root(),8192);
        for(var step:r.steps()) {
            weight+=1+step.selectedIngredients().size();
            if(weight>8192)return;
        }
        if(weight>8192)return;
        var immutable=new Result(r.successful(),r.complete(),Map.copyOf(r.missing()),
                List.copyOf(r.steps()),r.root(),r.stopReason(),r.seedReserves());
        orders.remember(target,new Order(amount,immutable,weight,forwardAccepted,flowAccepted,
                jointAccepted,conversionSupplyAccepted,stockRootedAccepted,earlyStockRootedAccepted,integerPeriods));
    }
    private Result replayOrder(Order order,CraftResource target,long amount) {
        var previous=order.result();
        if(order.amount()!=amount) {
            // Only pin ordinary occurrences. Never scale output quantities,
            // bootstrap markers, flow programs or reservations from a past job.
            if(!previous.missing().isEmpty() || !previous.seedReserves().isEmpty()
                    || order.weight()>2048 || RecipeTreeChoices.isConversionProgram(previous.root())
                    || previous.steps().stream().anyMatch(s->options.cyclicResources().contains(s.output())
                        || s.selectedIngredients().stream().anyMatch(options.cyclicResources()::contains)))return null;
            long now=System.nanoTime();
            if(Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos())<now+50_000_000L)return null;
            var recipes=new LinkedHashMap<String,ResourceLocation>();
            var inputs=new LinkedHashMap<String,CraftResource>();
            RecipeTreeChoices.collectChoices(previous.root(),List.of(),recipes,inputs);
            if(recipes.isEmpty() || recipes.keySet().stream().anyMatch(k->k.startsWith(BOOTSTRAP_PREFIX))
                    || ConversionPlan.hasMarkers(recipes,inputs))return null;
            var opts=new Options(options.maxDepth(),Math.min(options.maxVisits(),4096),10_000_000L,true,
                    options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withSeedReservation(options.reserveSeeds());
            var probe=new RecipeTreePlanner(this,new Choices(recipes,inputs),opts,true);
            probe.deadlineNanos=now+10_000_000L;
            probe.replayBudget=null;
            var checked=probe.plan(target,amount);
            if(!checked.successful() || !checked.complete() || !checked.missing().isEmpty()
                    || !probe.executionVerified || !historyBudget())return null;
            templateHit=true;
            executionVerified=true;
            visits+=probe.visits;
            return checked;
        }
        if(!previous.missing().isEmpty()) {
            if(!structuralMiss)return null;
            stockReplayPruned=true;
        } else {
            // Recheck the exact witness before publishing any executable hit.
            String oldReason=stopReason;
            executionVerified=false;
            verifyCompletedPlan(target,amount,previous);
            stopReason=oldReason;
            if(!executionVerified || !historyBudget())return null;
            forwardAccepted=order.forward();flowAccepted=order.flow();jointAccepted=order.joint();
            stockRootedAccepted=order.rooted();earlyStockRootedAccepted=order.early();
            conversionSupplyAccepted=order.conversion();integerPeriods=order.periods();
        }
        stopReason=previous.stopReason();
        historyHit=true;
        return previous;
    }
    public Result plan(CraftResource target,long amount) {
        if(!reusableRequest(target,amount) || !historyBudget())return planFresh(target,amount);
        var orders=graph.snapshots().orders(initialStock,options);
        generation=orders;
        // Benchmark switch isolates structural sharing from whole-order reuse.
        if(Integer.getInteger("recursivecraft.planner.orderReuse",1)==0)return planFresh(target,amount);
        var prior=orders.get(target);
        if(prior!=null) {
            structuralMiss=stockUnreachable(target);
            Result hit=replayOrder(prior,target,amount);
            if(hit!=null) {
                if(templateHit)remember(orders,target,amount,hit);
                publish(hit);
                return hit;
            }
        }
        executionVerified=false;
        var fresh=planFresh(target,amount);
        remember(orders,target,amount,fresh);
        return fresh;
    }

    private Result planFresh(CraftResource target,long amount) {
        if(ConversionPlan.hasMarkers(occurrenceRecipeOverrides,occurrenceIngredientOverrides)) {
            Result replay;
            boolean decoded;
            if(occurrenceRecipeOverrides.containsKey(JointBatchPlan.FORWARD_KEY)
                    || occurrenceRecipeOverrides.containsKey(JointBatchPlan.FLOW_KEY)) {
                decoded=true;
                replay=replayForward(target,amount);
            } else if (occurrenceRecipeOverrides.keySet().stream().anyMatch(k -> k.startsWith(JointBatchPlan.PREFIX))) {
                var program=JointBatchPlan.read(target,amount,occurrenceRecipeOverrides,occurrenceIngredientOverrides,graph.recipes());
                decoded=program!=null;
                replay=decoded ? validateProgram(target,amount,program,Map.of(),true,null) : null;
            } else {
                var batches=ConversionPlan.read(target,amount,occurrenceRecipeOverrides,occurrenceIngredientOverrides,graph.recipes());
                decoded=batches!=null;
                replay=decoded ? validateConversion(target,amount,batches,Map.of(),true) : null;
            }
            if(replay!=null)return replay;
            String reason=budgetExhausted||System.nanoTime()>=deadlineNanos?"time_limit"
                    :!decoded?"selected_recipe_unavailable":"execution_unverified";
            return new Result(false,false,Map.of(),List.of(),new Node(target,amount,initialStock.getOrDefault(target,0L),
                    0,0,0,0,"","",List.of(),recipeOptions(target),List.of(),false,false,true),reason);
        }
        if(trialEnabled()) {
            Result precomputed=unreachableResult(target,amount);
            if(precomputed!=null)return precomputed;
        }
        // A structural miss is only a negative hint on this exact snapshot.
        // Keep the real recipe tree and seed diagnostics; never return a fake raw target.
        structuralMiss=amount>0 && automaticSnapshot() && stockUnreachable(target);
        if(structuralMiss)openDiagnostics();
        // Trial aggregate layer. Mode 1 (default): use its answer when it is complete, otherwise fall
        // back to the search below. Mode 2: always return its answer (evaluation). Mode 0: off.
        int aggregateMode=Integer.getInteger("recursivecraft.planner.aggregate",0);
        if(aggregateMode>0&&!options.fixed()&&!options.partial()&&!hasOccurrencePins()) {
            Result aggregate=AggregateTreePlanner.plan(this,target,amount);
            if(aggregate!=null&&aggregate.successful()&&aggregate.complete())return verifyCompletedPlan(target,amount,aggregate);
            if(aggregateMode>=2&&aggregate!=null)return aggregate;
        }
        Result result;
        try {result=planInternal(target,amount);}
        catch(dev.recursivecraft.planner.PlanningWorkSession.Limit limit) {
            if(checkpointResult==null)throw limit;
            stopReason="time_limit";
            result=checkpointResult;
        }
        // Retain the original recovery after normal search (including cold ranks).
        // A failed proposal
        // cannot spend its replay visits, alter its choices or replace its diagnostics.
        if(!options.fixed()&&!options.manual()&&!options.partial()&&result.complete()&&!result.missing().isEmpty()) {
            Result recovered=stockRootedProposal(target,amount,result);
            if(recovered!=null){stockRootedAccepted=true;result=recovered;}
        }
        // Successful legacy routes, including stock recovery, never pay for a joint search.
        if (jointEnabled && result.complete() && !result.missing().isEmpty() && !options.fixed()
                && !options.partial() && !options.manual() && !options.ignoreComponents() && !candidateReplay
                && !acyclicProposal && !hasOccurrencePins() && initialAllocation==null && prunedResources.isEmpty()
                && amount>0 && conversionResource(target) && !budgetExhausted && visits<options.maxVisits()
                && !stockUnreachable(target) && !resourceBoundRejected && !mandatoryRawBoundAccepted && !indirectRawBoundAccepted
                && System.nanoTime()+10_000_000L < Math.min(deadlineNanos,
                        dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos())) {
            // ReplayLookahead.close() cancels its private worker token, not this request.
            // Spend only the remaining visits; never enter the closed worker budget.
            int remaining = replayBudget==null ? residualVisits : replayBudget.remaining();
            int ceiling = visits + Math.min(options.maxVisits()-visits,remaining);
            long until=Math.min(deadlineNanos,System.nanoTime()+8_000_000L);
            var search=new JointBatchPlan(this,recipesByOutput,() -> {
                if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
                if (visits>=ceiling || System.nanoTime()>=until) return true;
                visits++;
                return false;
            });
            var program=search.propose(target,amount,result.seedReserves());
            if(program!=null) {
                residualVisits=ceiling-visits;
                var verified=validateProgram(target,amount,program,Map.of(),false,null);
                if(verified!=null && verified.missing().isEmpty() && result.seedReserves().entrySet().stream()
                        .allMatch(e -> verified.seedReserves().getOrDefault(e.getKey(),0L)>=e.getValue())) {
                    jointAccepted=true;
                    stopReason="";
                    return verified;
                }
            }
        }
        if(structuralMiss && result.complete() && !result.missing().isEmpty() && !budgetExhausted) {
            limitedPreview=!stopReason.isEmpty() && !"unreachable".equals(stopReason);
            stopReason="unreachable";
            return new Result(!cycleSearchTruncated && result.successful(),!cycleSearchTruncated,
                    result.missing(),cycleSearchTruncated?List.of():result.steps(),result.root(),stopReason,result.seedReserves());
        }
        if(forwardBasis!=null && !cycleSearchTruncated && !structuralMiss && result.complete()
                && !result.missing().isEmpty() && forwardBasis.seedReserves().equals(result.seedReserves())
                && !resourceBoundRejected && !mandatoryRawBoundAccepted && !indirectRawBoundAccepted
                && (replayCount>0 || result.missing().keySet().stream().anyMatch(k->!cycleReachable.contains(k)))) {
            Result recovered=forwardProposal(target,amount,forwardBasis);
            if(recovered!=null) {forwardAccepted=true;stopReason="";return recovered;}
        }
        if (cycleSearchTruncated && result.complete() && !result.missing().isEmpty()) {
            stopReason="cycle_limit";
            // The cycle search stopped early and the plan does not close. The expanded tree and the
            // missing list are kept — that is what the player acts on (supply the seeds/materials, pin a
            // recipe, expand a node) — but the executable step list is dropped: handing out a plan that
            // never closes (the observed 17k-operation route) is worse than handing out none, and the
            // flags must stop claiming success for it.
            result=new Result(false,false,result.missing(),List.of(),result.root(),
                    stopReason,result.seedReserves());
        }
        // Availability/manual-frontier reasons belong to the returned tree, not
        // an unsuccessful speculative candidate visited earlier in this search.
        if (!result.complete() && (stopReason.equals("selected_recipe_unavailable") || stopReason.equals("manual_recipe_required")))
            stopReason=frontierReason(result.root());
        result=verifyCompletedPlan(target,amount,result);
        String reason=result.complete() && result.missing().isEmpty()?"":!stopReason.isEmpty()?stopReason:choiceSearchTruncated?"choice_limit":result.complete()?"":"incomplete";
        if(rawDominancePruned[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning direct dominance target={} skippedCandidates={} rawOutputs={} graphOutputs={}",
                target.wire(),rawDominancePruned[0],rawDominance.size(),graphDominance.size());
        if(tagExclusivePruned[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning tag exclusive target={} skippedCandidates={} analyzedGroups={}",
                target.wire(),tagExclusivePruned[0],tagExclusiveProofs.size());
        if(inlineDominancePruned[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning inline dominance target={} skippedCandidates={} analyzedOutputs={}",
                target.wire(),inlineDominancePruned[0],inlineDominance.size());
        if(variantSetPruned[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning variant sets target={} skippedCandidates={} analyzedGroups={}",
                target.wire(),variantSetPruned[0],variantSetProofs.size());
        if(replacementDominancePruned[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning multi-route replacement target={} skippedCandidates={} analyzedOutputs={}",
                target.wire(),replacementDominancePruned[0],replacementDominance.size());
        if(stockedPreflightChecks[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning stocked preflight target={} checks={} hits={}",target.wire(),stockedPreflightChecks[0],stockedPreflightHits[0]);
        if(structuralProofBuilds[0]+structuralProofReuses[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning structural proofs target={} builds={} reuses={}",target.wire(),structuralProofBuilds[0],structuralProofReuses[0]);
        if(pruningIndexBuilds[0]+pruningIndexReuses[0]>0)dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Planning catalog indexes target={} builds={} reuses={}",target.wire(),pruningIndexBuilds[0],pruningIndexReuses[0]);
        return new Result(result.successful(),result.complete(),result.missing(),result.steps(),result.root(),reason,result.seedReserves());
    }
    /** Check completed candidates; missing-material previews may be promoted only by a witness.
     * Exact consumable recipes use an independent witness. Reuse, probabilistic outputs,
     * predicate matching and component relaxation retain their specialized planning contracts.
     */
    private Result verifyCompletedPlan(CraftResource target,long amount,Result result) {
        if(options.partial()||!result.successful()||!result.complete()
                ||options.ignoreComponents()||BeeResources.predicate(target)
                ||JeiSelectionPlanning.isTarget(target))return result;
        var steps=new ArrayList<dev.recursivecraft.planner.PlanExecutionVerifier.Step<CraftResource>>();
        for(var step:result.steps()) {
            if(BeeResources.predicate(step.output())||step.selectedIngredients().stream().anyMatch(BeeResources::predicate))return result;
            var recipe=specForStep(step);
            if(recipe!=null && (recipe.ingredients().stream().anyMatch(RecipeSpec.IngredientSpec::reusable)
                    ||recipe.byproducts().stream().anyMatch(b->b.probabilityPpm()!=1_000_000)))return result;
            steps.add(new dev.recursivecraft.planner.PlanExecutionVerifier.Step<>(recipe,
                    step.operations(),step.produced(),step.selectedIngredients()));
        }
        var required=new HashMap<>(result.seedReserves());
        try {required.put(target,Math.addExact(amount,Math.max(initialStock.getOrDefault(target,0L),required.getOrDefault(target,0L))));}
        catch(ArithmeticException overflow) {
            stopReason="quantity_overflow";
            return new Result(false,false,Map.of(),List.of(),result.root(),stopReason,result.seedReserves());
        }
        // S16: inventories equivalent on all flows and final requirements
        // have the same witness IF omitted balances are strictly positive.
        // Keep the independent verifier, all operations and the original order.
        var witnessStock=verificationStock(steps,required);
        var check=dev.recursivecraft.planner.PlanExecutionVerifier.verify(steps,witnessStock,required,
                ()->System.nanoTime()>=deadlineNanos||Thread.currentThread().isInterrupted());
        if(check.status()==dev.recursivecraft.planner.PlanExecutionVerifier.Status.VALID) {
            executionVerified=true;
            if(result.missing().isEmpty())return result;
            // Recursive forecasts can charge a returned catalyst repeatedly or miss
            // a sibling's byproduct. Only a concrete witness may clear those deficits.
            return new Result(true,true,Map.of(),result.steps(),clearVerifiedMissing(result.root()),"",result.seedReserves());
        }
        // Missing-material trees are previews, not executable claims. Preserve their
        // diagnostics when verification cannot construct a complete witness.
        if(!result.missing().isEmpty())return result;
        if(check.status()==dev.recursivecraft.planner.PlanExecutionVerifier.Status.UNSUPPORTED)return result;
        stopReason=check.status()==dev.recursivecraft.planner.PlanExecutionVerifier.Status.INVALID
                ?"plan_unclosed":"execution_unverified";
        return new Result(false,false,check.deficits(),List.of(),result.root(),stopReason,result.seedReserves());
    }

    private Map<CraftResource,Long> verificationStock(
            List<dev.recursivecraft.planner.PlanExecutionVerifier.Step<CraftResource>> steps,
            Map<CraftResource,Long> required) {
        if(initialStock.size()<512 || steps.size()>initialStock.size()/4
                || positiveStock.size()!=initialStock.size())return initialStock;
        // support is exactly {k | stock[k] > 0} on this immutable snapshot.
        // Every omitted balance stays positive and its required amount is zero.
        // Null recipes still reach the verifier's original invalid-step path.
        var relevant=new HashMap<CraftResource,Long>();
        for(var k:required.keySet())includeBalance(relevant,k);
        for(var step:steps) {
            var recipe=step.recipe();
            if(recipe==null)return initialStock;
            includeBalance(relevant,recipe.output());
            for(var k:step.choices())includeBalance(relevant,k);
            for(var side:recipe.byproducts())includeBalance(relevant,side.resource());
        }
        return relevant;
    }
    private void includeBalance(Map<CraftResource,Long> balances,CraftResource key) {
        Long value=initialStock.get(key);
        if(value!=null)balances.put(key,value);
    }

    private static Node clearVerifiedMissing(Node node) {
        return new Node(node.item(),node.required(),node.available(),node.stockUsed(),0,
                node.operations(),node.outputPerCraft(),node.recipeId(),node.ingredientKey(),
                node.alternatives(),node.recipeOptions(),node.children().stream()
                    .map(RecipeTreePlanner::clearVerifiedMissing).toList(),node.cycle(),node.pruned(),node.deferred());
    }

    /**
     * A target the reachability pass proved underivable from the current stock is answered
     * immediately. Searching it only burns the cycle/visit budget.
     */
    /**
     * The stall window follows the plan's own closing account, not "a new best plan": hopeless
     * targets keep producing marginally better partial plans (so a checkpoint-based window never
     * fires), while targets that are about to succeed reduce their deficit. Only a deficit
     * improvement counts as progress; an unaccountable plan counts as progress to stay safe.
     */
    private void noteProgress(Result best,CraftResource target,long amount) {
        if(stallNanos<=0)return;
        Map<CraftResource,Long> deficits=closureDeficits(target,amount,best.steps(),best.seedReserves());
        if(deficits==null) { lastProgressNanos=System.nanoTime(); return; }
        long scalar=0;
        for(long value:deficits.values())scalar=safeAdd(scalar,value);
        if(scalar<lastDeficitScalar) {
            lastDeficitScalar=scalar;
            lastProgressNanos=System.nanoTime();
        }
    }
        private Result unreachableResult(CraftResource target,long amount) {
        if(!reachabilityComplete)return null;
        if(options.fixed()||options.manual()||options.partial())return null;
        // DISABLED on the live path. The reachability fixpoint is only as complete as the catalog: an
        // output that arrives as a byproduct, from a machine/world source, or through any path the
        // catalog does not describe is invisible to it, so it called genuinely craftable targets
        // impossible ("no recipe path" while the recipes exist). A "cannot craft this" verdict must come
        // from an actual search of the request. Kept behind a flag for offline measurement only.
        // Enabled by default; -Drecursivecraft.planner.shortCircuitUnreachable=0 disables it entirely.
        if(!"1".equals(System.getProperty("recursivecraft.planner.shortCircuitUnreachable","1")))return null;
        // "Stock only" is only honest for a target the catalog has NO recipe for. Whenever recipes exist,
        // the search must try them: an incomplete reachability model (byproduct-only outputs, machine and
        // world sources) was calling craftable targets impossible, which also left their tree unexpandable.
        if(!recipesByOutput.getOrDefault(target,List.of()).isEmpty())return null;
        // The rank table only describes ACYCLIC routes, so a missing rank means "needs a cyclic route",
        // not "impossible". Only a target that stays unreachable even when cycles are allowed is genuinely
        // impossible, and that is what the reachability fixpoint proves.
        if(cycleReachable.contains(target))return null;
        // An interactive request (the player expanded something) must always search as well.
        if(!options.expandedResources().isEmpty())return null;
        if(resourceRanks.isEmpty()||resourceRanks.containsKey(target))return null;
        if(initialStock.getOrDefault(target,0L)>0)return null;
        stopReason="unreachable";
        // Name the real cause instead of the target itself: walk the routes that die, staying inside the
        // resources the fixpoint proved unreachable, and collect the root causes (no recipe and no stock).
        Map<CraftResource,Long> causes=unreachableCauses(target);
        Map<CraftResource,Long> missing=causes.isEmpty()?Map.of(target,amount):causes;
        return new Result(false,false,missing,List.of(),new Node(target,amount,0,0,amount,0,0,
                "","",List.of(),List.of(),List.of(),false,false,true),"unreachable");
    }

    /**
     * Root causes for a target the reachability fixpoint proved unreachable: resources that have no
     * producer and no stock, reached by following only the slots that are entirely blocked (a slot with
     * any reachable alternative is not the reason this route dies). Bounded and path-safe. The amount
     * recorded is indicative (1): this is an explanation of WHICH material blocks the target, not a
     * quantity to craft, and an unreachable result never carries executable steps.
     */
    private Map<CraftResource,Long> unreachableCauses(CraftResource target) {
        Set<CraftResource> causes=new LinkedHashSet<>();
        Set<CraftResource> seen=new HashSet<>();
        java.util.ArrayDeque<CraftResource> queue=new java.util.ArrayDeque<>();
        seen.add(target);queue.add(target);
        while(!queue.isEmpty()&&seen.size()<=512&&causes.size()<8) {
            CraftResource resource=queue.poll();
            if(initialStock.getOrDefault(resource,0L)>0)continue;
            var producers=recipesByOutput.getOrDefault(resource,List.of());
            if(producers.isEmpty()){causes.add(resource);continue;}
            for(var recipe:producers) {
                for(var ingredient:recipe.ingredients()) {
                    boolean anyReachable=false;
                    for(CraftResource alternative:ingredient.alternatives())
                        if(cycleReachable.contains(alternative)){anyReachable=true;break;}
                    if(anyReachable)continue;
                    for(CraftResource alternative:ingredient.alternatives())
                        if(!cycleReachable.contains(alternative)&&seen.add(alternative))queue.add(alternative);
                }
            }
        }
        Map<CraftResource,Long> missing=new LinkedHashMap<>();
        if(causes.isEmpty()) {
            // No producer-less root exists: the blockage is a closed family that cannot bootstrap, so the
            // actionable statement is "one of these must come from stock" (the UI already calls that a
            // cyclic seed). Report the resources nearest the target that the fixpoint proved unreachable.
            int listed=0;
            for(CraftResource visited:seen) {
                if(visited.equals(target)||listed>=8)continue;
                if(!cycleReachable.contains(visited)){missing.put(visited,1L);listed++;}
            }
        } else for(CraftResource cause:causes)missing.put(cause,1L);
        return missing;
    }

    /**
     * Closing account for a returned plan: consumed resources that its own steps never supply.
     * Covers net balance (with reusable inputs charged once against their total demand, the same
     * convention as OrderInputClaims), missing cycle seeds, and steps that no ordering can run.
     * Returns an empty map whenever the plan cannot be accounted for, so the check may only ever
     * downgrade a claim it is sure about.
     */
    private Map<CraftResource,Long> closureDeficits(CraftResource target,long amount,List<SelectedStep> steps,
            Map<CraftResource,Long> seedReserves) {
        Map<CraftResource,Long> balance=new java.util.LinkedHashMap<>();
        Map<String,long[]> pending=new java.util.LinkedHashMap<>();
        Map<String,CraftResource> pendingResource=new java.util.HashMap<>();
        for(SelectedStep step:steps) {
            if(step.operations()<=0)continue;
            RecipeSpec<CraftResource> recipe=specForStep(step);
            if(recipe==null)return Map.of();
            balance.merge(step.output(),step.produced(),RecipeTreePlanner::safeAdd);
            for(RecipeSpec.OutputSpec<CraftResource> byproduct:recipe.byproducts())
                if(byproduct.probabilityPpm()>=1_000_000)
                    balance.merge(byproduct.resource(),safeMultiply(step.operations(),byproduct.amount()),
                            RecipeTreePlanner::safeAdd);
            List<CraftResource> picked=step.selectedIngredients();
            for(int index=0;index<recipe.ingredients().size();index++) {
                RecipeSpec.IngredientSpec<CraftResource> ingredient=recipe.ingredients().get(index);
                if(index>=picked.size())return Map.of();
                CraftResource chosen=picked.get(index);
                if(chosen==null)return Map.of();
                long uses=ingredient.usesFor(chosen);
                if(uses<=0)return Map.of();
                String key=chosen.wire()+'\u0000'+ingredient.amount()+'\u0000'+uses;
                long[] total=pending.computeIfAbsent(key,ignored->new long[1]);
                total[0]=safeAdd(total[0],safeMultiply(step.operations(),ingredient.amount()));
                pendingResource.putIfAbsent(key,chosen);
            }
        }
        for(var entry:pending.entrySet()) {
            String key=entry.getKey();
            long uses=Long.parseLong(key.substring(key.lastIndexOf('\u0000')+1));
            balance.merge(pendingResource.get(key),-ceilDiv(entry.getValue()[0],uses),
                    RecipeTreePlanner::safeAdd);
        }
        // Cycle seeds must be present in the physical stock before the loop can start.
        for(var seed:seedReserves.entrySet()) {
            long shortfall=seed.getValue()-initialStock.getOrDefault(seed.getKey(),0L);
            if(shortfall>0)balance.merge(seed.getKey(),-shortfall,RecipeTreePlanner::safeAdd);
        }
        Map<CraftResource,Long> blocked=orderingShortfall(steps);
        if(blocked==null)return Map.of();
        blocked.forEach((key,value)->balance.merge(key,-value,RecipeTreePlanner::safeAdd));
        Map<CraftResource,Long> deficits=new java.util.LinkedHashMap<>();
        for(var entry:balance.entrySet()) {
            long required=entry.getKey().equals(target)?amount:0L;
            long net=safeAdd(initialStock.getOrDefault(entry.getKey(),0L),entry.getValue());
            if(net>=required)continue;
            deficits.put(entry.getKey(),required-net);
        }
        return deficits;
    }

    /**
     * Replays the steps against stock in dependency order and returns the inputs of the steps that
     * could never run, or null when the plan cannot be replayed faithfully (unknown row, slot
     * mismatch) — in which case the caller must not claim a deficit.
     */
    private Map<CraftResource,Long> orderingShortfall(List<SelectedStep> steps) {
        Map<CraftResource,Long> available=new HashMap<>(initialStock);
        Map<String,Integer> remaining=new HashMap<>();
        Map<String,List<String>> waiters=new HashMap<>();
        Map<String,SelectedStep> stepOf=new HashMap<>();
        java.util.ArrayDeque<String> queue=new java.util.ArrayDeque<>();
        for(SelectedStep step:steps) {
            if(step.operations()<=0)continue;
            RecipeSpec<CraftResource> recipe=specForStep(step);
            if(recipe==null)return null;
            if(step.selectedIngredients().size()!=recipe.ingredients().size())return null;
            String key=step.recipeId()+'\u0000'+step.output().wire();
            remaining.merge(key,(int)Math.min(Integer.MAX_VALUE,step.operations()),Integer::sum);
            stepOf.putIfAbsent(key,step);
            queue.add(key);
            for(CraftResource chosen:step.selectedIngredients()) {
                if(chosen==null)return null;
                waiters.computeIfAbsent(chosen.wire(),ignored->new ArrayList<>()).add(key);
            }
        }
        int budget=1_000_000;
        while(!queue.isEmpty()) {
            if(--budget<=0)return null;
            String key=queue.poll();
            Integer left=remaining.get(key);
            if(left==null||left<=0)continue;
            SelectedStep step=stepOf.get(key);
            RecipeSpec<CraftResource> recipe=specForStep(step);
            if(recipe==null)return null;
            List<CraftResource> picked=step.selectedIngredients();
            long runs=left;
            for(int index=0;index<picked.size();index++) {
                RecipeSpec.IngredientSpec<CraftResource> ingredient=recipe.ingredients().get(index);
                long perRun=ingredient.amount();
                long uses=ingredient.usesFor(picked.get(index));
                long units=available.getOrDefault(picked.get(index),0L);
                if(uses>1) {
                    if(units<perRun){runs=0;break;}
                    continue;
                }
                long possible=units/perRun;
                if(possible<runs)runs=possible;
                if(runs<=0)break;
            }
            if(runs<=0)continue;
            remaining.put(key,(int)(left-runs));
            for(int index=0;index<picked.size();index++) {
                CraftResource resource=picked.get(index);
                RecipeSpec.IngredientSpec<CraftResource> ingredient=recipe.ingredients().get(index);
                if(ingredient.usesFor(resource)>1)continue;
                available.merge(resource,-safeMultiply(runs,ingredient.amount()),RecipeTreePlanner::safeAdd);
                for(String waiter:waiters.getOrDefault(resource.wire(),List.of()))
                    if(remaining.getOrDefault(waiter,0)>0)queue.add(waiter);
            }
            available.merge(recipe.output(),safeMultiply(runs,recipe.outputCount()),RecipeTreePlanner::safeAdd);
            for(String waiter:waiters.getOrDefault(recipe.output().wire(),List.of()))
                if(remaining.getOrDefault(waiter,0)>0)queue.add(waiter);
            for(RecipeSpec.OutputSpec<CraftResource> byproduct:recipe.byproducts()) {
                if(byproduct.probabilityPpm()<1_000_000)continue;
                available.merge(byproduct.resource(),safeMultiply(runs,byproduct.amount()),RecipeTreePlanner::safeAdd);
                for(String waiter:waiters.getOrDefault(byproduct.resource().wire(),List.of()))
                    if(remaining.getOrDefault(waiter,0)>0)queue.add(waiter);
            }
        }
        Map<CraftResource,Long> blocked=new java.util.LinkedHashMap<>();
        for(var entry:remaining.entrySet()) {
            if(entry.getValue()<=0)continue;
            SelectedStep step=stepOf.get(entry.getKey());
            if(step==null)continue;
            RecipeSpec<CraftResource> recipe=specForStep(step);
            if(recipe==null)continue;
            List<CraftResource> picked=step.selectedIngredients();
            for(int index=0;index<picked.size();index++) {
                CraftResource chosen=picked.get(index);
                RecipeSpec.IngredientSpec<CraftResource> ingredient=recipe.ingredients().get(index);
                if(available.getOrDefault(chosen,0L)>0)continue;
                long needed=ingredient.usesFor(chosen)>1?ingredient.amount()
                        :safeMultiply(Math.min(entry.getValue(),1024),ingredient.amount());
                blocked.merge(chosen,needed,RecipeTreePlanner::safeAdd);
            }
        }
        return blocked;
    }
    private RecipeSpec<CraftResource> specForStep(SelectedStep step) {
        for(RecipeSpec<CraftResource> recipe:recipesByOutput.getOrDefault(step.output(),List.of()))
            if(recipe.id().equals(step.recipeId()))return recipe;
        return null;
    }

    /** Repair budget for the single retry, plus the cap on how much it may extend a request. */
    private static final long MIN_REPAIR_NANOS=400_000_000L;
    private static final long MAX_REPAIR_NANOS=1_000_000_000L;

    /**
     * One bounded retry after the closing account found deficits: pin the simplest derivable
     * producer of every deficit resource and search again, so a route that the first attempt ran
     * past can be taken. Returns null when there is nothing to pin, no budget, a retry already
     * happened, or the retry still does not close.
     */
    private Result repairUnclosedPlan(CraftResource target,long amount,Map<CraftResource,Long> deficits) {
        if(repairAttempted||options.manual()||options.fixed()||options.partial())return null;
        Map<CraftResource,ResourceLocation> overrides=new HashMap<>(recipeOverrides);
        boolean changed=false;
        for(CraftResource deficit:deficits.keySet()) {
            RecipeSpec<CraftResource> producer=simplestProducer(deficit);
            if(producer==null)continue;
            ResourceLocation id=ResourceLocation.tryParse(producer.id());
            if(id==null||id.equals(overrides.get(deficit)))continue;
            overrides.put(deficit,id);
            changed=true;
        }
        if(!changed)return null;
        long remaining=deadlineNanos-System.nanoTime();
        long slice=Math.min(MAX_REPAIR_NANOS,Math.max(MIN_REPAIR_NANOS,remaining));
        repairAttempted=true;
        Options retryOptions=new Options(options.maxDepth(),options.maxVisits(),slice,options.fixed(),
                options.cyclicResources(),options.partial(),options.visibleDepth(),options.expandedResources(),
                options.manual(),options.ignoreComponents(),options.reserveSeeds());
        RecipeTreePlanner retry=new RecipeTreePlanner(graph.recipes(),initialStock,overrides,ingredientOverrides,
                occurrenceRecipeOverrides,occurrenceIngredientOverrides,prunedResources,retryOptions);
        retry.combinedOptimizations=combinedOptimizations;
        retry.repairAttempted=true;
        Result candidate=retry.plan(target,amount);
        if(!candidate.successful()||!candidate.complete())return null;
        Map<CraftResource,Long> retryDeficits=retry.closureDeficits(target,amount,candidate.steps(),candidate.seedReserves());
        if(retryDeficits==null||!retryDeficits.isEmpty())return null;
        return candidate;
    }

    /** Cheapest derivable producer of a resource; recipes that are themselves underivable are skipped. */
    private RecipeSpec<CraftResource> simplestProducer(CraftResource resource) {
        RecipeSpec<CraftResource> best=null;
        int bestRank=UNREACHABLE_RANK,bestSlots=Integer.MAX_VALUE;
        for(RecipeSpec<CraftResource> recipe:recipesByOutput.getOrDefault(resource,List.of())) {
            int rank=recipeRank(recipe);
            if(rank>=UNREACHABLE_RANK)continue;
            int slots=recipe.ingredients().size();
            if(rank<bestRank||(rank==bestRank&&slots<bestSlots)) {
                best=recipe;bestRank=rank;bestSlots=slots;
            }
        }
        return best;
    }
    // ---- accessors for the trial aggregate planner (same package) --------------
    Map<CraftResource,List<RecipeSpec<CraftResource>>> catalog() { return recipesByOutput; }
    Map<CraftResource,Long> baseStock() { return initialStock; }
    Map<CraftResource,ResourceLocation> recipeChoices() { return recipeOverrides; }
    Map<String,CraftResource> ingredientChoices() { return ingredientOverrides; }
    Set<CraftResource> excludedResources() { return prunedResources; }

    /**
     * Node-level (per-occurrence) pins exist: the player fixed a specific node in the tree. The
     * aggregate planner settles one route per resource, so it cannot represent a per-occurrence
     * decision at all; such requests must stay on the search engine, which is exactly the
     * interactive path the UI uses.
     */
    boolean hasOccurrencePins() {
        return !occurrenceRecipeOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty();
    }
    List<String> recipeOptions(CraftResource resource) {
        return recipeOptionsByOutput.getOrDefault(resource,List.of());
    }
    int rankOf(CraftResource resource) {
        return resourceRanks==null?UNREACHABLE_RANK:resourceRanks.getOrDefault(resource,UNREACHABLE_RANK);
    }
    boolean derivable(CraftResource resource) { return rankOf(resource)<UNREACHABLE_RANK; }
    /** Trial switch: the offline-benchmark-driven behaviour changes stay off unless requested, so the
     *  default build keeps its verified behaviour and the existing test contract.
     *  Enable in game with -Drecursivecraft.planner.trial=1 (aggregate layer: ...aggregate=1|2). */
    static boolean trialEnabled() { return Integer.getInteger("recursivecraft.planner.trial",1)!=0; }
    private String frontierReason(Node node) {
        if(node.deferred()) {
            var selected=recipeOverrides.get(node.item());
            if(selected!=null && !CYCLE_SEED_RECIPE.equals(selected)
                    && recipesByOutput.getOrDefault(node.item(),List.of()).stream().noneMatch(r->r.id().equals(selected.toString())))
                return "selected_recipe_unavailable";
            if(options.manual() && selected==null && !node.recipeOptions().isEmpty()) return "manual_recipe_required";
        }
        String reason="";
        for(var child:node.children()) {
            String next=frontierReason(child);
            if(next.equals("selected_recipe_unavailable"))return next;
            if(!next.isEmpty())reason=next;
        }
        return reason;
    }
    private Result planInternal(CraftResource target, long amount) {
        Result best=planSelected(target,amount);
        checkpointResult=best;
        lastProgressNanos=System.nanoTime();
        publish(best);
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        if(options.manual() || options.fixed() || options.partial() || !best.complete() || best.missing().isEmpty()) return best;
        if(interactive && attainedFloor(target,best)){diagnosticFloor=true;return best;}
        if(structuralMiss && cycleSearchTruncated) {stockReplayPruned=true;return best;}
        // compareMissing first minimizes distinct keys, then compares identical
        // keys by quantity. With zero ruled out by optimistic support, one unit
        // of a single resource is already optimal. Keep the actual preview.
        if(structuralMiss && orderReuseRequested && best.successful() && best.missing().size()==1
                && best.missing().containsValue(1L)) {
            diagnosticFloor=true;stockReplayPruned=true;
            return best;
        }
        Result conversion=conversionProposal(target,amount,best.seedReserves());
        if(conversion!=null){conversionSupplyAccepted=true;return conversion;}
        // Split directly stocked inputs before exponential choice replay can exhaust
        // the budget. Only this output is a producer: do not expand a stocked tag
        // member into a chain of machines just because such a chain exists.
        if (jointEnabled && amount>1 && !options.ignoreComponents() && initialAllocation==null
                && !candidateReplay && !acyclicProposal && !hasOccurrencePins() && prunedResources.isEmpty()
                && conversionResource(target) && !stockUnreachable(target) && !budgetExhausted
                && visits<options.maxVisits() && recipesByOutput.containsKey(target)
                && System.nanoTime()+10_000_000L<Math.min(deadlineNanos,
                        dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos())) {
            long end=Math.min(deadlineNanos,System.nanoTime()+8_000_000L);
            int ceiling=visits+Math.min(1024,options.maxVisits()-visits);
            var direct=new JointBatchPlan(this,Map.of(target,recipesByOutput.get(target)),() -> {
                if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                if(visits>=ceiling || System.nanoTime()>=end)return true;
                visits++;
                return false;
            });
            var program=direct.propose(target,amount,Map.of());
            if(program!=null && program.size()>1) {
                var verified=validateProgram(target,amount,program,Map.of(),false,null);
                if(verified!=null && verified.missing().isEmpty()) {
                    jointAccepted=true;
                    return verified;
                }
            }
        }
        // A catalog-wide potential certificate can close only the feasibility
        // search. Keep the original diagnostic tree, seed floors and shopping list.
        if(resourceBoundExcludes(target,amount))return best;
        if(mandatoryRawMissingAttained(target,amount,best))return best;
        if(indirectRawMissingAttained(target,amount,best))return best;
        // Keep the first full tree, productive waves and bootstrap deficit before
        // applying AW-style optimistic stock support. Every physical firing has
        // reachable inputs, hence reachable outputs (including all byproducts).
        // If the target is absent, no choice replay can finish this order under
        // this snapshot. This does NOT minimize the preview's shopping list and
        // must not replace seed-floor computation or prune the visible recipes.
        // Preserve ordinary shopping-list comparisons: only stop replays when
        // every displayed shortage is a cyclic seed, not a raw-material deficit.
        if(amount>0 && best.missing().keySet().stream().allMatch(options.cyclicResources()::contains)
                && stockUnreachable(target)) {stockReplayPruned=true;stopReason="unreachable";return best;}
        var pending=new java.util.ArrayDeque<Choices>();
        var seen=new HashSet<Choices>();
        enqueueChoices(best,pending,seen,new Choices(occurrenceRecipeOverrides,occurrenceIngredientOverrides));
        if(preferredRepair!=null) {
            var repaired=verifyRepair(best,target,amount,preferredRepair);
            preferredRepair=null;
            if(repaired!=null){conflictPromotions++;return repaired;}
        }
        if(!pending.isEmpty()) {
            var assigned=stockCompetition(best,target,amount);
            if(assigned!=null)return assigned;
        }
        if(!pending.isEmpty() && cycleStructureReuse && options.reserveSeeds()
                && !options.ignoreComponents() && !hasOccurrencePins() && initialAllocation==null)
            replayCuts=java.util.Collections.synchronizedMap(boundedMap(32));
        int remaining=Math.max(0,options.maxVisits()-visits), attempts=0;
        int lastReplayVisits=0;long lastReplayNanos=0;
        ReplayLookahead lookahead=null;
        boolean unfinished=false;
        try {
        while(!pending.isEmpty() && remaining>0 && attempts++<256 && System.nanoTime()<deadlineNanos) {
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            // S31: on a plateau, reduce speculation only when the residual
            // budget cannot pay for the coordinator and one similar replay.
            // Never discard a choice, including an already submitted helper.
            if(parallelReplayHelpers>0 && !options.ignoreComponents() && replayCount>=2 && pending.size()>1
                    && lastReplayVisits>=parallelMinimumVisits && lastReplayNanos>=parallelMinimumNanos) {
                if(lookahead==null)lookahead=new ReplayLookahead();
                lookahead.offer(pending,remaining,lastReplayVisits,lastReplayNanos,target,amount);
            }
            var choice=pending.removeLast();
            replayCount++;
            ReplayOutcome outcome=lookahead==null?evaluateReplay(newReplay(choice,remaining,false),target,amount,false)
                    :lookahead.take(choice,remaining,target,amount);
            var replay=outcome.planner();var result=outcome.result();
            replayCutHits+=replay.replayCutHits;
            exhaustedRoots+=replay.exhaustedRoots;
            skippedAddresses+=replay.skippedAddresses;
            stableSeeds+=replay.stableSeeds;
            equivalentBranches+=replay.equivalentBranches;
            incrementalHits+=replay.incrementalHits;
            negativeHits+=replay.negativeHits;
            componentLeaves+=replay.componentLeaves;
            savedWork+=replay.savedWork;
            sharedSelections+=replay.sharedSelections;
            lastReplayVisits=replay.visits;lastReplayNanos=outcome.nanos();
            remaining=replayBudget==null?remaining-Math.max(1,replay.visits):replayBudget.remaining();
            if(interactive)stalledReplays++;
            if(!result.complete()) { unfinished=true;stopReason=replay.stopReason; continue; }
            if(result.successful() && result.missing().isEmpty())return result;
            if(result.successful()) {
                enqueueChoices(result,pending,seen,choice);
                if(dev.recursivecraft.planner.PlanQuality.compareMissing(result.missing(),best.missing())<0){best=result;stalledReplays=0;publish(best);
                    if(interactive && attainedFloor(target,best)){diagnosticFloor=true;return best;}
                }
                checkpointResult=best;
                lastProgressNanos=System.nanoTime();
            }
        }
        } finally {
            if(lookahead!=null)lookahead.close();
            residualVisits=Math.max(0,remaining);
        }
        if(!pending.isEmpty())stopReason=attempts>=256?"replay_limit":remaining<=0?"visit_limit":"time_limit";
        if(unfinished || choiceSearchTruncated || !pending.isEmpty()) {
            if(stopReason.isEmpty())stopReason=choiceSearchTruncated?"choice_limit":"incomplete";
            return best;
        }
        return best;
    }

    /** A successful-only alternate ordering. Failed probes cannot replace the original
     * tree, missing list, or seed diagnostics, and never remove normal-search routes. */
    private Result stockRootedProposal(CraftResource target,long amount,Result best) {
        return stockRootedProposal(target,amount,best,true);
    }
    private Result stockRootedProposal(CraftResource target,long amount,Result best,boolean allowColdRanks) {
        if("0".equals(System.getProperty("recursivecraft.planner.stockRooted","1"))
                ||!reachabilityComplete||!cycleReachable.contains(target)
                ||best.missing().keySet().stream().allMatch(cycleReachable::contains)
                ||initialAllocation!=null||options.ignoreComponents()||hasOccurrencePins()
                ||!recipeOverrides.isEmpty()||!ingredientOverrides.isEmpty()||!prunedResources.isEmpty()
                ||!options.expandedResources().isEmpty()||!conversionResource(target)
                ||System.nanoTime()+100_000_000L>=deadlineNanos)return null;
        try {
            Set<CraftResource> stocked=positiveStock;
            RankEntry ranks=null;
            synchronized(STOCK_ROOTED_RANK_CACHE) {
                for(var entry:STOCK_ROOTED_RANK_CACHE)if(entry.graph()==graph&&entry.stocked().equals(stocked)){ranks=entry;break;}
            }
            if(ranks==null) {
                // Early probes must not insert a cold graph-wide rank build in
                // front of normal search. Cold recovery stays at the old tail.
                if(!allowColdRanks)return null;
                long end=Math.min(deadlineNanos,System.nanoTime()+250_000_000L);
                var calculated=graph.rankIndex().calculateStockRooted(stocked,UNREACHABLE_RANK,
                        ()->{dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=end;});
                if(calculated.isEmpty())return null;
                ranks=new RankEntry(graph,stocked,calculated.get().resources(),calculated.get().recipes());
                synchronized(STOCK_ROOTED_RANK_CACHE){STOCK_ROOTED_RANK_CACHE.addFirst(ranks);while(STOCK_ROOTED_RANK_CACHE.size()>8)STOCK_ROOTED_RANK_CACHE.removeLast();}
            }
            if(!ranks.resourceRanks().containsKey(target))return null;
            int left=options.maxVisits()-visits;if(left<2048)return null;
            long end=Math.min(deadlineNanos,System.nanoTime()+40_000_000L);
            var probe=newReplay(new Choices(Map.of(),Map.of()),Math.min(1024,left),true);
            // This probe is a route suggestion only. It does not claim a seed floor.
            // Keep the original rank tables for the subsequent fixed validation.
            probe.deadlineNanos=end;probe.lastProgressNanos=System.nanoTime();probe.replayBudget=null;
            probe.subtreeResults.clear();probe.acyclicProposal=true;
            probe.resourceRanks=ranks.resourceRanks();probe.recipeRanks=ranks.recipeRanks();
            var outcome=evaluateReplay(probe,target,amount,false);
            var result=outcome.result();
            if(!result.successful()||!result.complete()||!result.missing().isEmpty())return null;
            var recipes=new LinkedHashMap<String,ResourceLocation>();var inputs=new LinkedHashMap<String,CraftResource>();
            RecipeTreeChoices.collectChoices(result.root(),List.of(),recipes,inputs);
            end=Math.min(deadlineNanos,System.nanoTime()+40_000_000L);
            var fixedOptions=new Options(options.maxDepth(),Math.min(2048,left),Math.max(1,end-System.nanoTime()),
                    true,options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withSeedReservation(options.reserveSeeds());
            var fixed=new RecipeTreePlanner(this,new Choices(recipes,inputs),fixedOptions,true);
            fixed.deadlineNanos=end;fixed.lastProgressNanos=System.nanoTime();fixed.replayBudget=null;
            var checked=fixed.plan(target,amount);
            return checked.successful()&&checked.complete()&&checked.missing().isEmpty()?checked:null;
        } catch(ReplayVisitLimit | dev.recursivecraft.planner.PlanningWorkSession.Limit limit){return null;}
    }
    private boolean mandatoryRawMissingAttained(CraftResource target,long amount,Result best) {
        if("0".equals(System.getProperty("recursivecraft.planner.mandatoryRawBound","1"))
                ||options.ignoreComponents() || initialAllocation!=null
                ||hasOccurrencePins() || !recipeOverrides.isEmpty() || !ingredientOverrides.isEmpty()
                ||!prunedResources.isEmpty() || budgetExhausted || cycleSearchTruncated
                ||!best.successful() || best.missing().size()!=1 || !best.seedReserves().isEmpty())return false;
        var entry=best.missing().entrySet().iterator().next();
        // Only exact item/fluid keys and the existing bee predicate relation. No
        // implicit experience/lightning conversions or virtual JEI target matching.
        if(!rawBoundResource(target) || !rawBoundResource(entry.getKey()))return false;
        // Reject impossible certificates using the exact output index before
        // scanning the entire catalog. A positive proof still runs the full check.
        var raw=entry.getKey();
        if(recipesByOutput.containsKey(raw))return false;
        for(var producer:recipesByOutput.getOrDefault(target,List.of())) {
            boolean mandatory=false;
            for(var input:producer.ingredients()) {
                if(input.alternatives().stream().allMatch(k->rawBoundMatches(raw,k) && input.usesFor(k)==1)) {
                    mandatory=true;break;
                }
            }
            if(!mandatory)return false;
        }
        long end=Math.min(deadlineNanos,System.nanoTime()+25_000_000L);
        boolean attained=dev.recursivecraft.planner.MandatoryRawBound.attained(graph.recipes(),target,amount,
                entry.getKey(),entry.getValue(),initialStock,
                RecipeTreePlanner::rawBoundMatches,()->{
                    dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                    return System.nanoTime()>=end;
                });
        if(attained) {
            // One unavoidable shortage at its lower bound cannot be improved by
            // compareMissing. Preserve the first full tree, steps and seed hints.
            mandatoryRawBoundAccepted=true;
        }
        return attained;
    }
    private boolean mandatoryRawBoundAccepted;
    public boolean mandatoryRawBoundAccepted(){return mandatoryRawBoundAccepted;}
    private boolean indirectRawBoundAccepted;
    private String indirectRawBoundStatus="not_attempted";
    private dev.recursivecraft.planner.ResourcePotentialBounds.Certificate<CraftResource> indirectRawCertificate;
    public boolean indirectRawBoundAccepted(){return indirectRawBoundAccepted;}
    public String indirectRawBoundStatus(){return indirectRawBoundStatus;}
    public Map<CraftResource,dev.recursivecraft.planner.ResourcePotentialBounds.Rational> indirectRawWeights(){
        return indirectRawCertificate==null?Map.of():indirectRawCertificate.weights();
    }
    private boolean indirectRawMissingAttained(CraftResource target,long amount,Result best) {
        if("0".equals(System.getProperty("recursivecraft.planner.indirectRawBound","1"))
                ||options.ignoreComponents() || initialAllocation!=null || options.fixed() || options.manual() || options.partial()
                ||hasOccurrencePins() || !recipeOverrides.isEmpty() || !ingredientOverrides.isEmpty()
                ||!prunedResources.isEmpty() || budgetExhausted || !best.successful() || !best.complete()
                ||best.missing().size()!=1 || !potentialResource(target))return false;
        var missing=best.missing().entrySet().iterator().next();
        if(!potentialResource(missing.getKey()))return false;
        long end=Math.min(deadlineNanos,System.nanoTime()+100_000_000L);
        var analysis=graph.potentialBounds().analyzeRawTarget(target,missing.getKey(),()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=end;
        });
        indirectRawBoundStatus=analysis.reason();indirectRawCertificate=analysis.certificate();
        if(analysis.certificate()==null)return false;
        var deficit=analysis.certificate().rawDeficit(target,amount,missing.getKey(),initialStock);
        indirectRawBoundAccepted=deficit.isPresent() && missing.getValue()>0
                && deficit.get().equals(java.math.BigInteger.valueOf(missing.getValue()));
        if(!indirectRawBoundAccepted && System.nanoTime()<end) {
            // A backward candidate may charge just one competing branch. The
            // forward sum can provide a stronger bound without choosing a route.
            var summed=graph.potentialBounds().analyzeRaw(missing.getKey(),()->{
                dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=end;
            });
            if(summed.certificate()!=null) {
                var gap=summed.certificate().rawDeficit(target,amount,missing.getKey(),initialStock);
                if(gap.isPresent() && missing.getValue()>0 && gap.get().equals(java.math.BigInteger.valueOf(missing.getValue()))) {
                    indirectRawCertificate=summed.certificate();indirectRawBoundAccepted=true;
                }
            }
        }
        indirectRawBoundStatus=indirectRawBoundAccepted?"attained_raw_lower_bound":"bound_not_attained";
        // An independently checked global lower bound may survive incomplete cycle
        // exploration. Preserve its original flags, tree and seed hints; never promote
        // a cycle-truncated preview to a successful or executable plan.
        return indirectRawBoundAccepted;
    }
    private static boolean rawBoundMatches(CraftResource expected,CraftResource actual) {
        return expected.equals(actual) || BeeResources.predicate(expected)
                && actual.kind()==CraftResource.Kind.ITEM && actual.id().getNamespace().equals("productivebees")
                && BeeResources.matches(expected,actual);
    }
    private static boolean rawBoundResource(CraftResource r) {
        return (r.kind()==CraftResource.Kind.ITEM || r.kind()==CraftResource.Kind.FLUID)
                && !JeiSelectionPlanning.isTarget(r);
    }
    private static boolean potentialResource(CraftResource resource) {
        return resource.kind()!=CraftResource.Kind.LIGHTNING && resource.kind()!=CraftResource.Kind.EXPERIENCE
                && !BeeResources.predicate(resource) && !JeiSelectionPlanning.isTarget(resource);
    }
    private boolean resourceBoundExcludes(CraftResource target,long amount) {
        if("0".equals(System.getProperty("recursivecraft.planner.resourceBound","1")) || amount<=0
                ||options.ignoreComponents()||options.fixed()||options.manual()||options.partial()
                ||initialAllocation!=null||hasOccurrencePins()||!recipeOverrides.isEmpty()||!ingredientOverrides.isEmpty()
                ||!prunedResources.isEmpty()||budgetExhausted||cycleSearchTruncated||graph.recipes().isEmpty())return false;
        // Narrow rollout scope, not an assumption about these items' recipes.
        String id=target.id().toString();
        String family=id.equals("allthecompressed:zinc_block_9x")?"zinc"
                :id.equals("allthemodium:allthemodium_block")?"allthemodium":null;
        if(family==null||target.kind()!=CraftResource.Kind.ITEM||!target.variant().isEmpty())return false;
        long end=Math.min(deadlineNanos,System.nanoTime()+100_000_000L);
        var analysis=graph.potentialBounds().analyze(target,r->r.id().getPath().contains(family),()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=end;
        });
        resourceBoundStatus=analysis.reason();resourceBoundCertificate=analysis.certificate();
        if(resourceBoundCertificate==null)return false;
        resourceBoundRejected=resourceBoundCertificate.excludes(target,amount,initialStock);
        resourceBoundStatus=resourceBoundRejected?"proven_insufficient":"bound_not_excluding";
        return resourceBoundRejected;
    }

    /** Positive-only proposal, once before occurrence replay. Rejected proposals never
     * replace the diagnostic tree or certify infeasibility of the full graph. */
    private Result conversionProposal(CraftResource target,long amount,Map<CraftResource,Long> reserves) {
        if("0".equals(System.getProperty("recursivecraft.planner.conversionSupply","1"))
                ||options.ignoreComponents()||initialAllocation!=null||hasOccurrencePins()
                ||!recipeOverrides.isEmpty()||!ingredientOverrides.isEmpty()||!prunedResources.isEmpty()
                ||System.nanoTime()+100_000_000L>=deadlineNanos)return null;
        long end=Math.min(deadlineNanos,System.nanoTime()+50_000_000L);
        var proposal=new dev.recursivecraft.planner.HomogeneousSupplyPlanner<CraftResource>(
                r->recipesByOutput.getOrDefault(r,List.of()),initialStock,this::rankOf,
                Comparator.comparing(CraftResource::wire),RecipeTreePlanner::conversionResource,
                ()->{dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=end;})
                .propose(target,amount);
        return proposal.isEmpty()?null:validateConversion(target,amount,proposal.get(),reserves,false);
    }
    private static boolean conversionResource(CraftResource resource) {
        return !BeeResources.predicate(resource)&&!JeiSelectionPlanning.isTarget(resource);
    }
    private Result validateConversion(CraftResource target,long amount,
            List<dev.recursivecraft.planner.HomogeneousSupplyPlanner.Batch<CraftResource>> batches,
            Map<CraftResource,Long> priorReserves,boolean fixedProgram) {
        try {
            return validateProgram(target,amount,batches.stream().map(b -> b.witness()).toList(),priorReserves,fixedProgram,batches);
        } catch(ArithmeticException overflow) {return null;}
    }

    // Validate both single-input v1 and exact per-slot v2 programs on the authoritative snapshot.
    private Result validateProgram(CraftResource target,long amount,List<Step<CraftResource>> witness,
            Map<CraftResource,Long> priorReserves,boolean fixedProgram,
            List<dev.recursivecraft.planner.HomogeneousSupplyPlanner.Batch<CraftResource>> legacy) {
        return validateProgram(target,amount,witness,priorReserves,fixedProgram,legacy,false,false);
    }
    private Result validateProgram(CraftResource target,long amount,List<Step<CraftResource>> witness,
            Map<CraftResource,Long> priorReserves,boolean fixedProgram,
            List<dev.recursivecraft.planner.HomogeneousSupplyPlanner.Batch<CraftResource>> legacy,
            boolean forward,boolean flow) {
        if(amount<=0||options.ignoreComponents()||options.manual()||options.partial()||initialAllocation!=null
                ||!conversionResource(target)||witness.isEmpty())return null;
        if(legacy==null && (!prunedResources.isEmpty() || witness.stream().noneMatch(s -> s.recipe().output().equals(target))))return null;
        try {
            var touched=new LinkedHashSet<CraftResource>();touched.add(target);
            var steps=new ArrayList<SelectedStep>();
            for(var batch:witness) {
                var recipe=batch.recipe();
                if(!conversionResource(recipe.output())||prunedResources.contains(recipe.output()))return null;
                var pin=recipeOverrides.get(recipe.output());if(pin!=null&&!pin.toString().equals(recipe.id()))return null;
                touched.add(recipe.output());
                for(int i=0;i<recipe.ingredients().size();i++) {
                    var input=batch.choices().get(i);
                    var selected=ingredientOverrides.get(ingredientKey(recipe.ingredients().get(i).alternatives()));
                    if(!conversionResource(input) || selected!=null&&!selected.equals(input))return null;
                    touched.add(input);
                }
                steps.add(new SelectedStep(recipe.id(),recipe.output(),batch.operations(),batch.produced(),batch.choices()));
            }
            var reserves=new HashMap<>(priorReserves);
            if(options.reserveSeeds() && !forward) {
                int left=Math.max(0,options.maxVisits()-visits);
                if(legacy==null)left=Math.min(left,residualVisits);
                if(left==0)return null;
                long limit=Math.min(deadlineNanos,System.nanoTime()+(fixedProgram?500_000_000L:150_000_000L));
                var seedOptions=new Options(options.maxDepth(),Math.min(left,16384),Math.max(1,limit-System.nanoTime()),
                        false,options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withSeedReservation(true);
                var probe=resourceRanks.isEmpty()
                        ?new RecipeTreePlanner(graph.recipes(),initialStock,recipeOverrides,ingredientOverrides,prunedResources,seedOptions)
                        :new RecipeTreePlanner(this,new Choices(Map.of(),Map.of()),seedOptions,false);
                probe.deadlineNanos=limit;probe.candidateReplay=false;
                if(legacy==null)probe.replayBudget=null;
                var state=new State(initialStock,false);
                try {
                    for(var resource:touched)probe.reserveProductiveSeed(resource,state,List.of(),"");
                } finally {visits+=probe.visits;}
                if(probe.budgetExhausted||probe.cycleSearchTruncated||System.nanoTime()>=limit)return null;
                state.seedReserves.forEach((k,n)->reserves.merge(k,n,Math::max));
            }
            var required=new HashMap<>(reserves);
            required.put(target,Math.addExact(amount,Math.max(initialStock.getOrDefault(target,0L),required.getOrDefault(target,0L))));
            var orderedStock=new HashMap<>(initialStock);
            var orderedMissing=new LinkedHashMap<CraftResource,Long>();
            for(var batch:witness) {
                for(int i=0;i<batch.choices().size();i++) {
                    var input=batch.choices().get(i);
                    long used=Math.multiplyExact(batch.operations(),batch.recipe().ingredients().get(i).amount());
                    long have=orderedStock.getOrDefault(input,0L);
                    if(have<used)orderedMissing.merge(input,used-have,Math::addExact);
                    orderedStock.put(input,Math.max(0,have-used));
                }
                orderedStock.merge(batch.recipe().output(),batch.produced(),Math::addExact);
                for(var side:batch.recipe().byproducts()) {
                    if(side.probabilityPpm()!=1_000_000 || !conversionResource(side.resource()))return null;
                    orderedStock.merge(side.resource(),Math.multiplyExact(side.amount(),batch.operations()),Math::addExact);
                }
            }
            java.util.function.Function<Map<CraftResource,Long>,Node> tree=missing -> legacy==null
                    ?JointBatchPlan.tree(this,target,amount,witness,missing,forward,flow)
                    :ConversionPlan.tree(this,target,amount,legacy,missing);
            required.forEach((k,n)->{
                long have=orderedStock.getOrDefault(k,0L);
                if(have<n)orderedMissing.merge(k,n-have,Math::addExact);
            });
            if(!orderedMissing.isEmpty())return fixedProgram
                    ?new Result(true,true,Map.copyOf(orderedMissing),List.copyOf(steps),tree.apply(orderedMissing),"conversion_missing",reserves):null;
            var checked=dev.recursivecraft.planner.PlanExecutionVerifier.verify(witness,initialStock,required,
                    ()->{dev.recursivecraft.planner.PlanningWorkSession.checkpoint();return System.nanoTime()>=deadlineNanos||Thread.currentThread().isInterrupted();});
            if(checked.status()==dev.recursivecraft.planner.PlanExecutionVerifier.Status.VALID)
                return new Result(true,true,Map.of(),List.copyOf(steps),tree.apply(Map.of()),"",reserves);
            // A changed stock snapshot may invalidate this exact program. Keep its
            // actual material deficits as a preview; do not substitute another recipe.
            if(fixedProgram && checked.status()==dev.recursivecraft.planner.PlanExecutionVerifier.Status.INVALID && !checked.deficits().isEmpty())
                return new Result(true,true,checked.deficits(),List.copyOf(steps),tree.apply(checked.deficits()),"conversion_missing",reserves);
            return null;
        } catch(ArithmeticException overflow){return null;}
    }

    private RecipeTreePlanner newReplay(Choices choice,int remaining,boolean isolated) {
        var replay=new RecipeTreePlanner(this,choice,
                new Options(options.maxDepth(),Math.max(1,remaining),deadlineNanos==Long.MAX_VALUE?0:Math.max(1,deadlineNanos-System.nanoTime()),
                        false,options.cyclicResources(),false,options.visibleDepth(),options.expandedResources())
                        .withIgnoreComponents(options.ignoreComponents()).withSeedReservation(options.reserveSeeds()),isolated);
        replay.replayCuts=replayCuts;
        if(replayCuts!=null) {
            if(combinedOptimizations && (!choice.recipes().isEmpty() || !choice.ingredients().isEmpty())) {
                if(slices==null)slices=new ReplaySlices();
                replay.slices=slices;
            }
            replay.pinDepth=generatedDepth;
            replay.recipeBits=slotMask(choice.recipes().keySet());
            replay.ingredientBits=slotMask(choice.ingredients().keySet());
        }
        if(selections==null)selections=new java.util.concurrent.ConcurrentHashMap<>();
        replay.selections=selections;
        return replay;
    }
    private record ReplayOutcome(RecipeTreePlanner planner,Result result,long nanos) {}
    private ReplayOutcome evaluateReplay(RecipeTreePlanner replay,CraftResource target,long amount,boolean auxiliary) {
        long started=System.nanoTime();
        var budget=replay.replayBudget;
        if(budget!=null)budget.enter();
        try {
            Result result=auxiliary?dev.recursivecraft.planner.PlanningWorkSession.runUntil(budget.deadline,()->replay.planSelected(target,amount))
                    :replay.planSelected(target,amount);
            return new ReplayOutcome(replay,result,System.nanoTime()-started);
        } catch(ReplayVisitLimit | dev.recursivecraft.planner.PlanningWorkSession.Limit exhausted) {
            replay.budgetExhausted=true;
            replay.stopReason=exhausted instanceof ReplayVisitLimit?"visit_limit":"time_limit";
            return new ReplayOutcome(replay,new Result(false,false,Map.of(),List.of(),
                    new Node(target,amount,initialStock.getOrDefault(target,0L),0,0,0,0,"","",List.of(),List.of(),List.of(),false,false,true)),System.nanoTime()-started);
        } finally {if(budget!=null)budget.leave();}
    }
    /** The frontier/merge order remains serial DFS. Helpers only precompute existing
     * pending choices; newly discovered descendants still take their original priority.
     */
    private final class ReplayLookahead implements AutoCloseable {
        private final Map<Choices,java.util.concurrent.Future<ReplayOutcome>> tasks=new LinkedHashMap<>();
        void offer(java.util.ArrayDeque<Choices> pending,int remaining,int previousVisits,long previousNanos,
                CraftResource target,long amount) {
            if(pending.size()<2 || previousVisits<parallelMinimumVisits || previousNanos<parallelMinimumNanos)return;
            // Finish the current lookahead group before refilling it. The next
            // uncached choice runs on the coordinator, so all three CPUs can work
            // together rather than making the coordinator only wait for helpers.
            if(tasks.containsKey(pending.peekLast()))return;
            if(replayBudget==null)replayBudget=new ReplayBudget(options.maxVisits(),options.maxVisits()-remaining,
                    Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos()));
            var iterator=pending.descendingIterator();iterator.next(); // coordinator computes the first choice
            int limit=interactive && stalledReplays>=8 && remaining<2L*previousVisits ? 1 : parallelReplayHelpers;
            while(iterator.hasNext() && tasks.size()<limit && replayBudget.remaining()>0) {
                var choice=iterator.next();if(tasks.containsKey(choice))continue;
                // Clone every mutable cache on the coordinator before publication.
                var replay=newReplay(choice,replayBudget.remaining(),true);
                var future=dev.recursivecraft.planner.PlanningReplayExecutor.trySubmit(()->evaluateReplay(replay,target,amount,true));
                if(future==null)break;
                tasks.put(choice,future);parallelReplayTasks++;
            }
        }
        ReplayOutcome take(Choices choice,int remaining,CraftResource target,long amount) {
            var task=tasks.remove(choice);
            if(task==null)return evaluateReplay(newReplay(choice,remaining,false),target,amount,false);
            try {
                ReplayOutcome outcome;
                while(true) {
                    dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
                    try {outcome=task.get(10,java.util.concurrent.TimeUnit.MILLISECONDS);break;}
                    catch(java.util.concurrent.TimeoutException waiting) {
                        if(System.nanoTime()>=replayBudget.deadline)throw new dev.recursivecraft.planner.PlanningWorkSession.Limit();
                    }
                }
                mergeReplay(outcome.planner());parallelReplayAccepted++;return outcome;
            } catch(InterruptedException cancelled) {
                Thread.currentThread().interrupt();throw new java.util.concurrent.CancellationException();
            } catch(java.util.concurrent.ExecutionException failed) {
                if(failed.getCause() instanceof RuntimeException cause)throw cause;
                if(failed.getCause() instanceof Error cause)throw cause;
                throw new IllegalStateException(failed.getCause());
            } finally {if(!task.isDone())task.cancel(true);}
        }
        @Override public void close() {
            if(replayBudget!=null)replayBudget.cancelled.set(true);
            tasks.values().forEach(task->task.cancel(true));tasks.clear();
        }
    }
    /** Merge only completed immutable cache entries, after accepting this exact choice. */
    private void mergeReplay(RecipeTreePlanner replay) {
        bootstrapUnreachableSkipped[0]+=replay.bootstrapUnreachableSkipped[0];
        negativeCycleReuseHits[0]+=replay.negativeCycleReuseHits[0];
        rawDominance.putAll(replay.rawDominance);rawDominancePruned[0]+=replay.rawDominancePruned[0];
        graphDominance.putAll(replay.graphDominance);
        inlineDominance.putAll(replay.inlineDominance);inlineDominancePruned[0]+=replay.inlineDominancePruned[0];
        replacementDominance.putAll(replay.replacementDominance);replacementDominancePruned[0]+=replay.replacementDominancePruned[0];
        tagExclusiveProofs.putAll(replay.tagExclusiveProofs);tagExclusivePruned[0]+=replay.tagExclusivePruned[0];
        variantSetProofs.putAll(replay.variantSetProofs);variantSetPruned[0]+=replay.variantSetPruned[0];
        pruningIndexBuilds[0]+=replay.pruningIndexBuilds[0];pruningIndexReuses[0]+=replay.pruningIndexReuses[0];
        structuralProofBuilds[0]+=replay.structuralProofBuilds[0];structuralProofReuses[0]+=replay.structuralProofReuses[0];
        stockedPreflightChecks[0]+=replay.stockedPreflightChecks[0];stockedPreflightHits[0]+=replay.stockedPreflightHits[0];
        closedPreferredSubtrees.putAll(replay.closedPreferredSubtrees);subtreeResults.putAll(replay.subtreeResults);
        equivalentLeafClasses.putAll(replay.equivalentLeafClasses);rawTailReservations.putAll(replay.rawTailReservations);
        for(var entry:replay.replayProfiles.entrySet())if(replayProfiles.containsKey(entry.getKey()) || replayProfiles.size()<64)
            replayProfiles.put(entry.getKey(),entry.getValue());
        replayEligibility.putAll(replay.replayEligibility);failureResults.putAll(replay.failureResults);
        localReplayResults.putAll(replay.localReplayResults);cycleStructures.putAll(replay.cycleStructures);
        lazyGroups.putAll(replay.lazyGroups);lazyInputKeys.putAll(replay.lazyInputKeys);
        for(var entry:replay.rawDemandBounds.entrySet())if(rawDemandBounds.containsKey(entry.getKey()) || rawDemandBounds.size()<256)
            rawDemandBounds.put(entry.getKey(),entry.getValue());
        rejectedReplayOccurrences.putAll(replay.rejectedReplayOccurrences);
        quantityBoundPruned[0]+=replay.quantityBoundPruned[0];deepReplayHits[0]+=replay.deepReplayHits[0];
        mergedStateHits[0]+=replay.mergedStateHits[0];
        subtreeHits[0]+=replay.subtreeHits[0];equivalentLeafReplaysPruned[0]+=replay.equivalentLeafReplaysPruned[0];
        rawQuantityCandidatesPruned[0]+=replay.rawQuantityCandidatesPruned[0];failureMemoryHits[0]+=replay.failureMemoryHits[0];
        localReplayReuseHits[0]+=replay.localReplayReuseHits[0];cycleStructureReuseHits[0]+=replay.cycleStructureReuseHits[0];
    }
    private static final class ReplayVisitLimit extends RuntimeException {
        ReplayVisitLimit(){super("visit_limit",null,false,false);}
    }
    private static final class ReplayBudget {
        final int maximum;final long deadline;
        final java.util.concurrent.atomic.AtomicInteger used,running=new java.util.concurrent.atomic.AtomicInteger(),peak=new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        ReplayBudget(int maximum,int alreadyUsed,long deadline){this.maximum=maximum;used=new java.util.concurrent.atomic.AtomicInteger(alreadyUsed);this.deadline=deadline;}
        int remaining(){return Math.max(0,maximum-used.get());}
        void visit() {
            if(cancelled.get() || Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            int current;
            do {current=used.get();if(current>=maximum)throw new ReplayVisitLimit();}
            while(!used.compareAndSet(current,current+1));
        }
        boolean reserve(int cost) {
            int current;
            do {
                if(cancelled.get() || Thread.currentThread().isInterrupted())
                    throw new java.util.concurrent.CancellationException();
                current=used.get();
                if(current>=maximum-cost)return false;
            } while(!used.compareAndSet(current,current+cost));
            return true;
        }
        void enter(){int count=running.incrementAndGet();peak.accumulateAndGet(count,Math::max);}
        void leave(){running.decrementAndGet();}
    }
    private void visit(){if(replayBudget!=null)replayBudget.visit();visits++;}

    // S18: only the immutable, normalized member list is shared. Quantity,
    // durability, pins, stock and reservations belong to the individual use.
    private static final class Domains {
        private final Map<List<CraftResource>,List<CraftResource>> members=new HashMap<>();
        // Called inside the catalog's synchronized groups.computeIfAbsent.
        List<CraftResource> intern(List<CraftResource> xs) {
            if(xs.size()<2 || xs.size()>256 || members.size()>=4096)return xs;
            return members.computeIfAbsent(xs,k->k);
        }
    }

    private record Demand(String key,List<CraftResource> members,long units,CraftResource selected) {}
    private int allocationTrials,allocationWins;
    public int s19(){return allocationWins;}
    public int allocationTrials(){return allocationTrials;}

    // S19: solve a *stock-only* relaxation on each connected shortage.
    // A split flow is not a valid occurrence binding. Only whole allocations
    // can become a hint; verifyRepair still executes the entire fixed tree.
    private final class StockMatch {
        final List<Demand> slots=new ArrayList<>();
        final Map<CraftResource,List<Integer>> byItem=new LinkedHashMap<>();
        final Map<CraftResource,Long> free=new HashMap<>();
        final Map<String,CraftResource> changes=new LinkedHashMap<>();
        final long until;
        final Map<CraftResource,Long> reserves;
        int nodes,edges,work;
        StockMatch(long until,Result basis){this.until=until;reserves=basis.seedReserves();}

        boolean time() {
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            return ++work<=2048 && System.nanoTime()<until;
        }
        boolean collect(Node node,List<String> path,RecipeSpec<CraftResource> parent) {
            if(++nodes>256 || path.size()>48 || !time())return false;
            if(node.pruned() || node.deferred() || node.cycle())return false;
            if(node.children().isEmpty()) {
                if(node.required()<=0 || !node.recipeId().isEmpty())return true;
                if(parent==null || node.ingredientKey().isEmpty())return false;
                IngredientGroup group=null;
                for(var g:groupsFor(parent))if(g.key().equals(node.ingredientKey())) {
                    if(!g.allConsumed())return false;
                    group=g;
                }
                if(group==null || !group.alternatives().contains(node.item()))return false;
                var key=ingredientOccurrenceKey(path,node.ingredientKey());
                var members=ingredientOverrides.containsKey(group.key()) ? List.of(node.item()) : group.alternatives();
                if((edges+=members.size())>512 || slots.size()>=64)return false;
                for(var x:members) {
                    byItem.computeIfAbsent(x,k->new ArrayList<>()).add(slots.size());
                    free.computeIfAbsent(x,k->Math.max(0,initialStock.getOrDefault(k,0L)
                            -reserves.getOrDefault(k,0L)));
                }
                slots.add(new Demand(key,members,node.required(),node.item()));
                return true;
            }
            if(node.children().size()>64 || node.recipeId().isEmpty())return false;
            var next=new ArrayList<>(path);
            next.add(occurrenceFrame(node.item(),node.recipeId()));
            for(var recipe:recipesByOutput.getOrDefault(node.item(),List.of())) {
                if(!time())return false;
                if(!recipe.id().equals(node.recipeId()))continue;
                for(var child:node.children())if(!collect(child,next,recipe))return false;
                return true;
            }
            return false;
        }
        Choices match(Result basis) {
            if(!collect(basis.root(),List.of(),null))return null;
            var done=new HashSet<CraftResource>();
            for(var item:basis.missing().keySet()) {
                if(done.contains(item))continue;
                if(!byItem.containsKey(item))return null;
                var ids=new LinkedHashSet<Integer>();
                var keys=new ArrayList<CraftResource>();
                keys.add(item);done.add(item);
                for(int i=0;i<keys.size();i++)
                    for(int id:byItem.get(keys.get(i)))if(ids.add(id))
                        for(var x:slots.get(id).members())if(done.add(x))keys.add(x);
                if(ids.size()<2 || keys.size()<2 || keys.size()>96 || !assign(List.copyOf(ids),keys))return null;
            }
            return changes.isEmpty()?null:new Choices(Map.of(),changes);
        }

        // Integral augmenting paths. Reverse edges let a later fixed slot evict
        // a flexible slot from a scarce item. Never enumerate individual units.
        boolean assign(List<Integer> ids,List<CraftResource> keys) {
            int n=ids.size(),sink=n+keys.size()+1;
            long[][] cap=new long[sink+1][sink+1];
            for(int i=0;i<n;i++) {
                Demand slot=slots.get(ids.get(i));
                cap[0][1+i]=slot.units();
                for(var x:slot.members())cap[1+i][1+n+keys.indexOf(x)]=slot.units();
            }
            for(int j=0;j<keys.size();j++)cap[1+n+j][sink]=free.get(keys.get(j));
            int[] prev=new int[sink+1],queue=new int[sink+1];
            while(true) {
                java.util.Arrays.fill(prev,-1);
                prev[0]=0;queue[0]=0;
                for(int h=0,t=1;h<t && prev[sink]<0;h++) {
                    if(!time())return false;
                    int u=queue[h];
                    for(int v=1;v<=sink;v++)if(prev[v]<0 && cap[u][v]>0) {
                        prev[v]=u;queue[t++]=v;
                    }
                }
                if(prev[sink]<0)break;
                long flow=Long.MAX_VALUE;
                for(int v=sink;v!=0;v=prev[v])flow=Math.min(flow,cap[prev[v]][v]);
                for(int v=sink;v!=0;v=prev[v]) {
                    cap[prev[v]][v]-=flow;cap[v][prev[v]]+=flow;
                }
            }
            for(int i=0;i<n;i++) {
                var slot=slots.get(ids.get(i));
                if(cap[0][1+i]!=0)return false;
                int j=0;
                while(j<keys.size() && cap[1+n+j][1+i]!=slot.units())j++;
                if(j==keys.size())return false;
                var chosen=keys.get(j);
                if(!chosen.equals(slot.selected())) {
                    var old=changes.putIfAbsent(slot.key(),chosen);
                    if(old!=null && !old.equals(chosen))return false;
                }
            }
            return true;
        }
    }

    private Result stockCompetition(Result basis,CraftResource target,long amount) {
        if(!combinedOptimizations || structuralMiss || hasOccurrencePins() || options.ignoreComponents()
                || initialAllocation!=null || candidateReplay || acyclicProposal || budgetExhausted
                || basis.steps().size()>128 || basis.missing().size()>16 || cycleSearchTruncated
                || options.maxVisits()-visits<4096)return null;
        long now=System.nanoTime();
        if(Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos())-now<25_000_000L)return null;
        var matching=new StockMatch(now+3_000_000L,basis);
        var hint=matching.match(basis);
        if(hint==null)return null;
        visits+=matching.work;
        allocationTrials++;
        var result=verifyRepair(basis,target,amount,hint);
        if(result!=null)allocationWins++;
        return result;
    }


    // S17. Track consumers of the actual shortage, including previously
    // satisfied siblings. Only promote a directly stocked escape; an optimistic
    // ranking is not a feasibility proof. All other admitted choices stay in DFS.
    private Result conflictBasis;
    private Choices preferredRepair;
    private int repairPriority;

    // A conflict is a hint, not a reason to reorder the diagnostic DFS.
    // Freeze every unaffected occurrence and check one local replacement on
    // a private planner. On failure the original priority and frontier survive.
    private Result verifyRepair(Result basis,CraftResource target,long amount,Choices repair) {
        int left=options.maxVisits()-visits;
        long now=System.nanoTime();
        long end=Math.min(deadlineNanos,dev.recursivecraft.planner.PlanningWorkSession.deadlineNanos());
        if(left<2048 || end-now<20_000_000L || options.partial() || !basis.complete())return null;
        end=Math.min(end,now+10_000_000L);
        var recipes=new LinkedHashMap<String,ResourceLocation>();
        var inputs=new LinkedHashMap<String,CraftResource>();
        RecipeTreeChoices.collectChoices(basis.root(),List.of(),recipes,inputs);
        recipes.putAll(repair.recipes());
        inputs.putAll(repair.ingredients());
        var fixedOptions=new Options(options.maxDepth(),Math.min(2048,left/8),Math.max(1,end-System.nanoTime()),
                true,options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withSeedReservation(options.reserveSeeds());
        var fixed=new RecipeTreePlanner(this,new Choices(recipes,inputs),fixedOptions,true);
        fixed.deadlineNanos=end;
        fixed.lastProgressNanos=System.nanoTime();
        fixed.replayBudget=null;
        fixed.subtreeResults.clear();
        try {
            var result=fixed.plan(target,amount);
            if(result.successful() && result.complete() && result.missing().isEmpty()
                    && result.seedReserves().equals(basis.seedReserves()) && !fixed.budgetExhausted
                    && !fixed.cycleSearchTruncated && !result.steps().isEmpty()) {
                replayCount++;
                return result;
            }
            return null;
        } finally {visits+=fixed.visits;}
    }

    private void considerRepair(Node node,CraftResource replacement,Choices choice) {
        if(conflictBasis==null || !conflictBasis.missing().containsKey(node.item())
                || node.stockUsed()==0 && node.missing()==0
                || conflictBasis.missing().containsKey(replacement)
                || options.cyclicResources().contains(replacement)
                || initialStock.getOrDefault(replacement,0L)
                   -conflictBasis.seedReserves().getOrDefault(replacement,0L)<node.required())return;
        int priority=node.stockUsed()>0?3:2;
        if(priority>=repairPriority){preferredRepair=choice;repairPriority=priority;}
    }

    private void considerProducer(Node node,String option,Choices choice) {
        if(conflictBasis==null || repairPriority>1 || node.children().isEmpty()
                || options.cyclicResources().contains(node.item()))return;
        boolean conflict=false;
        for(var child:node.children())
            if((child.missing()>0 || child.stockUsed()>0) && conflictBasis.missing().containsKey(child.item())) {
                conflict=true;break;
            }
        if(!conflict)return;
        for(var r:recipesByOutput.getOrDefault(node.item(),List.of()))if(r.id().equals(option)) {
            long batches=ceilDiv(Math.max(1,node.required()-node.stockUsed()),r.outputCount());
            for(var group:groupsFor(r)) {
                if(!group.allConsumed() || group.alternatives().size()!=1)return;
                var raw=group.alternatives().getFirst();
                long spare=initialStock.getOrDefault(raw,0L)-conflictBasis.seedReserves().getOrDefault(raw,0L);
                if(conflictBasis.missing().containsKey(raw) || spare/group.amount()<batches)return;
            }
            preferredRepair=choice;repairPriority=1;return;
        }
    }

    private void enqueueChoices(Result basis, java.util.ArrayDeque<Choices> pending, Set<Choices> seen,Choices decisions) {
        Node root=basis.root();
        conflictBasis=combinedOptimizations && !options.manual() && !options.fixed() && !options.ignoreComponents()
                && !hasOccurrencePins() && !structuralMiss && seen.isEmpty() && initialAllocation==null
                && basis.missing().size()==1 && basis.steps().size()<=256 ? basis:null;
        repairPriority=0;preferredRepair=null;
        // Store only changed decisions, not a full frozen copy of every node in the tree.
        Map<String,ResourceLocation> recipes=new LinkedHashMap<>(decisions.recipes());
        Map<String,CraftResource> ingredients=new LinkedHashMap<>(decisions.ingredients());
        seen.add(new Choices(recipes,ingredients));
        // One identity cache per traversal. Avoid repeatedly walking entire JEI
        // branches from each comparator invocation. Never carry it to another replay.
        enqueueNode(root,List.of(),recipes,ingredients,pending,seen,new java.util.IdentityHashMap<>());
        if(pending.peekLast()==preferredRepair)preferredRepair=null;
        conflictBasis=null;
    }

    private void enqueueNode(Node node,List<String> path,Map<String,ResourceLocation> recipes,
            Map<String,CraftResource> ingredients,java.util.ArrayDeque<Choices> pending,Set<Choices> seen,Map<Node,Boolean> shortages) {
        dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
        if(seen.size()>=2048 || System.nanoTime()>=deadlineNanos){choiceSearchTruncated=true;return;}
        boolean otherRecipe=node.recipeOptions().size()>1 || (node.recipeOptions().size()==1
                && !node.recipeOptions().getFirst().equals(node.recipeId()));
        String rk=otherRecipe ? recipeOccurrenceKey(path,node.item(),node.ingredientKey()) : null;
        if(otherRecipe && !recipeOverrides.containsKey(node.item()) && !occurrenceRecipeOverrides.containsKey(rk) && !node.cycle()) {
            Set<String> redundant = redundantLeafReplayOptions(node);
            Set<String> dominated = dominatedRawRecipes(node.item(),node.recipeOptions());
            Set<String> inlined = dominatedInlineRecipes(node.item(),node.recipeOptions(),null);
            Set<String> replaced = dominatedReplacementRecipes(node.item(),node.recipeOptions(),null);
            for(String option:replayRecipeOptions(node))if(!option.equals(node.recipeId())) {
                if(dominated.contains(option)){rawDominancePruned[0]++;continue;}
                if(inlined.contains(option)){inlineDominancePruned[0]++;continue;}
                if(replaced.contains(option)){replacementDominancePruned[0]++;continue;}
                if(redundant.contains(option)){equivalentLeafReplaysPruned[0]++;continue;}
                generatedDepth=Math.max(generatedDepth,path.size());
                rememberTag(rk,path.size(),node.item().wire());
                var changed=new LinkedHashMap<>(recipes);changed.put(rk,ResourceLocation.parse(option));
                var choice=new Choices(changed,ingredients);
                if(seen.size()<2048) {
                    if(seen.add(choice)){pending.addLast(choice);considerProducer(node,option,choice);}
                } else choiceSearchTruncated=true;
            }
        }
        boolean otherInput=node.alternatives().size()>1 || (node.alternatives().size()==1
                && !node.alternatives().getFirst().equals(node.item()));
        String ik=otherInput ? ingredientOccurrenceKey(path,node.ingredientKey()) : null;
        if(otherInput && !node.ingredientKey().isEmpty() && !node.ingredientKey().startsWith("bootstrap:")
                && !ingredientOverrides.containsKey(node.ingredientKey()) && !occurrenceIngredientOverrides.containsKey(ik))
            for(var option:replayIngredientOptions(node))if(!option.equals(node.item())) {
                generatedDepth=Math.max(generatedDepth,path.size());
                rememberTag(ik,path.size(),node.ingredientKey());
                var changed=new LinkedHashMap<>(ingredients);changed.put(ik,option);
                var choice=new Choices(recipes,changed);
                if(seen.size()<2048) {
                    if(seen.add(choice)){pending.addLast(choice);considerRepair(node,option,choice);}
                } else choiceSearchTruncated=true;
            }
        // The incoming alternative above still belongs to the parent and may
        // be changed. Only the descendants of this saved subtree are locked.
        if (!path.isEmpty() && recipeOverrides.containsKey(node.item())
                && closedPreferredSubtree(node.item(),new HashSet<>())) return;
        if(node.children().isEmpty())return;
        var next=new ArrayList<>(path);
        if(!node.recipeId().isEmpty())next.add(occurrenceFrame(node.item(),node.recipeId()));
        // Same stable partition as sorted(false before true), without a sort.
        List<Node> deferred=null;
        for(var child:node.children()) {
            if(node.children().size()>1 && hasShortage(child,shortages)) {
                if(deferred==null)deferred=new ArrayList<>();
                deferred.add(child);
            } else enqueueNode(child,next,recipes,ingredients,pending,seen,shortages);
        }
        if(deferred!=null)for(var child:deferred)
            enqueueNode(child,next,recipes,ingredients,pending,seen,shortages);
    }

    // LIFO: append promising alternatives last. This is ordering only: no route
    // is discarded on the basis of initial stock or unit-incomparable shortage totals.
    private List<String> replayRecipeOptions(Node node) {
        if(!combinedOptimizations || options.ignoreComponents() || node.recipeOptions().size()<2)return node.recipeOptions();
        var ranks=new HashMap<String,Integer>();
        recipesByOutput.getOrDefault(node.item(),List.of()).forEach(r->ranks.put(r.id(),recipeRank(r)));
        return node.recipeOptions().stream().sorted(Comparator.comparingInt(
                (String id)->ranks.getOrDefault(id,UNREACHABLE_RANK)).reversed()).toList();
    }
    private List<CraftResource> replayIngredientOptions(Node node) {
        // Only certified, zero-stock unit conversions are bypassed; original UI
        // alternatives remain on the node for explicit selection and fixed review.
        if(!combinedOptimizations || options.ignoreComponents() || node.alternatives().size()<2)return node.alternatives();
        var candidates=filterTagExclusive(node.alternatives(),node.alternatives(),null);
        return filterVariantSets(node.alternatives(),candidates,null).stream().sorted(Comparator
                .comparingInt((CraftResource r)->initialStock.getOrDefault(r,0L)>=node.required()?0:1)
                .thenComparingInt(r->resourceRanks.getOrDefault(r,UNREACHABLE_RANK)).reversed()).toList();
    }
    private static boolean hasShortage(Node node,Map<Node,Boolean> memo) {
        if(node.missing()>0 || node.deferred())return true;
        if(node.children().isEmpty())return false;
        Boolean known=memo.get(node);
        if(known!=null)return known;
        boolean missing=false;
        for(var child:node.children())if(hasShortage(child,memo)){missing=true;break;}
        memo.put(node,missing);
        return missing;
    }

    private record LeafRecipeKey(CraftResource output, long outputCount,
            List<RecipeSpec.IngredientSpec<CraftResource>> ingredients) {}

    private <T> T recordStructuralProof(dev.recursivecraft.planner.GraphPruningIndexes.Access<T> access) {
        if(access.built())structuralProofBuilds[0]++;else if(access.value()!=null)structuralProofReuses[0]++;
        return access.value();
    }

    private <T> T recordPruningIndex(dev.recursivecraft.planner.GraphPruningIndexes.Access<T> access) {
        if(access.built())pruningIndexBuilds[0]++;else if(access.value()!=null)pruningIndexReuses[0]++;
        return access.value();
    }

    private List<CraftResource> filterTagExclusive(List<CraftResource> alternatives,
            List<CraftResource> candidates,State state) {
        if(!tagExclusivePruning || !combinedOptimizations || options.manual() || options.fixed()
                || options.partial() || options.ignoreComponents() || alternatives.size()<2 || alternatives.size()>64
                || candidates.size()<2 || !recipeOverrides.isEmpty() || !occurrenceRecipeOverrides.isEmpty()
                || !ingredientOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty() || !prunedResources.isEmpty())return candidates;
        java.util.function.BooleanSupplier expired=()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            return System.nanoTime()>=deadlineNanos;
        };
        if(!tagExclusiveIndexed) {
            tagExclusiveIndexed=true;
            if(sharedPruningIndexes)tagExclusiveIndex=recordPruningIndex(graph.pruningIndexes().tags(expired));
            else {pruningIndexBuilds[0]++;tagExclusiveIndex=dev.recursivecraft.planner.TagExclusivePruning.index(graph.recipes(),expired);}
        }
        if(tagExclusiveIndex==null)return candidates;
        var group=Set.copyOf(alternatives);
        var proofs=tagExclusiveProofs.get(group);
        if(proofs==null) {
            if(tagExclusiveProofs.size()>=128)return candidates;
            proofs=dev.recursivecraft.planner.TagExclusivePruning.analyze(tagExclusiveIndex,group,expired);
            if(expired.getAsBoolean())return candidates;
            tagExclusiveProofs.put(group,proofs);
        }
        var active=Set.copyOf(candidates);var retained=new ArrayList<CraftResource>();
        for(var candidate:candidates) {
            var witnesses=proofs.get(candidate);
            // Unit outputs and no side production prove that a zero-stock member
            // cannot acquire surplus between this selection and replay enumeration.
            boolean skip=witnesses!=null && initialStock.getOrDefault(candidate,0L)==0
                    && (state==null || state.stock(candidate)==0)
                    && witnesses.stream().allMatch(set->set.stream().anyMatch(active::contains));
            if(skip)tagExclusivePruned[0]++;else retained.add(candidate);
        }
        return List.copyOf(retained);
    }

    private List<CraftResource> filterVariantSets(List<CraftResource> alternatives,List<CraftResource> candidates,State state) {
        if(!variantSetPruning || !combinedOptimizations || options.manual() || options.fixed()
                || options.partial() || options.ignoreComponents() || alternatives.size()<2 || alternatives.size()>64
                || candidates.size()<2 || !recipeOverrides.isEmpty() || !occurrenceRecipeOverrides.isEmpty()
                || !ingredientOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty() || !prunedResources.isEmpty())return candidates;
        java.util.function.BooleanSupplier expired=()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            return System.nanoTime()>=deadlineNanos;
        };
        if(!variantSetIndexed) {
            variantSetIndexed=true;
            if(sharedPruningIndexes)variantSetIndex=recordPruningIndex(graph.pruningIndexes().variants(expired));
            else {pruningIndexBuilds[0]++;variantSetIndex=dev.recursivecraft.planner.VariantSetPruning.index(graph.recipes(),expired);}
        }
        if(variantSetIndex==null)return candidates;
        var group=Set.copyOf(alternatives);var proofs=variantSetProofs.get(group);
        if(proofs==null) {
            if(variantSetProofs.size()>=128)return candidates;
            proofs=dev.recursivecraft.planner.VariantSetPruning.analyze(variantSetIndex,group,expired);
            if(expired.getAsBoolean())return candidates;
            variantSetProofs.put(group,proofs);
        }
        var active=Set.copyOf(candidates);var removed=new HashSet<CraftResource>();
        for(var proof:proofs) {
            if(active.contains(proof.retained()) && proof.zeroStock().stream().allMatch(resource->
                    initialStock.getOrDefault(resource,0L)==0 && (state==null || state.stock(resource)==0)))
                removed.addAll(proof.zeroStock());
        }
        // Every removed unit ultimately consumes the same retained raw origin.
        // Unit outputs and no side production rule out surplus during replay.
        var retained=candidates.stream().filter(candidate->!removed.contains(candidate)).toList();
        variantSetPruned[0]+=candidates.size()-retained.size();return retained;
    }

    /** Bounded read-only preflight after raw dominance and the existing ranking.
     * A direct-raw candidate has no intermediate guards, so neither inline nor
     * multi-route dominance can discard it. Stock is checked in this branch's
     * current ledger, including repeated inputs and integer batch rounding.
     */
    private boolean stockedFirstCandidate(List<RecipeSpec<CraftResource>> candidates,long remaining,State state) {
        if(!stockedRecipePreflight || !combinedOptimizations || options.manual() || options.fixed()
                || options.partial() || options.ignoreComponents() || candidates.size()<2
                || !recipeOverrides.isEmpty() || !occurrenceRecipeOverrides.isEmpty()
                || !ingredientOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty() || !prunedResources.isEmpty())return false;
        stockedPreflightChecks[0]++;
        dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        if(System.nanoTime()>=deadlineNanos)return false;
        var recipe=candidates.getFirst();
        if(recipe.ingredients().isEmpty() || recipe.ingredients().size()>32 || !recipe.byproducts().isEmpty()
                || options.cyclicResources().contains(recipe.output()))return false;
        var needed=new HashMap<CraftResource,Long>();
        try {
            long operations=1+(remaining-1)/recipe.outputCount();
            Math.multiplyExact(operations,recipe.outputCount());
            for(var input:recipe.ingredients()) {
                if(input.alternatives().size()!=1 || input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty())return false;
                var resource=input.alternatives().getFirst();
                if(recipesByOutput.containsKey(resource))return false;
                needed.merge(resource,Math.multiplyExact(operations,input.amount()),Math::addExact);
            }
        } catch(ArithmeticException overflow) {return false;}
        if(needed.entrySet().stream().anyMatch(e->state.stock(e.getKey())<e.getValue()))return false;
        stockedPreflightHits[0]++;return true;
    }

    private Set<String> dominatedInlineRecipes(CraftResource target,List<String> activeOptions,State state) {
        if(!inlineDominancePruning || !combinedOptimizations || options.manual() || options.fixed()
                || options.partial() || options.ignoreComponents() || activeOptions.size()<2
                || !recipeOverrides.isEmpty() || !occurrenceRecipeOverrides.isEmpty()
                || !ingredientOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty() || !prunedResources.isEmpty())return Set.of();
        java.util.function.BooleanSupplier expired=()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            return System.nanoTime()>=deadlineNanos;
        };
        if(!inlineSideOutputsIndexed) {
            inlineSideOutputsIndexed=true;
            if(sharedPruningIndexes)inlineSideOutputs=recordPruningIndex(graph.pruningIndexes().sides(expired));
            else {pruningIndexBuilds[0]++;inlineSideOutputs=dev.recursivecraft.planner.InlineRecipeDominance.sideOutputs(graph.recipes(),expired);}
        }
        if(inlineSideOutputs==null)return Set.of();
        var proofs=inlineDominance.get(target);
        if(proofs==null) {
            if(inlineDominance.size()>=64)return Set.of();
            if(sharedStructuralProofs)proofs=recordStructuralProof(graph.pruningIndexes().inlineProofs(target,expired,
                    check->dev.recursivecraft.planner.InlineRecipeDominance.analyze(
                            recipesByOutput.getOrDefault(target,List.of()),recipesByOutput,inlineSideOutputs,check)));
            else {
                structuralProofBuilds[0]++;
                proofs=dev.recursivecraft.planner.InlineRecipeDominance.analyze(
                        recipesByOutput.getOrDefault(target,List.of()),recipesByOutput,inlineSideOutputs,expired);
            }
            if(expired.getAsBoolean() || proofs==null)return Set.of();
            inlineDominance.put(target,proofs);
        }
        var active=Set.copyOf(activeOptions);var dominated=new HashSet<String>();
        proofs.forEach((id,replacements)->{
            if(active.contains(id) && replacements.stream().anyMatch(replacement->
                    active.contains(replacement.recipeId()) && replacement.zeroStock().stream().allMatch(resource->
                        initialStock.getOrDefault(resource,0L)==0 && (state==null || state.stock(resource)==0))))dominated.add(id);
        });
        // The replay check has no mutable state. Unit outputs, unique producers,
        // zero initial stock and no side production exclude any intervening surplus.
        return Set.copyOf(dominated);
    }

    private Set<String> dominatedReplacementRecipes(CraftResource target,List<String> activeOptions,State state) {
        if(!replacementDominancePruning || !combinedOptimizations || options.manual() || options.fixed()
                || options.partial() || options.ignoreComponents() || activeOptions.size()<2
                || !recipeOverrides.isEmpty() || !occurrenceRecipeOverrides.isEmpty()
                || !ingredientOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty() || !prunedResources.isEmpty())return Set.of();
        java.util.function.BooleanSupplier expired=()->{
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            return System.nanoTime()>=deadlineNanos;
        };
        if(!inlineSideOutputsIndexed) {
            inlineSideOutputsIndexed=true;
            if(sharedPruningIndexes)inlineSideOutputs=recordPruningIndex(graph.pruningIndexes().sides(expired));
            else {pruningIndexBuilds[0]++;inlineSideOutputs=dev.recursivecraft.planner.InlineRecipeDominance.sideOutputs(graph.recipes(),expired);}
        }
        if(inlineSideOutputs==null)return Set.of();
        var proofs=replacementDominance.get(target);
        if(proofs==null) {
            if(replacementDominance.size()>=64)return Set.of();
            if(sharedStructuralProofs)proofs=recordStructuralProof(graph.pruningIndexes().replacementProofs(target,expired,
                    check->dev.recursivecraft.planner.ReplacementRecipeDominance.analyze(
                            recipesByOutput.getOrDefault(target,List.of()),recipesByOutput,inlineSideOutputs,check)));
            else {
                structuralProofBuilds[0]++;
                proofs=dev.recursivecraft.planner.ReplacementRecipeDominance.analyze(
                        recipesByOutput.getOrDefault(target,List.of()),recipesByOutput,inlineSideOutputs,expired);
            }
            if(expired.getAsBoolean() || proofs==null)return Set.of();
            replacementDominance.put(target,proofs);
        }
        var active=Set.copyOf(activeOptions);var dominated=new HashSet<String>();
        proofs.forEach((id,replacements)->{
            if(active.contains(id) && replacements.stream().anyMatch(replacement->
                    active.contains(replacement.recipeId()) && replacement.zeroStock().stream().allMatch(resource->
                        initialStock.getOrDefault(resource,0L)==0 && (state==null || state.stock(resource)==0))))dominated.add(id);
        });
        // The replay check has no mutable state. All producers have unit outputs;
        // zero initial stock and no side production exclude any intervening surplus.
        return Set.copyOf(dominated);
    }

    private Set<String> dominatedRawRecipes(CraftResource target,List<String> activeOptions) {
        if(!rawDominancePruning || !combinedOptimizations || options.manual() || options.fixed()
                || options.partial() || options.ignoreComponents() || activeOptions.size()<2
                || !ingredientOverrides.isEmpty() || !occurrenceIngredientOverrides.isEmpty()) return Set.of();
        // Replay choices may bind descendants to different programs. Keep graph
        // certificates separate from raw proofs and never use them across that guard.
        boolean graphProof=graphDominancePruning && recipeOverrides.isEmpty()
                && occurrenceRecipeOverrides.isEmpty() && prunedResources.isEmpty();
        var cache=graphProof?graphDominance:rawDominance;
        var certificates=cache.get(target);
        if(certificates==null) {
            if(cache.size()>=128)return Set.of();
            java.util.function.BooleanSupplier expired=()->{
                        dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
                        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                        return System.nanoTime()>=deadlineNanos;
                    };
            var candidates=recipesByOutput.getOrDefault(target,List.of());
            certificates=graphProof?dev.recursivecraft.planner.RawRecipeDominance.analyzeGraph(
                    candidates,recipesByOutput,expired):dev.recursivecraft.planner.RawRecipeDominance.analyze(
                    candidates,recipesByOutput::containsKey,expired);
            // An incomplete certificate search is not a proof and is not cached.
            if(System.nanoTime()>=deadlineNanos)return Set.of();
            cache.put(target,certificates);
        }
        var available=Set.copyOf(activeOptions);
        var dominated=new HashSet<String>();
        certificates.forEach((id,replacements)->{
            if(available.contains(id) && replacements.stream().anyMatch(available::contains))dominated.add(id);
        });
        return Set.copyOf(dominated);
    }

    /**
     * Prune repeated computations, never catalog entries or executable recipe identities.
     * Only exact deterministic consumption of uncraftable singleton raw inputs is covered.
     * Such inputs have no descendant program whose meaning could change with the recipe ID.
     * Tags, reuse, byproducts, component fallback and recursive inputs retain the old search.
     * All recipe IDs remain available for explicit selection and fixed-chain validation.
     */
    private Set<String> redundantLeafReplayOptions(Node node) {
        if(!equivalentLeafPruning || options.ignoreComponents() || node.recipeOptions().size()<2)
            return Set.of();
        // Inventory-independent classes are calculated once, including the negative result.
        // Distinct-heavy catalogs must not be rehashed on every full-order replay.
        var classes=equivalentLeafClasses.computeIfAbsent(node.item(),this::classifyEquivalentLeafRecipes);
        if(classes.isEmpty())return Set.of();
        var seen=new HashSet<String>();
        var selected=classes.get(node.recipeId());
        if(selected!=null)seen.add(selected);
        var redundant=new HashSet<String>();
        // Replays use LIFO order: retain the same last candidate in each unvisited class.
        for(int i=node.recipeOptions().size()-1;i>=0;i--) {
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(System.nanoTime()>=deadlineNanos){choiceSearchTruncated=true;break;}
            String id=node.recipeOptions().get(i);
            if(id.equals(node.recipeId()))continue;
            var key=classes.get(id);
            if(key!=null && !seen.add(key))redundant.add(id);
        }
        return redundant;
    }

    private Map<String,String> classifyEquivalentLeafRecipes(CraftResource output) {
        var grouped=new HashMap<LeafRecipeKey,List<String>>();
        for(var recipe:recipesByOutput.getOrDefault(output,List.of())) {
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(System.nanoTime()>=deadlineNanos){choiceSearchTruncated=true;return Map.of();}
            var key=leafRecipeKey(recipe);
            if(key!=null)grouped.computeIfAbsent(key,ignored->new ArrayList<>()).add(recipe.id());
        }
        if(combinedOptimizations && grouped.size()<recipesByOutput.getOrDefault(output,List.of()).size()) {
            for(var ids:grouped.values())if(ids.size()>1) {
                var forms=new HashSet<List<RecipeSpec.IngredientSpec<CraftResource>>>();
                for(var r:recipesByOutput.get(output))if(ids.contains(r.id()))forms.add(r.ingredients());
                equivalentBranches+=Math.max(0,forms.size()-1);
            }
        }
        var classes=new HashMap<String,String>();
        for(var ids:grouped.values())if(ids.size()>1)
            for(var id:ids)classes.put(id,ids.getFirst());
        return Map.copyOf(classes);
    }

    private LeafRecipeKey leafRecipeKey(RecipeSpec<CraftResource> recipe) {
        if(recipe==null || recipe.ingredients().isEmpty() || !recipe.byproducts().isEmpty())return null;
        for(var input:recipe.ingredients()) {
            if(input.alternatives().size()!=1 || input.usesPerUnit()!=1 || !input.alternativeUses().isEmpty()
                    || !recipesByOutput.getOrDefault(input.alternatives().getFirst(),List.of()).isEmpty())return null;
        }
        if(combinedOptimizations && !hasOccurrencePins() && !options.fixed() && !options.manual()
                && recipe.ingredients().size()>1 && !options.cyclicResources().contains(recipe.output())) {
            // Repeated, consumed raw slots have exactly the same debit as one
            // aggregated slot; preserve first occurrence order for diagnostics.
            var bill=new LinkedHashMap<CraftResource,Long>();
            for(var slot:recipe.ingredients()) {
                var raw=slot.alternatives().getFirst();
                if(BeeResources.predicate(raw) || recipeOverrides.containsKey(raw))return null;
                long old=bill.getOrDefault(raw,0L);
                if(slot.amount()>Long.MAX_VALUE-old)return null;
                bill.put(raw,old+slot.amount());
            }
            if(bill.size()<recipe.ingredients().size()) {
                var canonical=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
                bill.forEach((raw,n)->canonical.add(new RecipeSpec.IngredientSpec<>(List.of(raw),n)));
                return new LeafRecipeKey(recipe.output(),recipe.outputCount(),List.copyOf(canonical));
            }
        }
        return new LeafRecipeKey(recipe.output(),recipe.outputCount(),recipe.ingredients());
    }
    private State finalState;
    private State initialAllocation;
    private boolean detectingSeedFloor;
    private long stableSeeds,equivalentBranches,conflictPromotions;
    public long s15(){return stableSeeds;}
    public long s16(){return equivalentBranches;}
    public long s17(){return conflictPromotions;}

    // S15. A repeat of the shortage alone is NOT a fixed point. The previous
    // retry must already have solved this target from this exact stock and
    // from the same live allocations (all fields read by inheritAllocations).
    private static boolean unchangedBootstrap(Map<CraftResource,Long> oldStock,
            Map<CraftResource,Long> next,State allocation,State grown) {
        return allocation!=null && oldStock.equals(next)
                && allocation.seedReserves.equals(grown.seedReserves)
                && allocation.seedComponents.equals(grown.seedComponents)
                && allocation.finiteUses.snapshot().equals(grown.finiteUses.snapshot());
    }

    // S16. Before the first accepted bootstrap, two automatic occurrence
    // branches use one stock snapshot, catalog, pruning and global choices.
    // The bootstrap itself has NO occurrence overrides. Resolve the requested
    // floor from each branch's own steps BEFORE testing equivalence.
    private record SeedProblem(CraftResource seed,long amount,int visits,int patterns,
            int remaining,boolean template) {}
    private Result planSelected(CraftResource target, long amount) {
        if(options.fixed() && occurrenceRecipeOverrides.keySet().stream().anyMatch(k->k.startsWith(BOOTSTRAP_PREFIX))) {
            var replay=replayBootstrapChoices(target,amount);
            if(replay!=null)return replay;
            // Do not silently discard a failed prefix and validate a different program,
            // or restart a second full search after its server time budget was spent.
            return new Result(false,false,Map.of(),List.of(),new Node(target,amount,
                    initialStock.getOrDefault(target,0L),0,0,0,0,"","",List.of(),List.of(),List.of(),false,false,true));
        }
        Result first=planOnce(target,amount);
        if(options.partial() || !first.complete() || first.missing().isEmpty())return first;
        if(structuralMiss && cycleSearchTruncated)return first;
        if(!structuralMiss && automaticSnapshot())forwardBasis=first;
        if(forwardRecovery && cycleSearchTruncated && automaticSnapshot()) {
            checkpointResult=first;
            Result candidate=forwardProposal(target,amount,first);
            if(candidate!=null) {forwardAccepted=true;stopReason="";return candidate;}
        }
        if(integerFlow && !structuralMiss && automaticSnapshot()) {
            checkpointResult=first;
            Result candidate=flowProposal(target,amount,first);
            if(candidate!=null){flowAccepted=true;stopReason="";return candidate;}
        }
        // Try the existing successful-only recovery before spending visits on
        // bootstrap and occurrence replays. The isolated probe must pass fixed
        // execution validation; a failed probe changes neither diagnostics nor
        // search choices. Keep requests with a discovered seed floor on the old
        // path, and never recursively launch this probe from a replay/proposal.
        if(earlyStockRooted && !candidateReplay && !acyclicProposal
                && !options.fixed() && !options.manual() && first.seedReserves().isEmpty()) {
            // A shared work-session can expire in the isolated probe. Preserve
            // the already-completed diagnostic tree before doing optional work.
            checkpointResult=first;
            Result recovered=stockRootedProposal(target,amount,first,false);
            if(recovered!=null){earlyStockRootedAccepted=true;stockRootedAccepted=true;return recovered;}
        }
        List<RecipeSpec<CraftResource>> catalog=null;
        if(!bootstrapModelReuse)catalog=bootstrapCatalog();
        // No mutation is made to working: a successful bootstrap replaces it with
        // a fresh next map. Reuse the immutable snapshot instead of copying the
        // entire network inventory for every failed candidate replay.
        Map<CraftResource,Long> working=indexedCycleOrdering?initialStock:new HashMap<>(initialStock);
        State workingAllocation=initialAllocation;
        List<SelectedStep> prefix=new ArrayList<>();
        List<Node> bootstrapTrees=new ArrayList<>();
        Result current=first;
        long end=options.maxNanos()>0?deadlineNanos:Long.MAX_VALUE;
        int visitsLeft=Math.max(0,options.maxVisits()-visits);
        Set<CraftResource> unavailable=new HashSet<>();
        for(int retry=0;retry<8 && visitsLeft>0 && System.nanoTime()<end;retry++) {
            CraftResource seed=current.missing().keySet().stream().filter(k->options.cyclicResources().contains(k)
                    &&!prunedResources.contains(k)&&!CYCLE_SEED_RECIPE.equals(recipeOverrides.get(k))
                    &&(!options.manual()||recipeOverrides.containsKey(k))&&!unavailable.contains(k)&&!k.equals(target)).sorted(Comparator.comparing(CraftResource::wire)).findFirst().orElse(null);
            if(seed==null)break;
            // Complete optimistic support can disprove even a one-unit seed
            // bootstrap. Use it only while the initial stock/allocation is still
            // current. Preserve the first tree, missing/seed diagnostics and the
            // original eight-attempt limit; reachable is NOT a quantity proof.
            if(bootstrapReachability && prefix.isEmpty() && workingAllocation==null && stockUnreachable(seed)) {
                bootstrapUnreachableSkipped[0]++;
                unavailable.add(seed);continue;
            }
            if(catalog==null)catalog=bootstrapCatalog();
            long need=current.missing().get(seed);
            var bootstrapOptions=new Options(options.maxDepth(),Math.min(visitsLeft,32768),Math.min(250_000_000L,Math.max(1,end-System.nanoTime())),false,options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withManual(options.manual()).withIgnoreComponents(options.ignoreComponents()).withSeedReservation(options.reserveSeeds());
            // Quantity, stock competition, seed floors and firing order are solved
            // afresh. Only immutable graph facts and guarded structural proofs are
            // reused, before any successful prefix has changed the allocation.
            boolean reusable=bootstrapModelReuse && !options.fixed() && !options.manual()
                    && !options.ignoreComponents() && initialAllocation==null
                    && workingAllocation==null && prefix.isEmpty();
            RecipeTreePlanner bootstrap;
            if(reusable && bootstrapModels.template!=null) {
                bootstrap=new RecipeTreePlanner(bootstrapModels.template,new Choices(Map.of(),Map.of()),bootstrapOptions,false);
                long override=Long.getLong("recursivecraft.planner.budgetMs",-1L);
                bootstrap.deadlineNanos=System.nanoTime()+(override>0?override*1_000_000L:bootstrapOptions.maxNanos());
                bootstrap.lastProgressNanos=System.nanoTime();
                bootstrap.candidateReplay=false;
                bootstrapModels.reused++;
            } else {
                bootstrap=new RecipeTreePlanner(catalog,working,recipeOverrides,ingredientOverrides,Set.copyOf(prunedResources),bootstrapOptions).withCycleStructureReuse(cycleStructureReuse);
                // A partial constructor is not a compiled model. Do not propagate
                // a deadline-limited graph/rank/support analysis into later retries.
                if(reusable && !bootstrap.budgetExhausted && bootstrap.reachabilityComplete)
                    bootstrapModels.template=bootstrap;
            }
            bootstrap.replayBudget=replayBudget;
            bootstrap.initialAllocation=workingAllocation;
            need=bootstrap.globalBootstrapNeed(seed,current.steps(),need);
            SeedProblem problem=null;
            if(reusable && candidateReplay && slices!=null && failureMemory
                    && bootstrap.reachabilityComplete && !bootstrap.cycleSearchTruncated
                    && !bootstrap.searchExhausted()) {
                problem=new SeedProblem(seed,need,bootstrap.visits,bootstrap.totalCyclePatternVisits,
                        bootstrap.cyclePatternRemaining,bootstrap==bootstrapModels.template);
                Integer cost=slices.failedSeeds.get(problem);
                if(cost!=null && bootstrap.visits+cost+128<bootstrapOptions.maxVisits()
                        && bootstrap.payWork(cost)) {
                    visitsLeft-=bootstrap.visits;
                    visits+=bootstrap.visits;
                    equivalentBranches++;
                    unavailable.add(seed);
                    continue;
                }
            }
            Result grown=bootstrap.planOnce(seed,need);
            if(problem!=null && grown.complete() && grown.successful() && !grown.missing().isEmpty()
                    && !bootstrap.cycleSearchTruncated && !bootstrap.searchExhausted()
                    && bootstrap.visits+128<bootstrapOptions.maxVisits() && bootstrap.visits>problem.visits()
                    && slices.failedSeeds.size()<128)
                slices.failedSeeds.putIfAbsent(problem,bootstrap.visits-problem.visits());
            visitsLeft=Math.max(0,visitsLeft-bootstrap.visits);visits+=bootstrap.visits;
            if(!grown.successful()||!grown.complete()||!grown.missing().isEmpty()||grown.steps().isEmpty()) {
                unavailable.add(seed);continue;
            }
            if(visitsLeft==0||System.nanoTime()>=end)break;
            var next=new HashMap<CraftResource,Long>();
            var keys=new HashSet<>(working.keySet());keys.addAll(bootstrap.finalState.stockChanges.keySet());
            for(var key:keys)next.put(key,bootstrap.finalState.exactStock(key));
            next.merge(seed,need,RecipeTreePlanner::safeAdd); // bootstrap output is retained for the real order
            // The next deterministic seed selection would repeat this exact
            // round. Do not discard progress on another deficit, and never
            // shorten a visible improved prefix or a manually selected route.
            if(combinedOptimizations && !options.manual() && !options.fixed()
                    && !options.ignoreComponents() && !prefix.isEmpty()
                    && !bootstrap.budgetExhausted && !bootstrap.cycleSearchTruncated
                    && current.missing().equals(first.missing())
                    && unchangedBootstrap(working,next,workingAllocation,bootstrap.finalState)) {
                stableSeeds++;
                break;
            }
            var replay=new RecipeTreePlanner(catalog,next,recipeOverrides,ingredientOverrides,occurrenceRecipeOverrides,
                    occurrenceIngredientOverrides,prunedResources,new Options(options.maxDepth(),visitsLeft,
                    end==Long.MAX_VALUE?0L:Math.max(1,end-System.nanoTime()),options.fixed(),options.cyclicResources(),
                    false,options.visibleDepth(),options.expandedResources()).withManual(options.manual()).withIgnoreComponents(options.ignoreComponents()).withSeedReservation(options.reserveSeeds())).withCycleStructureReuse(cycleStructureReuse);
            replay.replayBudget=replayBudget;
            replay.initialAllocation=bootstrap.finalState;
            if(candidateReplay && slices!=null && !replay.budgetExhausted && replay.reachabilityComplete
                    && replay.occurrenceRecipeOverrides.equals(occurrenceRecipeOverrides)
                    && replay.occurrenceIngredientOverrides.equals(occurrenceIngredientOverrides)) {
                replay.pinDepth=pinDepth;
                replay.ingredientBits=ingredientBits;
                replay.recipeBits=recipeBits;
                var previous=slices.restarts.get(next);
                if(previous==null && slices.restarts.size()<12)
                    previous=slices.restarts.computeIfAbsent(Map.copyOf(next),ignored->new ReplaySlices());
                if(previous!=null) {
                    replay.slices=previous;
                    replay.restarted=true;
                }
            }
            Result candidate=replay.planOnce(target,amount);
            incrementalHits+=replay.incrementalHits;
            negativeHits+=replay.negativeHits;
            componentLeaves+=replay.componentLeaves;
            savedWork+=replay.savedWork;
            visitsLeft=Math.max(0,visitsLeft-replay.visits);visits+=replay.visits;
            if(!candidate.successful()||!candidate.complete())break;
            working=next;workingAllocation=bootstrap.finalState;prefix.addAll(grown.steps());current=candidate;
            bootstrapTrees.add(grown.root().withIngredient("bootstrap:"+seed.wire(),List.of(seed)));
            if(current.missing().isEmpty()) {
                prefix.addAll(current.steps());
                var children=new ArrayList<>(bootstrapTrees);
                children.addAll(current.root().children());
                return new Result(true,true,Map.of(),List.copyOf(prefix),displayInitialStock(current.root(),children),"",current.seedReserves());
            }
        }
        // A bootstrap can resolve the cyclic shortage while an unrelated raw
        // material is still unavailable. Keep that executable prefix and the
        // improved tree; returning the pre-bootstrap tree would resurrect the
        // already resolved seed shortage in manual and automatic planning.
        if (!prefix.isEmpty() && dev.recursivecraft.planner.PlanQuality.compareMissing(
                current.missing(), first.missing()) < 0) {
            prefix.addAll(current.steps());
            var children=new ArrayList<>(bootstrapTrees);
            children.addAll(current.root().children());
            return new Result(true,true,current.missing(),List.copyOf(prefix),
                    displayInitialStock(current.root(),children),"",current.seedReserves());
        }
        return first;
    }

    private List<RecipeSpec<CraftResource>> bootstrapCatalog() {
        boolean reusable=bootstrapModelReuse && !options.fixed();
        if(reusable && candidateReplay && slices!=null && slices.catalog!=null)return slices.catalog;
        if(reusable && bootstrapModels.catalog!=null)return bootstrapModels.catalog;
        // Flattening the output map permutes the same catalog, defeating the
        // compiled-graph/rank cache and spending a 250 ms bootstrap budget on
        // preprocessing. With no global pin or relaxed matching, it is exactly
        // the original graph: retain its canonical identity and full recipe set.
        if(reusable && recipeOverrides.isEmpty() && !options.ignoreComponents())
            return bootstrapModels.catalog=graph.recipes();
        var selected=new HashSet<>(recipeOverrides.values());
        selected.addAll(occurrenceRecipeOverrides.values());
        var catalog=recipesByOutput.values().stream().flatMap(List::stream)
                .filter(recipe->!recipeOverrides.containsKey(recipe.output()) || recipe.id().equals(recipeOverrides.get(recipe.output()).toString()))
                .filter(recipe->!options.fixed()||selected.contains(ResourceLocation.parse(recipe.id()))).toList();
        if(reusable && candidateReplay && slices!=null)slices.catalog=catalog;
        if(reusable)bootstrapModels.catalog=catalog;
        return catalog;
    }

    /** The client transmits an ordered prefix through the existing choice channel.
     * Recompute every input/output on the server before validating the consumer tree. */
    private Result replayBootstrapChoices(CraftResource target,long amount) {
        long end=deadlineNanos;
        var markers=occurrenceRecipeOverrides.entrySet().stream().filter(e->e.getKey().startsWith(BOOTSTRAP_PREFIX)).toList();
        if(markers.size()>8)return null;
        record Prefix(int index,CraftResource seed,long amount) {}
        List<Prefix> requests=new ArrayList<>();
        try {
            for(var entry:markers) {
                String key=entry.getKey().substring(BOOTSTRAP_PREFIX.length());int separator=key.indexOf('|');
                if(separator<1||!entry.getValue().getNamespace().equals("recursivecraft")||!entry.getValue().getPath().startsWith("bootstrap/"))return null;
                int index=Integer.parseInt(key.substring(0,separator));
                CraftResource seed=CraftResource.parse(key.substring(separator+1));
                long needed=Long.parseLong(entry.getValue().getPath().substring("bootstrap/".length()));
                if(seed==null||needed<=0||!options.cyclicResources().contains(seed)||prunedResources.contains(seed)
                        ||options.manual()&&!recipeOverrides.containsKey(seed)||CYCLE_SEED_RECIPE.equals(recipeOverrides.get(seed)))return null;
                requests.add(new Prefix(index,seed,needed));
            }
        }catch(IllegalArgumentException invalid){return null;}
        requests.sort(Comparator.comparingInt(Prefix::index));
        var selected=new HashSet<>(recipeOverrides.values());selected.addAll(occurrenceRecipeOverrides.values());
        var catalog=recipesByOutput.values().stream().flatMap(List::stream)
                .filter(r->selected.contains(ResourceLocation.parse(r.id()))).toList();
        var working=new HashMap<>(initialStock);List<SelectedStep> steps=new ArrayList<>();List<Node> trees=new ArrayList<>();
        State workingAllocation=initialAllocation;
        int remaining=options.maxVisits();
        for(int i=0;i<requests.size();i++) {
            var request=requests.get(i);
            if(request.index()!=i||remaining<=0||System.nanoTime()>=end)return null;
            var bootstrap=new RecipeTreePlanner(catalog,working,recipeOverrides,ingredientOverrides,prunedResources,
                    new Options(options.maxDepth(),remaining,end==Long.MAX_VALUE?0:Math.max(1,end-System.nanoTime()),false,options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withManual(options.manual()).withIgnoreComponents(options.ignoreComponents()).withSeedReservation(options.reserveSeeds())).withCycleStructureReuse(cycleStructureReuse);
            bootstrap.replayBudget=replayBudget;
            bootstrap.initialAllocation=workingAllocation;
            var grown=bootstrap.planOnce(request.seed(),request.amount());remaining-=bootstrap.visits;
            if(!grown.successful()||!grown.complete()||!grown.missing().isEmpty())return null;
            var keys=new HashSet<>(working.keySet());keys.addAll(bootstrap.finalState.stockChanges.keySet());
            var next=new HashMap<CraftResource,Long>();for(var key:keys)next.put(key,bootstrap.finalState.exactStock(key));
            next.merge(request.seed(),request.amount(),RecipeTreePlanner::safeAdd);working=next;workingAllocation=bootstrap.finalState;
            steps.addAll(grown.steps());trees.add(grown.root().withIngredient("bootstrap:"+request.seed().wire(),List.of(request.seed())));
        }
        if(remaining<=0||System.nanoTime()>=end)return null;
        var replay=new RecipeTreePlanner(catalog,working,recipeOverrides,ingredientOverrides,occurrenceRecipeOverrides,
                occurrenceIngredientOverrides,prunedResources,new Options(options.maxDepth(),remaining,
                end==Long.MAX_VALUE?0:Math.max(1,end-System.nanoTime()),true,options.cyclicResources(),false,Integer.MAX_VALUE,Set.of()).withManual(options.manual()).withIgnoreComponents(options.ignoreComponents()).withSeedReservation(options.reserveSeeds())).withCycleStructureReuse(cycleStructureReuse);
        replay.replayBudget=replayBudget;
        replay.initialAllocation=workingAllocation;
        var result=replay.planOnce(target,amount);
        if(!result.successful()||!result.complete())return null;
        steps.addAll(result.steps());trees.addAll(result.root().children());
        return new Result(result.successful(),result.complete(),result.missing(),List.copyOf(steps),displayInitialStock(result.root(),trees),"",result.seedReserves());
    }

    /** Size working stock against every external consumer of this productive component,
     * not against the final leaf deficit (which earlier consumers would spend again). */
    private long globalBootstrapNeed(CraftResource seed,List<SelectedStep> steps,long minimum) {
        var preferred=recipeOverrides.get(seed);
        // No selected producer means the old path returns minimum immediately.
        // Avoid walking a 94k catalog just to discover that fact on every replay.
        if(tailReuse && preferred==null && steps.stream().noneMatch(step->step.output().equals(seed)))return minimum;
        Map<String,RecipeSpec<CraftResource>> specs=tailReuse?bootstrapSpecs:null;
        // Exact immutable views share only their ID lookup, including across new
        // bootstrap-stock planners. Component-relaxed views retain their private
        // traversal and cannot contaminate the compiled graph's exact index.
        if(specs==null && tailReuse && bootstrapIndexReuse && recipesByOutput==graph.byOutput())
            bootstrapSpecs=specs=graph.bootstrapIndex().get(recipesByOutput);
        if(specs==null) {
            specs=new HashMap<>();
            for(var list:recipesByOutput.values())for(var recipe:list)specs.put(recipe.id(),recipe);
            if(tailReuse)bootstrapSpecs=specs=Map.copyOf(specs);
        }
        RecipeSpec<CraftResource> selected=null;
        if(preferred!=null)selected=specs.get(preferred.toString());
        if(selected==null)for(var step:steps)if(step.output().equals(seed)) {selected=specs.get(step.recipeId());break;}
        if(selected==null)return minimum;
        CyclePattern pattern=cyclePattern(seed,seed,selected,List.of(),"",cycleDependents(seed),new HashSet<>(),0,
                null);
        if(pattern==null||!pattern.cyclic)return minimum;
        List<CyclePattern> nodes=new ArrayList<>();flattenCycle(pattern,nodes);
        Map<CraftResource,CyclePattern> internal=new HashMap<>();
        for(var node:nodes)if(node.recipe!=null||node.seed)internal.putIfAbsent(node.item,node);
        Map<CraftResource,Long> demand=new LinkedHashMap<>();
        for(var step:steps) {
            if(internal.containsKey(step.output()))continue;
            var recipe=specs.get(step.recipeId());if(recipe==null)return minimum;
            for(int i=0;i<recipe.ingredients().size();i++) {
                if(i>=step.selectedIngredients().size())return minimum;
                var key=step.selectedIngredients().get(i);
                if(internal.containsKey(key))demand.merge(key,safeMultiply(recipe.ingredients().get(i).amount(),step.operations()),RecipeTreePlanner::safeAdd);
            }
        }
        // Convert outside demand to the chosen seed using the selected internal routes.
        // Keep a complete startup batch until all outside consumers can be supplied.
        CycleRun startup=new CycleRun(Map.of(),false);cycleProduce(pattern,1,startup);
        long required=startup.seedMissing;
        for(var entry:demand.entrySet()) {
            if(entry.getKey().equals(seed))required=safeAdd(required,entry.getValue());
            else {CycleRun conversion=new CycleRun(Map.of(),false);cycleConsume(internal.get(entry.getKey()),entry.getValue(),conversion);
                required=safeAdd(required,conversion.seedMissing);}
        }
        return Math.max(minimum,Math.max(0,required-initialStock.getOrDefault(seed,0L)));
    }

    // Bootstrap stock exists only after the prefix executes; the tree must still show live ME stock.
    private Node displayInitialStock(Node node, List<Node> children) {
        return new Node(node.item(),node.required(),initialStock.getOrDefault(node.item(),0L),
                node.stockUsed(),node.missing(),node.operations(),node.outputPerCraft(),node.recipeId(),
                node.ingredientKey(),node.alternatives(),node.recipeOptions(),children.stream()
                .map(child->displayInitialStock(child,child.children())).toList(),node.cycle(),node.pruned(),node.deferred());
    }

    private Result planOnce(CraftResource target, long amount) {

        State state = new State(initialStock, options.ignoreComponents());
        if(initialAllocation!=null)state.inheritAllocations(initialAllocation);
        Attempt attempt = resolve(target, amount, state, new ArrayList<>(), "");
        if (!attempt.successful()) {
            return new Result(false, false, Map.of(), List.of(), attempt.node());
        }
        finalState=attempt.state();
        boolean seedsIntact=finalState.seedReserves.entrySet().stream().allMatch(e->finalState.physicalStock(e.getKey())>=e.getValue());
        if(!seedsIntact && finalState.missing.isEmpty())stopReason="seed_reservation_incomplete";
        return new Result(true, !budgetExhausted && !containsDeferred(attempt.node())
                && (seedsIntact || !finalState.missing.isEmpty()), Map.copyOf(attempt.state().missing),
                List.copyOf(attempt.state().steps), attempt.node(),"",Map.copyOf(finalState.seedReserves));
    }

    private record SubtreeKey(CraftResource target,long requested,List<PathFrame> path,String incoming,
            Map<CraftResource,Long> stockChanges,Map<CraftResource,Long> missing,
            List<SelectedStep> steps,int cycleBoundaries,
            FiniteUsePool.Snapshot remainingUses,
            Map<CraftResource,Long> seedReserves, Set<CraftResource> seedComponents) {}

    private boolean closedPreferredSubtree(CraftResource resource, Set<CraftResource> path) {
        Boolean cached=closedPreferredSubtrees.get(resource);
        if(cached!=null)return cached;
        if(prunedResources.contains(resource)||recipesByOutput.getOrDefault(resource,List.of()).isEmpty())return true;
        var preferred=recipeOverrides.get(resource);
        if(preferred==null)return false;
        var selected=recipesByOutput.getOrDefault(resource,List.of()).stream()
                .filter(recipe->recipe.id().equals(preferred.toString())).findFirst().orElse(null);
        if(selected==null)return false;
        if(!path.add(resource))return true;
        boolean closed=true;
        for(var input:selected.ingredients()) {
            CraftResource child;
            if(input.alternatives().size()==1)child=input.alternatives().getFirst();
            else child=ingredientOverrides.get(ingredientKey(input.alternatives()));
            if(child==null||!input.alternatives().contains(child)
                    ||!closedPreferredSubtree(child,path)){closed=false;break;}
        }
        path.remove(resource);
        closedPreferredSubtrees.put(resource,closed);
        return closed;
    }

    private static <K,V> Map<K,V> boundedMap(int limit) {
        return new LinkedHashMap<>(limit,0.75F,true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K,V> eldest){return size()>limit;}
        };
    }
    private record ReplayProfile(List<CraftResource> resources, Map<String,String> recipeGuards,
            Map<String,CraftResource> ingredientGuards, int depth) {}
    private static final ReplayProfile NO_REPLAY_PROFILE=new ReplayProfile(List.of(),Map.of(),Map.of(),0);
    private record ReplayKey(Object occurrence,long requested,List<Long> stock) {}
    private record DeterministicState(CraftResource resource,String incoming,boolean freshGoal) {}
    private record ReplayDelta(Node node,Map<CraftResource,Long> stock,
            Map<CraftResource,Long> missing,List<SelectedStep> steps,String occurrence) {}

    /** Request-local replay reuse, limited to deterministic, acyclic exact-input branches.
     * The third-round failure memory and fourth-round successful-subtree cache share the
     * same dependency/choice guards. Changed dependencies resolve normally, while unchanged
     * siblings apply their local state deltas without replacing prior planning history.
     */
    private Attempt resolve(CraftResource target,long requested,State state,
            List<PathFrame> path,String incomingIngredientKey) {
        // The first pass and small/non-replayed orders incur no profile/hash work.
        if((!failureMemory && !localReplayReuse) || !candidateReplay
                || (combinedOptimizations?path.isEmpty() || recordingReplayDelta>0:path.size()!=1) || options.ignoreComponents()
                || options.manual() || options.fixed() || options.partial())
            return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
        if(!combinedOptimizations && Boolean.FALSE.equals(replayEligibility.get(target))
                || recipesByOutput.getOrDefault(target,List.of()).isEmpty()
                || !JeiSelectionPlanning.isTarget(path.getFirst().resource()) && state.stock(target)>=requested)
            return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
        // S11: collectReplayProfile rejects these roots before consulting
        // occurrence decisions. Do not materialize a key just to reject it.
        if(combinedOptimizations && (options.cyclicResources().contains(target)
                || prunedResources.contains(target) || path.size()>=options.maxDepth()
                || recipesByOutput.get(target).size()!=1)) {
            sharedSelections++;
            return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
        }
        String occurrence=recipeOccurrenceKey(pathKeys(path),target,incomingIngredientKey);
        if(combinedOptimizations && rejectedReplayOccurrences.containsKey(occurrence))
            return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
        ReplayProfile profile=replayProfiles.get(occurrence);
        if(profile==null) {
            // Admit a bounded set instead of rebuilding/evicting all profiles on
            // every replay of a root with more than 64 independent branches.
            if(replayProfiles.size()>=64)
                return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
            profile=replayProfile(target,path,incomingIngredientKey);
            if(combinedOptimizations && profile.resources().isEmpty())rejectedReplayOccurrences.put(occurrence,true);
            else replayProfiles.put(occurrence,profile);
            if(!combinedOptimizations && profile.resources().isEmpty())replayEligibility.put(target,false);
        }
        // The profile already proves every dependency acyclic, exact and non-reusable.
        // A disconnected cycle must not disable reuse of this ordinary branch. Still
        // exclude any dynamically reserved dependency; deltas never replay seed state.
        if(profile.resources().isEmpty()
                || options.reserveSeeds() && profile.resources().stream().anyMatch(r ->
                    state.seedReserves.getOrDefault(r,0L)>0 || state.seedComponents.contains(r))
                || path.size()+profile.depth()>=options.maxDepth()
                || profile.resources().stream().anyMatch(r->path.stream().anyMatch(p->p.resource().equals(r)))
                || profile.recipeGuards().entrySet().stream().anyMatch(e->
                    occurrenceRecipeOverrides.containsKey(e.getKey())
                    && !occurrenceRecipeOverrides.get(e.getKey()).toString().equals(e.getValue()))
                || profile.ingredientGuards().entrySet().stream().anyMatch(e->
                    occurrenceIngredientOverrides.containsKey(e.getKey())
                    && !occurrenceIngredientOverrides.get(e.getKey()).equals(e.getValue())))
            return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
        if(searchExhausted())return resolvePreferredCached(target,requested,state,path,incomingIngredientKey);
        // A deterministic complete tree contains resource/group keys, never ancestry
        // keys. Recheck the current occurrence guards before sharing its delta.
        // Direct JEI goals require fresh production; deeper consumers may use stock.
        Object stateKey=combinedOptimizations?new DeterministicState(target,incomingIngredientKey,
                path.size()==1 && JeiSelectionPlanning.isTarget(path.getFirst().resource())):occurrence;
        branchBarrier++;
        var key=new ReplayKey(stateKey,requested,profile.resources().stream().map(state::stock).toList());
        var cached=localReplayReuse?localReplayResults.get(key):null;
        boolean localHit=cached!=null;
        if(cached==null && failureMemory)cached=failureResults.get(key);
        if(cached!=null) {
            cached.stock().forEach((resource,delta)-> {
                if(delta>0)state.addStock(resource,delta);else state.removeStock(resource,-delta);
            });
            cached.missing().forEach(state::addMissing);
            state.steps.addAll(cached.steps());
            if(localHit)localReplayReuseHits[0]++;else failureMemoryHits[0]++;
            if(combinedOptimizations && path.size()>1)deepReplayHits[0]++;
            if(combinedOptimizations && !occurrence.equals(cached.occurrence()))mergedStateHits[0]++;
            return Attempt.succeeded(state,cached.node());
        }
        var stockBefore=new HashMap<CraftResource,Long>();
        var missingBefore=new HashMap<CraftResource,Long>();
        for(var resource:profile.resources()) {
            stockBefore.put(resource,state.stockChanges.getOrDefault(resource,0L));
            missingBefore.put(resource,state.missing.getOrDefault(resource,0L));
        }
        StepHistory before=new StepHistory(state.steps);
        int cycles=state.cycleBoundaries;
        Attempt result;
        // One eligible ancestor already records all descendants. Nested recording
        // repeats key/profile work and crowds out independent reusable branches.
        if(combinedOptimizations)recordingReplayDelta++;
        try {result=resolvePreferredCached(target,requested,state,path,incomingIngredientKey);}
        finally {if(combinedOptimizations)recordingReplayDelta--;}
        if(result.successful() && !budgetExhausted && !containsDeferred(result.node())
                && result.state().cycleBoundaries==cycles) {
            var stockDelta=new LinkedHashMap<CraftResource,Long>();
            var missingDelta=new LinkedHashMap<CraftResource,Long>();
            for(var resource:profile.resources()) {
                long delta=Math.subtractExact(result.state().stockChanges.getOrDefault(resource,0L),stockBefore.get(resource));
                if(delta!=0)stockDelta.put(resource,delta);
            }
            result.state().missing.forEach((resource,quantity)-> {
                if(missingBefore.containsKey(resource)) {
                    long delta=Math.subtractExact(quantity,missingBefore.get(resource));
                    if(delta>0)missingDelta.put(resource,delta);
                }
            });
            if(missingDelta.isEmpty() && localReplayReuse)
                localReplayResults.put(key,new ReplayDelta(result.node(),Map.copyOf(stockDelta),
                        Map.of(),result.state().steps.since(before),occurrence));
            else if(!missingDelta.isEmpty() && failureMemory)
                failureResults.put(key,new ReplayDelta(result.node(),Map.copyOf(stockDelta),
                        Map.copyOf(missingDelta),result.state().steps.since(before),occurrence));
            // Preserve the third-round fast fallback when successful reuse is disabled.
            else if(!combinedOptimizations && missingDelta.isEmpty())replayEligibility.put(target,false);
        }
        return result;
    }

    private ReplayProfile replayProfile(CraftResource target,List<PathFrame> path,String incoming) {
        var resources=new java.util.LinkedHashSet<CraftResource>();
        var recipes=new LinkedHashMap<String,String>();
        var ingredients=new LinkedHashMap<String,CraftResource>();
        int depth=collectReplayProfile(target,pathKeys(path),incoming,new HashSet<>(),resources,recipes,ingredients);
        return depth<0 || recipes.size()<4 ? NO_REPLAY_PROFILE
                : new ReplayProfile(List.copyOf(resources),Map.copyOf(recipes),Map.copyOf(ingredients),depth);
    }

    private int collectReplayProfile(CraftResource resource,List<String> ancestry,String incoming,
            Set<CraftResource> active,Set<CraftResource> resources,Map<String,String> recipes,
            Map<String,CraftResource> ingredients) {
        dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
        if(System.nanoTime()>=deadlineNanos || recipes.size()>=128 || resources.size()>=256
                || ingredients.size()>=256 || ancestry.size()>=options.maxDepth()
                || options.cyclicResources().contains(resource) || prunedResources.contains(resource))return -1;
        resources.add(resource);
        var candidates=recipesByOutput.getOrDefault(resource,List.of());
        if(candidates.isEmpty())return recipeOverrides.containsKey(resource)?-1:0;
        if(candidates.size()!=1 || !active.add(resource))return -1;
        var recipe=candidates.getFirst();
        var preferred=recipeOverrides.get(resource);
        if(preferred!=null && !preferred.toString().equals(recipe.id()) || !recipe.byproducts().isEmpty()
                || recipe.ingredients().stream().anyMatch(input->input.alternatives().size()!=1 || input.reusable()))return -1;
        recipes.put(recipeOccurrenceKey(ancestry,resource,incoming),recipe.id());
        var next=new ArrayList<>(ancestry);
        next.add(occurrenceFrame(resource,recipe.id()));
        int depth=1;
        for(var group:groupsFor(recipe)) {
            if(group.alternativeUses().values().stream().anyMatch(capacity->capacity!=1L))return -1;
            var child=group.alternatives().getFirst();
            ingredients.put(ingredientOccurrenceKey(next,group.key()),child);
            int nested=collectReplayProfile(child,next,group.key(),active,resources,recipes,ingredients);
            if(nested<0)return -1;
            depth=Math.max(depth,1+nested);
        }
        active.remove(resource);
        return depth;
    }

    private Attempt resolvePreferredCached(
            CraftResource target, long requested, State state,
            List<PathFrame> path, String incomingIngredientKey) {
        // Only a fully selected, shallow branch is reusable. Stock and prior
        // steps are part of the key: another sibling may have consumed its inputs.
        if(path.isEmpty()||path.size()>2||!recipeOverrides.containsKey(target)
                ||!closedPreferredSubtree(target,new HashSet<>()))
            return resolveUncached(target,requested,state,path,incomingIngredientKey);
        branchBarrier++;
        var key=new SubtreeKey(target,requested,List.copyOf(path),incomingIngredientKey,
                Map.copyOf(state.stockChanges),Map.copyOf(state.missing),List.copyOf(state.steps),state.cycleBoundaries,
                state.finiteUses.snapshot(), Map.copyOf(state.seedReserves), Set.copyOf(state.seedComponents));
        var cached=subtreeResults.get(key);
        if(cached!=null){subtreeHits[0]++;return Attempt.succeeded(cached.state().copy(),cached.node());}
        var resolved=resolveUncached(target,requested,state,path,incomingIngredientKey);
        if(resolved.successful()&&!containsDeferred(resolved.node()))
            subtreeResults.put(key,Attempt.succeeded(resolved.state().copy(),resolved.node()));
        return resolved;
    }

    private Attempt resolveUncached(
            CraftResource target, long requested, State state,
            List<PathFrame> path, String incomingIngredientKey) {
        if(!acyclicProposal)reserveProductiveSeed(target, state, path, incomingIngredientKey);
        // Stock is always the shortest valid end of a branch. Do this before the
        // search budget/depth checks so a large speculative recipe search can never
        // turn thousands of stored diamonds into a false cycle node.
        // The root means "craft this many new items", so existing copies of the
        // requested output must not complete the order. A repeated resource below
        // the root is different: stored copies are valid ingredients and can act as
        // the seed that breaks an otherwise recursive recipe (A -> ... -> A).
        // The virtual JEI selection root requests fresh production of each direct
        // goal. Its grandchildren remain ordinary materials and may use ME stock.
        boolean freshSelectionGoal = path.size() == 1
                && JeiSelectionPlanning.isTarget(path.getFirst().resource());
        long stockUsed = path.isEmpty() || freshSelectionGoal ? 0
                : Math.min(requested, path.stream().anyMatch(frame -> frame.resource().equals(target))
                        ? state.physicalStock(target) : state.stock(target));
        state.removeStock(target, stockUsed);
        long remaining = requested - stockUsed;
        List<RecipeSpec<CraftResource>> allRecipes = recipesByOutput.getOrDefault(target, List.of());
        List<String> recipeOptions = recipeOptionsByOutput.getOrDefault(target, List.of());
        long available = options.ignoreComponents() && ItemComponentMode.canIgnore(target)
                && target.variant().isEmpty()
                ? state.baseItemTotals.getOrDefault(target.id(), 0L)
                : BeeResources.amount(initialStock,target);
        ResourceLocation preferred = recipeChoice(target,path,incomingIngredientKey);
        if (remaining == 0) {
            return Attempt.succeeded(state, new Node(
                    target, requested, available, stockUsed, 0, 0, 0, "", "",
                    List.of(), recipeOptions, List.of(), false, prunedResources.contains(target), false));
        }

        if (prunedResources.contains(target)) {
            state.addMissing(target, remaining);
            return Attempt.succeeded(state, new Node(
                    target, requested, available, stockUsed, remaining, 0, 0, "", "",
                    List.of(), recipeOptions, List.of(), false, true, false));
        }

        // An interrupted catalog is not evidence that a saved recipe disappeared.
        if (searchExhausted()) return Attempt.failed(new Node(target, requested, available,
                stockUsed, 0, 0, 0, "", "", List.of(), recipeOptions, List.of(), false, false, true));
        if (allRecipes.isEmpty()) {
            if(recipeOverrides.containsKey(target)&&!CYCLE_SEED_RECIPE.equals(preferred)) {
                stopReason="selected_recipe_unavailable";
                return Attempt.failed(new Node(target,requested,available,stockUsed,remaining,0,0,"","",List.of(),recipeOptions,List.of(),false,false,true));
            }
            state.addMissing(target, remaining);
            return Attempt.succeeded(state, new Node(
                    target, requested, available, stockUsed, remaining, 0, 0, "", "",
                    List.of(), List.of(), List.of(), false, false, false));
        }

        // Fixed proposals may replay a user override or a cached conversion route.
        // Detect its repeated edge independently of SCC hints, and before partial
        // expansion can turn a known loop into an endlessly waiting frontier.
        boolean repeated = path.stream().anyMatch(frame -> frame.resource().equals(target)
                && (!options.fixed() || preferred != null && (frame.recipeId().equals(preferred.toString())
                        || sameRecipeFile(frame.recipeId(), preferred))));
        if (repeated || options.fixed() && CYCLE_SEED_RECIPE.equals(preferred)) {
            state.addMissing(target, remaining);
            state.cycleBoundaries++;
            return Attempt.succeeded(state, new Node(target, requested, available, stockUsed, remaining,
                    0, 0, "", "", List.of(), recipeOptions, List.of(), true, false, false));
        }

        if (options.manual() && !path.isEmpty() && !recipeOverrides.containsKey(target)) {
            stopReason = "manual_recipe_required";
            return Attempt.succeeded(state, new Node(target, requested, available, stockUsed,
                    0, 0, 0, "", "", List.of(), recipeOptions, List.of(), false, false, true));
        }
        if (!options.manual() && options.partial() && path.size() >= options.visibleDepth()
                && !options.expandedResources().contains(target)) {
            return Attempt.succeeded(state, new Node(
                    target, requested, available, stockUsed, 0, 0, 0, "", "",
                    List.of(), recipeOptions, List.of(), false, false, true));
        }

        // Never reset the shared budget for preferred recipes. A recursive default
        // (A -> B -> A) used to reset it on every level and could stall the server
        // thread for minutes while the terminal restored its last tree.
        if (searchExhausted() || path.size() >= options.maxDepth()) {
            if(path.size()>=options.maxDepth())stopReason="depth_limit";
            return Attempt.failed(new Node(
                    target, requested, available, stockUsed, remaining, 0, 0, "", "",
                    List.of(), recipeOptions, List.of(), false, false, true));
        }
        visit();

        List<RecipeSpec<CraftResource>> preferredCandidates = preferred == null ? List.of()
                : allRecipes.stream().filter(recipe -> recipe.id().equals(preferred.toString())).toList();
        if (preferred != null && preferredCandidates.isEmpty() && !recipeOverrides.containsKey(target)) {
            // Some JEI categories expose a synthetic recipe id based on the output item
            // (for example ironfurnaces:augment_factory), while the server datapack keeps
            // the recipe in a folder (ironfurnaces:augments/augment_factory). Prefer a
            // same-namespace, same-filename match and finally fall back to the server's
            // candidates. A client hint must never turn an otherwise valid recipe into a
            // fake cycle.
            preferredCandidates = allRecipes.stream()
                    .filter(recipe -> sameRecipeFile(recipe.id(), preferred))
                    .toList();
        }
        if(recipeOverrides.containsKey(target)&&preferredCandidates.isEmpty()&&!CYCLE_SEED_RECIPE.equals(preferred)) {
            stopReason="selected_recipe_unavailable";
            return Attempt.failed(new Node(target,requested,available,stockUsed,remaining,0,0,"","",List.of(),recipeOptions,List.of(),false,false,true));
        }
        if (options.fixed() && preferredCandidates.isEmpty()) {
            // The proposal stopped here at stock that has since been consumed.
            // No selected route is not evidence of a cycle. Defer this branch so
            // the coordinator can request a fresh search instead of inventing seeds.
            return Attempt.succeeded(state, new Node(
                    target, requested, available, stockUsed, 0, 0, 0, "", "",
                    List.of(), recipeOptions, List.of(), false, false, true));
        }
        List<RecipeSpec<CraftResource>> preferredOrder = preferredCandidates;
        List<RecipeSpec<CraftResource>> remainingCandidates = options.fixed() || !preferredOrder.isEmpty()
                ? List.of() : orderedRecipes(allRecipes, state, remaining);
        var dominated=dominatedRawRecipes(target,remainingCandidates.stream().map(RecipeSpec::id).toList());
        if(!dominated.isEmpty()) {
            rawDominancePruned[0]+=dominated.size();
            remainingCandidates=remainingCandidates.stream().filter(recipe->!dominated.contains(recipe.id())).toList();
        }
        // A fully stocked direct-raw first candidate cannot be removed by either
        // structural rule. Keep the complete candidate list and normal execution.
        if(!stockedFirstCandidate(remainingCandidates,remaining,state)) {
            var inlined=dominatedInlineRecipes(target,remainingCandidates.stream().map(RecipeSpec::id).toList(),state);
            if(!inlined.isEmpty()) {
                inlineDominancePruned[0]+=inlined.size();
                remainingCandidates=remainingCandidates.stream().filter(recipe->!inlined.contains(recipe.id())).toList();
            }
            var replaced=dominatedReplacementRecipes(target,remainingCandidates.stream().map(RecipeSpec::id).toList(),state);
            if(!replaced.isEmpty()) {
                replacementDominancePruned[0]+=replaced.size();
                remainingCandidates=remainingCandidates.stream().filter(recipe->!replaced.contains(recipe.id())).toList();
            }
        }
        // The only implicit route in manual mode is the first-level root recipe.
        if (options.manual() && path.isEmpty() && preferred == null && remainingCandidates.size() > 1)
            remainingCandidates = remainingCandidates.subList(0, 1);
        List<RecipeSpec<CraftResource>> orderedCandidates = new ArrayList<>();
        orderedCandidates.addAll(preferredOrder);
        orderedCandidates.addAll(remainingCandidates);
        List<RecipeSpec<CraftResource>> candidates = orderedCandidates.stream()
                .filter(recipe -> path.stream().noneMatch(frame -> frame.resource().equals(target)
                                && frame.recipeId().equals(recipe.id())))
                .toList();
        if (candidates.isEmpty()) {
            // We have returned to a resource through every available recipe. The
            // finite representation of this recursive branch is a seed requirement:
            // show the repeated resource as missing instead of invalidating and
            // hiding the entire tree. Supplying it from ME stock breaks the loop on
            // the next plan.
            state.addMissing(target, remaining);
            return Attempt.succeeded(state, new Node(
                    target, requested, available, stockUsed, remaining, 0, 0, "", "",
                    List.of(), recipeOptions, List.of(), true, false, false));
        }

        Attempt best = null;
        Attempt bestFailure = null;
        long recipeBaselineMissing=state.missing();
        int recipeBaselineCycles=state.cycleBoundaries;
        for (RecipeSpec<CraftResource> recipe : candidates) {
            if (searchExhausted()) break;
            List<PathFrame> nextPath = new ArrayList<>(path);
            nextPath.add(new PathFrame(target, recipe.id()));
            State candidateState = candidates.size()==1 ? state : state.copy();
            List<IngredientGroup> ingredientGroups = groupsFor(recipe);
            SelfGrowth selfGrowth = selfGrowth(target, recipe, ingredientGroups);
            if (!acyclicProposal && !options.partial() && selfGrowth == null && options.cyclicResources().contains(target)) {
                Attempt waves = productiveCycle(target, requested, stockUsed, state, path,
                        incomingIngredientKey, recipe);
                if (waves != null) {
                    if (preferredOrder.contains(recipe) || waves.state().missing() == state.missing()) return waves;
                    if (best == null || compare(waves.state(), recipe.id(), best.state(), best.node().recipeId()) < 0)
                        best = waves;
                    continue;
                }
            }
            // A productive self-loop is not a dead cycle. One seed is reused by
            // every operation and each craft contributes output-input new units.
            // Smithing-template duplication is the vanilla example: 1 template
            // plus materials yields 2 templates, so 64 requested copies need 64
            // operations and only one starting template, not 32 impossible seeds.
            long operations = selfGrowth == null
                    ? ceilDiv(safeAdd(remaining,Math.max(0,candidateState.seedReserves.getOrDefault(target,0L)
                            - candidateState.physicalStock(target))), recipe.outputCount())
                    : ProductiveSelfLoop.operations(
                            remaining, recipe.outputCount(), selfGrowth.seedAmount());
            List<Node> children = new ArrayList<>();
            Map<String, CraftResource> selectedIngredients = new HashMap<>();
            boolean usable = true;
            RawTailReservation reservation = rawQuantityPruning && !options.fixed() && !options.manual()
                    && !options.partial() && !options.ignoreComponents() && selfGrowth==null
                    && !options.cyclicResources().contains(target) && recipe.byproducts().isEmpty()
                    ? rawTailReservations.computeIfAbsent(recipe,r -> rawTailReservation(r,ingredientGroups))
                    : NO_RAW_TAIL;
            List<List<RawDemand>> quantityBounds=combinedOptimizations && !options.fixed() && !options.manual()
                    && !options.partial() && !options.ignoreComponents() && selfGrowth==null
                    && !options.cyclicResources().contains(target)
                    ? (rawDemandBounds.size()<256?rawDemandBounds.computeIfAbsent(recipe,r->rawDemandBounds(r,ingredientGroups))
                        :rawDemandBounds.getOrDefault(recipe,List.of())):List.of();
            boolean hasTools=false;
            for (int groupIndex=0;groupIndex<ingredientGroups.size();groupIndex++) {
                IngredientGroup group=ingredientGroups.get(groupIndex);
                hasTools|=!group.allConsumed();
                boolean seedGroup = selfGrowth != null && selfGrowth.ingredientKey().equals(group.key());
                long requiredUnits = seedGroup ? selfGrowth.seedAmount() : group.amount();
                Attempt child = resolveAlternative(
                        group.key(), group.alternatives(), requiredUnits,
                        candidateState, nextPath, seedGroup ? 1 : operations,
                        seedGroup ? Map.of() : group.alternativeUses(),
                        groupIndex==reservation.groupIndex() && candidateState.missing()==recipeBaselineMissing
                                ? reservation.perOperation() : Map.of(),
                        quantityBounds.isEmpty()?List.of():quantityBounds.get(groupIndex));
                if (!child.successful()) {
                    usable = false;
                    children.add(child.node());
                    // A blocked ingredient must not hide the recipe's remaining
                    // first-level ingredients. Keep resolving them from the last
                    // valid state so the terminal always shows the complete recipe.
                    continue;
                }
                candidateState = child.state();
                if (seedGroup && operations > 1) {
                    // Account for the gross self-input consumption so surplus
                    // bookkeeping leaves the original seed available after the
                    // requested output is reserved by the parent node.
                    candidateState.removeStock(target, safeMultiply(
                            selfGrowth.seedAmount(), operations - 1));
                }
                if (group.alternativeUses().getOrDefault(child.node().item(), 1L) == Long.MAX_VALUE) {
                    candidateState.addStock(child.node().item(), child.node().required());
                }
                children.add(child.node());
                selectedIngredients.put(group.key(), child.node().item());
            }
            if (!usable) {
                // Keep the route that led to the failed child. The terminal can then
                // display every resolved level, mark the blocking node red and let the
                // player right-click that node to choose another recipe.
                Node partial = new Node(
                        target, requested, available, stockUsed, remaining, operations, recipe.outputCount(),
                        recipe.id(), "", List.of(), recipeOptions, children, false, false, false);
                Attempt failure = Attempt.failed(partial);
                if (bestFailure == null || visibleNodes(failure.node()) > visibleNodes(bestFailure.node())) {
                    bestFailure = failure;
                }
                continue;
            }

            long produced = safeMultiply(operations, recipe.outputCount());
            long surplus = produced - remaining;
            if (surplus > 0) candidateState.addStock(target, surplus);
            List<CraftResource> selectedInRecipeOrder = inputKeysFor(recipe).stream()
                    .map(selectedIngredients::get).toList();
            candidateState.steps.add(new SelectedStep(
                    recipe.id(), target, operations, produced, selectedInRecipeOrder));
            if(hasTools)candidateState.finiteUses.finishBatch(nextPath.toString());
            Node node = new Node(
                    target, requested, available, stockUsed, 0, operations, recipe.outputCount(),
                    recipe.id(), "", List.of(), recipeOptions, children, false, false, false);
            Attempt result = Attempt.succeeded(candidateState, node);
            boolean usesCycleBoundary = candidateState.cycleBoundaries > recipeBaselineCycles;
            // A player-selected recipe is authoritative when it forms a usable
            // route. A route that only works by inventing a missing cycle seed is a
            // fallback, not a completed preference: keep looking for a genuinely
            // finite source before accepting it.
            if (preferredOrder.contains(recipe)) {
                return result;
            }
            // Candidates are already ordered by graph reachability, direct stock
            // support and dependency rank. The first usable finite route is the
            // deterministic tree the player can inspect and override; exploring
            // every reversible conversion only recreates exponential recursion.
            // Publish one finite missing-material route before comparing the
            // enormous alternative space. planInternal can then replay choices
            // for a better route without leaving the displayed tree deferred.
            if (!options.manual() && !containsDeferred(result.node())
                    || !usesCycleBoundary && (options.fixed() || options.partial()
                    || candidateState.missing()==recipeBaselineMissing && recipeRank(recipe) < UNREACHABLE_RANK)) {
                return result;
            }
            if (best == null || compare(result.state(), recipe.id(), best.state(), best.node().recipeId()) < 0) {
                best = result;
            }
            if (candidateState.missing() == recipeBaselineMissing) break;
        }
        if (best != null) {
            return best;
        }
        if (bestFailure != null) return bestFailure;
        if (searchExhausted()) return Attempt.failed(new Node(
                target, requested, available, stockUsed, remaining, 0, 0, "", "",
                List.of(), recipeOptions, List.of(), false, false, true));
        return Attempt.failed(cycleNode(target, requested));
    }

    /**
     * A productive component must be scheduled in inventory-feasible waves. Its
     * finite tree describes the chosen routes, while its steps retain the wave
     * boundaries (charge -> grind -> grow -> reuse the grown crystals).
     */
    private Attempt productiveCycle(CraftResource target,long requested,long reserved,State before,
            List<PathFrame> path,String incoming,RecipeSpec<CraftResource> recipe) {
        if(path.stream().anyMatch(frame->frame.resource().equals(target)))return null;
        CycleStructure structure=cycleStructure(target,recipe,path,incoming);
        if(structure==null || !structure.productive())return null;
        CyclePattern pattern=structure.pattern();
        List<CyclePattern> nodes=structure.nodes();
        Set<CraftResource> internal=structure.internal();

        // Only the structure/net-gain proof is reusable. Every quantity, seed,
        // external-material balance and execution wave is simulated afresh below.
        Map<CraftResource,Long> stock=new HashMap<>();
        for(var resource:internal)stock.put(resource,before.physicalStock(resource));
        stock.merge(target,reserved,RecipeTreePlanner::safeAdd);
        long goal=path.isEmpty()?safeAdd(stock.getOrDefault(target,0L),requested):requested;
        goal=Math.max(goal,safeAdd(requested,before.seedReserves.getOrDefault(target,0L)));
        Map<CyclePattern,Long> required=new java.util.IdentityHashMap<>(),operations=new java.util.IdentityHashMap<>(),
                used=new java.util.IdentityHashMap<>(),seedMissing=new java.util.IdentityHashMap<>();
        List<SelectedStep> steps=new ArrayList<>();
        long bootstrapMissing=0;
        for(int wave=0;stock.getOrDefault(target,0L)<goal || seedDeficit(stock,before.seedReserves,internal);wave++) {
            if(wave>=256||steps.size()>4096||searchExhausted())return null;
            long upper=Math.max(1,ceilDiv(goal-stock.getOrDefault(target,0L),recipe.outputCount()));
            long low=0,high=upper;
            while(low<high) {
                long mid=low+(high-low+1)/2;
                CycleRun trial=new CycleRun(stock,false);cycleProduce(pattern,mid,trial);
                if(trial.seedMissing==0)low=mid;else high=mid-1;
            }
            CycleRun run=new CycleRun(stock);cycleProduce(pattern,Math.max(1,low),run);
            // Only the initial deficit may be supplied hypothetically. A later
            // deficit means the chosen program cannot sustain itself.
            if(run.seedMissing>0) {
                if(wave!=0)return null;
                bootstrapMissing=run.seedMissing;
                if(path.isEmpty())goal=safeAdd(goal,bootstrapMissing);
            }
            stock=run.stock;
            // Leaves display initial seed, not every copy recycled in later waves.
            if(wave>0)for(var node:nodes)if(node.seed){run.required.remove(node);run.used.remove(node);}
            mergeCycleCounts(required,run.required);mergeCycleCounts(operations,run.operations);
            mergeCycleCounts(used,run.used);mergeCycleCounts(seedMissing,run.seedByNode);
            steps.addAll(run.steps);
        }
        State state=before.copy();state.addStock(target,reserved);
        Map<CraftResource,Long> internalBeforeExternal=new HashMap<>();
        for(var resource:internal)internalBeforeExternal.put(resource,state.physicalStock(resource));
        Map<CyclePattern,Node> external=new java.util.IdentityHashMap<>();
        for(var node:nodes)if(node.recipe==null&&!node.seed) {
            long amount=required.getOrDefault(node,0L);
            Attempt leaf=resolve(node.item,amount,state,node.path,node.incoming);
            if(!leaf.successful()||containsDeferred(leaf.node()))return null;
            state=leaf.state();external.put(node,leaf.node());
        }
        // External routes must not consume this component's working inventory
        // behind the simulator's back; coupled routes use the general search.
        for(var resource:internal)if(state.physicalStock(resource)!=internalBeforeExternal.get(resource)
                ||!state.missing.getOrDefault(resource,0L).equals(before.missing.getOrDefault(resource,0L)))return null;
        for(var resource:internal) {
            long delta=stock.getOrDefault(resource,0L)-state.physicalStock(resource);
            if(delta>0)state.addStock(resource,delta);else state.removeStock(resource,-delta);
        }
        state.removeStock(target,requested);
        if(bootstrapMissing>0){state.addMissing(target,bootstrapMissing);state.cycleBoundaries++;}
        state.steps.addAll(steps);
        Node tree=cycleNode(pattern,required,operations,used,seedMissing,external);
        tree=new Node(target,requested,initialStock.getOrDefault(target,0L),reserved,0,tree.operations(),
                recipe.outputCount(),recipe.id(),"",List.of(),tree.recipeOptions(),tree.children(),false,false,false);
        return Attempt.succeeded(state,tree);
    }

    private static boolean seedDeficit(Map<CraftResource,Long> stock, Map<CraftResource,Long> reserves,
            Set<CraftResource> internal) {
        return reserves.entrySet().stream().anyMatch(e -> internal.contains(e.getKey())
                && stock.getOrDefault(e.getKey(),0L)<e.getValue());
    }

    /** Reserve one startup inventory per productive component, before ordinary stock can hide it. */
    private void reserveProductiveSeed(CraftResource target, State state, List<PathFrame> path, String incoming) {
        if (!options.reserveSeeds() || prunedResources.contains(target)
                || !options.cyclicResources().contains(target) || state.seedComponents.contains(target)
                || path.stream().anyMatch(frame -> frame.resource().equals(target))) return;
        ResourceLocation preferred=recipeChoice(target,path,incoming);
        if (CYCLE_SEED_RECIPE.equals(preferred)) return;
        if (options.manual() && preferred==null && !path.isEmpty()) return;
        // With no occurrence choices, path/incoming affect only display addresses.
        // Global choices, pruned resources and initial stock are immutable in this
        // planner and its copy constructor; fresh bootstrap stocks get a fresh map.
        boolean reusable=seedDescriptorReuse && cycleStructureReuse && !options.fixed()
                && !options.manual() && !options.partial() && !options.ignoreComponents()
                && occurrenceRecipeOverrides.isEmpty() && occurrenceIngredientOverrides.isEmpty();
        for (var recipe:recipesByOutput.getOrDefault(target,List.of())) {
            if (preferred!=null && !recipe.id().equals(preferred.toString())) continue;
            if (searchExhausted()) return;
            var self=selfGrowth(target,recipe,groupsFor(recipe));
            if (self!=null) {
                state.seedReserves.put(target,self.seedAmount()); state.seedComponents.add(target); return;
            }
            SeedDescriptorKey descriptorKey=reusable?new SeedDescriptorKey(target,recipe):null;
            SeedDescriptor descriptor=reusable?seedDescriptors.get(descriptorKey):null;
            if(descriptor!=null) {
                seedDescriptorHits[0]++;
                // Component ownership is live state, never part of a cached result.
                if(descriptor.internal().stream().anyMatch(state.seedComponents::contains))continue;
                state.seedReserves.put(target,descriptor.seedMissing());
                state.seedComponents.addAll(descriptor.internal());
                return;
            }
            CycleStructure structure;
            detectingSeedFloor=true;
            try { structure=cycleStructure(target,recipe,path,incoming); }
            finally { detectingSeedFloor=false; }
            if (structure==null || !structure.productive()
                    || structure.internal().stream().anyMatch(state.seedComponents::contains)) continue;
            var startup=new CycleRun(Map.of(),false);
            cycleProduce(structure.pattern(),1,startup);
            if (startup.seedMissing<=0) continue;
            state.seedReserves.put(target,startup.seedMissing);
            state.seedComponents.addAll(structure.internal());
            // Do not publish a partial positive candidate: an unvisited sibling
            // could change the selected seed floor. This passive check must not
            // change the original result or manufacture a stop reason.
            if(reusable && structure.guards()!=null && !structure.guards().incomplete
                    && structure.nodes().size()<=128 && !cycleSearchTruncated && !budgetExhausted
                    && visits<options.maxVisits() && System.nanoTime()<deadlineNanos
                    && !Thread.currentThread().isInterrupted()
                    && (replayBudget==null || !replayBudget.cancelled.get()
                        && replayBudget.remaining()>0 && System.nanoTime()<replayBudget.deadline))
                seedDescriptors.put(descriptorKey,new SeedDescriptor(structure.internal(),startup.seedMissing));
            return;
        }
    }

    private record SeedDescriptorKey(CraftResource root,RecipeSpec<CraftResource> recipe) {
        @Override public boolean equals(Object other) {
            return other instanceof SeedDescriptorKey key && root.equals(key.root) && recipe==key.recipe;
        }
        @Override public int hashCode(){return 31*root.hashCode()+System.identityHashCode(recipe);}
    }
    private record SeedDescriptor(Set<CraftResource> internal,long seedMissing) {
        SeedDescriptor {internal=Set.copyOf(internal);}
    }

    // Request-local, shared only by siblings from newReplay. A trace records
    // spent work, never a negative proof. No quantities or plans are retained.
    private record SeedCut(CycleChoiceGuards choices,int remaining) {}
    private Map<CycleStructureKey,SeedCut> replayCuts;
    private int replayCutHits;
    // Only coordinator-generated choices have a known maximum ancestry.
    // External/manual occurrence maps always take the full lookup path.
    private int generatedDepth;
    private long exhaustedRoots, skippedAddresses, sharedSelections;
    public long s9(){return exhaustedRoots;}
    public long s10(){return skippedAddresses;}
    public long s11(){return sharedSelections;}

    // S10: only the coordinator writes origin tags. Each job receives immutable
    // bit masks; collisions cost an exact UUID lookup, never a lost choice.
    private Map<String,Long> generatedTags;
    private long recipeBits=-1L,ingredientBits=-1L;
    private static long slotBit(int depth,String leaf) {
        int h=leaf.hashCode() ^ (depth*0x9e3779b9);
        return 1L << (h ^ (h>>>16));
    }
    private void rememberTag(String key,int depth,String leaf) {
        if(generatedTags==null)generatedTags=new HashMap<>();
        if(generatedTags.size()<4096)generatedTags.merge(key,slotBit(depth,leaf),(x,y)->x|y);
        else if(generatedTags.containsKey(key))generatedTags.put(key,-1L);
    }
    private long slotMask(Set<String> keys) {
        if(generatedTags==null)return -1L;
        long bits=0;
        for(String key:keys)bits|=generatedTags.getOrDefault(key,-1L);
        return bits;
    }
    private boolean absentSlot(int depth,String leaf,boolean recipe) {
        long mask=recipe?recipeBits:ingredientBits;
        if(mask==-1L)return false;
        long bit=slotBit(depth,leaf);
        if((bit&mask)!=0)return false;
        if(collectingCycleGuards!=null) {
            if(recipe)collectingCycleGuards.absentRecipes|=bit;
            else collectingCycleGuards.absentIngredients|=bit;
        }
        skippedAddresses++;
        return true;
    }

    // S11: immutable catalog matches only. No live stock, seed, balance or
    // decision is memoized. Keep ordered full-id AND filename matches in cycles.
    private record CycleSelection(CraftResource item,ResourceLocation choice) {}
    private java.util.concurrent.ConcurrentHashMap<CycleSelection,List<RecipeSpec<CraftResource>>> selections;
    private List<RecipeSpec<CraftResource>> selectCycle(CraftResource item,ResourceLocation choice,
            List<RecipeSpec<CraftResource>> source) {
        var key=new CycleSelection(item,choice);
        if(selections==null)selections=new java.util.concurrent.ConcurrentHashMap<>();
        var hit=selections.get(key);
        if(hit!=null){sharedSelections++;return hit;}
        String exact=choice.toString();
        var matches=source.stream().filter(r->r.id().equals(exact)||sameRecipeFile(r.id(),choice)).toList();
        if(selections.size()<1024)selections.putIfAbsent(key,matches);
        return matches;
    }
    private int pinDepth=Integer.MAX_VALUE;
    public int replayCutHits(){return replayCutHits;}
    private record CycleStructureKey(CraftResource root,RecipeSpec<CraftResource> recipe,
            List<PathFrame> path,String incoming) {
        @Override public boolean equals(Object other) {
            return other instanceof CycleStructureKey key && root.equals(key.root)
                    && recipe==key.recipe && path.equals(key.path) && incoming.equals(key.incoming);
        }
        @Override public int hashCode() {
            return 31*(31*(31*root.hashCode()+System.identityHashCode(recipe))+path.hashCode())+incoming.hashCode();
        }
    }
    private record CycleStructure(CyclePattern pattern,List<CyclePattern> nodes,
            Set<CraftResource> internal,boolean productive,CycleChoiceGuards guards) {}
    /** Null structure is a completed structural miss, never an inventory infeasibility claim. */
    private record CycleStructureMemo(CycleStructure structure,CycleChoiceGuards guards) {}
    static final class CycleChoiceGuards {
        final boolean recipesEmpty,ingredientsEmpty;
        final Set<String> recipeKeys=new HashSet<>(),ingredientKeys=new HashSet<>();
        final Map<String,ResourceLocation> recipes=new HashMap<>();
        final Map<String,CraftResource> ingredients=new HashMap<>();
        boolean incomplete,trace,overflow;
        int skippedDepth=Integer.MAX_VALUE;
        CycleChoiceGuards(boolean recipesEmpty,boolean ingredientsEmpty) {
            this.recipesEmpty=recipesEmpty;this.ingredientsEmpty=ingredientsEmpty;
        }
        long absentRecipes,absentIngredients;
        boolean matches(Map<String,ResourceLocation> currentRecipes,Map<String,CraftResource> currentIngredients,int depth) {
            return matches(currentRecipes,currentIngredients,depth,-1L,-1L);
        }
        boolean matches(Map<String,ResourceLocation> currentRecipes,Map<String,CraftResource> currentIngredients,
                int depth,long rBits,long iBits) {
            if((absentRecipes&rBits)!=0 || (absentIngredients&iBits)!=0)return false;
            if(overflow || (skippedDepth!=Integer.MAX_VALUE && depth>=skippedDepth))return false;
            if(recipesEmpty && !currentRecipes.isEmpty() || ingredientsEmpty && !currentIngredients.isEmpty())return false;
            return agrees(recipeKeys,recipes,currentRecipes) && agrees(ingredientKeys,ingredients,currentIngredients);
        }
        // Check both directions: a matching pin must not disappear, and
        // a formerly unpinned consulted slot must not acquire a new choice.
        private static <T> boolean agrees(Set<String> read,Map<String,T> pins,Map<String,T> current) {
            if(read.size()<=pins.size()+current.size()) {
                for(var key:read)if(!java.util.Objects.equals(pins.get(key),current.get(key)))return false;
            } else {
                for(var e:pins.entrySet())if(!e.getValue().equals(current.get(e.getKey())))return false;
                for(var key:current.keySet())if(read.contains(key)&&!pins.containsKey(key))return false;
            }
            return true;
        }
        boolean canRecord() {
            int size=recipeKeys.size()+ingredientKeys.size();
            if(size>=512)incomplete=true;
            // Truncation invalidates structural proofs. A work trace still
            // needs all subsequent reads, including rejected alternatives.
            if(trace && size>=8192)overflow=true;
            return !incomplete || (trace && !overflow);
        }
    }

    /** SCC-local structural compilation; request stock affects sorting but remains immutable.
     * Observe every consulted choice, including rejected candidate paths. Missing/feasible
     * inventory outcomes and wave simulations are deliberately absent from this cache.
     */
    private CycleStructure cycleStructure(CraftResource target,RecipeSpec<CraftResource> recipe,
            List<PathFrame> path,String incoming) {
        boolean enabled=cycleStructureReuse && !options.fixed() && !options.manual()
                && !options.partial() && !options.ignoreComponents();
        branchBarrier++;
        CycleStructureKey key=enabled?new CycleStructureKey(target,recipe,List.copyOf(path),incoming):null;
        if(enabled) {
            if(searchExhausted())return null;
            var cached=cycleStructures.get(key);
            if(cached!=null && cached.guards().matches(occurrenceRecipeOverrides,occurrenceIngredientOverrides,pinDepth,recipeBits,ingredientBits)) {
                if(searchExhausted())return null;
                cycleStructureReuseHits[0]++;
                if(cached.structure()==null)negativeCycleReuseHits[0]++;
                return cached.structure();
            }
        }
        int beforePrefix=totalCyclePatternVisits;
        // S9: consult complete structures first. Beyond the global pattern
        // ceiling the root fails before its first visit; mirror both counters
        // without rebuilding a dependency set, path or guard for that failure.
        if(enabled && beforePrefix>=16384 && !searchExhausted()) {
            totalCyclePatternVisits++;
            cyclePatternRemaining=1023;
            cycleSearchTruncated=true;
            exhaustedRoots++;
            return null;
        }
        if(structuralMiss && cutPrefixes!=null && recipe.output().equals(target)
                && beforePrefix<=16384-1024 && cutPrefixes.contains(recipe)) {
            // Preserve the logical limit of the omitted unproductive prefix.
            totalCyclePatternVisits+=1024;
            cycleSearchTruncated=true;
            return null;
        }
        boolean seedTrace=generation!=null && detectingSeedFloor && !structuralMiss && enabled
                && replayBudget==null && beforePrefix<=16384-1024 && visits<options.maxVisits()-1024
                && target.equals(recipe.output());
        if(seedTrace && generation.seedCuts.contains(recipe)) {
            totalCyclePatternVisits+=1024;
            visits+=1024;
            cyclePatternRemaining=-1;
            cycleSearchTruncated=true;
            return null;
        }
        // Both callers reject null/nonproductive structures; fixed mode
        // (where seed probing differs) is excluded by enabled.
        boolean trace=replayCuts!=null && enabled && !structuralMiss
                && beforePrefix<=16384-1024 && visits<options.maxVisits()-1024
                && (replayBudget==null || replayBudget.remaining()>1024);
        if(trace) {
            var cut=replayCuts.get(key);
            if(cut!=null && cut.choices().matches(occurrenceRecipeOverrides,occurrenceIngredientOverrides,pinDepth,recipeBits,ingredientBits)) {
                // Even a parallel speculative replay must pay the same logical
                // visits. Workers can lose their remaining budget concurrently.
                if(replayBudget!=null) {
                    for(int i=0;i<1024;i++) {
                        if((i&63)==0 && searchExhausted())return null;
                        visit();
                    }
                } else visits+=1024;
                totalCyclePatternVisits+=1024;
                cyclePatternRemaining=cut.remaining();
                cycleSearchTruncated=true;
                replayCutHits++;
                return null;
            }
        }
        // S13/S14: reuse only finished SCC branches from this immutable
        // request. An unproductive structure says nothing about global
        // feasibility. Re-evaluate actual waves, stock and seeds on each use.
        // Leave space for the optional <=128-node integer productivity probe.
        boolean reuseWork=enabled && (candidateReplay || restarted) && slices!=null && !structuralMiss;
        if(reuseWork) {
            var work=slices.components.get(key);
            if(work!=null && beforePrefix<=16384-work.cost()
                    && visits<options.maxVisits()-work.cost()-128
                    && (replayBudget==null || replayBudget.remaining()>work.cost()+128)
                    && work.guards().matches(occurrenceRecipeOverrides,occurrenceIngredientOverrides,
                            pinDepth,recipeBits,ingredientBits) && payWork(work.cost())) {
                totalCyclePatternVisits+=work.cost();
                cyclePatternRemaining=1024-work.cost();
                if(!cycleSearchTruncated && (work.structure()!=null || negativeCycleReuse))
                    cycleStructures.put(key,new CycleStructureMemo(work.structure(),work.guards()));
                if(work.structure()==null || !work.structure().productive())negativeHits++;
                else incrementalHits++;
                return work.structure();
            }
        }
        int beforeVisits=visits;
        CycleChoiceGuards previous=collectingCycleGuards;
        var guards=enabled?new CycleChoiceGuards(occurrenceRecipeOverrides.isEmpty(),occurrenceIngredientOverrides.isEmpty()):null;
        if(trace)guards.trace=true;
        collectingCycleGuards=guards;
        CycleStructure compiled;
        try {compiled=compileCycleStructure(target,recipe,path,incoming,guards);}
        finally {collectingCycleGuards=previous;}
        if(structuralMiss && (compiled==null || !compiled.productive()) && recipe.output().equals(target)
                && cyclePatternRemaining<0 && totalCyclePatternVisits-beforePrefix==1024
                && !budgetExhausted && !searchExhausted()) {
            if(cutPrefixes.size()<512)cutPrefixes.add(recipe);
        }
        // Only a full 1024-node local cut returning no usable seed can
        // be replayed. Never export a deadline, global cutoff or partial read set.
        if(trace && !guards.overflow && (compiled==null || !compiled.productive())
                && cyclePatternRemaining<0 && totalCyclePatternVisits-beforePrefix==1024
                && visits-beforeVisits==1024 && cycleSearchTruncated && !searchExhausted())
            replayCuts.put(key,new SeedCut(guards,cyclePatternRemaining));
        if(seedTrace && compiled==null && cyclePatternRemaining<0 && totalCyclePatternVisits-beforePrefix==1024
                && visits-beforeVisits==1024 && cycleSearchTruncated && !budgetExhausted
                && System.nanoTime()<deadlineNanos && generation.seedCuts.size()<1024)
            generation.seedCuts.add(recipe);
        // Never export partial guards or a cut (even when a previous
        // component already raised the global cycleSearchTruncated flag).
        int workCost=visits-beforeVisits;
        if(reuseWork && !guards.incomplete && !guards.overflow && workCost>=3
                && totalCyclePatternVisits-beforePrefix==workCost && cyclePatternRemaining==1024-workCost
                && visits<options.maxVisits()-128 && !searchExhausted()
                && (replayBudget==null || replayBudget.remaining()>128)
                && (compiled==null || compiled.nodes().size()<=128)
                && (compiled!=null && compiled.productive() ? localReplayReuse : failureMemory && negativeCycleReuse)
                && slices.components.size()<1024)
            slices.components.putIfAbsent(key,new ComponentWork(compiled,guards,workCost));
        // Memoize a miss only after the complete, choice-guarded structural search.
        // A depth, branch, visit, deadline or cancellation cutoff is not a proof.
        if(enabled && !guards.incomplete && (compiled!=null?compiled.nodes().size()<=128:negativeCycleReuse)
                && !cycleSearchTruncated && !searchExhausted())
            cycleStructures.put(key,new CycleStructureMemo(compiled,guards));
        return compiled;
    }

    private CycleStructure compileCycleStructure(CraftResource target,RecipeSpec<CraftResource> recipe,
            List<PathFrame> path,String incoming,CycleChoiceGuards guards) {
        Set<CraftResource> dependent=cycleDependents(target);
        OccurrenceKeyPath address=cycleAddress(path);
        CyclePattern pattern=cyclePattern(target,target,recipe,path,incoming,dependent,new HashSet<>(),0,address);
        if(pattern==null||!pattern.cyclic||pattern.children.isEmpty())return null;
        List<CyclePattern> nodes=new ArrayList<>();flattenCycle(pattern,nodes);
        Set<CraftResource> internal=new HashSet<>();
        for(var node:nodes)if(node.recipe!=null||node.seed)internal.add(node.item);
        if(nodes.stream().anyMatch(node->node.recipe==null&&!node.seed&&internal.contains(node.item)))return null;

        // Prove net gain, accounting for integral conversion batches. A large
        // charger may require more seed for one operation than for two together.
        boolean productive=false;
        for(long n=1;n<=64&&!searchExhausted();n*=2) {
            CycleRun probe=new CycleRun(Map.of(),false);cycleProduce(pattern,n,probe);
            if(probe.seedMissing>0&&safeMultiply(n,recipe.outputCount())>probe.seedMissing){productive=true;break;}
        }
        // Integer balance for the selected acyclic expansion cut at its seed.
        // Keep the cheap power-of-two witnesses. A miss is not a proof of zero gain.
        if (!productive && jointEnabled && pattern.seedCost <= Math.nextUp((double)recipe.outputCount())
                && nodes.size()<=128 && !searchExhausted()) {
            try {
                long period=integerPeriod(pattern);
                if (period>0 && (period>64 || Long.bitCount(period)!=1)
                        && nodes.size() < options.maxVisits()-visits) {
                    var exact=new CycleRun(Map.of(),false);
                    cycleProduce(pattern,period,exact);
                    productive=exact.seedMissing>0 && safeMultiply(period,recipe.outputCount())>exact.seedMissing;
                    if(productive) integerPeriods++;
                }
            } catch (ArithmeticException outOfRange) {
                // Unknown. Never convert a bound or overflow to a productive witness.
            }
        }
        return new CycleStructure(pattern,List.copyOf(nodes),Set.copyOf(internal),productive,guards);
    }

    // P(child) child operations produce P(child)*output items. Each edge needs
    // an integral multiple of that supply; combine edge divisibilities by LCM.
    private static long integerPeriod(CyclePattern node) {
        long period=1;
        for(var edge:node.children) {
            if(edge.child.recipe==null) continue;
            long child=integerPeriod(edge.child);
            if(child==0)return 0;
            long unit=Math.multiplyExact(child,edge.child.recipe.outputCount());
            long divisor=unit/gcdPositive(unit,edge.group.amount());
            period=Math.multiplyExact(period/gcdPositive(period,divisor),divisor);
            if(period>1_048_576L)return 0;
        }
        return period;
    }
    private static long gcdPositive(long a,long b) {
        while(b!=0) {long r=a%b;a=b;b=r;}
        return a;
    }

    /** A pre-0.25.143 JEI display id included an unstable wrapper identity. If its
     * former category has exactly one recipe for this output, migrate that saved
     * preference. Ambiguous matches remain unset instead of selecting a wrong recipe. */
    static Map<CraftResource, ResourceLocation> resolveReboundPreferences(
            Map<CraftResource, ResourceLocation> saved,
            Map<CraftResource, List<RecipeSpec<CraftResource>>> indexed) {
        Map<CraftResource, ResourceLocation> resolved = new LinkedHashMap<>();
        saved.forEach((output, preferred) -> {
            List<RecipeSpec<CraftResource>> candidates = indexed.getOrDefault(output, List.of());
            if (candidates.stream().anyMatch(recipe -> recipe.id().equals(preferred.toString()))) {
                resolved.put(output, preferred);
                return;
            }
            // Moss pattern ids describe exact encoded content. Editing/removing a pattern
            // creates a new id; its old saved default must not block the new live recipe.
            if (preferred.toString().startsWith(dev.recursivecraft.content.ManualPatternItem.PREFIX)) return;
            if (!preferred.getNamespace().equals("recursivecraft")) {
                resolved.put(output, preferred);
                return;
            }
            String path = preferred.getPath();
            int end = path.lastIndexOf('/');
            if (!path.startsWith("jei/") || end <= 4) {
                resolved.put(output, preferred);
                return;
            }
            String categoryPrefix = "recursivecraft:" + path.substring(0, end + 1);
            List<RecipeSpec<CraftResource>> category = candidates.stream()
                    .filter(recipe -> recipe.id().startsWith(categoryPrefix)).toList();
            if (category.size() == 1) {
                ResourceLocation replacement = ResourceLocation.tryParse(category.getFirst().id());
                if (replacement != null) resolved.put(output, replacement);
            } else resolved.put(output,preferred);
        });
        return Map.copyOf(resolved);
    }

    private dev.recursivecraft.planner.StronglyConnectedComponents.Components<CraftResource> components;
    private Set<CraftResource> cycleDependents(CraftResource root) {
        if(components==null)components=RecipeGraphScc.analyze(graph.recipes());
        return components.component(root);
    }

    // S12. A producer whose inputs all leave this SCC cannot lead back
    // to its root. Collapse it to the same external leaf the DFS would
    // return. No pin can change that proof: check every tag alternative.
    private final java.util.IdentityHashMap<List<CraftResource>,Set<CraftResource>> outsideScc=
            new java.util.IdentityHashMap<>();
    private boolean exitOnly(CraftResource root,Set<CraftResource> component,List<IngredientGroup> groups) {
        if(groups.isEmpty())return false;
        for(var group:groups) {
            if(!group.allConsumed() || group.alternatives().isEmpty())return false;
            var xs=group.alternatives();
            if(xs.size()>16) {
                if(options.fixed() || xs.size()>256)return false;
                if(outsideScc.get(xs)==component)continue;
                // Mark only domains strictly disjoint from this entire SCC.
                // Pruning and occurrence choices cannot change that property.
                for(var x:xs)if(component.contains(x) || root.equals(x))return false;
                if(outsideScc.size()<512)outsideScc.put(xs,component);
            } else for(var key:xs)
                if(root.equals(key) || component.contains(key)&&!prunedResources.contains(key))return false;
        }
        return true;
    }

    private CyclePattern cyclePattern(CraftResource root,CraftResource item,RecipeSpec<CraftResource> forced,
            List<PathFrame> path,String incoming,Set<CraftResource> dependent,Set<CraftResource> visiting,int depth,
            OccurrenceKeyPath address) {
        if(depth==0) {
            cyclePatternRemaining=1024;
            if(!root.equals(orderedCycleRoot)) {
                orderedCycleRoot=root;
                cycleIngredientOrder.clear();
            }
            // One mutable stack per compilation. Escaping leaf paths are frozen
            // by CyclePattern; caller-owned paths and replay keys are never changed.
            path=new ArrayList<>(path);
        }
        if(searchExhausted()||depth>16) {
            if(collectingCycleGuards!=null)collectingCycleGuards.incomplete=true;
            return null;
        }
        if (--cyclePatternRemaining<0 || ++totalCyclePatternVisits>16384) {
            cycleSearchTruncated=true;
            if(collectingCycleGuards!=null)collectingCycleGuards.incomplete=true;
            return null;
        }
        visit();
        if(depth>0&&item.equals(root))return new CyclePattern(item,null,path,incoming,true,List.of());
        if(!dependent.contains(item)||prunedResources.contains(item))
            return new CyclePattern(item,null,path,incoming,false,List.of());
        if(!visiting.add(item))return null;
        try {
            ResourceLocation choice=forced==null?cycleRecipeChoice(item,path,incoming,address):null;
            List<RecipeSpec<CraftResource>> candidates=forced!=null?List.of(forced):recipesByOutput.getOrDefault(item,List.of());
            if(forced==null&&choice!=null)candidates=selectCycle(item,choice,candidates);
            if(forced==null&&options.fixed()&&!detectingSeedFloor&&choice==null)return new CyclePattern(item,null,path,incoming,false,List.of());
            if(candidates.size()>16 && collectingCycleGuards!=null)collectingCycleGuards.incomplete=true;
            CyclePattern best=null;int tried=0;
            // Repeated candidates of this same parent have the identical ancestor
            // set and depth. Only a complete failed child without occurrence pins
            // may be reused. Debit its exact logical visits to preserve cutoffs.
            Map<CraftResource,Integer> misses=null;
            boolean canReuse=candidates.size()>1 && collectingCycleGuards!=null
                    && !collectingCycleGuards.incomplete && replayBudget==null
                    && occurrenceRecipeOverrides.isEmpty() && occurrenceIngredientOverrides.isEmpty();
            for(var candidate:candidates) {
                if(structuralMiss && (cyclePatternRemaining<0 || totalCyclePatternVisits>16384))break;
                if(++tried>16||searchExhausted())break;
                // After either counter crosses its limit every further recursive
                // call returns null. An empty producer can still collapse to a
                // leaf without recursing, so keep that case and the branch count.
                if((cyclePatternRemaining<0 || totalCyclePatternVisits>16384)
                        && !groupsFor(candidate).isEmpty())continue;
                if(depth<16 && collectingCycleGuards!=null && (combinedOptimizations || restarted)) {
                    var inputs=groupsFor(candidate);
                    int edges=inputs.size();
                    if(cyclePatternRemaining>=edges && totalCyclePatternVisits<=16384-edges
                            && exitOnly(root,dependent,inputs) && payWork(edges)) {
                        totalCyclePatternVisits+=edges;
                        cyclePatternRemaining-=edges;
                        componentLeaves+=edges;
                        if(forced!=null)return null;
                        return new CyclePattern(item,null,path,incoming,false,List.of());
                    }
                }
                path.add(new PathFrame(item,candidate.id()));
                List<CycleEdge> children=new ArrayList<>();
                boolean valid=true,cyclic=false;
                try {
                    OccurrenceKeyPath nextAddress=path.size()>pinDepth?null:
                            address==null?cycleAddress(path):address.child(occurrenceFrame(item,candidate.id()));
                    for(var group:groupsFor(candidate)) {
                        CraftResource selected=cycleIngredientChoice(group.key(),path,nextAddress);
                        List<CraftResource> alternatives=group.alternatives();
                        if(selected!=null&&alternatives.contains(selected))alternatives=List.of(selected);
                        else if(options.fixed()&&!detectingSeedFloor&&alternatives.size()>1){valid=false;break;}
                        else alternatives=cycleAlternatives(root,group);
                        CyclePattern child=null;
                        for(var alternative:alternatives) {
                            if((!indexedCycleOrdering || !group.allConsumed()) && group.alternativeUses().getOrDefault(alternative,1L)!=1)continue;
                            Integer cost=misses==null?null:misses.get(alternative);
                            if(cost!=null && cyclePatternRemaining>=cost && totalCyclePatternVisits<=16384-cost
                                    && visits<options.maxVisits()-cost && !searchExhausted()) {
                                visits+=cost;
                                cyclePatternRemaining-=cost;
                                totalCyclePatternVisits+=cost;
                                continue;
                            }
                            int before=visits;
                            child=cyclePattern(root,alternative,null,path,group.key(),dependent,visiting,depth+1,nextAddress);
                            if(child!=null)break;
                            if(cyclePatternRemaining<0 || totalCyclePatternVisits>16384)break;
                            if(canReuse && !collectingCycleGuards.incomplete && !budgetExhausted
                                    && visits-before>=4 && (misses==null || misses.size()<32)) {
                                if(misses==null)misses=new HashMap<>();
                                misses.put(alternative,visits-before);
                            }
                        }
                        if(child==null){valid=false;break;}
                        cyclic|=child.cyclic;
                        children.add(new CycleEdge(group,child));
                    }
                } finally {
                    path.removeLast();
                }
                if(!valid)continue;
                // A non-cyclic expansion collapses to a leaf; don't allocate the
                // discarded interior node or compute a cost that cannot be used.
                if(!cyclic) {
                    if(forced!=null)return null;
                    return new CyclePattern(item,null,path,incoming,false,List.of());
                }
                CyclePattern result=new CyclePattern(item,candidate,path,incoming,false,children);
                if(best==null||result.seedCost<best.seedCost
                        ||result.seedCost==best.seedCost&&candidate.outputCount()<best.recipe.outputCount())best=result;
            }
            return best;
        } finally {visiting.remove(item);}
    }

    /** Root and initial stock are fixed for one structural compilation. Cache ordering only;
     * choices, recursion, budgets, seed simulation and missing-material results stay live.
     * Canonical member identity avoids deep hashing. Invalidate when the root changes.
     */
    private List<CraftResource> cycleAlternatives(CraftResource root,IngredientGroup group) {
        if(cycleOrderingReuse) {
            if(group.alternatives().size()<2)return group.alternatives();
            var known=cycleIngredientOrder.get(group.alternatives());
            if(known!=null) {cycleOrderingHits[0]++;return known;}
        }
        List<CraftResource> sorted;
        if(indexedCycleOrdering) {
            var base=cycleBaseOrder.get(group.alternatives());
            if(base==null && generation!=null)base=generation.stockOrder.get(group.alternatives());
            if(base==null) {
                // normalizedAlternatives is already wire-ascending. A stable sort on
                // stock alone preserves the original final tie breaker without string
                // allocation in every comparator call. Retain every alternative.
                if(cycleStockLookup==null)cycleStockLookup=java.util.Collections.unmodifiableMap(new HashMap<>(initialStock));
                var values=new ArrayList<>(group.alternatives());
                values.sort(Comparator.comparingLong((CraftResource r)->cycleStockLookup.getOrDefault(r,0L)).reversed());
                base=List.copyOf(values);
                if(generation!=null)generation.saveOrder(group,base);
            }
            if(cycleBaseOrder.size()<1024)cycleBaseOrder.putIfAbsent(group.alternatives(),base);
            int rootIndex=base.indexOf(root);
            if(rootIndex<=0)sorted=base;
            else {
                var values=new ArrayList<>(base);values.addFirst(values.remove(rootIndex));sorted=List.copyOf(values);
            }
        } else {
            var values=new ArrayList<>(group.alternatives());
            values.sort(Comparator.comparingInt((CraftResource r)->r.equals(root)?0:1)
                    .thenComparing(Comparator.comparingLong((CraftResource r)->initialStock.getOrDefault(r,0L)).reversed())
                    .thenComparing(CraftResource::wire));
            sorted=values;
        }
        if(cycleOrderingReuse && cycleIngredientOrder.size()<1024)cycleIngredientOrder.put(group.alternatives(),sorted);
        return sorted;
    }

    private void cycleConsume(CyclePattern node,long amount,CycleRun run) {
        if(run.record)run.required.merge(node,amount,RecipeTreePlanner::safeAdd);
        if(node.recipe==null&&!node.seed)return;
        long available=Math.min(amount,run.stock.getOrDefault(node.item,0L));
        if(run.record)run.used.merge(node,available,RecipeTreePlanner::safeAdd);
        long shortage=amount-available;
        if(node.seed&&shortage>0) {
            run.seedMissing=safeAdd(run.seedMissing,shortage);if(run.record)run.seedByNode.merge(node,shortage,RecipeTreePlanner::safeAdd);
            run.stock.merge(node.item,shortage,RecipeTreePlanner::safeAdd);
        } else if(shortage>0)cycleProduce(node,ceilDiv(shortage,node.recipe.outputCount()),run);
        run.stock.merge(node.item,-amount,RecipeTreePlanner::safeAdd);
    }

    private void cycleProduce(CyclePattern node,long count,CycleRun run) {
        visit();
        for(var edge:node.children)cycleConsume(edge.child,safeMultiply(count,edge.group.amount()),run);
        long produced=safeMultiply(count,node.recipe.outputCount());
        run.stock.merge(node.item,produced,RecipeTreePlanner::safeAdd);
        if(!run.record)return;
        run.operations.merge(node,count,RecipeTreePlanner::safeAdd);
        Map<String,CraftResource> selected=new HashMap<>();for(var edge:node.children)selected.put(edge.group.key(),edge.child.item);
        run.steps.add(new SelectedStep(node.recipe.id(),node.item,count,produced,indexedCycleOrdering
                ?inputKeysFor(node.recipe).stream().map(selected::get).toList()
                :node.recipe.ingredients().stream().map(in->selected.get(ingredientKey(normalizedAlternatives(in.alternatives())))).toList()));
    }

    private Node cycleNode(CyclePattern node,Map<CyclePattern,Long> required,Map<CyclePattern,Long> operations,
            Map<CyclePattern,Long> used,Map<CyclePattern,Long> seedMissing,Map<CyclePattern,Node> external) {
        if(external.containsKey(node))return external.get(node);
        List<Node> children=new ArrayList<>();for(var edge:node.children)children.add(cycleNode(edge.child,required,operations,used,seedMissing,external)
                .withIngredient(edge.group.key(),edge.group.alternatives()));
        return new Node(node.item,required.getOrDefault(node,0L),initialStock.getOrDefault(node.item,0L),
                used.getOrDefault(node,0L),seedMissing.getOrDefault(node,0L),operations.getOrDefault(node,0L),
                node.recipe==null?0:node.recipe.outputCount(),node.recipe==null?"":node.recipe.id(),"",List.of(),
                recipeOptionsByOutput.getOrDefault(node.item,List.of()),children,node.seed,prunedResources.contains(node.item),false);
    }

    private static void flattenCycle(CyclePattern node,List<CyclePattern> nodes) {
        nodes.add(node);for(var edge:node.children)flattenCycle(edge.child,nodes);
    }
    private static void mergeCycleCounts(Map<CyclePattern,Long> into,Map<CyclePattern,Long> from) {
        from.forEach((k,v)->into.merge(k,v,RecipeTreePlanner::safeAdd));
    }
    private record CycleEdge(IngredientGroup group,CyclePattern child) { }
    private static final class CyclePattern {
        final CraftResource item;final RecipeSpec<CraftResource> recipe;final List<PathFrame> path;
        final String incoming;final boolean seed,cyclic;final List<CycleEdge> children;final double seedCost;
        CyclePattern(CraftResource item,RecipeSpec<CraftResource> recipe,List<PathFrame> path,String incoming,boolean seed,List<CycleEdge> children) {
            this.item=item;this.recipe=recipe;this.incoming=incoming;this.seed=seed;
            // Only external (non-seed) leaves use the path for later resolution.
            this.path=recipe==null&&!seed?List.copyOf(path):List.of();
            this.children=List.copyOf(children);
            cyclic=seed||recipe!=null; // interior nodes are now built only for cyclic expansions
            if(recipe==null)seedCost=seed?1:0;
            else if(children.size()==1) {
                var edge=children.getFirst();
                seedCost=edge.group.amount()*edge.child.seedCost/recipe.outputCount();
            } else seedCost=children.stream().mapToDouble(edge->edge.group.amount()*edge.child.seedCost).sum()/recipe.outputCount();
        }
    }
    private static final class CycleRun {
        final boolean record;
        final Map<CraftResource,Long> stock;
        final Map<CyclePattern,Long> required,operations,used,seedByNode;
        final List<SelectedStep> steps;long seedMissing;
        CycleRun(Map<CraftResource,Long> stock){this(stock,true);}
        CycleRun(Map<CraftResource,Long> stock,boolean record){
            this.stock=new HashMap<>(stock);this.record=record;
            required=record?new java.util.IdentityHashMap<>():Map.of();
            operations=record?new java.util.IdentityHashMap<>():Map.of();
            used=record?new java.util.IdentityHashMap<>():Map.of();
            seedByNode=record?new java.util.IdentityHashMap<>():Map.of();
            steps=record?new ArrayList<>():List.of();
        }
    }

    /**
     * Assigns every resource a finite rank if it can eventually reach stored
     * material or a resource with no recipe. A closed strongly-connected recipe
     * component never receives a rank and is therefore a genuine cycle.
     */
    // Candidate sorting looks up identical catalog objects repeatedly. Keep
    // the backing table's equals semantics on misses, including rebound specs.
    private final Map<RecipeSpec<CraftResource>,Integer> hotRanks=new java.util.IdentityHashMap<>();
    private int recipeRank(RecipeSpec<CraftResource> recipe) {
        var known=hotRanks.get(recipe);
        if(known!=null)return known;
        int rank=recipeRanks.getOrDefault(recipe,UNREACHABLE_RANK);
        if(hotRanks.size()<1024)hotRanks.put(recipe,rank);
        return rank;
    }

    private int calculateRecipeRank(RecipeSpec<CraftResource> recipe) {
        return calculateRecipeRank(recipe, resourceRanks);
    }

    // Sort only candidates that survive the existing reachability rule. A replay
    // can reach the same output with a different stock: never share scores across states.
    private List<RecipeSpec<CraftResource>> orderedRecipes(List<RecipeSpec<CraftResource>> all,
                                                            State state, long remaining) {
        if (all.size() < 2) return all;
        var eligible = new ArrayList<RecipeSpec<CraftResource>>(all.size());
        for (var recipe : all)
            if (recipeRank(recipe) < UNREACHABLE_RANK) eligible.add(recipe);
        if (eligible.isEmpty()) eligible.addAll(all);
        if (eligible.size() < 2) return eligible;
        var scores = eligible.size() >= 6
                ? new java.util.IdentityHashMap<RecipeSpec<CraftResource>, Integer>() : null;
        eligible.sort((a, b) -> {
            int order = Integer.compare(recipeRank(a), recipeRank(b));
            if (order != 0) return order;
            int left = scores == null ? stockedIngredientGroups(a, state)
                    : scores.computeIfAbsent(a, recipe -> stockedIngredientGroups(recipe, state));
            int right = scores == null ? stockedIngredientGroups(b, state)
                    : scores.computeIfAbsent(b, recipe -> stockedIngredientGroups(recipe, state));
            order = Integer.compare(right, left);
            if (order != 0) return order;
            order = Long.compare(ceilDiv(remaining, a.outputCount()), ceilDiv(remaining, b.outputCount()));
            return order != 0 ? order : a.id().compareTo(b.id());
        });
        return eligible;
    }

    private int stockedIngredientGroups(RecipeSpec<CraftResource> recipe, State state) {
        int stocked = 0;
        for (IngredientGroup group : groupsFor(recipe)) {
            for (var resource : group.alternatives()) {
                if (state.stock(resource) > 0) {
                    stocked++;
                    break;
                }
            }
        }
        return stocked;
    }

    private boolean searchExhausted() {
        dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        if(replayBudget!=null) {
            if(replayBudget.cancelled.get())throw new java.util.concurrent.CancellationException();
            if(replayBudget.remaining()==0){budgetExhausted=true;stopReason="visit_limit";}
            if(System.nanoTime()>=replayBudget.deadline){budgetExhausted=true;stopReason="time_limit";}
        }
        if(visits >= options.maxVisits()){budgetExhausted=true;stopReason="visit_limit";}
        if(System.nanoTime() >= deadlineNanos){budgetExhausted=true;stopReason="time_limit";}
        if(!budgetExhausted&&stallNanos>0&&System.nanoTime()-lastProgressNanos>stallNanos) {
            budgetExhausted=true;
            stopReason="stalled";
            stalledOut=true;
        }
        return budgetExhausted;
    }

    // S14. Private to this request, shared by replay workers via immutable
    // snapshots. Never reuse a result across graphs, external pins or orders.
    private record BranchSite(CraftResource target,long amount,List<PathFrame> path,String group) {}
    private record Transition(State input,State output,Node node,int cost) {}
    private record ComponentWork(CycleStructure structure,CycleChoiceGuards guards,int cost) {}
    private static final class ReplaySlices {
        final java.util.concurrent.ConcurrentHashMap<CycleStructureKey,ComponentWork> components=new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.concurrent.ConcurrentHashMap<SeedProblem,Integer> failedSeeds=new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.concurrent.ConcurrentHashMap<LeafKey,Node> terminals=new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.concurrent.ConcurrentHashMap<Map<CraftResource,Long>,ReplaySlices> restarts=new java.util.concurrent.ConcurrentHashMap<>();
        volatile List<RecipeSpec<CraftResource>> catalog;
        final java.util.concurrent.ConcurrentHashMap<BranchSite,Transition> branches=new java.util.concurrent.ConcurrentHashMap<>();
    }
    private ReplaySlices slices;
    private int branchBarrier;
    private long incrementalHits,negativeHits,componentLeaves,savedWork;
    public long s14(){return incrementalHits;}
    public long s13(){return negativeHits;}
    public long s12(){return componentLeaves;}
    public long savedVisits(){return savedWork;}

    // available stock alone does not identify a branch. Preserve the incoming
    // execution prefix, exact finite-use lanes and the order of shortage keys.
    private static boolean sameAllocation(State a,State b) {
        return a.baseStock==b.baseStock && a.steps.size()==b.steps.size()
                && a.cycleBoundaries==b.cycleBoundaries && a.missingTotal==b.missingTotal
                && a.stockChanges.equals(b.stockChanges) && a.missing.equals(b.missing)
                && java.util.Arrays.equals(a.missing.keySet().toArray(),b.missing.keySet().toArray())
                && a.seedComponents.equals(b.seedComponents) && a.seedReserves.equals(b.seedReserves)
                && a.finiteUses.snapshot().equals(b.finiteUses.snapshot()) && a.steps.equals(b.steps);
    }

    // A hit saves physical work, not logical budget. Leave the last visit
    // available for the original cutoff checks; a racing worker can consume it.
    private boolean payWork(int cost) {
        if(cost<1 || visits>=options.maxVisits()-cost || searchExhausted())return false;
        if(replayBudget!=null && !replayBudget.reserve(cost))return false;
        visits+=cost;
        savedWork+=cost;
        return true;
    }

    private Attempt replayBranch(CraftResource target,long requested,State entry,State copy,
            List<PathFrame> path,String group) {
        int depth=path.size();
        // Every descendant choice uses an extension of this occurrence path.
        // Once past the deepest generated pin, no descendant can change route.
        if(depth<=pinDepth || depth>16 || (depth>4 && depth%3!=0)
                || recordingReplayDelta!=0 || entry.steps.size()>192
                || recipesByOutput.getOrDefault(target,List.of()).isEmpty()
                || entry.stock(target)>=requested || searchExhausted())
            return resolve(target,requested,copy,path,group);
        var site=new BranchSite(target,requested,path,group);
        var memo=slices.branches.get(site);
        if(memo!=null && sameAllocation(memo.input(),entry) && payWork(memo.cost())) {
            if(memo.output().missingTotal>entry.missingTotal)negativeHits++;
            incrementalHits++;
            return Attempt.succeeded(memo.output().copy(),memo.node());
        }
        int fence=branchBarrier, start=visits;
        String stop=stopReason;
        Attempt result=resolve(target,requested,copy,path,group);
        int cost=visits-start;
        // Never skip a structural cache mutation, deferred node or budget cut.
        if(fence==branchBarrier && cost>=3 && cost<=2048 && result.successful()
                && result.state().steps.size()<=256 && stop.equals(stopReason)
                && !budgetExhausted && !containsDeferred(result.node()) && !searchExhausted()
                && slices.branches.size()<192 && (result.state().missingTotal>entry.missingTotal
                        ? failureMemory:localReplayReuse))
            slices.branches.putIfAbsent(new BranchSite(target,requested,List.copyOf(path),group),
                    new Transition(entry.copy(),result.state().copy(),result.node(),cost));
        return result;
    }

    private record LeafKey(CraftResource item,String group,long requested,long used) {}
    private boolean restarted;
    // Singleton inputs need no sorting or sibling trial. Reuse only a final
    // leaf with no seed reservation/ancestor interaction. Recompute the live
    // debit on every use, including shortages and partially supplied requests.
    private Attempt terminal(String group,List<CraftResource> alternatives,long requested,
            State state,List<PathFrame> path) {
        CraftResource item=alternatives.getFirst();
        if(options.cyclicResources().contains(item) || recipeOverrides.containsKey(item)
                || path.size()==1 && JeiSelectionPlanning.isTarget(path.getFirst().resource())
                || BeeResources.predicate(item))return null;
        long used=Math.min(state.stock(item),requested);
        boolean cut=prunedResources.contains(item);
        if(used<requested && !cut && !recipesByOutput.getOrDefault(item,List.of()).isEmpty())return null;
        for(var ancestor:path)if(ancestor.resource().equals(item))return null;
        if(searchExhausted())return null;
        var key=new LeafKey(item,group,requested,used);
        Node node=slices.terminals.get(key);
        if(node==null) {
            node=new Node(item,requested,BeeResources.amount(initialStock,item),used,requested-used,0,0,"",
                    group,alternatives,recipeOptionsByOutput.getOrDefault(item,List.of()),List.of(),false,cut,false);
            if(slices.terminals.size()<2048)slices.terminals.putIfAbsent(key,node);
        } else incrementalHits++;
        state.removeStock(item,used);
        if(requested>used)state.addMissing(item,requested-used);
        return Attempt.succeeded(state,node);
    }

    private Attempt resolveAlternative(
            String key, List<CraftResource> alternatives, long amount,
            State state, List<PathFrame> path, long operations, Map<CraftResource, Long> capacities,
            Map<CraftResource,Long> rawReservations,List<RawDemand> quantityBounds) {
        boolean singleton=slices!=null && (candidateReplay || restarted) && alternatives.size()==1;
        if(singleton && capacities.getOrDefault(alternatives.getFirst(),1L)==1L) {
            var leaf=terminal(key,alternatives,safeMultiply(amount,operations),state,path);
            if(leaf!=null)return leaf;
        }
        List<CraftResource> candidates;
        if(singleton)candidates=alternatives;
        else {
            CraftResource preferred = ingredientChoice(key,path);
            if (preferred != null && !alternatives.contains(preferred)) preferred = null;
            candidates = new ArrayList<>(alternatives);
            boolean worldLightningGroup=amount==1&&alternatives.size()==2&&alternatives.contains(LightningConditions.HIGH)
                    &&capacities.getOrDefault(LightningConditions.HIGH,1L)==32
                    &&capacities.getOrDefault(LightningConditions.CHARGED_SNOWBALL,1L)==32;
            Comparator<CraftResource> candidateOrder=Comparator
                    .comparingLong((CraftResource item) -> state.stock(item)).reversed()
                    .thenComparing(item -> options.manual() && recipeOverrides.containsKey(item) ? 0 : 1)
                    .thenComparing(item -> recipesByOutput.containsKey(item) ? 0 : 1)
                    .thenComparingInt(item -> resourceRanks.getOrDefault(item, UNREACHABLE_RANK))
                    .thenComparing(CraftResource::wire);
            if(worldLightningGroup){
                long hvStock=state.stock(LightningConditions.HIGH),conditions=ceilDiv(operations,32);
                candidateOrder=Comparator.comparingInt((CraftResource item)->LightningConditions.planningPriority(
                        alternatives,item,hvStock,conditions,true)).thenComparing(candidateOrder);
            }
            candidates.sort(candidateOrder);
            // Prefer alternatives that can actually be obtained: a candidate without a reachability
            // rank (and without stock) is underivable from the current stock, so a branch through it
            // can only fail. Keep the original list when every candidate is underivable, so the
            // "missing" report still names the intended ingredient.
            if (!options.manual() && !options.fixed() && !options.partial() && !resourceRanks.isEmpty()
                    && candidates.size() > 1) {
                var derivable = candidates.stream().filter(resourceRanks::containsKey).toList();
                if (!derivable.isEmpty() && trialEnabled()) candidates = derivable;
            }
            if (preferred != null) {
                candidates = candidates.stream()
                        .filter(preferred::equals).toList();
            } else if (options.fixed() && candidates.size() > 1) {
                candidates = List.of();
            } else {
                if(!quantityBounds.isEmpty())
                    candidates=filterRawDemand(candidates,amount,operations,state,quantityBounds);
                if(!rawReservations.isEmpty())
                    candidates=reserveRawTail(candidates,amount,operations,state,rawReservations);
                if(capacities.values().stream().allMatch(capacity->capacity==1L))
                    candidates=filterTagExclusive(alternatives,candidates,state);
                if(capacities.values().stream().allMatch(capacity->capacity==1L))
                    candidates=filterVariantSets(alternatives,candidates,state);
                if(candidates.size()>MAX_ALTERNATIVE_BRANCHES)
                    candidates=List.copyOf(candidates.subList(0,MAX_ALTERNATIVE_BRANCHES));
            }
        }
        Attempt best = null;
        Attempt bestFailure = null;
        for (CraftResource alternative : candidates) {
            long capacity = capacities.getOrDefault(alternative, 1L);
            long requested = safeMultiply(amount, ceilDiv(operations, capacity));
            State candidateState = state.copy();
            long reused = 0;
            if (capacity > 1 && capacity < Long.MAX_VALUE) {
                long fresh = candidateState.finiteUses.acquire(alternative, capacity, amount, operations, path.toString());
                reused = Math.max(0, requested - fresh);
                requested = fresh;
            }
            Attempt result = slices!=null && candidateReplay && capacity==1
                    ? replayBranch(alternative,requested,state,candidateState,path,key)
                    : resolve(alternative,requested,candidateState,path,key);
            if (!options.fixed() && !recipeOverrides.containsKey(alternative)
                    && result.successful() && introducesAncestorSeed(state, result.state(), path)) {
                // A reversible chain such as plate -> block -> plate has reached
                // back into its parent path. The useful boundary is the direct
                // input (the block), not the repeated plate at the bottom. Treat
                // that boundary as a base material so the UI tells the player
                // exactly what must exist in ME storage to start the chain.
                State boundaryState = state.copy();
                long availableSeed = Math.min(requested, boundaryState.stock(alternative));
                boundaryState.removeStock(alternative, availableSeed);
                boundaryState.addMissing(alternative, requested - availableSeed);
                boundaryState.cycleBoundaries++;
                result = Attempt.succeeded(boundaryState, new Node(
                        alternative, requested, initialStock.getOrDefault(alternative, 0L),
                        availableSeed, requested - availableSeed, 0, 0, "", "", List.of(),
                        recipesByOutput.getOrDefault(alternative, List.of()).stream()
                                .map(RecipeSpec::id).toList(),
                        List.of(), true, false, false));
            }
            Node decorated = result.node().withIngredient(key, alternatives);
            if (reused > 0) decorated = new Node(decorated.item(), safeAdd(decorated.required(), reused),
                    decorated.available(), safeAdd(decorated.stockUsed(), reused), decorated.missing(),
                    decorated.operations(), decorated.outputPerCraft(), decorated.recipeId(), key, alternatives,
                    decorated.recipeOptions(), decorated.children(), decorated.cycle(), decorated.pruned(), decorated.deferred());
            result = new Attempt(result.successful(), result.state(), decorated);
            boolean usesCycleBoundary = result.successful()
                    && result.state().cycleBoundaries > state.cycleBoundaries;
            if (result.successful() && (options.manual()
                    ? !usesCycleBoundary && !containsDeferred(result.node())
                    : options.partial() && !usesCycleBoundary || !containsDeferred(result.node()))) {
                return result;
            }
            if (result.successful()
                    && (best == null || compare(result.state(), alternative.wire(),
                            best.state(), best.node().item().wire()) < 0)) {
                best = result;
            } else if (!result.successful()
                    && (bestFailure == null || visibleNodes(result.node()) > visibleNodes(bestFailure.node()))) {
                bestFailure = result;
            }
        }
        if (best != null) {
            return best;
        }
        if (bestFailure != null) return bestFailure;
        CraftResource fallback = candidates.isEmpty() ? alternatives.getFirst() : candidates.getFirst();
        return Attempt.failed(cycleNode(fallback, safeMultiply(amount,
                ceilDiv(operations, capacities.getOrDefault(fallback, 1L)))).withIngredient(key, alternatives));
    }

    private record RawDemand(Set<CraftResource> resources,long perOperation) {}
    /** Necessary allocation bounds for an entirely consumed, uncraftable raw recipe.
     * A suffix group whose alternatives lie inside S must consume its full amount
     * from S. Check each suffix alternative set and their union, without solving
     * allocation or changing diagnostic behavior when every candidate is short. */
    private List<List<RawDemand>> rawDemandBounds(RecipeSpec<CraftResource> recipe,List<IngredientGroup> groups) {
        if(groups.size()<2 || groups.size()>32 || !recipe.byproducts().isEmpty()
                || recipe.ingredients().stream().anyMatch(RecipeSpec.IngredientSpec::reusable)
                || groups.stream().anyMatch(g->g.alternatives().size()>64
                    || g.alternativeUses().values().stream().anyMatch(c->c!=1L)
                    || g.alternatives().stream().anyMatch(r->recipesByOutput.containsKey(r))))return List.of();
        if(groups.stream().flatMap(g->g.alternatives().stream()).distinct().limit(129).count()>128)return List.of();
        var result=new ArrayList<List<RawDemand>>();
        for(int i=0;i<groups.size();i++) {
            dev.recursivecraft.planner.PlanningWorkSession.checkpoint();
            if(searchExhausted())return List.of();
            var suffix=groups.subList(i+1,groups.size());
            var sets=new java.util.LinkedHashSet<Set<CraftResource>>();
            var union=new HashSet<CraftResource>();
            for(var g:suffix){sets.add(Set.copyOf(g.alternatives()));union.addAll(g.alternatives());}
            if(!union.isEmpty())sets.add(Set.copyOf(union));
            var bounds=new ArrayList<RawDemand>();
            for(var set:sets) {
                long demand=0;
                for(var g:suffix)if(set.containsAll(g.alternatives()))
                    demand=demand>Long.MAX_VALUE-g.amount()?Long.MAX_VALUE:demand+g.amount();
                bounds.add(new RawDemand(set,demand));
            }
            result.add(List.copyOf(bounds));
        }
        return List.copyOf(result);
    }
    private List<CraftResource> filterRawDemand(List<CraftResource> candidates,long amount,long operations,
            State state,List<RawDemand> bounds) {
        if(candidates.size()<2)return candidates;
        long consumed=safeMultiply(amount,operations);
        var fitting=new ArrayList<CraftResource>();
        for(var resource:candidates) {
            if(searchExhausted())return candidates;
            if(state.stock(resource)<consumed)continue;
            boolean feasible=true;
            for(var bound:bounds) {
                // Compare against remaining demand instead of summing inventories:
                // several valid long-valued stocks may have an overflowing union.
                // Saturation only weakens this necessary bound; actual individual
                // demands and consumption still use exact checked arithmetic.
                long unmet=bound.perOperation()>Long.MAX_VALUE/operations
                        ?Long.MAX_VALUE:bound.perOperation()*operations;
                for(var r:bound.resources()) {
                    long available=state.stock(r)-(r.equals(resource)?consumed:0);
                    if(available>=unmet){unmet=0;break;}
                    unmet-=available;
                }
                if(unmet>0){feasible=false;break;}
            }
            if(feasible)fitting.add(resource);
        }
        if(fitting.isEmpty())return candidates;
        quantityBoundPruned[0]+=candidates.size()-fitting.size();
        return List.copyOf(fitting);
    }
    private record RawTailReservation(int groupIndex, Map<CraftResource,Long> perOperation) {}
    private static final RawTailReservation NO_RAW_TAIL=new RawTailReservation(-1,Map.of());

    /**
     * Only the last flexible raw group can be constrained: every subsequent input must be
     * an exact consumed raw resource. No producer, tag, tool, cycle or byproduct can change
     * the suffix balance. Keep the original group/display order and never edit real stock.
     */
    private RawTailReservation rawTailReservation(RecipeSpec<CraftResource> recipe,List<IngredientGroup> groups) {
        if(groups.size()<2 || groups.stream().noneMatch(group->group.alternatives().size()>1)
                || recipe.ingredients().stream().anyMatch(RecipeSpec.IngredientSpec::reusable))
            return NO_RAW_TAIL;
        var reserved=new HashMap<CraftResource,Long>();
        for(int i=groups.size()-1;i>=0;i--) {
            var group=groups.get(i);
            if(group.alternativeUses().values().stream().anyMatch(capacity->capacity!=1L))return NO_RAW_TAIL;
            if(group.alternatives().size()>1) {
                if(reserved.isEmpty() || group.alternatives().stream().noneMatch(reserved::containsKey)
                        || group.alternatives().stream().anyMatch(r->!recipesByOutput.getOrDefault(r,List.of()).isEmpty()))
                    return NO_RAW_TAIL;
                return new RawTailReservation(i,Map.copyOf(reserved));
            }
            var resource=group.alternatives().getFirst();
            if(!recipesByOutput.getOrDefault(resource,List.of()).isEmpty())return NO_RAW_TAIL;
            reserved.merge(resource,group.amount(),RecipeTreePlanner::safeAdd);
        }
        return NO_RAW_TAIL;
    }

    private List<CraftResource> reserveRawTail(List<CraftResource> candidates,long amount,long operations,
            State state,Map<CraftResource,Long> perOperation) {
        var reserved=new HashMap<CraftResource,Long>();
        for(var entry:perOperation.entrySet()) {
            long needed=safeMultiply(entry.getValue(),operations);
            // Preserve diagnostic search when the mandatory suffix is already short.
            if(state.stock(entry.getKey())<needed)return candidates;
            reserved.put(entry.getKey(),needed);
        }
        long needed=safeMultiply(amount,operations);
        var fitting=candidates.stream().filter(resource->state.stock(resource)>=needed
                && state.stock(resource)-needed>=reserved.getOrDefault(resource,0L)).toList();
        if(fitting.isEmpty())return candidates;
        rawQuantityCandidatesPruned[0]+=candidates.size()-fitting.size();
        return fitting;
    }

    private static boolean introducesAncestorSeed(
            State before, State after, List<PathFrame> path) {
        if (after == null || path.isEmpty()) return false;
        return AncestorSeedBoundary.introduced(before.missing, after.missing,
                path.stream().map(PathFrame::resource).toList());
    }

    private ResourceLocation recipeChoice(CraftResource resource,List<PathFrame> path,String incoming) {
        var saved=recipeOverrides.get(resource);
        return saved!=null || occurrenceRecipeOverrides.isEmpty() || absentSlot(path.size(),resource.wire(),true)
                ? saved : occurrenceRecipeOverrides.get(recipeOccurrenceKey(pathKeys(path),resource,incoming));
    }
    /** Short paths cost less with the original UUID call; only deep recursion amortizes a prefix. */
    private boolean belowPins(int depth) {
        if(depth<=pinDepth)return false;
        if(collectingCycleGuards!=null)
            collectingCycleGuards.skippedDepth=Math.min(collectingCycleGuards.skippedDepth,depth);
        return true;
    }
    private OccurrenceKeyPath cycleAddress(List<PathFrame> path) {
        return (recipeBits!=-1L && ingredientBits!=-1L) || path.size()>pinDepth || !incrementalOccurrencePaths || path.size()<4
                || occurrenceRecipeOverrides.isEmpty()&&occurrenceIngredientOverrides.isEmpty()
                ?null:OccurrenceKeyPath.of(pathKeys(path));
    }
    private ResourceLocation cycleRecipeChoice(CraftResource resource,List<PathFrame> path,String incoming,OccurrenceKeyPath address) {
        var saved=recipeOverrides.get(resource);
        if(saved!=null || occurrenceRecipeOverrides.isEmpty() || belowPins(path.size())
                || absentSlot(path.size(),resource.wire(),true))return saved;
        String key=address==null?recipeOccurrenceKey(pathKeys(path),resource,incoming)
                :address.key(RECIPE_OCCURRENCE_PREFIX,resource.wire()+"\u001d"+incoming);
        var selected=occurrenceRecipeOverrides.get(key);
        if(collectingCycleGuards!=null && collectingCycleGuards.canRecord()) {
            collectingCycleGuards.recipeKeys.add(key);
            if(selected!=null)collectingCycleGuards.recipes.put(key,selected);
        }
        return selected;
    }
    private CraftResource cycleIngredientChoice(String group,List<PathFrame> path,OccurrenceKeyPath address) {
        var saved=ingredientOverrides.get(group);
        if(saved!=null || occurrenceIngredientOverrides.isEmpty() || belowPins(path.size())
                || absentSlot(path.size(),group,false))return saved;
        String key=address==null?ingredientOccurrenceKey(pathKeys(path),group)
                :address.key(INGREDIENT_OCCURRENCE_PREFIX,group);
        var selected=occurrenceIngredientOverrides.get(key);
        if(collectingCycleGuards!=null && collectingCycleGuards.canRecord()) {
            collectingCycleGuards.ingredientKeys.add(key);
            if(selected!=null)collectingCycleGuards.ingredients.put(key,selected);
        }
        return selected;
    }
    private CraftResource ingredientChoice(String key,List<PathFrame> path) {
        var saved=ingredientOverrides.get(key);
        return saved!=null || occurrenceIngredientOverrides.isEmpty() || absentSlot(path.size(),key,false)
                ? saved : occurrenceIngredientOverrides.get(ingredientOccurrenceKey(pathKeys(path),key));
    }
    private List<IngredientGroup> groupsFor(RecipeSpec<CraftResource> recipe) {
        // Catalog-only immutable values; no stock, chosen alternatives, seed floors or
        // search results are shared. The four retained graphs bound cache lifetime;
        // lazy population avoids preprocessing unrelated recipes on first preview.
        return lazyGroups.computeIfAbsent(recipe, r -> sharedIngredientStructure
                ? graph.groups().computeIfAbsent(r, key -> groupIngredients(key.ingredients(),graph.domains()))
                : groupIngredients(r.ingredients(),null));
    }

    private List<String> inputKeysFor(RecipeSpec<CraftResource> recipe) {
        return lazyInputKeys.computeIfAbsent(recipe, r -> sharedIngredientStructure
                ? graph.inputKeys().computeIfAbsent(r, RecipeTreePlanner::compileInputKeys)
                : compileInputKeys(r));
    }
    private static List<String> compileInputKeys(RecipeSpec<CraftResource> recipe) {
        return recipe.ingredients().stream().map(RecipeSpec.IngredientSpec::alternatives)
                .map(RecipeTreePlanner::normalizedAlternatives).map(RecipeTreePlanner::ingredientKey).toList();
    }

    private static List<IngredientGroup> groupIngredients(
            List<RecipeSpec.IngredientSpec<CraftResource>> ingredients,Domains domains) {
        Map<String, MutableGroup> grouped = new LinkedHashMap<>();
        for (RecipeSpec.IngredientSpec<CraftResource> ingredient : ingredients) {
            var normalized = normalizedAlternatives(ingredient.alternatives());
            var ordered = domains==null ? normalized : domains.intern(normalized);
            // The same item may be both a consumed reagent and a finite-use fuel/tool.
            // Keep distinct use profiles separate while retaining the public alternative-choice key.
            String key = ingredientKey(ordered) + (ordered.size() == 1 ? "#uses=" + ingredient.usesFor(ordered.getFirst()) : "");
            MutableGroup group = grouped.computeIfAbsent(key, ignored -> new MutableGroup(ordered));
            group.amount = safeAdd(group.amount, ingredient.amount());
            group.usesPerUnit = Math.min(group.usesPerUnit, ingredient.usesPerUnit());
            for (CraftResource alternative : ordered)
                group.alternativeUses.merge(alternative, ingredient.usesFor(alternative), Math::min);
        }
        return grouped.entrySet().stream()
                .map(entry -> new IngredientGroup(
                        ingredientKey(entry.getValue().alternatives), entry.getValue().alternatives,
                        entry.getValue().amount, entry.getValue().usesPerUnit, Map.copyOf(entry.getValue().alternativeUses)))
                .toList();
    }

    private static SelfGrowth selfGrowth(
            CraftResource target, RecipeSpec<CraftResource> recipe,
            List<IngredientGroup> groups) {
        IngredientGroup seed = null;
        for (IngredientGroup group : groups) {
            // Only exact, consumed self-inputs are safe to treat as a seed. A tag
            // that merely happens to include the output still represents a real
            // alternative choice, and reusable tools are not consumed per craft.
            if (group.alternativeUses().getOrDefault(target, 1L) == 1
                    && group.alternatives().size() == 1
                    && group.alternatives().getFirst().equals(target)) {
                seed = group;
                break;
            }
        }
        if (seed == null || !ProductiveSelfLoop.supported(recipe.outputCount(), seed.amount())) return null;
        return new SelfGrowth(seed.key(), seed.amount(), recipe.outputCount() - seed.amount());
    }

    private static List<CraftResource> normalizedAlternatives(List<CraftResource> alternatives) {
        return alternatives.stream().distinct()
                .sorted().toList();
    }

    public static String ingredientKey(List<CraftResource> alternatives) {
        String joined = alternatives.stream().map(CraftResource::wire)
                .sorted().collect(java.util.stream.Collectors.joining(";"));
        return "ingredient:" + UUID.nameUUIDFromBytes(joined.getBytes(StandardCharsets.UTF_8));
    }

    /** Stable identifier for a selected recipe at one concrete tree occurrence. */
    public static String recipeOccurrenceKey(
            List<String> ancestry, CraftResource target, String incomingIngredientKey) {
        return occurrenceKey(RECIPE_OCCURRENCE_PREFIX, ancestry,
                target.wire() + "\u001d" + incomingIngredientKey);
    }

    /** Stable identifier for a tag/alternative choice at one concrete tree occurrence. */
    public static String ingredientOccurrenceKey(List<String> ancestry, String ingredientKey) {
        return occurrenceKey(INGREDIENT_OCCURRENCE_PREFIX, ancestry, ingredientKey);
    }

    /** One ancestry element, shared by the speculative and validating planners. */
    public static String occurrenceFrame(CraftResource resource, String recipeId) {
        return resource.wire() + "@" + recipeId;
    }

    private static List<String> pathKeys(List<PathFrame> path) {
        return path.stream().map(frame -> occurrenceFrame(frame.resource(), frame.recipeId())).toList();
    }

    private static String occurrenceKey(String prefix, List<String> ancestry, String leaf) {
        String joined = String.join("\u001f", ancestry) + "\u001e" + leaf;
        return prefix + UUID.nameUUIDFromBytes(joined.getBytes(StandardCharsets.UTF_8));
    }

    private Node cycleNode(CraftResource item, long requested) {
        return new Node(item, requested, initialStock.getOrDefault(item, 0L), 0, requested,
                0, 0, "", "", List.of(),
                recipesByOutput.getOrDefault(item, List.of()).stream().map(RecipeSpec::id).toList(),
                List.of(), true, false, false);
    }

    private static boolean containsDeferred(Node node) {
        if (node.deferred()) return true;
        for (Node child : node.children()) {
            if (containsDeferred(child)) return true;
        }
        return false;
    }

    private static int compare(State left, String leftKey, State right, String rightKey) {
        int feasible=Boolean.compare(!left.missing.isEmpty(),!right.missing.isEmpty());
        if(feasible!=0)return feasible;
        int boundaries = Integer.compare(left.cycleBoundaries, right.cycleBoundaries);
        if (boundaries != 0) return boundaries;
        int missing = dev.recursivecraft.planner.PlanQuality.compareMissing(left.missing, right.missing);
        if (missing != 0) return missing;
        int steps = Integer.compare(left.steps.size(), right.steps.size());
        if (steps != 0) return steps;
        return leftKey.compareTo(rightKey);
    }

    private static int visibleNodes(Node node) {
        int count = 1;
        for (Node child : node.children()) count += visibleNodes(child);
        return count;
    }

    private static long ceilDiv(long value, long divisor) {
        return 1 + (value - 1) / divisor;
    }

    private static long safeAdd(long left, long right) {
        return Math.addExact(left, right);
    }

    private static long safeMultiply(long left, long right) {
        return Math.multiplyExact(left, right);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private static boolean sameRecipeFile(String recipeId, ResourceLocation preferred) {
        ResourceLocation actual = ResourceLocation.tryParse(recipeId);
        if (actual == null || !actual.getNamespace().equals(preferred.getNamespace())) return false;
        String actualPath = actual.getPath();
        String preferredPath = preferred.getPath();
        int actualSlash = actualPath.lastIndexOf('/');
        int preferredSlash = preferredPath.lastIndexOf('/');
        return actualPath.substring(actualSlash + 1).equals(preferredPath.substring(preferredSlash + 1));
    }

    public record Options(
            int maxDepth, int maxVisits, long maxNanos, boolean fixed,
            Set<CraftResource> cyclicResources, boolean partial, int visibleDepth,
            Set<CraftResource> expandedResources, boolean manual, boolean ignoreComponents, boolean reserveSeeds) {
        public Options(int maxDepth, int maxVisits, long maxNanos, boolean fixed,
                Set<CraftResource> cyclicResources, boolean partial, int visibleDepth,
                Set<CraftResource> expandedResources, boolean manual, boolean ignoreComponents) {
            this(maxDepth,maxVisits,maxNanos,fixed,cyclicResources,partial,visibleDepth,expandedResources,manual,ignoreComponents,false);
        }
        public Options withSeedReservation(boolean reserve) {
            return new Options(maxDepth,maxVisits,maxNanos,fixed,cyclicResources,partial,visibleDepth,
                    expandedResources,manual,ignoreComponents,reserve);
        }
        public Options(int maxDepth, int maxVisits, long maxNanos, boolean fixed,
                Set<CraftResource> cyclicResources, boolean partial, int visibleDepth, Set<CraftResource> expandedResources) {
            this(maxDepth,maxVisits,maxNanos,fixed,cyclicResources,partial,visibleDepth,expandedResources,false,false);
        }
        public Options(int maxDepth, int maxVisits, long maxNanos, boolean fixed,
                Set<CraftResource> cyclicResources, boolean partial, int visibleDepth,
                Set<CraftResource> expandedResources, boolean manual) {
            this(maxDepth,maxVisits,maxNanos,fixed,cyclicResources,partial,visibleDepth,expandedResources,manual,false);
        }
        public Options withManual(boolean manual) {
            return new Options(maxDepth,manual ? Integer.MAX_VALUE : maxVisits,
                    manual ? 0L : maxNanos,fixed,cyclicResources,partial,visibleDepth,expandedResources,manual,ignoreComponents,reserveSeeds);
        }
        public Options withIgnoreComponents(boolean ignore) {
            return new Options(maxDepth,maxVisits,maxNanos,fixed,cyclicResources,partial,visibleDepth,
                    expandedResources,manual,ignore,reserveSeeds);
        }
        public Options {
            if (maxDepth < 1 || maxVisits < 1) throw new IllegalArgumentException("invalid planning limits");
            cyclicResources = Set.copyOf(cyclicResources);
            expandedResources = Set.copyOf(expandedResources);
        }

        public static Options automatic(Set<CraftResource> cyclicResources) {
            return new Options(MAX_DEPTH, MAX_VISITS, 2_000_000_000L, false, cyclicResources,
                    false, Integer.MAX_VALUE, Set.of());
        }

        public static Options client(Set<CraftResource> cyclicResources) {
            return new Options(128, dev.recursivecraft.planner.PlanningWorkSession.active()?1_048_576:262_144, dev.recursivecraft.planner.PlanningWorkSession.active()?0L:30_000_000_000L, false, cyclicResources,
                    false, Integer.MAX_VALUE, Set.of());
        }

        public static Options fixedValidation(Set<CraftResource> cyclicResources) {
            return new Options(128, dev.recursivecraft.planner.PlanningWorkSession.active()?524_288:131_072, dev.recursivecraft.planner.PlanningWorkSession.active()?0L:1_000_000_000L, true, cyclicResources,
                    false, Integer.MAX_VALUE, Set.of());
        }

        public static Options partial(
                Set<CraftResource> cyclicResources, int visibleDepth,
                Set<CraftResource> expandedResources, boolean fixed) {
            return new Options(128, fixed ? 16_384 : 32_768,
                    dev.recursivecraft.planner.PlanningWorkSession.active()?0L:fixed ? 500_000_000L : 1_000_000_000L, fixed, cyclicResources,
                    true, Math.max(1, visibleDepth), expandedResources);
        }

        public static Options preferredPreview(Set<CraftResource> cyclicResources,
                Set<CraftResource> preferredResources) {
            return new Options(128, 8_192,
                    dev.recursivecraft.planner.PlanningWorkSession.active() ? 0L : 1_000_000_000L,
                    false, cyclicResources, true, 1, preferredResources);
        }
    }

    public record Result(
            boolean successful, boolean complete, Map<CraftResource, Long> missing,
            List<SelectedStep> steps, Node root,String stopReason,Map<CraftResource,Long> seedReserves) {
        public Result { seedReserves=Map.copyOf(seedReserves); }
        public Result(boolean successful,boolean complete,Map<CraftResource,Long> missing,List<SelectedStep> steps,Node root,String stopReason) {
            this(successful,complete,missing,steps,root,stopReason,Map.of());
        }
        public Result(boolean successful,boolean complete,Map<CraftResource,Long> missing,List<SelectedStep> steps,Node root) {
            this(successful,complete,missing,steps,root,"");
        }
    }

    public record SelectedStep(
            String recipeId,
            CraftResource output,
            long operations,
            long produced,
            List<CraftResource> selectedIngredients) {
        public SelectedStep {
            selectedIngredients = List.copyOf(selectedIngredients);
        }
    }

    public record Node(
            CraftResource item,
            long required,
            long available,
            long stockUsed,
            long missing,
            long operations,
            long outputPerCraft,
            String recipeId,
            String ingredientKey,
            List<CraftResource> alternatives,
            List<String> recipeOptions,
            List<Node> children,
            boolean cycle,
            boolean pruned,
            boolean deferred) {
        public Node {
            alternatives = List.copyOf(alternatives);
            recipeOptions = List.copyOf(recipeOptions);
            children = List.copyOf(children);
        }

        Node withIngredient(String key, List<CraftResource> choices) {
            return new Node(item, required, available, stockUsed, missing, operations, outputPerCraft,
                    recipeId, key, choices, recipeOptions, children, cycle, pruned, deferred);
        }
    }

    private record Attempt(boolean successful, State state, Node node) {
        static Attempt succeeded(State state, Node node) {
            return new Attempt(true, state, node);
        }

        static Attempt failed(Node node) {
            return new Attempt(false, null, node);
        }
    }

    private static final class StepHistory extends java.util.AbstractList<SelectedStep> {
        private record Link(SelectedStep step, Link previous) {}
        private Link tail;
        private int size;
        StepHistory() {}
        StepHistory(StepHistory source) { tail=source.tail;size=source.size; }
        @Override public int size(){return size;}
        @Override public boolean add(SelectedStep step){tail=new Link(step,tail);size++;return true;}
        List<SelectedStep> since(StepHistory before) {
            var suffix=new java.util.ArrayDeque<SelectedStep>();
            Link link=tail;
            for(int added=size-before.size;added>0;added--,link=link.previous()) {
                suffix.addFirst(link.step());
            }
            return List.copyOf(suffix);
        }
        @Override public SelectedStep get(int index){
            java.util.Objects.checkIndex(index,size);Link link=tail;
            for(int i=size-1;i>index;i--)link=link.previous();return link.step();
        }
        @Override public java.util.Iterator<SelectedStep> iterator(){
            var ordered=new java.util.ArrayDeque<SelectedStep>();
            for(Link link=tail;link!=null;link=link.previous())ordered.addFirst(link.step());
            return ordered.iterator();
        }
    }

    private static final class State {
        private final Map<CraftResource, Long> baseStock;
        private final boolean ignoreComponents;
        private final Map<net.minecraft.resources.ResourceLocation, Long> baseItemTotals;
        private final Map<net.minecraft.resources.ResourceLocation, List<CraftResource>> itemVariants;
        private final Map<net.minecraft.resources.ResourceLocation, Long> changedItemTotals = new HashMap<>();
        private final Map<CraftResource, Long> stockChanges = new HashMap<>();
        private final Map<CraftResource, Long> missing = new LinkedHashMap<>();
        private FiniteUsePool finiteUses = new FiniteUsePool();
        private final Map<CraftResource,Long> seedReserves = new HashMap<>();
        private final Set<CraftResource> seedComponents = new HashSet<>();
        private final StepHistory steps;
        private int cycleBoundaries;
        /** Running total of {@link #missing}; kept in sync so scoring never re-sums the map. */
        private long missingTotal;

        State(Map<CraftResource, Long> stock, boolean ignoreComponents) {
            this.baseStock = stock;
            this.ignoreComponents = ignoreComponents;
            if (ignoreComponents) {
                var totals = new HashMap<net.minecraft.resources.ResourceLocation, Long>();
                var variants = new HashMap<net.minecraft.resources.ResourceLocation, List<CraftResource>>();
                stock.forEach((key, amount) -> {
                    if (ItemComponentMode.canIgnore(key)) {
                        totals.merge(key.id(), amount, RecipeTreePlanner::saturatedAdd);
                        variants.computeIfAbsent(key.id(), ignored -> new ArrayList<>()).add(key);
                    }
                });
                variants.replaceAll((id, list) -> list.stream().sorted().toList());
                baseItemTotals = Map.copyOf(totals);
                itemVariants = Map.copyOf(variants);
            } else {
                baseItemTotals = Map.of(); itemVariants = Map.of();
            }
            this.steps = new StepHistory();
        }

        State(State source) {
            inheritAllocations(source);
            baseStock = source.baseStock;
            ignoreComponents = source.ignoreComponents;
            baseItemTotals = source.baseItemTotals;
            itemVariants = source.itemVariants;
            changedItemTotals.putAll(source.changedItemTotals);
            stockChanges.putAll(source.stockChanges);
            missing.putAll(source.missing);
            steps = new StepHistory(source.steps);
            cycleBoundaries = source.cycleBoundaries;
            missingTotal = source.missingTotal;
        }

        void inheritAllocations(State source) {
            finiteUses = new FiniteUsePool(source.finiteUses);
            seedReserves.putAll(source.seedReserves);
            seedComponents.addAll(source.seedComponents);
        }

        long stock(CraftResource resource) {
            return Math.max(0,physicalStock(resource)-seedReserves.getOrDefault(resource,0L));
        }

        long physicalStock(CraftResource resource) {
            if (BeeResources.predicate(resource)) {
                long total=0;
                var keys=new java.util.HashSet<>(baseStock.keySet());keys.addAll(stockChanges.keySet());
                for(var key:keys)if(BeeResources.matches(resource,key))total=saturatedAdd(total,exactStock(key));
                return total;
            }
            if (ignoreComponents && ItemComponentMode.canIgnore(resource)
                    && resource.variant().isEmpty()) {
                return Math.max(0, safeAdd(baseItemTotals.getOrDefault(resource.id(), 0L),
                        changedItemTotals.getOrDefault(resource.id(), 0L)));
            }
            return Math.max(0, safeAdd(baseStock.getOrDefault(resource, 0L),
                    stockChanges.getOrDefault(resource, 0L)));
        }

        long exactStock(CraftResource resource) {
            return Math.max(0, safeAdd(baseStock.getOrDefault(resource, 0L),
                    stockChanges.getOrDefault(resource, 0L)));
        }

        void removeStock(CraftResource resource, long amount) {
            if (amount <= 0) return;
            if (BeeResources.predicate(resource)) {
                var keys=new java.util.HashSet<>(baseStock.keySet());keys.addAll(stockChanges.keySet());
                for(var key:keys.stream().filter(k->BeeResources.matches(resource,k)).sorted().toList()) {
                    long take=Math.min(amount,exactStock(key));
                    if(take>0)stockChanges.merge(key,-take,RecipeTreePlanner::safeAdd);
                    amount-=take;if(amount==0)return;
                }
                stockChanges.merge(resource,-amount,RecipeTreePlanner::safeAdd);return;
            }
            if (ignoreComponents && ItemComponentMode.canIgnore(resource)
                    && resource.variant().isEmpty()) {
                var keys = new java.util.HashSet<CraftResource>(itemVariants.getOrDefault(resource.id(), List.of()));
                keys.addAll(stockChanges.keySet());
                var ordered = keys.stream().filter(key -> ItemComponentMode.matches(resource, key, true))
                        .sorted(java.util.Comparator.comparing((CraftResource key) -> !key.equals(resource))
                                .thenComparing(CraftResource::wire)).toList();
                long remaining = amount;
                for (CraftResource key : ordered) {
                    long available = Math.max(0, safeAdd(baseStock.getOrDefault(key, 0L),
                            stockChanges.getOrDefault(key, 0L)));
                    long taken = Math.min(remaining, available);
                    if (taken > 0) {
                        stockChanges.merge(key, -taken, RecipeTreePlanner::safeAdd);
                        changedItemTotals.merge(resource.id(), -taken, RecipeTreePlanner::safeAdd);
                    }
                    remaining -= taken;
                    if (remaining == 0) return;
                }
                if (remaining > 0) {
                    stockChanges.merge(resource, -remaining, RecipeTreePlanner::safeAdd);
                    changedItemTotals.merge(resource.id(), -remaining, RecipeTreePlanner::safeAdd);
                }
            } else {
                stockChanges.merge(resource, -amount, RecipeTreePlanner::safeAdd);
                if (ignoreComponents && ItemComponentMode.canIgnore(resource))
                    changedItemTotals.merge(resource.id(), -amount, RecipeTreePlanner::safeAdd);
            }
        }

        void addStock(CraftResource resource, long amount) {
            if (amount > 0) {
                stockChanges.merge(resource, amount, RecipeTreePlanner::safeAdd);
                if (ignoreComponents && ItemComponentMode.canIgnore(resource))
                    changedItemTotals.merge(resource.id(), amount, RecipeTreePlanner::safeAdd);
            }
        }

        /** Adds a shortfall; the running total moves by exactly {@code amount} (the map merge). */
        void addMissing(CraftResource resource, long amount) {
            missing.merge(resource, amount, RecipeTreePlanner::safeAdd);
            missingTotal = saturatedAdd(missingTotal, amount);
        }

        long missing() {
            return missingTotal;
        }

        State copy() {
            return new State(this);
        }
    }

    private record IngredientGroup(
            String key, List<CraftResource> alternatives, long amount, long usesPerUnit,
            Map<CraftResource, Long> alternativeUses,boolean allConsumed) {
        IngredientGroup(String key,List<CraftResource> alternatives,long amount,long usesPerUnit,
                Map<CraftResource,Long> alternativeUses) {
            this(key,alternatives,amount,usesPerUnit,alternativeUses,
                    alternativeUses.values().stream().allMatch(uses->uses==1L));
        }
    }

    private record SelfGrowth(
            String ingredientKey, long seedAmount, long netOutputPerOperation) {
    }

    private record PathFrame(CraftResource resource, String recipeId) {
    }

    private static final class MutableGroup {
        private final List<CraftResource> alternatives;
        private long amount;
        private long usesPerUnit = Long.MAX_VALUE;
        private final Map<CraftResource, Long> alternativeUses = new HashMap<>();

        private MutableGroup(List<CraftResource> alternatives) {
            this.alternatives = alternatives;
        }
    }
}
