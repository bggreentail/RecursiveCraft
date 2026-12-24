package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One inventory view, one batch. Empty slots cannot be promised to two keys. */
final class SlotBatchPlan<K> {
    interface Slot<K> {
        K key();
        default long stored() { return 0; }
        default String address() { return ""; }
        default int index() { return -1; }
        default int slots() { return -1; }
        long capacity(K key, long requested);
        long insert(K key, long amount);
    }
    record Placement<K>(Slot<K> slot, K key, long amount) { }
    private final long operations;
    private final List<Placement<K>> placements;

    private SlotBatchPlan(long operations, List<Placement<K>> placements) {
        this.operations = operations;
        this.placements = List.copyOf(placements);
    }
    long operations() { return operations; }
    List<Placement<K>> placements() { return placements; }

    /** One occupied slot per ingredient occurrence, including repeated keys. */
    static <K> SlotBatchPlan<K> distinctUnits(List<Slot<K>> slots, Map<K, Long> inputs) {
        var units = new ArrayList<K>();
        for (var entry : inputs.entrySet()) {
            if (entry.getValue() <= 0 || entry.getValue() > slots.size() - units.size())
                return new SlotBatchPlan<>(0, List.of());
            for (long i = 0; i < entry.getValue(); i++) units.add(entry.getKey());
        }
        int[] owners = new int[slots.size()];
        java.util.Arrays.fill(owners, -1);
        boolean[][] accepts = new boolean[units.size()][slots.size()];
        for (int u = 0; u < units.size(); u++) for (int s = 0; s < slots.size(); s++) {
            var slot = slots.get(s);
            accepts[u][s] = slot.key() == null && slot.capacity(units.get(u), 1) >= 1;
        }
        for (int u = 0; u < units.size(); u++)
            if (!assignUnit(u, accepts, owners, new boolean[slots.size()]))
                return new SlotBatchPlan<>(0, List.of());
        var result = new ArrayList<Placement<K>>();
        for (int s = 0; s < owners.length; s++) if (owners[s] >= 0)
            result.add(new Placement<>(slots.get(s), units.get(owners[s]), 1));
        return new SlotBatchPlan<>(1, result);
    }

    private static boolean assignUnit(int unit, boolean[][] accepts, int[] owners, boolean[] visited) {
        for (int slot = 0; slot < owners.length; slot++) {
            if (!accepts[unit][slot] || visited[slot]) continue;
            visited[slot] = true;
            if (owners[slot] < 0 || assignUnit(owners[slot], accepts, owners, visited)) {
                owners[slot] = unit;
                return true;
            }
        }
        return false;
    }

    /** Equalize independent, single-input work lanes without reducing the feasible batch. */
    SlotBatchPlan<K> balanced(List<Slot<K>> slots, K key) {
        long total=placements.stream().mapToLong(Placement::amount).sum();
        if(total==0)return this;
        long[] capacities=new long[slots.size()];
        long high=total;
        for(int i=0;i<slots.size();i++) {
            var slot=slots.get(i);
            if(slot.key()==null || Objects.equals(slot.key(),key)) capacities[i]=Math.max(0,Math.min(total,slot.capacity(key,total)));
            if(capacities[i]>0)high=Math.max(high,Math.addExact(slot.stored(),total));
        }
        long low=0;
        while(low<high) {
            long mid=low+(high-low)/2;
            long sum=0;
            for(int i=0;i<slots.size()&&sum<total;i++)sum+=Math.min(total-sum,Math.min(capacities[i],Math.max(0,mid-slots.get(i).stored())));
            if(sum>=total)high=mid;else low=mid+1;
        }
        List<Placement<K>> result=new ArrayList<>();long remaining=total;
        for(int i=0;i<slots.size()&&remaining>0;i++) {
            long amount=Math.min(remaining,Math.min(capacities[i],Math.max(0,low-slots.get(i).stored())));
            if(amount>0){result.add(new Placement<>(slots.get(i),key,amount));remaining-=amount;}
        }
        return remaining==0?new SlotBatchPlan<>(operations,result):this;
    }

