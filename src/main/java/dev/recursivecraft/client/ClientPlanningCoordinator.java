package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.RecipeTreePlanner;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/** Runs speculative recursive search away from both client render and server tick threads. */
@net.neoforged.fml.common.EventBusSubscriber(modid="recursivecraft",value=net.neoforged.api.distmarker.Dist.CLIENT)
public final class ClientPlanningCoordinator {
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final dev.recursivecraft.planner.PlanningPublicationGate PUBLICATIONS =
            new dev.recursivecraft.planner.PlanningPublicationGate();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "RecursiveCraft client planner");
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        }
    });
    private static volatile Future<?> active;
    // One background row decoder, at most one pending warmup. The planner
    // can call Graph.decoded itself if this work was superseded.
    private static final java.util.concurrent.ThreadPoolExecutor GRAPH_WARMER=
            new java.util.concurrent.ThreadPoolExecutor(1,1,0L,java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(1),r->{
                        var thread=new Thread(r,"RecursiveCraft graph predecode");
                        thread.setDaemon(true);return thread;
                    },new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
    private record HintKey(java.util.UUID graph,long epoch,String target,boolean reserve,
            Map<CraftResource,ResourceLocation> recipes,Map<String,CraftResource> ingredients,
            Set<CraftResource> pruned, Set<CraftResource> cyclic) {}
    private record RouteHint(Map<String,ResourceLocation> recipes,Map<String,CraftResource> ingredients) {}
    private static final Map<HintKey,RouteHint> HINTS=java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(8,.75F,true) {
                @Override protected boolean removeEldestEntry(Map.Entry<HintKey,RouteHint> entry){return size()>6;}
            });
    private static void remember(HintKey key,Map<String,ResourceLocation> rc,Map<String,CraftResource> ic) {
        if(key!=null && !rc.isEmpty() && rc.size()+ic.size()<=8192)
            HINTS.put(key,new RouteHint(Map.copyOf(rc),Map.copyOf(ic)));
    }
    private static final ClientPlanningGraphCache GRAPHS = new ClientPlanningGraphCache();
    private static java.util.UUID recoveryRequest;

    @net.neoforged.bus.api.SubscribeEvent
    public static void connected(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        ClientPlanChoiceCache.warmup();
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void disconnected(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        supersede(); HINTS.clear(); GRAPH_WARMER.getQueue().clear(); GRAPHS.clear(); recoveryRequest = null;
    }
    private static final dev.recursivecraft.planner.RecipeFingerprintCache<CraftlinePayloads.ExternalRecipeView> FINGERPRINTS =
            new dev.recursivecraft.planner.RecipeFingerprintCache<>(Object::toString,CraftlinePayloads.ExternalRecipeView::id);

    private ClientPlanningCoordinator() {
    }

    static void supersede() {
        GENERATION.incrementAndGet();
        Future<?> previous = active;
        if (previous != null) previous.cancel(true);
    }

    static void receive(CraftlinePayloads.PlanningSnapshot snapshot) {
        if (Minecraft.getInstance().screen instanceof CraftlineTerminalScreen screen
                && !screen.acceptsPlanningRequest(snapshot.clientRequestId())) return;
        supersede();
        long generation = GENERATION.get();
        ClientPlanningGraphCache.Resolved resolved;
        try { resolved = GRAPHS.resolve(snapshot,Minecraft.getInstance().getConnection()); }
        catch (IllegalArgumentException invalid) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Planning graph update invalid request={}",snapshot.requestId(),invalid);
            resolved = null;
        }
        if (resolved == null) {
            if (snapshot.requestId().equals(recoveryRequest)) {
                sendStopped(snapshot,generation,null,"internal_error"); return;
            }
            recoveryRequest = snapshot.requestId();
            PacketDistributor.sendToServer(new CraftlinePayloads.RequestPlanningGraph(snapshot.requestId()));
            return;
        }
        recoveryRequest = null;
        if (!snapshot.graphId().equals(dev.recursivecraft.planner.ResidentRecipeGraphs.NONE))
            PacketDistributor.sendToServer(new CraftlinePayloads.PlanningGraphAck(snapshot.graphId(),snapshot.stockId()));
        var ready = resolved;
        // S35: overlap immutable row decoding with snapshot fingerprinting.
        if(ready.snapshot().recipes().size()>=1024)GRAPH_WARMER.submit(()->{
            if(GENERATION.get()==generation)ready.graph().decoded();
        });
        active = WORKER.submit(() -> dev.recursivecraft.planner.PlanningWorkSession.run(120_000_000_000L,
                ()->{plan(ready.snapshot(),generation,ready.graph());return null;}));
    }

    private static void plan(CraftlinePayloads.PlanningSnapshot snapshot, long generation,
            dev.recursivecraft.planner.ResidentRecipeGraphs<CraftlinePayloads.ExternalRecipeView, RecipeSpec<CraftResource>>.Graph graph) {
        long started=System.nanoTime();
        RecipeTreePlanner.Result[] lastComplete={null};
        var phases=new dev.recursivecraft.planner.PlanningPhaseTimings();
        try {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning start request={} target={} count={} recipes={} savedChoices={} mode={}",snapshot.requestId(),snapshot.target(),snapshot.count(),snapshot.recipes().size(),snapshot.recipeChoices().size(),snapshot.manualMode()?"manual":"auto");
            if(GENERATION.get()!=generation || Thread.currentThread().isInterrupted())return;
        String snapshotKey = cacheKey(snapshot);
            CraftResource target = CraftResource.parse(snapshot.target());
            if (target == null) return;
            // Parsed graph identities and capacities are immutable; stock and choices are reconstructed below each time.
            List<RecipeSpec<CraftResource>> recipes = graph.decoded();
            Map<CraftResource, Long> stock = new LinkedHashMap<>();
            for (CraftlinePayloads.ResourceAmount value : snapshot.stock()) {
                CraftResource resource = CraftResource.parse(value.resource());
                if (resource != null && value.amount() > 0) stock.put(resource, value.amount());
            }
            Map<CraftResource, ResourceLocation> recipesByResource = new LinkedHashMap<>();
            for (CraftlinePayloads.PlanningChoice value : snapshot.recipeChoices()) {
                CraftResource resource = CraftResource.parse(value.key());
                ResourceLocation recipe = ResourceLocation.tryParse(value.value());
                if (resource != null && recipe != null) recipesByResource.put(resource, recipe);
            }
            Map<String, CraftResource> ingredientChoices = new LinkedHashMap<>();
            for (CraftlinePayloads.PlanningChoice value : snapshot.ingredientChoices()) {
                CraftResource resource = CraftResource.parse(value.value());
                if (resource != null) ingredientChoices.put(value.key(), resource);
            }
            // Learned routes describe selections, not an old stock/quantity snapshot.
            // Explicit player defaults always win over a previously solved route.
            if (!snapshot.manualMode()) {
                ClientPlanChoiceCache.Entry route = ClientPlanChoiceCache.get(routeKey(snapshot));
                if (route != null) {
                    Map<CraftResource, ResourceLocation> learnedRecipes = new LinkedHashMap<>();
                    for (var choice : route.recipes()) {
                        CraftResource resource = CraftResource.parse(choice.key());
                        ResourceLocation recipe = ResourceLocation.tryParse(choice.value());
                        if (resource != null && recipe != null) learnedRecipes.put(resource, recipe);
                    }
                    learnedRecipes.forEach(recipesByResource::putIfAbsent);
                    Map<String, CraftResource> learnedIngredients = new LinkedHashMap<>();
                    for (var choice : route.ingredients()) {
                        CraftResource resource = CraftResource.parse(choice.value());
                        if (resource != null) learnedIngredients.put(choice.key(), resource);
                    }
                    learnedIngredients.forEach(ingredientChoices::putIfAbsent);
                }
            }
            Set<CraftResource> pruned = snapshot.pruned().stream().map(CraftResource::parse)
                    .filter(value -> value != null).collect(java.util.stream.Collectors.toSet());
            Set<CraftResource> cyclic = snapshot.cyclic().stream().map(CraftResource::parse)
                    .filter(value -> value != null).collect(java.util.stream.Collectors.toSet());
            Set<CraftResource> expanded = snapshot.expanded().stream().map(CraftResource::parse)
                    .filter(value -> value != null).collect(java.util.stream.Collectors.toSet());

            phases.mark("decode");
            HintKey hintKey=snapshot.manualMode() || snapshot.ignoreItemComponents()
                    || graph.id().equals(dev.recursivecraft.planner.ResidentRecipeGraphs.NONE)?null:
                    new HintKey(graph.id(),snapshot.catalogEpoch(),snapshot.target(),snapshot.reserveSeeds(),
                            Map.copyOf(recipesByResource),Map.copyOf(ingredientChoices),Set.copyOf(pruned),Set.copyOf(cyclic));
            RecipeTreePlanner preprocessing = new RecipeTreePlanner(
                    recipes, stock, recipesByResource, ingredientChoices, pruned,
                    (snapshot.manualMode() ? RecipeTreePlanner.Options.client(cyclic).withManual(true)
                            : RecipeTreePlanner.Options.preferredPreview(cyclic, recipesByResource.keySet()))
                            .withIgnoreComponents(snapshot.ignoreItemComponents()).withSeedReservation(snapshot.reserveSeeds()));
            RecipeTreePlanner.Result partial=preprocessing.plan(target,snapshot.count());
            Map<String, ResourceLocation> partialRecipes = new LinkedHashMap<>();
            Map<String, CraftResource> partialIngredients = new LinkedHashMap<>();
            dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(partial.root(), List.of(), partialRecipes, partialIngredients);
            boolean settled = partial.complete() && partial.successful() && partial.missing().isEmpty();
            if(settled)remember(hintKey,partialRecipes,partialIngredients);
            sendProposal(snapshot, snapshotKey, generation, snapshot.manualMode() ? partial.successful() && partial.complete() : settled, settled || snapshot.manualMode(),
                    recipesByResource, ingredientChoices, partialRecipes, partialIngredients, partial.stopReason());
            // A shallow search can end at a cycle boundary without any deferred
            // nodes. It is not a finished search while alternative routes remain.
            if (snapshot.manualMode() || settled || GENERATION.get() != generation
                    || Thread.currentThread().isInterrupted()) return;
            // S29/S34: keep the first preview immediate. A previous
            // incomplete tree can suggest choices, never a feasibility result.
            RouteHint hint=hintKey==null?null:HINTS.get(hintKey);
            if(hint!=null) {
                var check=new RecipeTreePlanner(recipes,stock,recipesByResource,ingredientChoices,pruned,
                        RecipeTreePlanner.Options.client(cyclic).withSeedReservation(snapshot.reserveSeeds()));
                var hit=check.verifiedTemplate(target,snapshot.count(),hint.recipes(),hint.ingredients());
                phases.mark("template");
                if(hit!=null) {
                    var rc=new LinkedHashMap<String,ResourceLocation>();
                    var ic=new LinkedHashMap<String,CraftResource>();
                    dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(hit.root(),List.of(),rc,ic);
                    if(rc.size()+recipesByResource.size()<=16384 && ic.size()+ingredientChoices.size()<=16384){
                        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC verified quantity hit request={}",snapshot.requestId());
                        sendProposal(snapshot,snapshotKey,generation,true,true,recipesByResource,ingredientChoices,rc,ic,"");
                        return;
                    }
                }
            }
            // Expose unknown branches in small bounded depth increments while
            // the full route search continues. Saved branches remain expanded.
            for (int depth : new int[] {2, 4}) {
                if (GENERATION.get() != generation || Thread.currentThread().isInterrupted()) return;
                RecipeTreePlanner growingPlanner = new RecipeTreePlanner(recipes, stock, recipesByResource,
                        ingredientChoices, pruned, RecipeTreePlanner.Options.partial(
                                cyclic, depth, recipesByResource.keySet(), false)
                                .withIgnoreComponents(snapshot.ignoreItemComponents()).withSeedReservation(snapshot.reserveSeeds()))
                        .withPreprocessingFrom(preprocessing);
                preprocessing=growingPlanner;
                RecipeTreePlanner.Result growing=growingPlanner.plan(target,snapshot.count());
                var growingRecipes = new LinkedHashMap<String, ResourceLocation>();
                var growingIngredients = new LinkedHashMap<String, CraftResource>();
                dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(growing.root(), List.of(),
                        growingRecipes, growingIngredients);
                if (growingRecipes.size() > partialRecipes.size()) {
                    boolean done = growing.complete() && growing.successful() && growing.missing().isEmpty();
                    sendProposal(snapshot, done ? snapshotKey : null, generation, done, done,
                            recipesByResource, ingredientChoices, growingRecipes, growingIngredients, growing.stopReason());
                    partialRecipes = growingRecipes;
                    if (done) {remember(hintKey,growingRecipes,growingIngredients);return;}
                }
            }

            phases.mark("previews");
            // Attempt the player's learned program before speculative catalog search.
            var byOutput=new java.util.HashMap<CraftResource,List<RecipeSpec<CraftResource>>>();
            recipes.forEach(r->byOutput.computeIfAbsent(r.output(),k->new java.util.ArrayList<>()).add(r));
            var selected=new java.util.HashMap<CraftResource,String>();
            recipesByResource.forEach((k,v)->selected.put(k,v.toString()));
            var learnedRecipes=dev.recursivecraft.planner.TargetRecipeSlicer.selectedSlice(byOutput,Map.of(),target,selected,true,16384);
            var learned=new RecipeTreePlanner(learnedRecipes,stock,recipesByResource,ingredientChoices,pruned,
                    RecipeTreePlanner.Options.client(cyclic).withManual(true)
                            .withIgnoreComponents(snapshot.ignoreItemComponents()).withSeedReservation(snapshot.reserveSeeds())).plan(target,snapshot.count());
            if(learned.successful() && learned.complete()) {
                lastComplete[0]=learned;
                var rc=new LinkedHashMap<String,ResourceLocation>();var ic=new LinkedHashMap<String,CraftResource>();
                dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(learned.root(),List.of(),rc,ic);
                dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning learned route complete request={} recipes={} elapsedMs={}",snapshot.requestId(),learnedRecipes.size(),(System.nanoTime()-started)/1_000_000);
                sendProposal(snapshot,learned.missing().isEmpty()?snapshotKey:null,generation,true,learned.missing().isEmpty(),recipesByResource,ingredientChoices,rc,ic,"");
                if(learned.missing().isEmpty()){remember(hintKey,rc,ic);return;}
            }
            phases.mark("learned");
            RecipeTreePlanner fullPlanner = new RecipeTreePlanner(
                    recipes, stock, recipesByResource, ingredientChoices, pruned,
                    RecipeTreePlanner.Options.client(cyclic).withIgnoreComponents(snapshot.ignoreItemComponents()).withSeedReservation(snapshot.reserveSeeds()))
                    .withPreprocessingFrom(preprocessing).withCombinedOptimizations(true).interactiveSearch()
                    .withParallelReplay(dev.recursivecraft.planner.PlanningReplayExecutor.helpers());
            fullPlanner.onProgress(result -> {
                lastComplete[0]=result;
                var rc=new LinkedHashMap<String,ResourceLocation>();var ic=new LinkedHashMap<String,CraftResource>();
                dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(result.root(),List.of(),rc,ic);
                sendProposal(snapshot,null,generation,true,false,recipesByResource,ingredientChoices,rc,ic,"");
            });
            RecipeTreePlanner.Result full=fullPlanner.plan(target,snapshot.count());
            phases.mark("search");
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning optimizations request={} quantityBoundPruned={} deepReplayHits={} mergedStateHits={}",snapshot.requestId(),fullPlanner.quantityBoundPruned(),fullPlanner.deepReplayHits(),fullPlanner.mergedStateHits());
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning result request={} complete={} reason={} visits={} replays={} equivalentLeafReplaysPruned={} rawQuantityCandidatesPruned={} failureMemoryHits={} localReplayReuseHits={} cycleStructureReuseHits={} parallelTasks={} parallelAccepted={} parallelVisits={} parallelPeak={} elapsedMs={}",snapshot.requestId(),full.complete(),full.stopReason(),fullPlanner.visits(),fullPlanner.replayCount(),fullPlanner.equivalentLeafReplaysPruned(),fullPlanner.rawQuantityCandidatesPruned(),fullPlanner.failureMemoryHits(),fullPlanner.localReplayReuseHits(),fullPlanner.cycleStructureReuseHits(),fullPlanner.parallelReplayTasks(),fullPlanner.parallelReplayAccepted(),fullPlanner.parallelReplayVisits(),fullPlanner.parallelReplayPeak(),(System.nanoTime()-started)/1_000_000);
            Map<String, ResourceLocation> fullRecipes = new LinkedHashMap<>();
            Map<String, CraftResource> fullIngredients = new LinkedHashMap<>();
            dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(full.root(), List.of(), fullRecipes, fullIngredients);
            if(GENERATION.get()==generation && (full.successful() || lastComplete[0]!=null)) {
                if(full.complete())remember(hintKey,fullRecipes,fullIngredients);
                else if(lastComplete[0]!=null){
                    var rc=new LinkedHashMap<String,ResourceLocation>();var ic=new LinkedHashMap<String,CraftResource>();
                    dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(lastComplete[0].root(),List.of(),rc,ic);
                    remember(hintKey,rc,ic);
                }
            }
            if (full.complete() && full.successful()) saveRoute(snapshot, full.root(), ingredientChoices);
            sendProposal(snapshot, full.missing().isEmpty()?snapshotKey:null, generation, full.successful() && full.complete(), true, recipesByResource, ingredientChoices,
                    fullRecipes, fullIngredients, full.stopReason());
        } catch (java.util.concurrent.CancellationException cancelled) {
            // Replaced by a newer user request; do not report an obsolete failure.
        } catch (dev.recursivecraft.planner.PlanningWorkSession.Limit limit) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning stopped request={} reason=time_limit elapsedMs={}",snapshot.requestId(),(System.nanoTime()-started)/1_000_000);
            sendStopped(snapshot,generation,lastComplete[0],"time_limit");
        } catch (RuntimeException failure) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Client recipe planning stopped", failure);
            sendStopped(snapshot,generation,lastComplete[0],"internal_error");
        } finally {
            phases.mark("remaining");
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning phases request={} phaseMs={}",snapshot.requestId(),phases.milliseconds());
        }
    }

    private static void sendStopped(CraftlinePayloads.PlanningSnapshot snapshot,long generation,RecipeTreePlanner.Result retained,String reason) {
        var recipes=new LinkedHashMap<String,ResourceLocation>();var ingredients=new LinkedHashMap<String,CraftResource>();
        if(retained!=null)dev.recursivecraft.runtime.RecipeTreeChoices.collectChoices(retained.root(),List.of(),recipes,ingredients);
        sendProposal(snapshot,null,generation,retained!=null,true,Map.of(),Map.of(),recipes,ingredients,reason);
    }
    private static void sendProposal(
            CraftlinePayloads.PlanningSnapshot snapshot, String snapshotKey, long generation, boolean complete, boolean finished,
            Map<CraftResource, ResourceLocation> recipesByResource,
            Map<String, CraftResource> ingredientChoices,
            Map<String, ResourceLocation> occurrenceRecipes,
            Map<String, CraftResource> occurrenceIngredients,String stopReason) {
        if (GENERATION.get() != generation || Thread.currentThread().isInterrupted()) return;
            List<CraftlinePayloads.PlanningChoice> recipeProposal = new java.util.ArrayList<>(
                    recipesByResource.entrySet().stream()
                    .map(entry -> new CraftlinePayloads.PlanningChoice(
                            entry.getKey().wire(), entry.getValue().toString())).toList());
            occurrenceRecipes.forEach((key, value) -> recipeProposal.add(
                    new CraftlinePayloads.PlanningChoice(key, value.toString())));
            List<CraftlinePayloads.PlanningChoice> ingredientProposal = new java.util.ArrayList<>(
                    ingredientChoices.entrySet().stream()
                    .map(entry -> new CraftlinePayloads.PlanningChoice(
                            entry.getKey(), entry.getValue().wire())).toList());
            occurrenceIngredients.forEach((key, value) -> ingredientProposal.add(
                    new CraftlinePayloads.PlanningChoice(key, value.wire())));
            if(recipeProposal.size()>16_384||ingredientProposal.size()>16_384) {
                dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning stopped request={} reason=choice_limit recipeChoices={} ingredientChoices={}",snapshot.requestId(),recipeProposal.size(),ingredientProposal.size());
                sendProposal(snapshot,null,generation,false,true,Map.of(),Map.of(),Map.of(),Map.of(),"choice_limit");return;
            }
            if(snapshotKey != null && finished && complete)ClientPlanChoiceCache.put(
                    snapshotKey, complete, recipeProposal, ingredientProposal);
            long publication=PUBLICATIONS.next();
            Minecraft.getInstance().execute(() -> {
                if (GENERATION.get() != generation || !PUBLICATIONS.isCurrent(publication)) return;
                PacketDistributor.sendToServer(new CraftlinePayloads.PlanningProposal(
                        snapshot.requestId(), snapshot.target(), snapshot.count(),
                        snapshot.catalogEpoch(), snapshot.stockRevision(), complete, finished,
                        recipeProposal, ingredientProposal,stopReason));
            });
    }

    private static String cacheKey(CraftlinePayloads.PlanningSnapshot snapshot) {
        List<String> values = new java.util.ArrayList<>();
        snapshot.recipeChoices().forEach(value -> values.add("r:" + value.key() + '=' + value.value()));
        snapshot.ingredientChoices().forEach(value -> values.add("i:" + value.key() + '=' + value.value()));
        snapshot.pruned().forEach(value -> values.add("p:" + value));
        snapshot.expanded().forEach(value -> values.add("e:" + value));
        values.add("manual:" + snapshot.manualMode());
        values.add("ignoreComponents:" + snapshot.ignoreItemComponents());
        values.add("reserveSeeds:" + snapshot.reserveSeeds());
        snapshot.cyclic().forEach(value -> values.add("c:" + value));
        Map<String, Long> stock = new LinkedHashMap<>();
        snapshot.stock().forEach(value -> stock.put(value.resource(), value.amount()));
        return dev.recursivecraft.planner.PlanSnapshotKey.createWithFingerprint(
                snapshot.target(), snapshot.count(), snapshot.catalogEpoch(), snapshot.visibleDepth(),
                stock, FINGERPRINTS.fingerprint(snapshot.recipes()), values);
    }

    private static String routeKey(CraftlinePayloads.PlanningSnapshot snapshot) {
        return "solved-route-v1:" + snapshot.target();
    }

    private static void saveRoute(CraftlinePayloads.PlanningSnapshot snapshot, RecipeTreePlanner.Node root,
            Map<String, CraftResource> ingredients) {
        // This cache stores one producer per resource and cannot encode a split
        // conversion program. Exact batches still travel in occurrence choices.
        if(dev.recursivecraft.runtime.RecipeTreeChoices.isConversionProgram(root))return;
        Map<CraftResource, ResourceLocation> selected = new LinkedHashMap<>();
        Map<String, CraftResource> selectedIngredients = new LinkedHashMap<>();
        collectRoute(root, selected, selectedIngredients);
        // A stock-covered branch has no recipe node in this particular tree;
        // keep its previously learned structure for the next stock shortage.
        ClientPlanChoiceCache.Entry previous = ClientPlanChoiceCache.get(routeKey(snapshot));
        if (previous != null) for (var choice : previous.recipes()) {
            CraftResource resource = CraftResource.parse(choice.key());
            ResourceLocation recipe = ResourceLocation.tryParse(choice.value());
            if (resource != null && recipe != null) selected.putIfAbsent(resource, recipe);
        }
        // A learned route is separate from user defaults. Store only the route
        // actually selected by the completed tree, without stock or quantities.
        var recipeChoices = selected.entrySet().stream().map(entry ->
                new CraftlinePayloads.PlanningChoice(entry.getKey().wire(), entry.getValue().toString())).toList();
        selectedIngredients.putAll(ingredients);
        var ingredientChoices = selectedIngredients.entrySet().stream().map(entry ->
                new CraftlinePayloads.PlanningChoice(entry.getKey(), entry.getValue().wire())).toList();
        ClientPlanChoiceCache.put(routeKey(snapshot), true, recipeChoices, ingredientChoices);
    }

    private static void collectRoute(RecipeTreePlanner.Node node,
            Map<CraftResource, ResourceLocation> selected,
            Map<String, CraftResource> ingredients) {
        if (!node.recipeId().isEmpty() && !node.recipeId().startsWith("bootstrap:")) {
            ResourceLocation recipe = ResourceLocation.tryParse(node.recipeId());
            if (recipe != null) selected.putIfAbsent(node.item(), recipe);
        }
        if (!node.ingredientKey().isEmpty() && node.alternatives().size() > 1)
            ingredients.putIfAbsent(node.ingredientKey(), node.item());
        node.children().forEach(child -> collectRoute(child, selected, ingredients));
    }

}
