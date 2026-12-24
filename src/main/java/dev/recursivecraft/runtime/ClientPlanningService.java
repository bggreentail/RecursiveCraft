package dev.recursivecraft.runtime;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Coordinates client-side search and bounded server-side fixed-chain validation. */
final class ClientPlanningService {
    private static final int MAX_RECIPES = dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES;
    private static final int DEFAULT_VISIBLE_DEPTH = 3;
    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private static final java.util.concurrent.ThreadPoolExecutor VALIDATOR = new java.util.concurrent.ThreadPoolExecutor(
            1,1,0L,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(32),task -> {
                var thread=new Thread(task,"RecursiveCraft server plan validator");thread.setDaemon(true);return thread;
            });
    private static final class ValidationSlot {
        final RecipeTreePlanning.PreviewMemo preview = new RecipeTreePlanning.PreviewMemo();
        final RecipeCatalogCache.RequestMemo memo = new RecipeCatalogCache.RequestMemo();
        CraftlinePayloads.PlanningProposal inFlight;
        long generation;
        java.util.concurrent.Future<?> task;
        CraftlinePayloads.PlanningSnapshot snapshot;
        long fullResendTick = Long.MIN_VALUE;
        void cancel(){inFlight=null;generation++;if(task!=null)task.cancel(true);}
    }

    private ClientPlanningService() {
    }

    static void alternativeStock(ServerPlayer player,int id,String token) {
        var session=PlanningSessionService.currentSession(player);
        if(session==null || session.latest()==null)return;
        var node=session.latest().nodes().stream().filter(n->n.id()==id).findFirst().orElse(null);
        if(node==null || !token.equals(NodeStockReplanner.token(session.latest().target().wire(),session.count(),
                node.item().wire(),node.recipe(),node.ingredientKey(),node.required())))return;
        var fresh=RecipeTreePlanning.prepare(player,session.anchor(),session.target(),session.count(),session.amountOverrides(),
                slicePriorities(session),session.recipeOverrides(),session.manualMode(),session.ignoreItemComponents());
        if(!fresh.error().isEmpty())return;
        var amounts=PlanningAlternativeStock.amounts(fresh.stock(),node.alternatives().stream().map(CraftResource::wire).toList(),session.ignoreItemComponents());
        PacketDistributor.sendToPlayer(player,new dev.recursivecraft.network.PlanningAlternativeInventory.Response(id,token,
                amounts.entrySet().stream().map(e->new CraftlinePayloads.ResourceAmount(e.getKey(),e.getValue())).toList()));
    }