    static <K> SlotBatchPlan<K> prepare(List<Slot<K>> slots, Map<K, Long> inputs, long maximum) {
        if (inputs.values().stream().anyMatch(amount -> amount <= 0)) throw new IllegalArgumentException("input amount");
        long high = Math.max(0, maximum), low = 0;
        for (long amount : inputs.values()) high = Math.min(high, Long.MAX_VALUE / amount);
        SlotBatchPlan<K> best = new SlotBatchPlan<>(0, List.of());
        // Query each real slot once per key. All subsequent sizing is in memory.
        Map<K, long[]> capacities = new LinkedHashMap<>();
        for (var input : inputs.entrySet()) {
            long[] values = new long[slots.size()];
            long requested = input.getValue() * high;
            for (int i = 0; i < values.length; i++) {
                K existing = slots.get(i).key();
                if (existing == null || Objects.equals(existing, input.getKey()))
                    values[i] = Math.max(0, Math.min(requested, slots.get(i).capacity(input.getKey(), requested)));
            }
            capacities.put(input.getKey(), values);
        }
        List<K> keys = new ArrayList<>(inputs.keySet());
        keys.sort(Comparator.comparingLong(key -> java.util.Arrays.stream(capacities.get(key)).filter(n -> n > 0).count()));
        while (low < high) {
            long mid = low + (high - low) / 2 + 1;
            var attempt = allocate(slots, inputs, capacities, keys, mid);
            if (attempt == null) high = mid - 1;
            else { low = mid; best = attempt; }
        }
        return best;
    }
    private static <K> SlotBatchPlan<K> allocate(List<Slot<K>> slots, Map<K, Long> inputs,
            Map<K, long[]> capacities, List<K> keys, long operations) {
        boolean[] assigned = new boolean[slots.size()];
        List<Placement<K>> result = new ArrayList<>();
        for (K key : keys) {
            long remaining = inputs.get(key) * operations;
            // Fill matching existing stacks first, leaving general empty slots free.
            for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                for (int i = 0; i < slots.size() && remaining > 0; i++) {
                    if (assigned[i] || (slots.get(i).key() == null ? 1 : 0) != pass) continue;
                    long amount = Math.min(remaining, capacities.get(key)[i]);
                    if (amount <= 0) continue;
                    assigned[i] = true;
                    result.add(new Placement<>(slots.get(i), key, amount));
                    remaining -= amount;
                }
            }
            if (remaining > 0) return reallocate(slots, inputs, capacities, keys, operations);
        }
        return new SlotBatchPlan<>(operations, result);
    }

    /** Search only after the usual allocation fails. All probes remain in prepare(). */
    private static <K> SlotBatchPlan<K> reallocate(List<Slot<K>> slots, Map<K, Long> inputs,
            Map<K, long[]> capacities, List<K> keys, long operations) {
        long[][] room = new long[keys.size()][];
        long[] needed = new long[keys.size()];
        int[] owners = new int[slots.size()];
        long[] amounts = new long[slots.size()];
        java.util.Arrays.fill(owners, -1);
        for (int key = 0; key < keys.size(); key++) {
            room[key] = capacities.get(keys.get(key));
            needed[key] = inputs.get(keys.get(key)) * operations;
        }
        // Occupied matching slots cannot serve any other input. Keep their old priority.
        for (int slot = 0; slot < slots.size(); slot++) if (slots.get(slot).key() != null) {
            for (int key = 0; key < keys.size(); key++) if (room[key][slot] > 0 && needed[key] > 0) {
                owners[slot] = key;
                amounts[slot] = Math.min(needed[key], room[key][slot]);
                needed[key] -= amounts[slot];
                break;
            }
        }
        var search = new Reallocation(room, needed, owners, amounts);
        if (!search.assign(0)) return null;
        var result = new ArrayList<Placement<K>>();
        for (int slot = 0; slot < owners.length; slot++) if (amounts[slot] > 0)
            result.add(new Placement<>(slots.get(slot), keys.get(owners[slot]), amounts[slot]));
        return new SlotBatchPlan<>(operations, result);
    }

    private static final class Reallocation {
        final long[][] room;
        final long[] needed, amounts;
        final int[] owners;
        final java.util.Set<String> failed = new java.util.HashSet<>();

        Reallocation(long[][] room, long[] needed, int[] owners, long[] amounts) {
            this.room = room; this.needed = needed; this.owners = owners; this.amounts = amounts;
        }

        boolean assign(int key) {
            while (key < needed.length && needed[key] == 0) key++;
            if (key == needed.length) return true;
            if (!possible(key)) return false;
            // If every outstanding input fits a single slot, augmenting paths solve
            // the overlap directly, including arbitrarily long reassignment chains.
            if (singleSlots(key)) return true;
            var mask = new java.util.BitSet(owners.length);
            for (int slot = 0; slot < owners.length; slot++) if (owners[slot] >= 0) mask.set(slot);
            String state = key + ":" + mask;
            if (failed.contains(state)) return false;
            var candidates = new ArrayList<Integer>();
            for (int slot = 0; slot < owners.length; slot++)
                if (owners[slot] < 0 && room[key][slot] > 0) candidates.add(slot);
            final int active = key;
            candidates.sort(Comparator.comparingInt((Integer slot) -> competitors(active, slot))
                    .thenComparing((Integer slot) -> room[active][slot], Comparator.reverseOrder()));
            long[] suffix = new long[candidates.size() + 1];
            for (int i = candidates.size() - 1; i >= 0; i--)
                suffix[i] = cappedAdd(suffix[i + 1], room[key][candidates.get(i)], needed[key]);
            if (choose(key, candidates, suffix, 0, needed[key])) return true;
            failed.add(state);
            return false;
        }

        boolean possible(int first) {
            int demandSlots = 0, freeSlots = 0;
            for (int owner : owners) if (owner < 0) freeSlots++;
            for (int key = first; key < needed.length; key++) if (needed[key] > 0) {
                var capacities = new ArrayList<Long>();
                long available = 0;
                for (int slot = 0; slot < owners.length; slot++) if (owners[slot] < 0) {
                    available = cappedAdd(available, room[key][slot], needed[key]);
                    if (room[key][slot] > 0) capacities.add(room[key][slot]);
                }
                if (available < needed[key]) return false;
                capacities.sort(Comparator.reverseOrder());
                long remaining = needed[key];
                for (long capacity : capacities) {
                    demandSlots++;
                    remaining -= Math.min(remaining, capacity);
                    if (remaining == 0) break;
                }
            }
            return demandSlots <= freeSlots;
        }

        boolean singleSlots(int first) {
            int[] matching = new int[owners.length];
            java.util.Arrays.fill(matching, -1);
            for (int key = first; key < needed.length; key++) if (needed[key] > 0
                    && !match(key, matching, new boolean[owners.length])) return false;
            for (int slot = 0; slot < matching.length; slot++) if (matching[slot] >= 0) {
                owners[slot] = matching[slot]; amounts[slot] = needed[matching[slot]];
            }
            return true;
        }

        boolean match(int key, int[] matching, boolean[] visited) {
            for (int slot = 0; slot < owners.length; slot++) {
                if (owners[slot] >= 0 || visited[slot] || room[key][slot] < needed[key]) continue;
                visited[slot] = true;
                if (matching[slot] < 0 || match(matching[slot], matching, visited)) {
                    matching[slot] = key; return true;
                }
            }
            return false;
        }

        boolean choose(int key, List<Integer> slots, long[] suffix, int index, long remaining) {
            if (remaining == 0) return assign(key + 1);
            if (index == slots.size() || suffix[index] < remaining) return false;
            int slot = slots.get(index);
            long amount = Math.min(remaining, room[key][slot]);
            owners[slot] = key; amounts[slot] = amount;
            if (choose(key, slots, suffix, index + 1, remaining - amount)) return true;
            owners[slot] = -1; amounts[slot] = 0;
            return choose(key, slots, suffix, index + 1, remaining);
        }

        int competitors(int first, int slot) {
            int count = 0;
            for (int key = first + 1; key < needed.length; key++)
                if (needed[key] > 0 && room[key][slot] > 0) count++;
            return count;
        }

        static long cappedAdd(long left, long right, long cap) {
            return left + Math.min(cap - left, right);
        }
    }
    boolean valid() {
        return placements.stream().allMatch(p -> p.slot.capacity(p.key, p.amount) >= p.amount);
    }
    long insert(K key) {
        long total = 0;
        for (var placement : placements) {
            if (!Objects.equals(key, placement.key)) continue;
            long inserted = Math.max(0, Math.min(placement.amount, placement.slot.insert(key, placement.amount)));
            total += inserted;
            if (inserted < placement.amount) break;
        }
        return total;
    }
}
