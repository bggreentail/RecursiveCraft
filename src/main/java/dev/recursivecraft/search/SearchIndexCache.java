package dev.recursivecraft.search;

import java.util.*;
import java.util.concurrent.*;
import dev.recursivecraft.search.EnhancedSearchIndex.*;

/** Bounded, generation-scoped builds over immutable facts. Evicted queued work is never built. */
public final class SearchIndexCache {
    private final int capacity;
    private final Executor executor;
    private final LinkedHashMap<List<Fact>,Entry> entries=new LinkedHashMap<>(4,0.75f,true);
    private long generation=Long.MIN_VALUE;
    private boolean draining;
    private static final class Entry {
        final List<Fact> facts;
        final List<Condition> definitions;
        final CompletableFuture<EnhancedSearchIndex> future=new CompletableFuture<>();
        boolean started;
        Entry(List<Fact> facts,List<Condition> definitions){this.facts=facts;this.definitions=List.copyOf(definitions);}
    }
    public SearchIndexCache(int capacity,Executor executor){
        if(capacity<1)throw new IllegalArgumentException("capacity");this.capacity=capacity;this.executor=executor;
    }
    public synchronized CompletableFuture<EnhancedSearchIndex> request(long version,List<Fact> facts,List<Condition> definitions){
        if(generation!=version){clear();generation=version;}
        var key=List.copyOf(facts);var existing=entries.get(key);if(existing!=null)return existing.future;
        var entry=new Entry(key,definitions);entries.put(key,entry);
        while(entries.size()>capacity){var oldest=entries.entrySet().iterator();var removed=oldest.next().getValue();oldest.remove();removed.future.cancel(false);}
        if(!draining){
            draining=true;
            try{executor.execute(this::drain);}catch(RuntimeException error){draining=false;entries.values().forEach(e->e.future.completeExceptionally(error));}
        }
        return entry.future;
    }
    private void drain(){
        while(true){
            Entry next=null;
            synchronized(this){
                for(var entry:entries.values())if(!entry.started&&!entry.future.isDone()){next=entry;entry.started=true;break;}
                if(next==null){draining=false;return;}
            }
            try{next.future.complete(new EnhancedSearchIndex(next.facts,next.definitions));}
            catch(Throwable error){next.future.completeExceptionally(error);}
        }
    }
    public synchronized void clear(){entries.values().forEach(e->e.future.cancel(false));entries.clear();generation=Long.MIN_VALUE;}
}
