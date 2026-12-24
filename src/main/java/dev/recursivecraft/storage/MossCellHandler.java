package dev.recursivecraft.storage;

import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.ICellHandler;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import appeng.util.Platform;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class MossCellHandler implements ICellHandler {
    public static void register() { StorageCells.addCellHandler(new MossCellHandler()); }
    @Override public boolean isCell(ItemStack stack) { return stack.getItem() instanceof MossStorageCellItem; }
    @Override public StorageCell getCellInventory(ItemStack stack, ISaveProvider host) {
        if (!isCell(stack) || stack.getCount() != 1) return null;
        var server = ServerLifecycleHooks.getCurrentServer();
        return new MossCellInventory(stack, host, server == null ? Platform.getClientRegistryAccess() : server.registryAccess());
    }
}
