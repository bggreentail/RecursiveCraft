package dev.recursivecraft.compat.automation;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Ordered native adapters. Null declines; every non-null result, including failure, is final. */
public final class CompatibilityPipeline<C, R> {
    public record Adapter<C, R>(String id, Function<C, R> action) {
        public Adapter { Objects.requireNonNull(id); Objects.requireNonNull(action); }
    }

    private final List<Adapter<C, R>> adapters;

    public CompatibilityPipeline(List<Adapter<C, R>> adapters) {
        this.adapters = List.copyOf(adapters);
        var ids = new HashSet<String>();
        for (var adapter : adapters)
            if (adapter.id().isBlank() || !ids.add(adapter.id()))
                throw new IllegalArgumentException("Invalid or duplicate compatibility adapter: " + adapter.id());
    }

    public R dispatch(C context) {
        for (var adapter : adapters) {
            R result = adapter.action().apply(context);
            if (result != null) return result;
        }
        return null;
    }

    public List<String> adapterIds() { return adapters.stream().map(Adapter::id).toList(); }
}
