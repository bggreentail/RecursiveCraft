package dev.recursivecraft.runtime;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.config.RecursiveCraftConfig;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.minecraft.RecipeFamilies;
import dev.recursivecraft.planner.PreloadBudget;
import dev.recursivecraft.planner.RecipeContentHash;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.recursivecraft.network.CraftlinePayloads;
import com.mojang.serialization.JsonOps;

/** Cache-first, cooperative main-thread recipe conversion. No mod recipe calls run on the IO worker. */
@net.neoforged.fml.common.EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID)
public final class RecipeIndexWarmupService {
    public static final String INDEXING_ERROR="error.recursivecraft.recipe_indexing";
    private static State state;
    private static final Map<UUID,Set<String>> RETRY_PLAYERS=new LinkedHashMap<>();
    private static final Map<UUID,Set<String>> REQUESTED=new HashMap<>();
    private static int lastBroadcast=-1;
    private RecipeIndexWarmupService() {}

    public static void invalidateWorldRecipes(MinecraftServer server) {
        RecipeCatalogCache.invalidate(server.getRecipeManager());
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void beforeStart(net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) {
        RecipePreloadCache.prefetch();
    }

    public static boolean ready(MinecraftServer server){return state(server).complete();}
    static boolean ready(MinecraftServer server,Set<String> families) {
        State current=state(server);current.urgent.addAll(families);
        return current.ready(families);
    }
    static void requestFamilies(ServerPlayer player,Set<String> families){state(player.server);REQUESTED.put(player.getUUID(),Set.copyOf(families));}
    static void retryWhenReady(ServerPlayer player){RETRY_PLAYERS.put(player.getUUID(),REQUESTED.getOrDefault(player.getUUID(),Set.of()));}

    // Run after saved-world overrides and OrderService's server context have been installed.
    // Existing tick/login/stop listeners remain registered by RecursiveCraftMod, not annotations.
    @net.neoforged.bus.api.SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        var server = event.getServer();
        long begin = System.nanoTime();
        State current = state(server);
        int before = current.cursor;
        current.startup = true;
        try {
            dev.recursivecraft.planner.StartupPreloadWindow.run(current.loading,
                    () -> !current.complete() && state == current
                            && server.getRecipeManager() == current.manager
                            && current.manager.getOrderedRecipes() == current.source
                            && server.getPlayerList().getPlayerCount() == 0,
                    nanos -> current.advance(server, nanos),
                    Math.max(0, 5_000_000_000L - (System.nanoTime() - begin)),
                    1_000_000_000L, System::nanoTime);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException failed) {
            RecursiveCraftMod.LOGGER.warn("Startup recipe cache preparation failed; leaving tick fallback", failed);
        } finally {
            current.startup = false;
            RecursiveCraftMod.LOGGER.info("Recipe startup warmup: processed={}, total={}, complete={}, elapsedMs={}",
                    current.cursor - before, current.total, current.complete(), (System.nanoTime() - begin) / 1_000_000.0);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        var server=event.getServer();State current=state(server);
        ClientPlanningService.drain(server);
        boolean playing=server.getPlayerList().getPlayerCount()>0;
        long allowance=tickAllowance(playing,server.getAverageTickTimeNanos(),!current.urgent.isEmpty(),server.getTickCount());
        if(allowance>0)current.advance(server,allowance);
        if((current.complete() || server.getTickCount()%20==0) && lastBroadcast!=current.cursor) {
            lastBroadcast=current.cursor;
            for(var player:server.getPlayerList().getPlayers())sendProgress(player,current);
        }
        for(var entry:List.copyOf(RETRY_PLAYERS.entrySet())) {
            if(!current.ready(entry.getValue()))continue;
            RETRY_PLAYERS.remove(entry.getKey());
            var player=server.getPlayerList().getPlayer(entry.getKey());if(player==null)continue;
            var session=PlanningSessionService.currentSession(player);if(session!=null)ClientPlanningService.request(player,session);
        }
    }
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer player)sendProgress(player,state(player.server));
    }
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        if(state!=null)state.ahead.close();
        RecipePreloadCache.stop();LightningRitualExecutor.clearIndex();RecipeCatalogCache.clearWarm();
        state=null;RETRY_PLAYERS.clear();REQUESTED.clear();lastBroadcast=-1;
    }
    private static State state(MinecraftServer server) {
        var manager=server.getRecipeManager();var ordered=manager.getOrderedRecipes();
        if(state==null || state.server!=server || state.manager!=manager || state.source!=ordered) {
            boolean same=state!=null && state.server==server && state.manager==manager;
            var prior=same && state.loaded!=null?new Prior(state.loaded.environment(),state.loaded.fingerprint(),
                    state.saved,state.identities):null;
            if(state!=null)state.ahead.close();
            LightningRitualExecutor.clearIndex();
            if(!same){RETRY_PLAYERS.clear();REQUESTED.clear();}
            lastBroadcast=-1;
            UnifiedRecipeIndex.invalidate(manager);RecipeCatalogCache.invalidate(manager);
            state=new State(server,manager,ordered,prior,same?state.loaded:null);
            RETRY_PLAYERS.values().forEach(state.urgent::addAll);
            RecursiveCraftMod.LOGGER.info("RC index generation rows={} priorRows={} sameManager={}",
                    ordered.size(),prior==null?0:prior.saved().size(),same);
        }
        return state;
    }
    private static void sendProgress(ServerPlayer player,State current) {
        PacketDistributor.sendToPlayer(player,new CraftlinePayloads.RecipeIndexProgress(current.cursor,current.total));
    }
    private static int limit() {
        int configured=RecursiveCraftConfig.RECIPES_INDEXED_PER_TICK.get();
        return configured==64||configured==96||configured==384?4096:configured;
    }

    // L3. The configured row count remains a hard maximum. Under load
    // allow a small periodic slice even if a player has not requested a family.
    static long tickAllowance(boolean playing,long avg,boolean urgent,int tick) {
        if(!playing)return PreloadBudget.allowance(false);
        if(avg>=48_000_000L && !urgent && tick%4!=0)return 0;
        long headroom=45_000_000L-avg;
        return Math.min(PreloadBudget.allowance(true),Math.max(urgent?4_000_000L:1_000_000L,headroom));
    }
    record Prior(String environment,String fingerprint,Map<String,RecipePreloadCache.Saved> saved,
                 Map<String,RecipeHolder<?>> identities) {
        boolean compatible(RecipePreloadCache.Loaded loaded){
            return loaded.generation()>0 && !environment.isEmpty() && environment.equals(loaded.environment())
                    && fingerprint.equals(loaded.fingerprint());
        }
        RecipePreloadCache.Saved lookup(String id,RecipeHolder<?> holder,String content){
            if(content.isEmpty() || holder==null || identities.get(id)!=holder)return null;
            var row=saved.get(id);
            return row!=null && row.content().equals(content)?row:null;
        }
    }
    // L6. Generated numeric suffixes change on reload. Never infer semantic
    // identity from a name: require a unique codec digest and simple item row.
    static Map<String,String> sawmillIndex(Map<String,RecipePreloadCache.Entry> entries){
        var index=new HashMap<String,String>();
        entries.forEach((id,entry)->{
            if(id.startsWith("sawmill:") && !entry.content().isEmpty())index.merge(entry.content(),id,(a,b)->"");
        });
        return index;
    }
    static List<dev.recursivecraft.planner.RecipeSpec<CraftResource>> rekey(
            String oldId,String id,List<dev.recursivecraft.planner.RecipeSpec<CraftResource>> specs) {
        if(!id.startsWith("sawmill:") || !oldId.startsWith("sawmill:") || specs.size()!=1)return null;
        var spec=specs.getFirst();
        if(!oldId.equals(spec.id()) || !spec.byproducts().isEmpty() || spec.output().kind()!=CraftResource.Kind.ITEM
                || spec.ingredients().size()!=1)return null;
        var input=spec.ingredients().getFirst();
        if(input.reusable() || input.amount()!=1 || !input.alternativeUses().isEmpty()
                || input.alternatives().stream().anyMatch(v->v.kind()!=CraftResource.Kind.ITEM))return null;
        return List.of(new dev.recursivecraft.planner.RecipeSpec<>(id,spec.output(),spec.outputCount(),spec.ingredients()));
    }
    private static final class State {
        Prior prior;
        Map<String,String> sawmill=Map.of();
        final Map<String,RecipeHolder<?>> identities=new HashMap<>();
        final RecipePreloadCache.Ahead ahead=new RecipePreloadCache.Ahead();
        final Set<String> urgent=new LinkedHashSet<>(),rituals=new HashSet<>();
        final boolean occultism=net.neoforged.fml.ModList.get().isLoaded("occultism");
        boolean diskChanged;long codecNanos,decodeNanos,parseNanos,publishNanos;int inherited,moved,aheadHits;
        String slowestId="";
        final MinecraftServer server;final RecipeManager manager;final Object source;
        final Map<String,ArrayDeque<RecipeHolder<?>>> families=new LinkedHashMap<>();
        final ArrayDeque<ArrayDeque<RecipeHolder<?>>> activeFamilies=new ArrayDeque<>();
        final Set<String> priorities=new LinkedHashSet<>(List.of("crafting","smithing","stonecutting"));
        CompletableFuture<RecipePreloadCache.Loaded> loading;
        final RecipePreloadCache.Decoder decoder = new RecipePreloadCache.Decoder();
        volatile long cacheCompletedNanos;
        boolean startup; int startupSlices; long startupWorkNanos;
        final Map<String,RecipePreloadCache.Saved> saved=new LinkedHashMap<>();
        final Map<String,List<dev.recursivecraft.planner.RecipeSpec<CraftResource>>> familySpecs=new HashMap<>();
        final int total;final long start=System.nanoTime();
        RecipePreloadCache.Loaded loaded;
        int cursor,hits,parsed,unverifiable,workTicks;long slowest,workNanos,ioReadyMs;boolean finished;
        final com.mojang.serialization.DynamicOps<com.google.gson.JsonElement> jsonOps;
        State(MinecraftServer server,RecipeManager manager,Collection<RecipeHolder<?>> ordered,
                Prior previous, RecipePreloadCache.Loaded disk) {
            prior=previous;
            this.server=server;this.manager=manager;this.source=ordered;total=ordered.size();
            for(var holder:ordered)families.computeIfAbsent(RecipeFamilies.of(holder.value()),ignored->new ArrayDeque<>()).addLast(holder);
            // L4: common and saved-network families before background-only
            // providers. Scheduling never changes ordering within a family.
            priorities.addAll(RecipeCatalogCache.baseFamilies(server));
            for(var binding:dev.recursivecraft.data.CraftlineSavedData.get(server).allBindings())
                priorities.addAll(binding.recipeFamilies());
            activeFamilies.addAll(families.values());
            jsonOps=server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            loading=RecipePreloadCache.begin(server,disk);
            loading.whenComplete((ready, failure) -> {
                cacheCompletedNanos=System.nanoTime();
                if(failure==null)ahead.start(ready,previous!=null && previous.compatible(ready)?previous.saved():Map.of());
            });
        }
        boolean complete(){return finished;}
        boolean ready(Set<String> required) {
            return loaded!=null && required.stream().allMatch(f->!families.containsKey(f)||families.get(f).isEmpty());
        }
        RecipeHolder<?> next() {
            for(var order:List.of(urgent,priorities)) {
                var iterator=order.iterator();
                while(iterator.hasNext()){
                    var queue=families.get(iterator.next());
                    if(queue!=null&&!queue.isEmpty())return queue.removeFirst();
                    iterator.remove();
                }
            }
            while(!activeFamilies.isEmpty()) {
                var queue=activeFamilies.peekFirst();
                if(!queue.isEmpty())return queue.removeFirst();
                activeFamilies.removeFirst();
            }
            return null;
        }
        void advance(MinecraftServer server, long allowanceNanos) {
            if(finished || !loading.isDone())return;
            if(loaded==null){
                loaded=RecipePreloadCache.consume(loading);ioReadyMs=(System.nanoTime()-start)/1_000_000;
                if(prior!=null && !prior.compatible(loaded))prior=null;
                sawmill=sawmillIndex(loaded.entries());
            }
            long tickStart=System.nanoTime();if(startup)startupSlices++;else workTicks++;
            var budget=new PreloadBudget(limit(),allowanceNanos,System::nanoTime);
            while(budget.next()) {
                var holder=next();if(holder==null)break;
                long begin=System.nanoTime();String content="";
                try {
                    var json=Recipe.CODEC.encodeStart(jsonOps,holder.value()).getOrThrow();
                    content=RecipeContentHash.hash(RecipeContentHash.canonical(json));
                } catch(RuntimeException|LinkageError unsafeCodec){unverifiable++;}
                long coded=System.nanoTime();codecNanos+=coded-begin;
                String id=holder.id().toString();
                if(occultism && !OccultismRitualSupport.allowed(holder,Set.of()))rituals.add(id);
                List<dev.recursivecraft.planner.RecipeSpec<CraftResource>> specs=null,actual=null;
                var retained=prior==null?null:prior.lookup(id,holder,content);
                var cached=loaded.entries().get(id);
                try {
                    if(retained!=null){
                        specs=retained.specs();inherited++;
                        if(cached==null || !cached.content().equals(content))diskChanged=true;
                    } else if(!content.isEmpty() && cached!=null && cached.content().equals(content)){
                        specs=ahead.take(cached);
                        if(specs==null)specs=decoder.decode(cached);else aheadHits++;
                    } else if(!content.isEmpty() && id.startsWith("sawmill:")
                            && holder.value().getClass().getName().equals("net.mehvahdjukaar.sawmill.WoodcuttingRecipe")){
                        var oldId=sawmill.get(content);
                        if(oldId!=null && !oldId.isEmpty()) {
                            var entry=loaded.entries().get(oldId);
                            var candidate=ahead.take(entry);
                            specs=rekey(oldId,id,candidate!=null?candidate:decoder.decode(entry));
                            if(specs!=null)moved++;
                        }
                    }
                    if(specs!=null){actual=UnifiedRecipeIndex.restoreValidated(holder,specs);hits++;}
                } catch(java.io.IOException|RuntimeException invalid){specs=null;}
                long decoded=System.nanoTime();decodeNanos+=decoded-coded;
                if(specs==null){actual=specs=UnifiedRecipeIndex.specsFor(holder,server.registryAccess());parsed++;}
                long converted=System.nanoTime();parseNanos+=converted-decoded;
                String family=RecipeFamilies.of(holder.value());
                var completed=familySpecs.computeIfAbsent(family,ignored->new ArrayList<>());
                completed.addAll(actual);
                if(families.get(family).isEmpty()) {
                    UnifiedRecipeIndex.warmFamily(manager,source,family,completed);
                    if(urgent.contains(family) || priorities.contains(family))
                        RecursiveCraftMod.LOGGER.debug("RC family ready name={} elapsedMs={} rows={}",family,(System.nanoTime()-start)/1e6,completed.size());
                    familySpecs.remove(family);
                }
                if(!content.isEmpty()){
                    identities.put(id,holder);
                    saved.put(id,new RecipePreloadCache.Saved(content,specs));
                }
                cursor++;long now=System.nanoTime();publishNanos+=now-converted;
                if(now-begin>slowest){slowest=now-begin;slowestId=id;}
            }
            long spent = System.nanoTime()-tickStart;
            workNanos+=spent;
            if(startup)startupWorkNanos+=spent;
            if(cursor==total) {
                finished=true;decoder.clear();ahead.close();prior=null;sawmill=Map.of();
                RecursiveCraftMod.LOGGER.info("RC index cost codecMs={} restoreMs={} parseMs={} publishMs={} inherited={} ahead={} rekeyed={} slowest={}",
                        codecNanos/1e6,decodeNanos/1e6,parseNanos/1e6,publishNanos/1e6,inherited,aheadHits,moved,slowestId);
                try {PersistentRecipeCatalog.prewarmSavedNetworks(server,Set.copyOf(rituals));}
                catch(RuntimeException failed) {RecursiveCraftMod.LOGGER.warn("Optional planning catalog warmup skipped",failed);}
                if(moved>0 || diskChanged || parsed>unverifiable || loaded.entries().size()!=saved.size()
                        || RecipePreloadCache.needsMigration())RecipePreloadCache.save(loaded,saved);
                // Keep validated rows for a possible same-world delta, not a
                // second copy of the entire binary payload after publication.
                loaded=new RecipePreloadCache.Loaded(loaded.generation(),loaded.environment(),loaded.fingerprint(),Map.of());
                loading=CompletableFuture.completedFuture(loaded);
                RecursiveCraftMod.LOGGER.info("Recipe preload complete: total={}, restored={}, parsed={}, unverifiable={}, elapsedMs={}, slowestRecipeMs={}, workMs={}, cacheReadyMs={}, workTicks={}, cacheCompletedMs={}, cacheConsumeWaitMs={}, startupSlices={}, startupWorkMs={}",
                        total,hits,parsed,unverifiable,(System.nanoTime()-start)/1_000_000,slowest/1_000_000.0,workNanos/1_000_000.0,ioReadyMs,workTicks,
                        cacheCompletedNanos == 0 ? -1 : (cacheCompletedNanos-start)/1_000_000.0,
                        cacheCompletedNanos == 0 ? -1 : Math.max(0,ioReadyMs-(cacheCompletedNanos-start)/1_000_000.0),
                        startupSlices,startupWorkNanos/1_000_000.0);
            }
        }
    }
}
