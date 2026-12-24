package dev.recursivecraft.content;

/** Pure allocation: a protected shortfall never becomes exportable merely because storage is full. */
public final class SeedRetentionPolicy {
    private SeedRetentionPolicy() { }
    public record Allocation(long retained, long exportable, long blocked) { }
    public static Allocation allocate(long produced, long held, long minimum, long room) {
        if (produced < 0 || held < 0 || minimum < 0 || room < 0)
            throw new IllegalArgumentException("Negative retention quantity");
        long protectedAmount = Math.min(produced, minimum > held ? minimum - held : 0);
        long retained = Math.min(protectedAmount, room);
        return new Allocation(retained, produced - protectedAmount, protectedAmount - retained);
    }
}
