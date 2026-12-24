package dev.recursivecraft.content;

import net.minecraft.nbt.CompoundTag;

/** A pending external call is unknown after interruption, never safe to replay. */
public final class UpgradeTransferLedger {
    private CompoundTag intent = new CompoundTag();
    public boolean frozen() { return !intent.isEmpty(); }
    public CompoundTag save() { return intent.copy(); }
    public void load(CompoundTag saved) { intent = saved.copy(); }
    public void begin(String operation, String resource, long amount, String endpoint) {
        if (frozen()) throw new IllegalStateException("Terminal transfer requires reconciliation");
        if (amount <= 0 || resource == null || resource.isBlank()) throw new IllegalArgumentException("Invalid transfer intent");
        intent.putString("operation", operation);
        intent.putString("resource", resource);
        intent.putLong("requested", amount);
        intent.putString("endpoint", endpoint);
    }
    public void acknowledge(long amount) { intent.putLong("acknowledged", amount); }
    public void fail(RuntimeException failure) { intent.putString("failure", failure.getClass().getName()); }
    public void complete() { intent = new CompoundTag(); }
}
