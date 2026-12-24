package dev.recursivecraft.content;

import java.util.*;
import java.util.function.Predicate;

/** Processes only an owned snapshot; never keeps an iterator over AE's mutable live cache across ticks. */
public final class MossInterfaceSnapshotBatch<K> {
    private final Iterator<? extends Map.Entry<K,Long>> source;
    private final Predicate<K> included;
    private final Map<K,Long> result=new HashMap<>();
    public MossInterfaceSnapshotBatch(Iterator<? extends Map.Entry<K,Long>> source,Predicate<K> included){this.source=source;this.included=included;}
    public boolean step(int limit){for(int i=0;i<limit&&source.hasNext();i++){var entry=source.next();if(entry.getValue()>0&&included.test(entry.getKey()))result.put(entry.getKey(),entry.getValue());}return !source.hasNext();}
    public Map<K,Long> result(){if(source.hasNext())throw new IllegalStateException("snapshot is incomplete");return result;}
}
