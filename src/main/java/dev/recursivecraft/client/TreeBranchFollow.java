package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads.TreeNodeView;
import java.util.*;

/** Choose a route once per structural change. Never scan the plan from a render tick. */
final class TreeBranchFollow {
    private record Stop(int id, String key) {}
    private final List<Stop> route = new ArrayList<>();
    private String anchor = "";
    private int cursor;
    private final NavigableMap<Long,TreeGrowthCamera.Bounds> waves = new TreeMap<>();
    private TreeGrowthCamera.Bounds shown;

    void reset(String key) {
        anchor = key;
        route.clear();
        cursor = 0;
    }

    void rebuild(List<TreeNodeView> nodes, Map<Integer,String> keys, Map<Integer,TreeNodeView> byId, long now) {
        if (nodes.isEmpty()) { reset(""); return; }
        String current = route.isEmpty() ? "" : route.get(cursor).key();
        // Payload order is preorder. A user-selected occurrence wins over every sibling,
        // even if several branches produce the same material or IDs change on a refresh.
        int start = 0;
        if (!anchor.isEmpty()) {
            while (start < nodes.size() && !anchor.equals(keys.get(nodes.get(start).id()))) start++;
            if (start == nodes.size()) { start = 0; anchor = ""; }
        }
        var base = nodes.get(start);
        var best = base;
        for (int i=start+1; i<nodes.size(); i++) {
            var n = nodes.get(i);
            if (n.depth() <= base.depth()) break;
            boolean gap = n.missing()>0 || n.cycle();
            boolean oldGap = best.missing()>0 || best.cycle();
            // A shallow shortage must not stop tracking the rest of a growing branch.
            if (n.depth() > best.depth() || (n.depth() == best.depth() && gap && !oldGap)) best = n;
        }
        route.clear();
        for (var n=best; n!=null && route.size()<nodes.size(); n=byId.get(n.parent())) {
            String key=keys.get(n.id());
            if (key == null) break;
            route.add(new Stop(n.id(),key));
        }
        Collections.reverse(route);
        if (anchor.isEmpty() && route.size()>2) anchor=route.get(1).key();
        int retained=-1, selected=0;
        for(int i=0;i<route.size();i++) {
            if(route.get(i).key().equals(current)) retained=i;
            if(route.get(i).id()==base.id()) selected=i;
        }
        if (retained>=0) cursor=retained;
        else cursor=selected;
    }

    int focus(PlanningTreeMotion motion, long now) {
        // An entire deep tail can arrive on the same tick. Consume it in one frame.
        while (cursor+1 < route.size() && motion.visible(route.get(cursor+1).key(), now)) cursor++;
        return route.get(cursor).id();
    }

    void beginLayout() {
        waves.clear();
        shown = null;
    }

    void include(long arrival, TreeGrowthCamera.Bounds card, long now) {
        if (arrival <= now) shown = union(shown, card);
        else waves.merge(arrival, card, TreeBranchFollow::union);
    }

    private static TreeGrowthCamera.Bounds union(TreeGrowthCamera.Bounds a, TreeGrowthCamera.Bounds b) {
        if (a == null) return b;
        return new TreeGrowthCamera.Bounds(Math.min(a.left(), b.left()), Math.min(a.top(), b.top()),
                Math.max(a.right(), b.right()), Math.max(a.bottom(), b.bottom()));
    }

    TreeGrowthCamera.Bounds scene(long now, TreeGrowthCamera.Bounds focus) {
        // Fit the wave as its beams start; only actually revealed cards can trigger panning.
        while (!waves.isEmpty() && waves.firstKey() <= now + PlanningTreeMotion.EDGE_MILLIS)
            shown = union(shown, waves.pollFirstEntry().getValue());
        return union(shown, focus);
    }
}
