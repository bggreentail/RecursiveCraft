package dev.recursivecraft.runtime;

import java.util.function.LongSupplier;

/** Different capability views may expose the same tank. Choose one; never add or execute both. */
final class MachineIoRoute {
    private MachineIoRoute() { }
    static long transfer(long standard, long ae, boolean simulate, LongSupplier standardTransfer, LongSupplier aeTransfer) {
        if (simulate) return Math.max(standard, ae);
        if (Math.max(standard, ae) <= 0) return 0;
        return ae > standard ? aeTransfer.getAsLong() : standardTransfer.getAsLong();
    }
}
