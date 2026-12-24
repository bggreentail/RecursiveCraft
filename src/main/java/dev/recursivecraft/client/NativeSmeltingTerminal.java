package dev.recursivecraft.client;

import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;

/**
 * Client extension mixed into AE2's real ME storage screen.
 *
 * <p>The important distinction is that this does not mirror the network inventory. The
 * existing AE2 repository, slots, search field and scrollbar remain authoritative; only
 * their partition is narrowed while the smelting drawer is active.</p>
 */
public interface NativeSmeltingTerminal {
    default java.util.List<net.minecraft.world.item.ItemStack> recursivecraft$foodSamples() { return java.util.List.of(); }
    default void recursivecraft$refreshTime(){}
    void recursivecraft$openUpgrade(String page);

    boolean recursivecraft$isUpgradeOpen();

    String recursivecraft$upgradePage();

    /** Absolute top edge reserved for the active function panel. */
    int recursivecraft$upgradePanelTop();

    void recursivecraft$updateUpgrade(NetworkLinkerUpgradePayloads.State state);

    NetworkLinkerUpgradePayloads.State recursivecraft$upgradeState();
    void recursivecraft$inventoryUpdated(appeng.client.gui.me.common.Repo source);
}
