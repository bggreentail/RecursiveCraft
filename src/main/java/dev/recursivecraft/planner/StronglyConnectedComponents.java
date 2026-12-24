package dev.recursivecraft.planner;

import java.util.*;

/** Iterative SCC decomposition, including the condensation DAG. */
public final class StronglyConnectedComponents {
    private StronglyConnectedComponents() {}

    public record Components<K>(List<Set<K>> members, Map<K,Integer> membership,
            List<Set<Integer>> outgoing, Set<K> cyclic) {
        public Components {
            members=members.stream().map(Set::copyOf).toList();
            membership=Map.copyOf(membership);
            outgoing=outgoing.stream().map(Set::copyOf).toList();
            cyclic=Set.copyOf(cyclic);
        }
        public Set<K> component(K key) {
            Integer id=membership.get(key);
            return id==null?Set.of(key):members.get(id);
        }
    }

    public static <K> Set<K> cyclicResources(List<RecipeSpec<K>> recipes) {
        return analyze(recipes).cyclic();
    }

    public static <K> Components<K> analyze(List<RecipeSpec<K>> recipes) {
        Map<K,Set<K>> graph=new LinkedHashMap<>();
        for(var recipe:recipes) {
            var edges=graph.computeIfAbsent(recipe.output(),ignored->new LinkedHashSet<>());
            for(var ingredient:recipe.ingredients())edges.addAll(ingredient.alternatives());
        }
        return decompose(graph);
    }

    public static <K> Components<K> decompose(Map<K,Set<K>> input) {
        Map<K,Set<K>> graph=new LinkedHashMap<>(),reverse=new LinkedHashMap<>();
        input.forEach((key,edges)-> {
            graph.computeIfAbsent(key,ignored->new LinkedHashSet<>()).addAll(edges);
            reverse.computeIfAbsent(key,ignored->new LinkedHashSet<>());
            for(K child:edges) {
                graph.computeIfAbsent(child,ignored->new LinkedHashSet<>());
                reverse.computeIfAbsent(child,ignored->new LinkedHashSet<>()).add(key);
            }
        });
        record Frame<K>(K key,Iterator<K> children) {}
        List<K> finish=new ArrayList<>();Set<K> visited=new HashSet<>();
        var frames=new ArrayDeque<Frame<K>>();
        for(K root:graph.keySet()) {
            if(!visited.add(root))continue;
            frames.push(new Frame<>(root,graph.get(root).iterator()));
            while(!frames.isEmpty()) {
                checkCancelled();
                var frame=frames.peek();
                if(frame.children().hasNext()) {
                    K child=frame.children().next();
                    if(visited.add(child))frames.push(new Frame<>(child,graph.get(child).iterator()));
                } else { finish.add(frame.key());frames.pop(); }
            }
        }
        List<Set<K>> members=new ArrayList<>();Map<K,Integer> membership=new HashMap<>();
        var pending=new ArrayDeque<K>();Set<K> cyclic=new HashSet<>();
        for(int i=finish.size()-1;i>=0;i--) {
            K root=finish.get(i);if(membership.containsKey(root))continue;
            int id=members.size();Set<K> component=new LinkedHashSet<>();
            membership.put(root,id);pending.push(root);
            while(!pending.isEmpty()) {
                checkCancelled();K key=pending.pop();component.add(key);
                for(K parent:reverse.get(key))if(membership.putIfAbsent(parent,id)==null)pending.push(parent);
            }
            if(component.size()>1 || graph.get(root).contains(root))cyclic.addAll(component);
            members.add(component);
        }
        List<Set<Integer>> outgoing=new ArrayList<>();for(int i=0;i<members.size();i++)outgoing.add(new LinkedHashSet<>());
        graph.forEach((key,edges)-> {
            int source=membership.get(key);
            for(K child:edges) {int destination=membership.get(child);if(source!=destination)outgoing.get(source).add(destination);}
        });
        return new Components<>(members,membership,outgoing,cyclic);
    }

    private static void checkCancelled() {
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
    }
}
