package dev.recursivecraft.planner;

import java.util.*;
import java.util.function.Function;

/** Bounded graph transport with explicit bases, exact ordering and lazy immutable decoding. */
public final class ResidentRecipeGraphs<T, D> {
    public static final UUID NONE = new UUID(0, 0);
    private static final int MAX_TOTAL_RECIPES = 65_536;
    public record Update<T>(UUID id, UUID base, List<T> upserts, List<String> removed, List<String> order) {
        public Update { upserts = List.copyOf(upserts); removed = List.copyOf(removed); order = List.copyOf(order); }
    }
    public final class Graph {
        private final UUID id;
        private final List<T> values;
        private final Map<String, T> byId;
        private final DecodePool pool=decodePool;
        private List<D> decoded;
        private Graph(UUID id, List<T> values) {
            this.id = id; this.values = List.copyOf(values); this.byId = index(this.values);
        }
        public UUID id() { return id; }
        public List<T> values() { return values; }
        public synchronized List<D> decoded() {
            if (decoded == null) {
                if(rowDecoder==null)decoded=List.copyOf(decoder.apply(values));
                else {
                    var result=new ArrayList<D>(values.size());
                    for(T value:values) {
                        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                        PlanningWorkSession.checkpoint();result.add(pool.get(value));
                    }
                    decoded=List.copyOf(result);
                }
            }
            return decoded;
        }
    }
    private final Function<T, String> key;
    private final Function<List<T>, List<D>> decoder;
    private final Function<T,D> rowDecoder;
    private final class DecodePool {
        private record Row<T,D>(T source,D decoded) {}
        private final LinkedHashMap<String,Row<T,D>> rows=new LinkedHashMap<>(16,.75F,true);
        synchronized D get(T value) {
            String id=key.apply(value);var known=rows.get(id);
            if(known!=null && known.source().equals(value))return known.decoded();
            D decoded=Objects.requireNonNull(rowDecoder.apply(value));rows.put(id,new Row<>(value,decoded));
            while(rows.size()>MAX_TOTAL_RECIPES)rows.remove(rows.keySet().iterator().next());
            return decoded;
        }
    }
    private DecodePool decodePool=new DecodePool();
    private final int maximumValues;
    private final LinkedHashMap<UUID, Graph> entries = new LinkedHashMap<>(4, .75F, true);
    private final LinkedHashSet<UUID> acknowledged = new LinkedHashSet<>();

    public ResidentRecipeGraphs(Function<T, String> key, Function<List<T>, List<D>> decoder) {
        this(key, decoder, PlanningGraphLimits.MAX_RECIPES);
    }

    public ResidentRecipeGraphs(Function<T, String> key, Function<List<T>, List<D>> decoder, int maximumValues) {
        this(key,decoder,maximumValues,null);
    }

    /** Decoder results must be immutable and depend only on the complete row contents. */
    public static <T,D> ResidentRecipeGraphs<T,D> incremental(Function<T,String> key,Function<T,D> rowDecoder,int maximumValues) {
        return new ResidentRecipeGraphs<>(key,null,maximumValues,Objects.requireNonNull(rowDecoder));
    }

    private ResidentRecipeGraphs(Function<T,String> key,Function<List<T>,List<D>> decoder,int maximumValues,Function<T,D> rowDecoder) {
        if (maximumValues < 1 || maximumValues > MAX_TOTAL_RECIPES) throw new IllegalArgumentException("Invalid graph bound");
        this.key = key; this.decoder = decoder; this.maximumValues = maximumValues;
        this.rowDecoder=rowDecoder;
    }

    public Graph prepare(List<T> values) {
        for (Graph graph : new ArrayList<>(entries.values())) if (graph.values.equals(values)) {
            entries.get(graph.id); return graph;
        }
        Graph graph = new Graph(UUID.randomUUID(), values); put(graph); return graph;
    }

