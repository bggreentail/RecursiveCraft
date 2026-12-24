package dev.recursivecraft.runtime;

import dev.recursivecraft.content.UpgradeTransferLedger;
import java.util.function.LongConsumer;
import java.util.function.LongUnaryOperator;

/** Shared accounting for buffered returns and chemical extraction; no guessed rollback. */
public final class UpgradeAssetTransfers {
    private static final java.util.Map<net.minecraft.server.level.ServerPlayer, Integer> NOTICES = new java.util.WeakHashMap<>();
    private UpgradeAssetTransfers() { }
    public static long extract(java.util.function.BooleanSupplier permitted, UpgradeTransferLedger ledger,
            String operation, String resource, long requested, String endpoint, LongUnaryOperator external,
            LongConsumer commit, Runnable checkpoint) {
        if (ledger.frozen()) return -1;
        if (!permitted.getAsBoolean()) return 0;
        return transfer(ledger, operation, resource, requested, endpoint, external, commit, checkpoint);
    }
    public static long transfer(UpgradeTransferLedger ledger, String operation, String resource,
            long requested, String endpoint, LongUnaryOperator external, LongConsumer commit, Runnable checkpoint) {
        if (ledger.frozen() || requested <= 0) return -1;
        ledger.begin(operation, resource, requested, endpoint);
        try {
            checkpoint.run(); // Persist the exact intent before calling foreign storage.
            long actual = external.applyAsLong(requested);
            ledger.acknowledge(actual);
            if (actual < 0 || actual > requested) throw new IllegalStateException("Invalid external transfer acknowledgement");
            commit.accept(actual);
            var receipt = ledger.save();
            ledger.complete();
            try { checkpoint.run(); }
            catch (RuntimeException failedSave) { ledger.load(receipt); throw failedSave; }
            return actual;
        } catch (RuntimeException failure) {
            ledger.fail(failure);
            try { checkpoint.run(); } catch (RuntimeException saveFailure) { failure.addSuppressed(saveFailure); }
            dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Terminal transfer frozen: {} {} {} at {}",
                    operation, requested, resource, endpoint, failure);
            return -1;
        }
    }
    public static void notice(net.minecraft.server.level.ServerPlayer player) {
        Integer last = NOTICES.get(player);
        if (last != null && player.tickCount - last < 100) return;
        NOTICES.put(player, player.tickCount);
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                "升级资源转移结果待核对，已暂停操作并保留记录；请联系管理员核对库存。"), true);
    }
}
