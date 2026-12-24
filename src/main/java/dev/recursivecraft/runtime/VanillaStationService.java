package dev.recursivecraft.runtime;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Enchanting item return only; retired refill packets are deliberately ignored. */
public final class VanillaStationService {
    private VanillaStationService() {
    }

    public static void refill(ServerPlayer player, int containerId, String kind) {
        if (!"enchanting_return".equals(kind) || player.containerMenu.containerId != containerId) return;
        var anchor = TerminalService.linkedAnchor(player).orElse(null);
        var network = anchor == null ? null : AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.station_refill_network"), true);
            return;
        }
        if ("enchanting_return".equals(kind)
                && player.containerMenu instanceof EnchantmentMenu menu) {
            Slot equipment = menu.getSlot(0);
            ItemStack moved = equipment.getItem().copy();
            if (moved.isEmpty()) return;
            AEItemKey key = AEItemKey.of(moved);
            int count = moved.getCount();
            if (key == null || AeStorageAccess.insert(
                    network.grid(), key, count, true, player) < count) {
                player.displayClientMessage(Component.translatable(
                        "message.recursivecraft.station_return_full"), true);
                return;
            }
            long inserted = AeStorageAccess.insert(network.grid(), key, count, false, player);
            if (inserted != count) {
                if (inserted > 0) {
                    AeStorageAccess.extractUnpowered(network.grid(), key, inserted, false, player);
                }
                player.displayClientMessage(Component.translatable(
                        "message.recursivecraft.station_return_full"), true);
                return;
            }
            equipment.set(ItemStack.EMPTY);
            equipment.setChanged();
            player.containerMenu.broadcastChanges();
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.station_returned_ae", moved.getHoverName(), count), true);
            return;
        }
    }
}
