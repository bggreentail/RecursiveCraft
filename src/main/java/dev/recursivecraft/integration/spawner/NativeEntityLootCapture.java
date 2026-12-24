package dev.recursivecraft.integration.spawner;

import java.util.*;
import java.util.function.*;

/** One capture spans table, virtual custom drops, equipment and the cancellable drop event. */
public final class NativeEntityLootCapture {
    private NativeEntityLootCapture() { }
    public static <T> List<T> collect(Function<Collection<T>,Collection<T>> capture,Runnable table,
            Runnable custom,Runnable equipment,Predicate<Collection<T>> cancelled) {
        Collection<T> drops=new ArrayList<>();Collection<T> previous=capture.apply(drops);
        try {
            table.run();custom.run();equipment.run();
            return cancelled.test(drops)?List.of():List.copyOf(drops);
        } finally {capture.apply(previous);}
    }
}