    /** Explicit local search shares cancellation/publication fencing with ordinary planning. */
    static void replanNode(ServerPlayer player,String rawId,String token) {
        var session = PlanningSessionService.currentSession(player);
        if (session == null || session.latest() == null || !session.latest().complete()) return;
        var old = session.latest();
        int id;
        try { id = Integer.parseInt(rawId); } catch (NumberFormatException invalid) { return; }
        var selected = old.nodes().stream().filter(node -> node.id() == id).findFirst().orElse(null);
        if (selected == null || !token.equals(NodeStockReplanner.token(old.target().wire(),old.count(),
                selected.item().wire(),selected.recipe(),selected.ingredientKey(),selected.required()))) return;
        // Prepare the automatic closure: a saved/manual slice may omit the very alternative requested.
        var slot = new ValidationSlot();
        var fresh = RecipeTreePlanning.prepare(player,session.anchor(),session.target(),session.count(),
                session.amountOverrides(),slicePriorities(session),Map.of(),false,session.ignoreItemComponents(),slot.memo);
        if (!fresh.error().isEmpty()) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(fresh.error()),true);
            return;
        }
        var original = restoreTree(old.nodes());
        if (original == null) return;
        var previous = PENDING.remove(player.getUUID());
        if (previous != null) previous.slot().cancel();
        var pending = new Pending(UUID.randomUUID(),session,fresh,slot);
        PENDING.put(player.getUUID(),pending);
        long generation = pending.slot().generation;
        var pruned = session.prunedResources();
        boolean ignore = session.ignoreItemComponents(), seeds = session.reserveSeeds();
        session.searchState(true,"");
        TerminalService.sendPreview(player,old);
        VALIDATOR.purge();
        try {
            pending.slot().task = VALIDATOR.submit(() -> {
                try {
                    var outcome = dev.recursivecraft.planner.PlanningWorkSession.run(8_000_000_000L,
                            () -> NodeStockReplanner.attempt(fresh.recipes(),fresh.stock(),original,id,pruned,ignore,seeds));
                    player.server.execute(() -> {
                        if (!current(player,pending,generation) || session.latest() != old) return;
                        var latest = RecipeTreePlanning.prepare(player,session.anchor(),session.target(),session.count(),
                                session.amountOverrides(),slicePriorities(session),Map.of(),false,ignore,slot.memo);
                        if (!latest.error().isEmpty() || latest.catalogEpoch() != fresh.catalogEpoch()
                                || !latest.recipes().equals(fresh.recipes())
                                || !NodeStockReplanner.stockStillSupports(outcome.result(),fresh.stock(),latest.stock(),ignore)) {
                            finishNodeAttempt(player,pending,generation,"库存或配方已变化，请再次尝试库存替代");
                            return;
                        }
                        if (!outcome.result().complete() || !outcome.result().successful()) {
                            finishNodeAttempt(player,pending,generation,"未找到可用库存替代，保留原路线");
                            return;
                        }
                        var result = RecipeTreePlanning.finishPrepared(player,latest,outcome.result());
                        if (!result.complete() || result.nodes().isEmpty()) {
                            finishNodeAttempt(player,pending,generation,"替代路线复核失败，保留原路线");
                            return;
                        }
                        PlanningSessionService.applyValidated(session,result,latest.catalogEpoch(),latest.stockRevision());
                        finishNodeAttempt(player,pending,generation,outcome.replaced()
                                ? "已按现有库存替换所选分支" : "未找到可用库存替代，保留原路线");
                    });
                } catch (java.util.concurrent.CancellationException cancelled) {
                    // A newer request owns the UI.
                } catch (dev.recursivecraft.planner.PlanningWorkSession.Limit limit) {
                    player.server.execute(() -> finishNodeAttempt(player,pending,generation,"本次搜索达到时限，保留原路线"));
                } catch (RuntimeException failed) {
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Local stock replan failed",failed);
                    player.server.execute(() -> finishNodeAttempt(player,pending,generation,"库存替代搜索失败，保留原路线"));
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            finishNodeAttempt(player,pending,generation,"规划队列繁忙，请稍后重试");
        }
    }

    private static void finishNodeAttempt(ServerPlayer player,Pending pending,long generation,String message) {
        if (!current(player,pending,generation)) return;
        PENDING.remove(player.getUUID(),pending);
        pending.session().searchState(false,"");
        if (pending.session().latest() != null) TerminalService.sendPreview(player,pending.session().latest());
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(message),true);
    }

    private static RecipeTreePlanner.Node restoreTree(List<RecipeTreePlanning.Node> nodes) {
        var children = new java.util.HashMap<Integer,List<RecipeTreePlanner.Node>>();
        RecipeTreePlanner.Node root = null;
        for (int i=nodes.size()-1;i>=0;i--) {
            var n=nodes.get(i);
            var branch = new RecipeTreePlanner.Node(n.item(),n.required(),n.available(),n.stockUsed(),n.missing(),
                    n.operations(),n.outputPerCraft(),n.recipe(),n.ingredientKey(),n.alternatives(),
                    n.recipes().stream().map(RecipeTreePlanning.RecipeChoice::recipe).toList(),
                    children.getOrDefault(n.id(),List.of()),n.cycle(),n.pruned(),n.deferred());
            if (n.parent() < 0) root=branch;
            else children.computeIfAbsent(n.parent(),ignored -> new ArrayList<>()).addFirst(branch);
        }
        return root;
    }

    // S30: send the leading request immediately; fold only subsequent
    // quantity changes. Bound the debounce to avoid starvation while scrolling.
    static final class QuantityWindow {
        private int last,first;
        private long count;
        private boolean seen,waiting;
        boolean offer(int tick,long quantity,boolean same) {
            boolean defer=same && seen && count!=quantity && tick-last>=0 && tick-last<=5;
            if(defer && !waiting)first=tick;
            waiting=defer;last=tick;seen=true;count=quantity;
            return defer;
        }
        boolean due(int tick){return waiting && (tick-last>=3 || tick-first>=6);}
    }
    static void drain(net.minecraft.server.MinecraftServer server) {
        for(var player:server.getPlayerList().getPlayers()) {
            var t=TRANSPORTS.get(player);
            if(t==null || t.queued==null || !t.window.due(server.getTickCount()))continue;
            var session=t.queued;t.queued=null;t.window.waiting=false;
            if(PlanningSessionService.currentSession(player)==session)requestNow(player,session);
        }
    }
    static void supersede(ServerPlayer player) {
        var transport=TRANSPORTS.get(player);
        if(transport!=null)transport.queued=null;
        Pending previous = PENDING.remove(player.getUUID());
        if (previous != null) previous.slot().cancel();
    }

    static void request(ServerPlayer player, PlanningSessionService.Session session) {
        var t=TRANSPORTS.computeIfAbsent(player,ignored -> new Transport());
        var shape=new RequestShape(session.anchor(),session.target(),session.recipeOverrides(),
                session.ingredientOverrides(),session.amountOverrides(),session.prunedResources(),
                session.expandedResources(),session.visibleDepth(),session.reserveSeeds(),session.ignoreItemComponents());
        boolean same=!session.manualMode() && shape.equals(t.previous);
        t.previous=session.manualMode()?null:shape;
        t.queued=null;
        if(t.window.offer(player.server.getTickCount(),session.count(),same)){
            supersede(player);
            session.searchState(true,"");t.queued=session;
            dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC quantity pending target={} count={}",session.target(),session.count());
            return;
        }
        requestNow(player,session);
    }
    private static void requestNow(ServerPlayer player, PlanningSessionService.Session session) {
        long prepareStart=System.nanoTime();
        // Invalidate the previous generation even when preparing its replacement fails.
        // Otherwise an old validator can publish after a mode/recipe change.
        Pending superseded=PENDING.remove(player.getUUID());
        if(superseded!=null)superseded.slot().cancel();
        session.searchState(false,"");
        Set<CraftResource> priorities = slicePriorities(session);
        var slot = new ValidationSlot();
        RecipeTreePlanning.Prepared prepared = RecipeTreePlanning.prepare(
                player, session.anchor(), session.target(), session.count(), session.amountOverrides(),
                priorities,session.recipeOverrides(),session.manualMode(),session.ignoreItemComponents(),slot.memo);
        if (!prepared.error().isEmpty()) {
            if (prepared.error().equals("error.recursivecraft.container_planner_scanning")) ContainerPlannerRuntime.retry(player,session);
            if (RecipeIndexWarmupService.INDEXING_ERROR.equals(prepared.error())) {
                RecipeIndexWarmupService.retryWhenReady(player);
            }
            TerminalService.sendPreview(player, RecipeTreePlanning.Result.failure(
                    session.target(), session.count(), prepared.error()));
            return;
        }
        PlanningSessionService.dropUnavailableMossChoices(player, session, prepared.recipes());
        if (prepared.recipes().size() > MAX_RECIPES || !wireSafe(prepared.recipes())) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning snapshot rejected target={} recipes={} limit={} reason=wire_structure",
                    prepared.target().wire(), prepared.recipes().size(), MAX_RECIPES);
            TerminalService.sendPreview(player, RecipeTreePlanning.Result.failure(
                    session.target(), session.count(), "error.recursivecraft.plan_too_complex"));
            return;
        }
        long prepareDone=System.nanoTime();
        UUID requestId = UUID.randomUUID();
        session.searchState(true,"");
        Pending replacement = new Pending(requestId, session, prepared, slot);
        Pending previous=PENDING.put(player.getUUID(), replacement);
        if(previous!=null)previous.slot().cancel();

        Transport transport = TRANSPORTS.computeIfAbsent(player, ignored -> new Transport());
        var encoded = transport.wire.get(prepared.recipes(), prepared.stock().keySet(), priorities);
        long encodedAt=System.nanoTime();
        var recipes = encoded.recipes();
        List<CraftlinePayloads.ResourceAmount> stock = PlanningWireGraphCache.stock(
                encoded, prepared.target(), prepared.stock(), session.ignoreItemComponents());
        var snapshot = new CraftlinePayloads.PlanningSnapshot(
                requestId, prepared.target().wire(), prepared.count(), prepared.catalogEpoch(),
                prepared.stockRevision(), session.visibleDepth(), recipes, stock,
                ComponentRecipeSelection.choices(session.recipeOverrides(),prepared.target(),prepared.recipes(),session.ignoreItemComponents()).entrySet().stream().map(entry ->
                        new CraftlinePayloads.PlanningChoice(
                                entry.getKey().wire(), entry.getValue().toString())).toList(),
                session.ingredientOverrides().entrySet().stream().map(entry ->
                        new CraftlinePayloads.PlanningChoice(
                                entry.getKey(), entry.getValue().wire())).toList(),
                session.prunedResources().stream().map(CraftResource::wire).toList(),
                prepared.cyclicResources().stream().map(CraftResource::wire).toList(),
                session.expandedResources().stream().map(CraftResource::wire).toList(), session.manualMode(),
                session.ignoreItemComponents(), TerminalService.clientRequestId(player)).withSeedReservation(session.reserveSeeds());
        session.cyclicResources(prepared.cyclicResources());
        replacement.slot().snapshot = snapshot;
        long deltaStart=System.nanoTime();
        var graph = transport.graphs.prepare(recipes);
        var inventory = transport.stocks.prepare(stock);
        var outgoing = snapshot.withResidentUpdates(transport.graphs.update(graph),transport.stocks.update(inventory));
        long sendStart=System.nanoTime();
        PacketDistributor.sendToPlayer(player,outgoing);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC transport request={} encodeMs={} snapshotMs={} deltaMs={} sendMs={}",
                requestId,(encodedAt-prepareDone)/1e6,(deltaStart-encodedAt)/1e6,(sendStart-deltaStart)/1e6,
                (System.nanoTime()-sendStart)/1e6);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning graph request={} recipes={} sentRecipes={} sentStock={} removedRecipes={} removedStock={} fullGraph={}",
                requestId,recipes.size(),outgoing.recipes().size(),outgoing.stock().size(),outgoing.removedRecipes().size(),outgoing.removedStock().size(),
                outgoing.graphBase().equals(dev.recursivecraft.planner.ResidentRecipeGraphs.NONE));
        dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning snapshot request={} prepareMs={} wireMs={} recipes={} stockKeys={}",requestId,(prepareDone-prepareStart)/1_000_000.0,(System.nanoTime()-prepareDone)/1_000_000.0,recipes.size(),stock.size());
    }

    static void accept(ServerPlayer player, CraftlinePayloads.PlanningProposal proposal) {
        Pending pending = PENDING.get(player.getUUID());
        if (pending == null || !pending.requestId().equals(proposal.requestId())
                || !pending.prepared().target().wire().equals(proposal.target())
                || pending.prepared().count() != proposal.count()
                || pending.prepared().catalogEpoch() != proposal.catalogEpoch()
                || pending.prepared().stockRevision() != proposal.stockRevision()) return;
        if (proposal.recipeChoices().size() > MAX_RECIPES
                || proposal.ingredientChoices().size() > MAX_RECIPES) return;

        // S33. Exact duplicate preview during an active validation only.
        // Never swallow the final state transition or reuse an inventory verdict.
        if(!proposal.finished() && proposal.equals(pending.slot().inFlight)
                && pending.slot().task!=null && !pending.slot().task.isDone())return;

        // Refresh the resident target slice and stock before validating the fixed
        // chain. A continuously producing machine (notably the chunk miner) can
        // change stock every tick while the client worker is planning. The choices
        // remain valid as long as the recipe catalog is unchanged; planPrepared
        // below applies them to this fresh authoritative stock snapshot.
        RecipeTreePlanning.Prepared fresh = RecipeTreePlanning.prepare(
                player, pending.session().anchor(), pending.session().target(),
                pending.session().count(), pending.session().amountOverrides(),
                slicePriorities(pending.session()),pending.session().recipeOverrides(),pending.session().manualMode(),
                pending.session().ignoreItemComponents(),pending.slot().memo);
        if (!fresh.error().isEmpty()) {
            TerminalService.sendPreview(player, RecipeTreePlanning.Result.failure(
                    pending.session().target(), pending.session().count(), fresh.error()));
            return;
        }
        if (fresh.catalogEpoch() != proposal.catalogEpoch()) {
            request(player, pending.session());
            return;
        }

        Map<CraftResource, ResourceLocation> recipeChoices = new LinkedHashMap<>();
        Map<String, ResourceLocation> occurrenceRecipeChoices = new LinkedHashMap<>();
        for (CraftlinePayloads.PlanningChoice choice : proposal.recipeChoices()) {
            ResourceLocation recipe = ResourceLocation.tryParse(choice.value());
            if (recipe == null) continue;
            if (choice.key().startsWith(RecipeTreePlanner.RECIPE_OCCURRENCE_PREFIX)) {
                occurrenceRecipeChoices.put(choice.key(), recipe);
                continue;
            }
            CraftResource resource = CraftResource.parse(choice.key());
            if (resource != null) recipeChoices.put(resource, recipe);
        }
        Map<String, CraftResource> ingredientChoices = new LinkedHashMap<>();
        Map<String, CraftResource> occurrenceIngredientChoices = new LinkedHashMap<>();
        for (CraftlinePayloads.PlanningChoice choice : proposal.ingredientChoices()) {
            CraftResource resource = CraftResource.parse(choice.value());
            if (resource == null) continue;
            if (choice.key().startsWith(RecipeTreePlanner.INGREDIENT_OCCURRENCE_PREFIX)) {
                occurrenceIngredientChoices.put(choice.key(), resource);
            } else {
                ingredientChoices.put(choice.key(), resource);
            }
        }
        // Client/cache occurrence choices are hints. The server's player choices are authoritative.
        if (pending.session().manualMode()) recipeChoices.clear();
        recipeChoices.putAll(pending.session().recipeOverrides());
        ingredientChoices.putAll(pending.session().ingredientOverrides());
        pending.slot().cancel();
        long generation=pending.slot().generation;
        var pruned=pending.session().prunedResources();
        var expanded=new java.util.HashSet<>(pending.session().expandedResources());
        // The preferred-preview proposal has already chosen these resource
        // recipes. Replay the same frontier on the authoritative server.
        if (!proposal.complete() && !proposal.finished())
            expanded.addAll(recipeChoices.keySet());
        int visibleDepth=pending.session().visibleDepth();
        boolean manual=pending.session().manualMode();
        boolean reserveSeeds=pending.session().reserveSeeds();
        var server=player.server;
        long queuedAt=System.nanoTime();
        VALIDATOR.purge();
        try {
            pending.slot().inFlight=proposal;
            pending.slot().task=VALIDATOR.submit(() -> {
                try {
                    long validationStart=System.nanoTime();
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("Planning validation queue request={} waitMs={}",proposal.requestId(),(validationStart-queuedAt)/1_000_000.0);
                    var raw=dev.recursivecraft.planner.PlanningWorkSession.run(30_000_000_000L,()->{
                        var fixed=RecipeTreePlanning.solvePrepared(fresh,recipeChoices,ingredientChoices,
                                occurrenceRecipeChoices,occurrenceIngredientChoices,pruned,
                                true,!proposal.complete()&&!proposal.finished(),visibleDepth,expanded,manual,reserveSeeds);
                        if (fixed.complete() || !proposal.complete() || manual
                                || fixed.stopReason().equals("selected_recipe_unavailable")) return fixed;
                        // A client route can stop replaying after stock changes or a cyclic
                        // bootstrap prefix. Search the fresh server snapshot once rather than
                        // exposing a synthetic pending root for an already expanded route.
                        var recovered=new RecipeTreePlanner(fresh.recipes(),fresh.stock(),
                                pending.session().recipeOverrides(),pending.session().ingredientOverrides(),
                                pruned,RecipeTreePlanner.Options.client(fresh.cyclicResources())
                                        .withIgnoreComponents(fresh.ignoreComponents()).withSeedReservation(reserveSeeds))
                                .withCombinedOptimizations(true)
                                .withParallelReplay(dev.recursivecraft.planner.PlanningReplayExecutor.helpers())
                                .plan(fresh.target(),fresh.count());
                        dev.recursivecraft.RecursiveCraftMod.LOGGER.info(
                                "Planning validation recovery request={} fixedReason={} recoveredComplete={} recoveredReason={} bootstrapMarkers={}",
                                proposal.requestId(),fixed.stopReason(),recovered.complete(),recovered.stopReason(),
                                occurrenceRecipeChoices.keySet().stream().filter(key -> key.startsWith(RecipeTreePlanner.BOOTSTRAP_PREFIX)).count());
                        return recovered.complete() ? recovered : fixed;
                    });
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning validation request={} complete={} reason={} elapsedMs={}",proposal.requestId(),raw.complete(),raw.stopReason(),(System.nanoTime()-validationStart)/1_000_000);
                    if(Thread.currentThread().isInterrupted())return;
                    server.execute(() -> finishValidation(player,proposal,pending,fresh,raw,generation));
                } catch(java.util.concurrent.CancellationException cancelled) {
                    // Superseded request; never publish its result.
                } catch(dev.recursivecraft.planner.PlanningWorkSession.Limit limit) {
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning validation stopped request={} reason=time_limit",proposal.requestId());
                    server.execute(()->stopValidation(player,pending,fresh,generation,"error.recursivecraft.plan_time_limit"));
                } catch(RuntimeException failed) {
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Server plan validation failed",failed);
                    server.execute(() -> {
                        if(current(player,pending,generation))TerminalService.sendPreview(player,RecipeTreePlanning.Result.failure(
                                fresh.target(),fresh.count(),"error.recursivecraft.plan_too_complex"));
                    });
                }
            });
        } catch(java.util.concurrent.RejectedExecutionException busy) {
            TerminalService.sendPreview(player,RecipeTreePlanning.Result.failure(fresh.target(),fresh.count(),"error.recursivecraft.plan_search_stopped"));
        }
    }

    private static void stopValidation(ServerPlayer player,Pending pending,RecipeTreePlanning.Prepared fresh,long generation,String error) {
        if(!current(player,pending,generation))return;
        PENDING.remove(player.getUUID(),pending);
        pending.session().searchState(false,error);
        var nodes=pending.session().interactionNodes();
        var result=new RecipeTreePlanning.Result(fresh.target(),fresh.count(),false,false,
                (int)nodes.stream().filter(RecipeTreePlanning.Node::deferred).count(),error,Map.of(),List.of(),nodes);
        PlanningSessionService.applyValidated(pending.session(),result,fresh.catalogEpoch(),fresh.stockRevision());
        TerminalService.sendPreview(player,result);
    }

    private static boolean current(ServerPlayer player,Pending pending,long generation) {
        return !player.hasDisconnected() && PlanningSessionService.currentSession(player)==pending.session() && PENDING.get(player.getUUID())==pending && pending.slot().generation==generation;
    }

    private static void finishValidation(ServerPlayer player,CraftlinePayloads.PlanningProposal proposal,Pending pending,
            RecipeTreePlanning.Prepared fresh,RecipeTreePlanner.Result raw,long generation) {
        if(!current(player,pending,generation))return;
        long finishStart=System.nanoTime();
        var latest=RecipeTreePlanning.prepare(player,pending.session().anchor(),pending.session().target(),
                pending.session().count(),pending.session().amountOverrides(),slicePriorities(pending.session()),pending.session().recipeOverrides(),pending.session().manualMode(),pending.session().ignoreItemComponents(),pending.slot().memo);
        if(!latest.error().isEmpty()) {
            TerminalService.sendPreview(player,RecipeTreePlanning.Result.failure(fresh.target(),fresh.count(),latest.error()));return;
        }
        if(latest.catalogEpoch()!=fresh.catalogEpoch() || !latest.recipes().equals(fresh.recipes())) {
            request(player,pending.session());return;
        }
        // Inventory changes do not alter the selected recipe structure. Keep
        // the completed preview instead of restarting a search that can never
        // catch up with a continuously changing AE network. Submission reserves
        // its real inputs from live stock and is the authoritative quantity gate.
        long viewStart=System.nanoTime();
        RecipeTreePlanning.Result result=RecipeTreePlanning.finishPrepared(player,latest,raw,pending.slot().preview);
        long viewDone=System.nanoTime();
        // Tree completeness comes from authoritative replay; search completion is independent.
        pending.session().searchState(!proposal.finished(),proposal.finished() && !proposal.stopReason().isEmpty()
                && !proposal.stopReason().equals("manual_recipe_required") ? PlanningStockGuard.error(proposal.stopReason()) : "");
        if(proposal.finished() && !result.complete() && !raw.stopReason().equals("manual_recipe_required")) {
            result=new RecipeTreePlanning.Result(result.target(),result.count(),false,false,result.pendingNodes(),
                    PlanningStockGuard.error(raw.stopReason().isEmpty()?proposal.stopReason():raw.stopReason()),result.missing(),
                    result.steps(),result.nodes(),result.seedReserves());
        }
        if (proposal.finished()) PENDING.remove(player.getUUID(), pending);
        PlanningSessionService.applyValidated(
                pending.session(), result, latest.catalogEpoch(), fresh.stockRevision());
        TerminalService.sendPreview(player, result);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC publish request={} refreshMs={} viewMs={} sendMs={}",
                proposal.requestId(),(viewStart-finishStart)/1e6,(viewDone-viewStart)/1e6,(System.nanoTime()-viewDone)/1e6);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning publish request={} finalizeMs={} nodes={} steps={}",proposal.requestId(),(System.nanoTime()-finishStart)/1_000_000.0,result.nodes().size(),result.steps().size());
    }

    private static boolean wireSafe(List<RecipeSpec<CraftResource>> recipes) {
        for (RecipeSpec<CraftResource> recipe : recipes) {
            if (recipe.ingredients().size() > 128 || recipe.byproducts().size() > 128
                    || recipe.ingredients().stream().anyMatch(input -> input.alternatives().size()>4096)) {
                dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning recipe rejected id={} inputs={} byproducts={} largestAlternatives={}",
                        recipe.id(), recipe.ingredients().size(), recipe.byproducts().size(),
                        recipe.ingredients().stream().mapToInt(input -> input.alternatives().size()).max().orElse(0));
                return false;
            }
        }
        return true;
    }

    static Set<CraftResource> slicePriorities(PlanningSessionService.Session session) {
        Set<CraftResource> result = new HashSet<>(session.ingredientOverrides().values());
        result.addAll(session.expandedResources());
        return Set.copyOf(result);
    }

    static List<CraftResource> wireAlternatives(
            List<CraftResource> alternatives, Set<CraftResource> stocked,
            Set<CraftResource> preferred) {
        LinkedHashSet<CraftResource> result = new LinkedHashSet<>();
        addWireMatches(result, alternatives, preferred);
        addWireMatches(result, alternatives, stocked);
        for (CraftResource alternative : alternatives) {
            if (result.size() >= 4_096) break;
            result.add(alternative);
        }
        return List.copyOf(result);
    }

    private static void addWireMatches(
            Set<CraftResource> result, List<CraftResource> alternatives,
            Set<CraftResource> candidates) {
        if (candidates.isEmpty()) return;
        for (CraftResource alternative : alternatives) {
            if (result.size() >= 4_096) return;
            if (candidates.contains(alternative)) result.add(alternative);
        }
    }

    private record RequestShape(net.minecraft.core.GlobalPos anchor,CraftResource target,
            Map<CraftResource,ResourceLocation> recipes,Map<String,CraftResource> inputs,Map<String,Long> amounts,
            Set<CraftResource> pruned,Set<CraftResource> expanded,int depth,boolean seeds,boolean relaxed) {}
    private static final class Transport {
        final QuantityWindow window=new QuantityWindow();
        RequestShape previous;
        PlanningSessionService.Session queued;
        final PlanningWireGraphCache wire = new PlanningWireGraphCache();
        final dev.recursivecraft.planner.ResidentRecipeGraphs<CraftlinePayloads.ExternalRecipeView,CraftlinePayloads.ExternalRecipeView> graphs =
                new dev.recursivecraft.planner.ResidentRecipeGraphs<>(CraftlinePayloads.ExternalRecipeView::id,java.util.function.Function.identity());
        final dev.recursivecraft.planner.ResidentRecipeGraphs<CraftlinePayloads.ResourceAmount,CraftlinePayloads.ResourceAmount> stocks =
                new dev.recursivecraft.planner.ResidentRecipeGraphs<>(CraftlinePayloads.ResourceAmount::resource,java.util.function.Function.identity(),65_536);
    }
    private static final Map<ServerPlayer,Transport> TRANSPORTS = new java.util.WeakHashMap<>();

    static void acknowledgeGraphs(ServerPlayer player,UUID graphId,UUID stockId) {
        var transport=TRANSPORTS.get(player); if(transport==null)return;
        transport.graphs.acknowledge(graphId); transport.stocks.acknowledge(stockId);
    }

    static void resendGraphs(ServerPlayer player,UUID requestId) {
        Pending pending=PENDING.get(player.getUUID());
        if(pending==null || !pending.requestId().equals(requestId) || pending.slot().snapshot==null
                || PlanningSessionService.currentSession(player)!=pending.session() || player.hasDisconnected())return;
        long tick=player.server.overworld().getGameTime();
        if(pending.slot().fullResendTick==tick)return;
        pending.slot().fullResendTick=tick;
        var transport=TRANSPORTS.get(player);if(transport==null)return;
        var snapshot=pending.slot().snapshot;
        var graph=transport.graphs.prepare(snapshot.recipes());var stock=transport.stocks.prepare(snapshot.stock());
        PacketDistributor.sendToPlayer(player,snapshot.withResidentUpdates(transport.graphs.full(graph),transport.stocks.full(stock)));
        dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning graph recovery request={} recipes={} stock={}",requestId,snapshot.recipes().size(),snapshot.stock().size());
    }

    private record Pending(
            UUID requestId, PlanningSessionService.Session session,
            RecipeTreePlanning.Prepared prepared,ValidationSlot slot) {
    }
}
