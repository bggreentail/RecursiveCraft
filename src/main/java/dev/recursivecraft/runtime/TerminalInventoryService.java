package dev.recursivecraft.runtime;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.CraftlinePayloads;
import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

final class TerminalInventoryService {
    private static final int MAX_DISPLAY_TYPES = 4_096;

    private TerminalInventoryService() {
    }

    static List<CraftlinePayloads.InventoryItem> snapshot(ServerPlayer player, GlobalPos anchor) {
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return List.of();
        return AeStorageAccess.snapshotStacks(network.grid()).stream().limit(MAX_DISPLAY_TYPES)
                .map(value -> new CraftlinePayloads.InventoryItem(value.key(), value.amount())).toList();
    }

    static void extract(ServerPlayer player, ItemStack sample, int requested) {
        if (requested < 1 || requested > 64 || sample.isEmpty()) return;
        GlobalPos anchor = TerminalService.linkedAnchor(player).orElse(null);
        AeNetworkLink.ResolvedNetwork network = anchor == null
                ? null : AeNetworkLink.resolve(player.server, anchor).orElse(null);
        AEItemKey key = AEItemKey.of(sample);
        if (network == null || key == null || !AeNetworkLink.canAccess(player, network.grid())) return;
        int amount = Math.min(requested, key.getMaxStackSize());
        long available = AeStorageAccess.extract(network.grid(), key, amount, true, player);
        if (available <= 0) return;
        long taken = AeStorageAccess.extract(network.grid(), key, available, false, player);
        if (taken <= 0) return;
        ItemStack delivered = key.toStack((int) taken);
        player.getInventory().add(delivered);
        if (!delivered.isEmpty()) {
            AeStorageAccess.insert(network.grid(), key, delivered.getCount(), false, player);
        }
        player.containerMenu.broadcastChanges();
    }

    static void deposit(ServerPlayer player, int slot, int requested) {
        if (slot < 0 || slot >= 36 || requested < 1 || requested > 64) return;
        GlobalPos anchor = TerminalService.linkedAnchor(player).orElse(null);
        AeNetworkLink.ResolvedNetwork network = anchor == null
                ? null : AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
        ItemStack source = player.getInventory().getItem(slot);
        // Keep at least one linked terminal in the player's inventory. Inserting the
        // terminal currently hosting this screen would otherwise strand the session.
        if (source.is(ModContent.NETWORK_LINKER.get())) return;
        AEItemKey key = AEItemKey.of(source);
        if (source.isEmpty() || key == null) return;
        int amount = Math.min(requested, source.getCount());
        long capacity = AeStorageAccess.insert(network.grid(), key, amount, true, player);
        if (capacity <= 0) return;
        ItemStack removed = source.split((int) capacity);
        long inserted = AeStorageAccess.insert(network.grid(), key, removed.getCount(), false, player);
        if (inserted < removed.getCount()) {
            ItemStack rollback = removed.copyWithCount((int) (removed.getCount() - inserted));
            if (source.isEmpty()) player.getInventory().setItem(slot, rollback);
            else source.grow(rollback.getCount());
        }
        player.containerMenu.broadcastChanges();
    }
}
