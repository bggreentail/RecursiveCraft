package dev.recursivecraft.client;

import dev.recursivecraft.search.*;
import dev.recursivecraft.search.MossBusRuleMerge.Rule;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** Only immutable facts enter the worker. Registry objects and item rendering stay on the client thread. */
public final class MossBusSearchSnapshot {
    private MossBusSearchSnapshot() { }
    private record Snapshot(EnhancedSearchIndex index,List<EnhancedSearchResource> resources) { }
    public record Preview(int count,List<EnhancedSearchResource> icons,boolean loading) { }
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(task->{var thread=new Thread(task,"RecursiveCraft-bus-search");thread.setDaemon(true);return thread;});
    private static final DeferredGenerationSnapshot<Snapshot> CACHE=new DeferredGenerationSnapshot<>();
    private static final Map<Rule,Preview> PREVIEWS=new LinkedHashMap<>();
    private static long previewGeneration=Long.MIN_VALUE;
    private static long failureLogged=Long.MIN_VALUE;
    public static boolean failed(){return CACHE.failed(EnhancedSearchCatalog.generation);}
    public static void prepare(EnhancedSearchSession session) {
        if(!session.needsSnapshot())return;
        long generation=EnhancedSearchCatalog.generation;
        if(!CACHE.requested(generation)){
            var capturedFacts=EnhancedSearchCatalog.registryFacts();var definitions=EnhancedSearchCatalog.definitions();
            CACHE.request(generation,()->{
                var facts=capturedFacts.stream().filter(fact->!fact.id().equals("minecraft:air")).toList();
                var index=new EnhancedSearchIndex(facts,definitions);
                var resources=facts.stream().map(fact->new EnhancedSearchResource(fact,(g,x,y)->g.renderItem(
                        BuiltInRegistries.ITEM.get(ResourceLocation.parse(fact.id())).getDefaultInstance(),x,y))).toList();
                return new Snapshot(index,resources);
            },WORKER);
        }
        var snapshot=CACHE.ready(generation);
        if(snapshot!=null)session.sharedResourceSnapshot(snapshot.index,snapshot.resources);
        else if(CACHE.failed(generation)&&failureLogged!=generation){failureLogged=generation;dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Bus search index failed for generation {}",generation);}
    }
    public static Preview preview(Rule rule) {
        long generation=EnhancedSearchCatalog.generation;var snapshot=CACHE.ready(generation);
        if(snapshot==null)return new Preview(0,List.of(),true);
        if(previewGeneration!=generation){PREVIEWS.clear();previewGeneration=generation;}
        var existing=PREVIEWS.get(rule);if(existing!=null)return existing;
        String text=EnhancedSearchIndex.enhanced(rule.text())?rule.text():"!"+rule.text();
        var query=snapshot.index.parse(text,text.length(),true,rule.bindings());
        var matches=snapshot.index.results(query,false);
        var icons=matches.stream().limit(27).mapToObj(snapshot.resources::get).toList();
        var result=new Preview(matches.cardinality(),icons,false);
        if(PREVIEWS.size()>=63)PREVIEWS.clear();PREVIEWS.put(rule,result);return result;
    }
}
