package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads.TreeNodeView;
import java.util.*;

/** Exact parent/segment interning: no full ancestor strings and no hash-only identity. */
final class TreeOccurrenceIndex {
    private record Sibling(String parent, String item) { }
    private record Occurrence(Sibling sibling, int ordinal) { }
    private Map<Occurrence, String> previous = Map.of();
    private long sequence;

    Map<Integer, String> update(List<TreeNodeView> nodes) {
        Map<Integer, String> keys = new HashMap<>();
        Map<Sibling, Integer> counts = new HashMap<>();
        Map<Occurrence, String> next = new HashMap<>();
        for (var node : nodes) {
            var sibling = new Sibling(keys.getOrDefault(node.parent(), ""), node.item());
            var occurrence = new Occurrence(sibling, counts.merge(sibling, 1, Integer::sum));
            String key = previous.get(occurrence);
            if (key == null) key = "n" + sequence++;
            keys.put(node.id(), key);
            next.put(occurrence, key);
        }
        previous = next;
        return keys;
    }

    void clear() { previous = Map.of(); }

    static boolean sameStructure(List<TreeNodeView> left, List<TreeNodeView> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            var a = left.get(i); var b = right.get(i);
            if (a.id()!=b.id() || a.parent()!=b.parent() || a.depth()!=b.depth() || !a.item().equals(b.item())) return false;
        }
        return true;
    }
}
