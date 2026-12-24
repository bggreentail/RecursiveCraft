package dev.recursivecraft.runtime;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.integration.ae2.AeInventorySnapshotCache;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.networking.IGrid;

/** Owns reservation intent, rollback and sandbox settlement; the scheduler only invokes transactions. */
final class OrderMaterialReservation {
    static void reserve(ServerPlayer player, IGrid grid,
            CraftOrder order, Map<CraftResource, Long> requirements) {
        var keys = new LinkedHashMap<AEKey, Long>();
        // Planning may use a watched snapshot. Material ownership is frozen here,
        // so resolve component variants against the live AE inventory instead.
        AeInventorySnapshotCache.invalidate(grid);
        Map<appeng.api.stacks.AEItemKey, Long> availableItems = AeStorageAccess.snapshotItemKeys(grid);
        for (var entry : requirements.entrySet().stream().sorted(Comparator.comparingInt(e->BeeResources.specificity(e.getKey()))).toList()) {
            if (entry.getKey().kind() == CraftResource.Kind.EXPERIENCE) {
                // XP is charged by the GUI recipe when it runs; it is neither an
                // AE item key nor a material that can be moved into the sandbox.
                if (ExperienceBudget.stock(player, grid, Map.of()).getOrDefault(entry.getKey(), 0L)
                        < entry.getValue())
                    throw new IllegalStateException("order.recursivecraft.inputs_changed");
                continue;
            }
            long amount = entry.getValue();
            if (entry.getKey().kind() == CraftResource.Kind.ITEM) {
                long remaining=amount;
                boolean wildcard=order.ignoreItemComponents()&&entry.getKey().variant().isEmpty();
                var candidates=availableItems.entrySet().stream()
                        .filter(candidate->ItemComponentMode.matches(entry.getKey(),
                                CraftResource.item(candidate.getKey().getReadOnlyStack()),wildcard))
                        .sorted(java.util.Comparator.comparing((Map.Entry<appeng.api.stacks.AEItemKey,Long> candidate)->
                                !entry.getKey().equals(CraftResource.item(candidate.getKey().getReadOnlyStack())))
                                .thenComparing(candidate->CraftResource.item(candidate.getKey().getReadOnlyStack()).wire()))
                        .toList();
                for(var candidate:candidates){
                    long allocated=keys.getOrDefault(candidate.getKey(),0L);
                    long take=Math.min(remaining,Math.max(0,candidate.getValue()-allocated));
                    if(take>0)keys.merge(candidate.getKey(),take,Math::addExact);
                    remaining-=take;
                    if(remaining==0)break;
                }
                if(remaining>0)throw new IllegalStateException("order.recursivecraft.inputs_changed");
                continue;
            }
            AEKey key = AeStorageAccess.key(entry.getKey(), player.registryAccess());
            if (key == null) throw new IllegalStateException("error.recursivecraft.recipe_unavailable");
            if (entry.getKey().kind() == CraftResource.Kind.FLUID) {
                long direct = AeStorageAccess.extract(grid, key, amount, true, player);
                if (direct > 0) keys.merge(key, direct, Math::addExact);
                long missing = amount - direct;
                if (missing > 0) {
                    var bucket = AeStorageAccess.filledBucket(entry.getKey());
                    if (bucket == net.minecraft.world.item.Items.AIR)
                        throw new IllegalStateException("order.recursivecraft.inputs_changed");
                    AEKey bucketKey = appeng.api.stacks.AEItemKey.of(bucket.getDefaultInstance());
                    keys.merge(bucketKey, missing / 1_000L + (missing % 1_000L == 0 ? 0 : 1), Math::addExact);
                }
            } else keys.merge(key, amount, Math::addExact);
        }
        for (var entry : keys.entrySet())
            if (AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), true, player) < entry.getValue())
                throw new IllegalStateException("order.recursivecraft.inputs_changed");
        var data = CraftlineSavedData.get(player.server);
        // Register the ledger before any real withdrawal, including a failed submission.
        order.isolated(true);
        order.reservationRollback(true);
        data.putOrder(order);
        try {
            ReservationLedger.reserve(keys,
                    (key, amount) -> {
                        // Encode intent before calling external storage. A provider that mutates
                        // and then throws cannot safely be treated as having moved zero assets.
                        var attempt = new net.minecraft.nbt.CompoundTag();
                        attempt.put("key", key.toTagGeneric(player.registryAccess()));
                        attempt.putLong("requested", amount);
                        order.reservationAttempt(attempt);
                        data.changed();
                        try { return AeStorageAccess.extract(grid, key, amount, false, player); }
                        catch (RuntimeException unknownResult) {
                            order.freezeUncertainReservation();
                            throw unknownResult;
                        }
                    },
                    (key, amount) -> { order.sandboxPut(key, amount); order.clearReservationAttempt(); }, order::sandbox,
                    (key, amount) -> reservationRefund(player, grid, order, key, amount, data),
                    (key, amount) -> order.sandboxTake(key, amount, false), data::changed);
            order.reservationRollback(false);
        } finally {
            if (!order.recoveryLocked()) order.clearReservationAttempt();
            if (order.reservationRollback()) order.isolated(!order.sandbox().isEmpty());
            data.changed();
            AeInventorySnapshotCache.invalidate(grid);
        }
    }

    private static long reservationRefund(ServerPlayer player, IGrid grid, CraftOrder order,
            AEKey key, long amount, CraftlineSavedData data) {
        var previous = order.reservationAttempt();
        var attempt = previous.copy();
        var refunds = attempt.getList("refund_attempts", net.minecraft.nbt.Tag.TAG_COMPOUND);
        var refund = new net.minecraft.nbt.CompoundTag();
        refund.put("key", key.toTagGeneric(player.registryAccess()));
        refund.putLong("requested", amount);
        refunds.add(refund);
        attempt.put("refund_attempts", refunds);
        order.reservationAttempt(attempt);
        data.changed();
        try {
            long returned = AeStorageAccess.insert(grid, key, amount, false, player);
            if (returned < 0 || returned > amount) throw new IllegalStateException("Invalid reservation refund amount");
            order.reservationAttempt(previous);
            return returned;
        } catch (RuntimeException unknownResult) {
            order.freezeUncertainReservation();
            throw unknownResult;
        }
    }

    static void settle(ServerPlayer player, IGrid grid, CraftOrder order) {
        // Container outputs must remain owned by the order until acknowledged by a real container.
        // Never hand them to the generic ME overflow/refund queue, which may choose a different store.
        if (order.containerPlannerId() != null) {
            var planner=dev.recursivecraft.content.ContainerPlannerBlockEntity.find(player.server,order.networkAnchor());
            if(planner==null||!planner.healthy()||!planner.identity().equals(order.containerPlannerId()))return;
            for (var entry : order.sandbox().entrySet()) {
                try {
                    long returned = OrderSandbox.withNetworkAsset(grid,entry.getKey(),()->reservationRefund(player, grid, order, entry.getKey(), entry.getValue(), CraftlineSavedData.get(player.server)));
                    order.sandboxTake(entry.getKey(), returned, false);
                    CraftlineSavedData.get(player.server).changed();
                } catch (RuntimeException failure) { break; }
            }
            order.isolated(!order.sandbox().isEmpty());
            if(order.status()==CraftOrder.Status.COMPLETE)
                order.waitFor(CraftOrder.Status.COMPLETE,order.isolated()?"order.recursivecraft.container_return_pending":"order.recursivecraft.container_return_complete",player.serverLevel().getGameTime()+20);
            CraftlineSavedData.get(player.server).changed();
            return;
        }
        for (var entry : order.sandbox().entrySet()) {
            if (order.reservationRollback()) {
                // Failed reservations keep rejected refunds in their original persisted ledger.
                try {
                    long returned = reservationRefund(player, grid, order, entry.getKey(), entry.getValue(),
                            CraftlineSavedData.get(player.server));
                    if (returned < 0 || returned > entry.getValue()) throw new IllegalStateException("Invalid refund amount");
                    order.sandboxTake(entry.getKey(), returned, false);
                    CraftlineSavedData.get(player.server).changed();
                } catch (RuntimeException unavailable) {
                    RecursiveCraftMod.LOGGER.error("Reservation refund still pending for order {}", order.id(), unavailable);
                }
                continue;
            }
            MachineRefunds.giveBackFromOrder(player, grid, order, entry.getKey(), entry.getValue());
            order.sandboxTake(entry.getKey(), entry.getValue(), false);
        }
        order.isolated(!order.sandbox().isEmpty());
        CraftlineSavedData.get(player.server).changed();
    }

    private OrderMaterialReservation() {}
}
