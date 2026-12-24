package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Conserves real input counts; empty lanes are shared among distinct recipes. */
public final class SmeltingDistribution {
    private SmeltingDistribution() {}
    public static void balance(List<String> wires, int[] counts, int[] progress) {
        // Refill markers are not physical stock and must not reserve lanes from a new recipe.
        boolean hasStock=false;
        for(int count:counts)if(count>0){hasStock=true;break;}
        if(!hasStock)return; // Preserve background refill choices, rendered as empty slots.
        for(int i=0;i<wires.size();i++)if(counts[i]<=0){wires.set(i,"");progress[i]=0;}
        var groups = new LinkedHashMap<String, List<Integer>>();
        var empty = new ArrayList<Integer>();
        for (int i = 0; i < wires.size(); i++) {
            if (wires.get(i).isBlank()) empty.add(i);
            else groups.computeIfAbsent(wires.get(i), key -> new ArrayList<>()).add(i);
        }
        if (groups.isEmpty()) return;
        var keys = new ArrayList<>(groups.keySet());
        for (int i = 0; i < empty.size(); i++) {
            String key = keys.get(i % keys.size());
            int slot = empty.get(i);
            wires.set(slot, key);
            groups.get(key).add(slot);
        }
        for (var slots : groups.values()) {
            long total = 0;
            for (int slot : slots) total += counts[slot];
            int share = (int)(total / slots.size()), remainder = (int)(total % slots.size());
            for (int i = 0; i < slots.size(); i++) {
                int slot = slots.get(i);
                counts[slot] = share + (i < remainder ? 1 : 0);
                if (counts[slot] == 0) progress[slot] = 0;
            }
        }
    }
}
