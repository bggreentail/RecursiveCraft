package dev.recursivecraft.runtime;

/** Exact fluid accounting when opening 1000 mB buckets for fractional recipes. */
record FluidContainerPlan(long direct, long buckets, long remainder) {
    static FluidContainerPlan prepare(long requested, long stored, long availableBuckets) {
        if (requested < 0 || stored < 0 || availableBuckets < 0) throw new IllegalArgumentException();
        long direct = Math.min(requested, stored);
        long missing = requested - direct;
        long buckets = missing / 1000 + (missing % 1000 == 0 ? 0 : 1);
        if (buckets > availableBuckets) return null;
        return new FluidContainerPlan(direct, buckets, missing % 1000 == 0 ? 0 : 1000 - missing % 1000);
    }
}
