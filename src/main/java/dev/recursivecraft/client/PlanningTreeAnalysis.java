package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Ancestor union in linear work, including many problems sharing the same deep path. */
final class PlanningTreeAnalysis {
    private PlanningTreeAnalysis() { }

    static Set<Integer> problemParents(List<CraftlinePayloads.TreeNodeView> nodes) {
        var byId = new HashMap<Integer, CraftlinePayloads.TreeNodeView>();
        nodes.forEach(node -> byId.put(node.id(), node));
        var result = new HashSet<Integer>();
        for (var problem : nodes) {
            if (!problem.cycle() && !problem.pruned() && problem.missing() <= 0) continue;
            var cursor = problem;
            while (cursor.parent() >= 0) {
                var parent = byId.get(cursor.parent());
                if (parent == null || !result.add(parent.id())) break;
                cursor = parent;
            }
        }
        return Set.copyOf(result);
    }
}
