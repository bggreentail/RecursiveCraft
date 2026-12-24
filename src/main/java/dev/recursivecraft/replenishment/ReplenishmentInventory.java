package dev.recursivecraft.replenishment;

import net.minecraft.world.item.ItemStack;
import java.util.List;

/** Exactly the 36 main inventory slots; neither offhand nor armor/nested containers. */
public final class ReplenishmentInventory {
    private ReplenishmentInventory() {}
    public static int count(List<ItemStack> slots, ItemStack sample) {
        int amount = 0;
        for (int i = 0; i < Math.min(36, slots.size()); i++)
            if (ItemStack.isSameItemSameComponents(sample, slots.get(i))) amount += slots.get(i).getCount();
        return amount;
    }
    public static int capacity(List<ItemStack> slots, ItemStack sample, int destination) {
        int amount = 0;
        for (int i = 0; i < Math.min(36, slots.size()); i++) {
            if (destination >= 0 && destination != i) continue;
            var stack = slots.get(i);
            if (stack.isEmpty()) amount += Math.min(64, sample.getMaxStackSize());
            else if (ItemStack.isSameItemSameComponents(sample, stack))
                amount += Math.max(0, Math.min(64, stack.getMaxStackSize()) - stack.getCount());
        }
        return amount;
    }
    public static int insert(List<ItemStack> slots, ItemStack paid, int maximum, int destination) {
        int left = Math.min(maximum, paid.getCount()), initial = left;
        // Merge all matching stacks before using any empty slot.
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < Math.min(36, slots.size()) && left > 0; i++) {
                if (destination >= 0 && destination != i) continue;
                var stack = slots.get(i);
                if (pass == 0 && !stack.isEmpty() && ItemStack.isSameItemSameComponents(paid, stack)) {
                    int take = Math.min(left, Math.max(0, Math.min(64, stack.getMaxStackSize()) - stack.getCount()));
                    stack.grow(take); left -= take;
                } else if (pass == 1 && stack.isEmpty()) {
                    int take = Math.min(left, Math.min(64, paid.getMaxStackSize()));
                    slots.set(i, paid.copyWithCount(take)); left -= take;
                }
            }
        }
        paid.shrink(initial - left);
        return initial - left;
    }
}
