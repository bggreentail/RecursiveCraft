package dev.recursivecraft.runtime;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.CraftlinePayloads;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-authoritative merchant payment-slot restocking from inventory and ME storage. */
public final class MerchantRestockService {
    private MerchantRestockService() {
    }

    public static void restock(ServerPlayer player, int containerId, int offerIndex) {
        if (!(player.containerMenu instanceof MerchantMenu menu)
                || menu.containerId != containerId
                || offerIndex < 0 || offerIndex >= menu.getOffers().size()) {
            feedback(player, "restock", "invalid_trade", 0, 0, 0, 0);
            return;
        }
        MerchantOffer offer = menu.getOffers().get(offerIndex);
        if (offer.isOutOfStock()) {
            feedback(player, "restock", "trade_unavailable", 0, 0, 0, 0);
            return;
        }

        int beforeInventory = matchingInventory(player, offer.getItemCostA())
                + offer.getItemCostB().map(cost -> matchingInventory(player, cost)).orElse(0);
        menu.setSelectionHint(offerIndex);
        menu.tryMoveItems(offerIndex);
        int afterInventory = matchingInventory(player, offer.getItemCostA())
                + offer.getItemCostB().map(cost -> matchingInventory(player, cost)).orElse(0);
        int fromInventory = Math.max(0, beforeInventory - afterInventory);

        Network network = network(player);
        int fromAe = 0;
        fromAe += fillFromAe(player, network, menu.getSlot(0), offer.getItemCostA());
        if (offer.getItemCostB().isPresent()) {
            fromAe += fillFromAe(player, network, menu.getSlot(1), offer.getItemCostB().get());
        }
        int missing = missing(menu.getSlot(0), offer.getItemCostA())
                + offer.getItemCostB().map(cost -> missing(menu.getSlot(1), cost)).orElse(0);
        int trades = possibleTrades(menu.getSlot(0), offer.getItemCostA());
        if (offer.getItemCostB().isPresent()) {
            trades = Math.min(trades, possibleTrades(menu.getSlot(1), offer.getItemCostB().get()));
        }
        menu.broadcastChanges();
        String status = missing == 0 ? "complete"
                : fromInventory + fromAe > 0 ? "partial"
                : network.status;
        feedback(player, "restock", status, fromInventory, fromAe, missing, trades);
    }

    private static int fillFromAe(ServerPlayer player, Network network, Slot slot, ItemCost cost) {
        if (network.grid == null) return 0;
        ItemStack current = slot.getItem();
        int limit = current.isEmpty() ? 64
                : Math.min(slot.getMaxStackSize(current), current.getMaxStackSize());
        int room = Math.max(0, limit - current.getCount());
        if (room == 0) return 0;
        int movedTotal = 0;
        for (AeStorageAccess.StoredStack stored : AeStorageAccess.snapshotStacks(network.grid)) {
            ItemStack sample = stored.key();
            if (!cost.test(sample)) continue;
            if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, sample)) continue;
            if (current.isEmpty()) {
                limit = Math.min(slot.getMaxStackSize(sample), sample.getMaxStackSize());
                room = Math.max(0, limit);
            }
            int wanted = (int) Math.min(room, stored.amount());
            AEItemKey key = AEItemKey.of(sample);
            int moved = (int) AeStorageAccess.extract(network.grid, key, wanted, false, player);
            if (moved <= 0) continue;
            if (current.isEmpty()) {
                current = sample.copyWithCount(moved);
                slot.setByPlayer(current);
            } else {
                current.grow(moved);
                slot.setChanged();
            }
            movedTotal += moved;
            room -= moved;
            if (room <= 0) break;
        }
        return movedTotal;
    }

    private static int matchingInventory(ServerPlayer player, ItemCost cost) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (cost.test(stack)) count += stack.getCount();
        }
        return count;
    }

    private static int missing(Slot slot, ItemCost cost) {
        return Math.max(0, cost.count() - (cost.test(slot.getItem()) ? slot.getItem().getCount() : 0));
    }

    private static int possibleTrades(Slot slot, ItemCost cost) {
        return cost.test(slot.getItem()) ? slot.getItem().getCount() / Math.max(1, cost.count()) : 0;
    }

    private static Network network(ServerPlayer player) {
        Optional<GlobalPos> anchor = TerminalService.linkedAnchor(player);
        if (anchor.isEmpty()) return new Network(null, "no_network");
        Optional<AeNetworkLink.ResolvedNetwork> resolved = AeNetworkLink.resolve(player.server, anchor.get());
        if (resolved.isEmpty()) return new Network(null, "network_offline");
        if (!AeNetworkLink.canAccess(player, resolved.get().grid())) {
            return new Network(null, "no_permission");
        }
        return new Network(resolved.get().grid(), "empty");
    }

    private static void feedback(ServerPlayer player, String kind, String status,
            int fromInventory, int fromAe, int remaining, int trades) {
        PacketDistributor.sendToPlayer(player, new CraftlinePayloads.ContainerAssistFeedback(
                kind, status, fromInventory, fromAe, remaining, trades));
    }

    private record Network(appeng.api.networking.IGrid grid, String status) {
    }
}
