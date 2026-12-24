package dev.recursivecraft.runtime;

/** Physical output capacity is independent of the slot's external insertion filter. */
final class OutputSlotCapacity {
    private OutputSlotCapacity() { }

    static int available(int slotLimit, int stackLimit, int present, boolean compatible) {
        return compatible ? Math.max(0, Math.min(slotLimit, stackLimit) - Math.max(0, present)) : 0;
    }
}
