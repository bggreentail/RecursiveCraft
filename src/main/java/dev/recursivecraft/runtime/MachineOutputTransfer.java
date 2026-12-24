package dev.recursivecraft.runtime;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** Server-side withdrawal from a read-only output grid. Never drops overflow. */
public final class MachineOutputTransfer {
    public static final int PICKUP = 0, HALF = 1, QUICK_MOVE = 2;
    private MachineOutputTransfer() { }

    public static int mode(int button, boolean shift) {
        if (button != 0 && button != 1) return -1;
        return shift ? QUICK_MOVE : button == 1 ? HALF : PICKUP;
    }

    public static boolean take(Container source, int index, ItemStack expected, int mode,
                               AbstractContainerMenu menu, Inventory inventory) {
        if (index < 0 || expected.isEmpty() || mode < PICKUP || mode > QUICK_MOVE) return false;
        int seen = 0;
        for (int slot = 0; slot < source.getContainerSize(); slot++) {
            ItemStack offered = source.getItem(slot);
            if (offered.isEmpty() || seen++ != index) continue;
            // A refreshed/compacted list must not turn a click on A into a withdrawal of B.
            if (!ItemStack.matches(offered, expected)) return false;
            if (mode == QUICK_MOVE) {
                ItemStack[] planned = new ItemStack[36];
                for (int i = 0; i < planned.length; i++) planned[i] = inventory.getItem(i).copy();
                int remaining = offered.getCount();
                // Fill existing stacks before empty slots, just like the player inventory.
                for (int pass = 0; pass < 2; pass++) for (int i = 0; i < planned.length && remaining > 0; i++) {
                    ItemStack target = planned[i];
                    if ((pass == 0) == target.isEmpty()) continue;
                    if (!target.isEmpty() && !ItemStack.isSameItemSameComponents(target, offered)) continue;
                    int room = Math.min(inventory.getMaxStackSize(), offered.getMaxStackSize()) - target.getCount();
                    int moved = Math.min(remaining, Math.max(0, room));
                    if (moved == 0) continue;
                    planned[i] = offered.copyWithCount(target.getCount() + moved);
                    remaining -= moved;
                }
                if (remaining != 0) return false;
                source.setItem(slot, ItemStack.EMPTY);
                for (int i = 0; i < planned.length; i++)
                    if (!ItemStack.matches(inventory.getItem(i), planned[i])) inventory.setItem(i, planned[i]);
                inventory.setChanged();
            } else {
                ItemStack carried = menu.getCarried();
                if (!carried.isEmpty() && !ItemStack.isSameItemSameComponents(carried, offered)) return false;
                int amount = Math.min(mode == HALF ? (offered.getCount() + 1) / 2 : offered.getCount(),
                        offered.getMaxStackSize() - carried.getCount());
                if (amount <= 0) return false;
                ItemStack rest = offered.copyWithCount(offered.getCount() - amount);
                menu.setCarried(offered.copyWithCount(carried.getCount() + amount));
                source.setItem(slot, rest);
            }
            source.setChanged();
            menu.broadcastChanges();
            return true;
        }
        return false;
    }
}
