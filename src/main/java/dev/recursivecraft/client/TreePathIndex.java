package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads.TreeNodeView;
import java.util.*;

/** One segment per node; construct an ancestor list only for a requested interaction. */
final class TreePathIndex {
    private final Map<Integer, TreeNodeView> byId = new HashMap<>();
    private final Map<Integer, String> segments = new HashMap<>();
    private final Map<Integer, List<TreeNodeView>> children = new HashMap<>();
    TreePathIndex(List<TreeNodeView> nodes) {
        Map<String, Integer> occurrences = new HashMap<>();
        for (var node : nodes) {
            String base = node.item()+'\0'+node.ingredientKey()+'\0'+node.recipe();
            int occurrence = occurrences.merge(node.parent()+"\0"+base,1,Integer::sum)-1;
            byId.put(node.id(), node);
            segments.put(node.id(), base+'\0'+occurrence);
            children.computeIfAbsent(node.parent(), ignored -> new ArrayList<>()).add(node);
        }
    }
    List<String> path(int id) {
        var path = new ArrayList<String>();
        var seen = new HashSet<Integer>();
        for (var node = byId.get(id); node != null && seen.add(node.id()); node = byId.get(node.parent()))
            path.add(segments.get(node.id()));
        Collections.reverse(path);
        return List.copyOf(path);
    }
    TreeNodeView find(List<String> path, boolean materialsOnly) {
        List<TreeNodeView> candidates = children.getOrDefault(-1, List.of());
        for (int depth=0; depth<path.size(); depth++) {
            String wanted=materialsOnly?material(path.get(depth)):path.get(depth);
            var next = new ArrayList<TreeNodeView>();
            for (var node : candidates) {
                String segment=segments.get(node.id());
                if (!(materialsOnly?material(segment):segment).equals(wanted)) continue;
                if (depth==path.size()-1) return node;
                next.addAll(children.getOrDefault(node.id(),List.of()));
            }
            candidates=next;
        }
        return null;
    }
    private static String material(String segment) {
        int first=segment.indexOf('\0'),second=first<0?-1:segment.indexOf('\0',first+1),last=segment.lastIndexOf('\0');
        return second<0||last<=second?segment:segment.substring(0,second)+segment.substring(last);
    }
}
