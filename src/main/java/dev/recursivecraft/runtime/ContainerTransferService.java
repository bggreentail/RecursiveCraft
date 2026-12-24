package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.CraftlinePayloads;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Routes eligible container stacks to existing ME types or the player's inventory. */
public final class ContainerTransferService {
    /** Data-pack extensible protection list for machine upgrades and installed cards. */
    private static final TagKey<net.minecraft.world.item.Item> TRANSFER_BLACKLIST = TagKey.create(
            Registries.ITEM, ResourceLocation.fromNamespaceAndPath(
                    "recursivecraft", "container_transfer_blacklist"));

    private ContainerTransferService() {
    }

    public static void transfer(ServerPlayer player, int containerId) {
        if (player.containerMenu.containerId != containerId
                || player.containerMenu instanceof InventoryMenu) {
            feedback(player, "invalid_container", 0, 0);
            return;
        }
        Target target = transferTarget(player);
        if (target == null) return;

        Map<Container, Set<Integer>> visited = new IdentityHashMap<>();
        int movedItems = 0;
        int movedStacks = 0;
        int remainingStacks = 0;
        for (Slot slot : player.containerMenu.slots) {
            if (slot.container == player.getInventory() || !slot.hasItem() || !slot.mayPickup(player)) continue;
            if (!visited.computeIfAbsent(slot.container, ignored -> new HashSet<>())
                    .add(slot.getContainerSlot())) continue;
            ItemStack visible = slot.getItem().copy();
            if (visible.is(TRANSFER_BLACKLIST)) {
                remainingStacks++;
                continue;
            }
            int accepted = Math.min(visible.getCount(), target.capacity(visible));
            if (accepted <= 0) {
                remainingStacks++;
                continue;
            }
            ItemStack removed = slot.remove(accepted);
            if (removed.isEmpty()) continue;
            int inserted = target.insert(removed);
            if (inserted < removed.getCount()) {
                ItemStack rollback = removed.copyWithCount(removed.getCount() - inserted);
                ItemStack inSlot = slot.getItem();
                if (inSlot.isEmpty()) slot.setByPlayer(rollback);
                else if (ItemStack.isSameItemSameComponents(inSlot, rollback)) inSlot.grow(rollback.getCount());
                else player.getInventory().placeItemBackInInventory(rollback);
            }
            if (inserted > 0) {
                movedItems += inserted;
                movedStacks++;
                slot.setChanged();
                slot.onTake(player, removed.copyWithCount(inserted));
            }
            if (!slot.getItem().isEmpty()) remainingStacks++;
        }
        player.containerMenu.broadcastChanges();
        feedback(player, movedItems > 0 ? (remainingStacks > 0 ? "partial" : "complete") : "target_full",
                movedItems, movedStacks);
    }

    private static Target transferTarget(ServerPlayer player) {
        Optional<GlobalPos> anchor = TerminalService.linkedAnchor(player);
        if (anchor.isEmpty()) {
            feedback(player, "no_network", 0, 0);
            return null;
        }
        Optional<AeNetworkLink.ResolvedNetwork> resolved = AeNetworkLink.resolve(player.server, anchor.get());
        if (resolved.isEmpty()) {
            feedback(player, "network_offline", 0, 0);
            return null;
        }
        if (!AeNetworkLink.canAccess(player, resolved.get().grid())) {
            feedback(player, "no_permission", 0, 0);
            return null;
        }
        return new RoutedTarget(player, resolved.get().grid(),
                new HashSet<>(AeStorageAccess.snapshotItemKeys(resolved.get().grid()).keySet()));
    }

    private static void feedback(ServerPlayer player, String status,
            int movedItems, int movedStacks) {
        PacketDistributor.sendToPlayer(player, new CraftlinePayloads.ContainerAssistFeedback(
                "transfer", status, movedItems, movedStacks, 0, 0));
    }

    private interface Target {
        int capacity(ItemStack stack);
        int insert(ItemStack stack);
    }

    private record RoutedTarget(
            ServerPlayer player, IGrid grid, Set<AEItemKey> existingAeKeys) implements Target {
        @Override
        public int capacity(ItemStack stack) {
            AEItemKey key = AEItemKey.of(stack);
            if (key != null && existingAeKeys.contains(key)) return aeCapacity(stack, stack.getCount());

            int playerSpace = playerCapacity(player, stack);
            int remaining = Math.max(0, stack.getCount() - playerSpace);
            return Math.min(stack.getCount(), playerSpace + aeCapacity(stack, remaining));
        }

        @Override
        public int insert(ItemStack stack) {
            AEItemKey key = AEItemKey.of(stack);
            if (key != null && existingAeKeys.contains(key)) return insertAe(stack, stack.getCount());

            ItemStack remainder = stack.copy();
            int before = remainder.getCount();
            player.getInventory().add(remainder);
            int inserted = before - remainder.getCount();
            if (!remainder.isEmpty()) {
                int insertedAe = insertAe(remainder, remainder.getCount());
                inserted += insertedAe;
                if (insertedAe > 0 && key != null) existingAeKeys.add(key);
            }
            return inserted;
        }

        private int aeCapacity(ItemStack stack, int amount) {
            if (amount <= 0) return 0;
            return (int) Math.min(amount,
                    AeStorageAccess.insert(grid, stack, amount, true, player));
        }

        private int insertAe(ItemStack stack, int amount) {
            if (amount <= 0) return 0;
            return (int) Math.min(amount,
                    AeStorageAccess.insert(grid, stack, amount, false, player));
        }
    }

    private static int playerCapacity(ServerPlayer player, ItemStack incoming) {
        int capacity = 0;
        for (ItemStack stored : player.getInventory().items) {
            if (stored.isEmpty()) {
                capacity += incoming.getMaxStackSize();
            } else if (ItemStack.isSameItemSameComponents(stored, incoming)) {
                capacity += Math.max(0, stored.getMaxStackSize() - stored.getCount());
            }
            if (capacity >= incoming.getCount()) return incoming.getCount();
        }
        return Math.min(capacity, incoming.getCount());
    }

}