    public void acknowledge(UUID id) {
        if (!entries.containsKey(id)) return;
        acknowledged.remove(id); acknowledged.add(id);
        while (acknowledged.size() > 4) acknowledged.remove(acknowledged.iterator().next());
    }

    public Update<T> full(Graph graph) { return new Update<>(graph.id, NONE, graph.values, List.of(), List.of()); }

    public Update<T> update(Graph graph) {
        if (acknowledged.contains(graph.id)) return new Update<>(graph.id, graph.id, List.of(), List.of(), List.of());
        Graph base = null;
        for (UUID id : acknowledged) if (entries.containsKey(id)) base = entries.get(id);
        if (base == null) return full(graph);
        var upserts = new ArrayList<T>();
        for (T value : graph.values) if (!value.equals(base.byId.get(key.apply(value)))) upserts.add(value);
        var removed = base.values.stream().map(key).filter(id -> !graph.byId.containsKey(id)).toList();
        if (upserts.size() + removed.size() >= graph.values.size()) return full(graph);
        var order = graph.values.stream().map(key).toList();
        if (order.equals(base.values.stream().map(key).toList())) order = List.of();
        return new Update<>(graph.id, base.id, upserts, removed, order);
    }

    /** A missing base returns null. Invalid or incomplete graphs throw rather than becoming raw leaves. */
    public Graph accept(Update<T> update) {
        if (update.id.equals(NONE)) throw new IllegalArgumentException("Missing graph identity");
        if (update.base.equals(NONE)) {
            if (!update.removed.isEmpty() || !update.order.isEmpty()) throw new IllegalArgumentException("Invalid full graph");
            return commit(update.id, update.upserts);
        }
        Graph base = entries.get(update.base);
        if (base == null) return null;
        if (update.id.equals(update.base)) {
            if (!update.upserts.isEmpty() || !update.removed.isEmpty() || !update.order.isEmpty())
                throw new IllegalArgumentException("Graph reference contains changes");
            return base;
        }
        var next = new LinkedHashMap<>(base.byId);
        for (String id : update.removed) if (next.remove(id) == null) throw new IllegalArgumentException("Unknown removed recipe");
        var changed = index(update.upserts);
        if (update.removed.stream().anyMatch(changed::containsKey)) throw new IllegalArgumentException("Conflicting recipe delta");
        next.putAll(changed);
        List<String> order = update.order.isEmpty() ? base.values.stream().map(key).toList() : update.order;
        if (order.size() != next.size() || new HashSet<>(order).size() != next.size() || !next.keySet().containsAll(order))
            throw new IllegalArgumentException("Incomplete recipe order");
        return commit(update.id, order.stream().map(next::get).toList());
    }

    private Graph commit(UUID id, List<T> values) {
        Graph existing = entries.get(id);
        if (existing != null) {
            if (!existing.values.equals(values)) throw new IllegalArgumentException("Graph identity changed contents");
            return existing;
        }
        Graph graph = new Graph(id, values); put(graph); return graph;
    }

    private Map<String, T> index(List<T> values) {
        if (values.size() > maximumValues) throw new IllegalArgumentException("Recipe graph limit exceeded");
        var result = new LinkedHashMap<String, T>();
        for (T value : values) if (result.putIfAbsent(Objects.requireNonNull(key.apply(value)), value) != null)
            throw new IllegalArgumentException("Duplicate recipe identity");
        return Collections.unmodifiableMap(result);
    }

    private void put(Graph graph) {
        entries.put(graph.id, graph);
        int total = entries.values().stream().mapToInt(value -> value.values.size()).sum();
        while (entries.size() > 4 || total > MAX_TOTAL_RECIPES) {
            var first = entries.entrySet().iterator().next();
            total -= first.getValue().values.size(); entries.remove(first.getKey()); acknowledged.remove(first.getKey());
        }
    }

    public void clear() { entries.clear(); acknowledged.clear();decodePool=new DecodePool(); }
}
