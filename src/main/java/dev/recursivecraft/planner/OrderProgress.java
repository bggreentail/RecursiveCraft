package dev.recursivecraft.planner;

import java.util.List;

/** Per-step durable counters, independent of Minecraft and of the scheduler's selected lane. */
public final class OrderProgress {
    public static long[] mergeSnapshot(long[] counts, int[] mapping, int size) {
        if (counts.length != mapping.length) throw new IllegalArgumentException("Invalid merge mapping");
        long[] merged = new long[size];
        for (int i = 0; i < counts.length; i++) {
            int index = mapping[i];
            if (index < 0 || index >= size || counts[i] < 0) throw new IllegalArgumentException("Invalid merge entry");
            merged[index] = Math.addExact(merged[index], counts[i]);
        }
        return merged;
    }
    private final long[] totals;
    private final long[] completed;
    private List<int[]> dependencies;
    private final boolean[] settled;
    private boolean readinessDirty = true;

    public OrderProgress(long[] totals, int legacyStep, long legacyCompleted) {
        this.totals = totals.clone();
        completed = new long[totals.length];
        settled = new boolean[totals.length];
        var serial = new java.util.ArrayList<int[]>();
        for (int i = 0; i < totals.length; i++) {
            if (totals[i] <= 0) throw new IllegalArgumentException("Invalid operation count");
            completed[i] = i < legacyStep ? totals[i] : i == legacyStep ? Math.clamp(legacyCompleted, 0, totals[i]) : 0;
            serial.add(i == 0 ? new int[0] : new int[]{i - 1});
        }
        dependencies = List.copyOf(serial);
    }

    public void dependencies(List<int[]> values) {
        if (values.size() != totals.length) throw new IllegalArgumentException("Invalid dependency count");
        for (int i = 0; i < values.size(); i++) {
            for (int parent : values.get(i)) {
                if (parent < 0 || parent >= i) throw new IllegalArgumentException("Dependency is not earlier");
            }
        }
        dependencies = values.stream().map(int[]::clone).toList();
        readinessDirty = true;
    }

    public boolean ready(int step) {
        if (done(step)) return false;
        if (readinessDirty) {
            // An out-of-order completed step loaded under a changed/legacy graph
            // cannot hide an unfinished ancestor from subsequent consumers.
            for (int index = 0; index < totals.length; index++) {
                settled[index] = done(index);
                for (int parent : dependencies.get(index)) if (!settled[parent]) settled[index] = false;
            }
            readinessDirty = false;
        }
        for (int parent : dependencies.get(step)) if (!settled[parent]) return false;
        return true;
    }

    public boolean done(int step) { return completed[step] >= totals[step]; }
    public long completed(int step) { return completed[step]; }
    public void complete(int step, long operations) {
        completed[step] += Math.min(Math.max(0, operations), totals[step] - completed[step]);
        readinessDirty = true;
    }
    public int firstIncomplete() {
        for (int i = 0; i < totals.length; i++) if (!done(i)) return i;
        return totals.length;
    }
    public long[] snapshot() { return completed.clone(); }
    public void restore(long[] values) {
        if (values.length != totals.length) throw new IllegalArgumentException("Invalid progress count");
        for (int i = 0; i < values.length; i++) completed[i] = Math.clamp(values[i], 0, totals[i]);
        readinessDirty = true;
    }
}
