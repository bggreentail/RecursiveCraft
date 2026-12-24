package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads.MaterialView;
import dev.recursivecraft.network.CraftlinePayloads.TreeNodeView;
import java.util.*;

/** Diagnostics retain occurrence IDs: two pending uses of iron are distinct locations. */
final class PlanningDiagnosticRows {
    record Row(int nodeId,String item,long amount,boolean pending) {}
    static List<Row> build(List<TreeNodeView> nodes,List<MaterialView> missing){
        var ordered=nodes.stream().sorted(Comparator.comparingInt(TreeNodeView::depth).thenComparingInt(TreeNodeView::id)).toList();
        var rows=new ArrayList<Row>();
        for(var node:ordered)if(node.deferred())rows.add(new Row(node.id(),node.item(),node.required(),true));
        Map<String,Integer> missingTargets=new HashMap<>();
        for(var node:ordered)if(node.missing()>0)missingTargets.putIfAbsent(node.item(),node.id());
        for(var material:missing)rows.add(new Row(missingTargets.getOrDefault(material.item(),-1),material.item(),material.amount(),false));
        return List.copyOf(rows);
    }

    /** Branch view has its own shortages; the plan-wide aggregate may include sibling branches. */
    static List<Row> buildBranch(List<TreeNodeView> nodes) {
        var ordered = nodes.stream().sorted(Comparator.comparingInt(TreeNodeView::depth)
                .thenComparingInt(TreeNodeView::id)).toList();
        var rows = new ArrayList<Row>();
        for (var node : ordered) if (node.deferred())
            rows.add(new Row(node.id(), node.item(), node.required(), true));
        Set<Integer> hasMissingDescendant = new HashSet<>();
        Map<Integer, TreeNodeView> byId = new HashMap<>();
        for (var node : ordered) byId.put(node.id(), node);
        for (var node : ordered) if (node.missing() > 0) {
            int parent = node.parent();
            while (byId.containsKey(parent)) {
                hasMissingDescendant.add(parent);
                parent = byId.get(parent).parent();
            }
        }
        for (var node : ordered) if (node.missing() > 0 && !hasMissingDescendant.contains(node.id()))
            rows.add(new Row(node.id(), node.item(), node.missing(), false));
        return List.copyOf(rows);
    }
}
