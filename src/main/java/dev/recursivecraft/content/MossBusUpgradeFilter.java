package dev.recursivecraft.content;

import appeng.api.inventories.InternalInventory;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.filter.IAEItemFilter;
import net.minecraft.world.item.ItemStack;

/** Retains AE's real inventory, persistence and callbacks; guards all native insertion paths. */
public final class MossBusUpgradeFilter implements IAEItemFilter {
    private final IUpgradeInventory upgrades;
    private MossBusUpgradeFilter(IUpgradeInventory upgrades) { this.upgrades = upgrades; }
    public static void install(IUpgradeInventory upgrades) {
        ((AppEngInternalInventory) upgrades).setFilter(new MossBusUpgradeFilter(upgrades));
    }
    @Override public boolean allowInsert(InternalInventory inv, int slot, ItemStack stack) {
        int maximum = upgrades.getMaxInstalled(stack.getItem());
        if (maximum <= 0) return false;
        if (TieredUpgradeCards.isSpeed(stack))
            return TieredUpgradeCards.canPlace(upgrades.toContainer(), slot, stack);
        // Preserve the installed AE limit for all other cards.
        return upgrades.getInstalledUpgrades(stack.getItem()) < maximum;
    }
}
