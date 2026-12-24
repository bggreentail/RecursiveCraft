package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.LinkedHashMap;
import java.util.Map;

/** Server-thread scope for an order's isolated AE resources. */
public final class OrderSandbox {
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<NetworkAsset> NETWORK_ASSET = new ThreadLocal<>();

    private OrderSandbox() { }

    static net.minecraft.core.GlobalPos networkAnchor(IGrid grid) {
        Scope scope = CURRENT.get();
        return scope != null && scope.grid == grid ? scope.order.networkAnchor() : null;
    }

    /**
     * A borrowed supplier (such as a villager) lives in the real network, not in
     * the order's consumed materials. Route only this exact key on this grid to
     * AE for one transaction; payment, outputs and snapshots remain isolated.
     */
    public static <T> T withNetworkAsset(IGrid grid, AEKey key, java.util.function.Supplier<T> transaction) {
        NetworkAsset previous = NETWORK_ASSET.get();
        NETWORK_ASSET.set(new NetworkAsset(grid, java.util.Objects.requireNonNull(key)));
        try {
            return transaction.get();
        } finally {
            if (previous == null) NETWORK_ASSET.remove(); else NETWORK_ASSET.set(previous);
        }
    }

    private static boolean networkAsset(IGrid grid, AEKey key) {
        NetworkAsset asset = NETWORK_ASSET.get();
        return asset != null && asset.grid == grid && asset.key.equals(key);
    }
    private record NetworkAsset(IGrid grid, AEKey key) { }

    public static Scope enter(CraftOrder order, IGrid grid) {
        return enter(order, grid, -1, null);
    }

    public static Scope enter(CraftOrder order, IGrid grid, int stepIndex, OrderInputClaims claims) {
        if (order.recoveryLocked()) throw new IllegalStateException("order.recursivecraft.saved_data_frozen");
        Scope previous = CURRENT.get();
        Scope scope = new Scope(order, grid, stepIndex, claims, previous);
        CURRENT.set(scope);
        return scope;
    }

    /** Null means this transaction does not belong to an isolated order. */
    public static Long extract(IGrid grid, AEKey key, long amount, boolean simulate) {
        if (networkAsset(grid, key)) return null;
        Scope scope = CURRENT.get();
        if (scope == null || scope.grid != grid || !scope.order.isolated()) return null;
        long allowed = scope.available(key);
        return scope.order.sandboxTake(key, Math.min(amount, allowed), simulate);
    }

    /** All returned materials and outputs stay private until the order settles. */
    public static Long insert(IGrid grid, AEKey key, long amount, boolean simulate) {
        if (networkAsset(grid, key)) return null;
        Scope scope = CURRENT.get();
        if (scope == null || scope.grid != grid || !scope.order.isolated()) return null;
        if (!simulate) scope.order.sandboxPut(key, amount);
        return amount;
    }

    /** Null outside this order; an empty map is still an isolated inventory. */
    public static Map<AEKey, Long> snapshot(IGrid grid) {
        Scope scope = CURRENT.get();
        if (scope == null || scope.grid != grid || !scope.order.isolated()) return null;
        if (scope.claims == null || scope.stepIndex < 0) return scope.order.sandbox();
        Map<AEKey, Long> available = new LinkedHashMap<>();
        scope.order.sandbox().forEach((key, amount) -> {
            long usable = scope.available(key);
            if (usable > 0) available.put(key, usable);
        });
        return Map.copyOf(available);
    }
    public static boolean ignoreItemComponents() {
        Scope scope = CURRENT.get();
        return scope != null && scope.order.ignoreItemComponents();
    }

    public static final class Scope implements AutoCloseable {
        private final CraftOrder order;
        private final IGrid grid;
        private final int stepIndex;
        private final OrderInputClaims claims;
        private final Scope previous;
        private final Map<CraftResource, Long> protectedInputs = new LinkedHashMap<>();
        private Map<AEKey,Long> protectedBees;
        private Scope(CraftOrder order, IGrid grid, int stepIndex, OrderInputClaims claims, Scope previous) {
            this.order = order; this.grid = grid; this.stepIndex = stepIndex;
            this.claims = claims; this.previous = previous;
        }
        private long available(AEKey key) {
            long held = order.sandboxAmount(key);
            if (held <= 0 || claims == null || stepIndex < 0) return held;
            CraftResource resource = AeStorageAccess.resource(key);
            if(BeeResources.cage(resource)) {
                if(protectedBees==null)protectedBees=claims.protectedBees(order,stepIndex);
                return Math.max(0,held-protectedBees.getOrDefault(key,0L));
            }
            if (order.ignoreItemComponents()) resource = ItemComponentMode.key(resource);
            if (claims.grows(stepIndex, resource)) return held;
            long protectedAmount = protectedFor(resource);
            long unclaimed = Math.max(0, held - protectedAmount);
            if (order.ignoreItemComponents() && resource != null
                    && resource.kind() == CraftResource.Kind.ITEM) {
                long earlier = 0;
                for (var entry : order.sandbox().entrySet()) {
                    CraftResource other = AeStorageAccess.resource(entry.getKey());
                    if (other != null && ItemComponentMode.matches(resource, other, true)
                            && other.wire().compareTo(AeStorageAccess.resource(key).wire()) < 0)
                        earlier = earlier > Long.MAX_VALUE - entry.getValue()
                                ? Long.MAX_VALUE : earlier + entry.getValue();
                }
                unclaimed = Math.max(0, held - Math.min(held,
                        Math.max(0, protectedAmount - earlier)));
            }
            CraftResource fluid = null;
            long unit = 1;
            if (key instanceof AEFluidKey) fluid = resource;
            else if (key instanceof AEItemKey item
                    && item.getItem() instanceof net.minecraft.world.item.BucketItem bucket
                    && bucket.content != net.minecraft.world.level.material.Fluids.EMPTY) {
                var candidate = CraftResource.fluid(bucket.content);
                if (AeStorageAccess.filledBucket(candidate) == item.getItem()) {
                    fluid = candidate;
                    unit = 1_000;
                }
            }
            if (fluid != null) {
                var bucketItem = AeStorageAccess.filledBucket(fluid);
                AEItemKey bucketKey = bucketItem == net.minecraft.world.item.Items.AIR
                        ? null : AEItemKey.of(bucketItem.getDefaultInstance());
                AEKey fluidKey = AeStorageAccess.key(fluid);
                long buckets = bucketKey == null ? 0 : order.sandboxAmount(bucketKey);
                long direct = fluidKey == null ? 0 : order.sandboxAmount(fluidKey);
                long equivalent = buckets > (Long.MAX_VALUE - direct) / 1_000
                        ? Long.MAX_VALUE : direct + buckets * 1_000;
                long fluidClaim = protectedFor(fluid);
                long fluidSurplus = Math.max(0, equivalent - fluidClaim) / unit;
                unclaimed = Math.min(unclaimed, fluidSurplus);
            }
            return unclaimed;
        }
        private long protectedFor(CraftResource resource) {
            return resource == null ? 0 : protectedInputs.computeIfAbsent(resource,
                    value -> claims.protectedAmount(order, stepIndex, value));
        }
        @Override public void close() {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }
}
