package dev.recursivecraft.planner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keeps original resource allocation order, including competing consumers and returned tools. */
public final class OrderDependencies {
    private OrderDependencies() {}
    public record Access<K>(Set<K> resources, boolean barrier) {
        public Access { resources = Set.copyOf(resources); }
    }

    public record Flow<K>(Set<K> inputs, Set<K> outputs, boolean barrier) {
        public Flow { inputs = Set.copyOf(inputs); outputs = Set.copyOf(outputs); }
    }

    /** Acyclic recipes can stream actual inventory between batches. Keep cycles and
     * unknown side effects ordered; a shared read alone is not a dependency. */
    public static <K> List<int[]> streaming(List<Flow<K>> flows) {
        List<int[]> result = new ArrayList<>();
        int start = 0, previousBarrier = -1;
        for (int end = 0; end <= flows.size(); end++) {
            if (end < flows.size() && !flows.get(end).barrier()) continue;
            var segment = flows.subList(start, end);
            Set<K> cyclic = cycleResources(segment);
            var conservative = cyclic.isEmpty() ? List.<int[]>of() : build(segment.stream().map(flow -> {
                Set<K> all = new LinkedHashSet<>(flow.inputs()); all.addAll(flow.outputs());
                all.retainAll(cyclic); // Never mix relaxed consumers with conservative downstream last-touch locks.
                return new Access<>(all, false);
            }).toList());
            for (int i = 0; i < segment.size(); i++) {
                Set<Integer> parents = new LinkedHashSet<>();
                if (previousBarrier >= 0) parents.add(previousBarrier);
                var flow = segment.get(i);
                boolean ordered = flow.inputs().stream().anyMatch(cyclic::contains)
                        || flow.outputs().stream().anyMatch(cyclic::contains);
                if (ordered) for (int parent : conservative.get(i)) parents.add(start + parent);
                result.add(parents.stream().mapToInt(Integer::intValue).sorted().toArray());
            }
            if (end < flows.size()) {
                // A barrier must wait for every branch, not only the last consumer.
                int from = previousBarrier < 0 ? start : previousBarrier;
                result.add(java.util.stream.IntStream.range(from, end).toArray());
                previousBarrier = end;
            }
            start = end + 1;
        }
        return List.copyOf(result);
    }

    private static <K> Set<K> cycleResources(List<Flow<K>> flows) {
        Map<K, Set<K>> graph = new HashMap<>();
        int edges = 0;
        for (var flow : flows) {
            for (K output : flow.outputs()) graph.computeIfAbsent(output,ignored->new LinkedHashSet<>());
            for (K input : flow.inputs()) {
                var children = graph.computeIfAbsent(input, ignored -> new LinkedHashSet<>());
                for (K output : flow.outputs()) if (children.add(output)) {
                    if (++edges > 250_000) {
                        Set<K> all = new LinkedHashSet<>();
                        flows.forEach(value -> { all.addAll(value.inputs()); all.addAll(value.outputs()); });
                        return all;
                    }
                }
            }
        }
        // Unlike Kahn's remaining vertices, SCC membership excludes acyclic descendants.
        return StronglyConnectedComponents.decompose(graph).cyclic();
    }

    public static <K> List<int[]> build(List<Access<K>> accesses) {
        Map<K, Integer> lastTouch = new HashMap<>();
        List<int[]> result = new ArrayList<>();
        int barrier = -1;
        for (int index = 0; index < accesses.size(); index++) {
            Access<K> access = accesses.get(index);
            Set<Integer> dependencies = new LinkedHashSet<>();
            if (barrier >= 0) dependencies.add(barrier);
            if (access.barrier()) {
                dependencies.addAll(lastTouch.values());
                lastTouch.clear();
                barrier = index;
            } else {
                for (K resource : access.resources()) {
                    Integer previous = lastTouch.put(resource, index);
                    if (previous != null) dependencies.add(previous);
                }
            }
            result.add(dependencies.stream().mapToInt(Integer::intValue).sorted().toArray());
        }
        return List.copyOf(result);
    }
}
