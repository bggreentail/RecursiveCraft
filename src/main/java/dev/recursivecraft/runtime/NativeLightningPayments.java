package dev.recursivecraft.runtime;

import appeng.api.stacks.AEKey;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.integration.ae2.AeLightningBridge;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.minecraft.Ae2LtRecipeSupport;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Native AE2LT machines spend their owning order's already reserved lightning. */
public final class NativeLightningPayments {
    record Receipt(CraftOrder order, CraftOrder.MachineWait machineWait) { }
    private NativeLightningPayments() { }

    /** Null preserves vanilla AE2LT payment for machines outside an isolated order. */
    public static Long transfer(BlockEntity machine, AEKey key, long amount, boolean simulate, boolean refund) {
        if (!(machine.getLevel() instanceof ServerLevel level) || AeLightningBridge.resource(key) == null) return null;
        var server = level.getServer();
        var data = CraftlineSavedData.get(server);
        var receipt = receipt(data.ordersToTick(), GlobalPos.of(level.dimension(), machine.getBlockPos()));
        if (receipt == null) return null;
        if (receipt.order() == null) return 0L; // Conflicting legacy ownership must never pick a payer.
        var order = receipt.order();
        var wait = receipt.machineWait();
        var supply = wait.supply();
        var binding = supply == null ? null : data.binding(supply.bindingId);
        var network = AeNetworkLink.resolve(server, order.networkAnchor()).orElse(null);
        if (order.recoveryLocked() || supply == null || !supply.matches(binding)
                || !BuiltInRegistries.BLOCK.getKey(machine.getBlockState().getBlock()).equals(wait.blockId())
                || !(machine instanceof AENetworkedBlockEntity nativeMachine) || network == null
                || nativeMachine.getMainNode().getGrid() != network.grid()) return 0L;
        long moved = transfer(order, supply, key, amount, simulate, refund);
        if (!simulate && moved > 0) data.changed();
        return moved;
    }

    // Receipts can be added, replaced or removed within one server tick. Read the
    // current ownership instead of letting a stale tick cache charge the real grid.
    static Receipt receipt(Iterable<CraftOrder> orders, GlobalPos machine) {
        Receipt found = null;
        for (var order : orders) if (order.isolated())
            for (var wait : order.machineWaits()) if (wait.dimension().equals(machine.dimension())
                    && wait.position().equals(machine.pos()) && wait.stepIndex() >= 0
                    && wait.stepIndex() < order.steps().size()
                    && Ae2LtRecipeSupport.family(order.steps().get(wait.stepIndex()).family())) {
                if (found != null) return new Receipt(null, null);
                found = new Receipt(order, wait);
            }
        return found;
    }

    static long transfer(CraftOrder order, MachineSupplyBatch supply, AEKey key,
            long amount, boolean simulate, boolean refund) {
        var resource = AeLightningBridge.resource(key);
        if (resource == null || amount <= 0 || !order.isolated() || order.recoveryLocked()) return 0;
        long paid = supply.nativeDebits.getOrDefault(resource, 0L);
        if (refund) {
            // AE2LT restores a partial payment if completion fails. Never credit more
            // than this receipt actually paid, including after save/reload.
            long returned = Math.min(amount, paid);
            if (!simulate && returned > 0) {
                order.sandboxPut(key, returned);
                if (returned == paid) supply.nativeDebits.remove(resource);
                else supply.nativeDebits.put(resource, paid - returned);
            }
            return returned;
        }
        if (supply.returning() || supply.uncertain || order.terminal()) return 0;
        long taken = Math.min(amount, order.sandboxAmount(key));
        // Check ledger overflow before touching the asset balance.
        long total = Math.addExact(paid, taken);
        if (!simulate && taken > 0) {
            order.sandboxTake(key, taken, false);
            supply.nativeDebits.put(resource, total);
        }
        return taken;
    }
}
