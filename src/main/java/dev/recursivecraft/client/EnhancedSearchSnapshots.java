package dev.recursivecraft.client;

import dev.recursivecraft.search.SearchIndexCache;
import java.util.concurrent.Executors;

/** Client-thread capture; the worker sees only immutable Fact/Condition values. */
final class EnhancedSearchSnapshots {
    private EnhancedSearchSnapshots(){}
    static final SearchIndexCache CACHE=new SearchIndexCache(3,Executors.newSingleThreadExecutor(task->{
        var thread=new Thread(task,"RecursiveCraft-search-index");thread.setDaemon(true);return thread;
    }));
}
