package dev.recursivecraft.content;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridService;
import appeng.api.networking.IGridServiceProvider;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Every AE grid owns an automatic trade executor; no machine or terminal is required. */
public final class InventoryTradeGridService implements IGridService, IGridServiceProvider {
    private final IGrid grid;
    private VillagerTradeStationBlockEntity executor;

    public InventoryTradeGridService(IGrid grid) { this.grid = grid; }

    @Override public void removeNode(appeng.api.networking.IGridNode node) {
        if (executor != null && grid.size() <= 1) {
            executor.closeInventoryExecutor();
            executor = null;
        }
    }

    @Override public void onServerEndTick() {
        if (grid.isEmpty()) return;
        if (executor == null) {
            for (var node : grid.getNodes()) {
                if (!(node.getOwner() instanceof BlockEntity block) || !node.isActive()) continue;
                executor = VillagerTradeStationBlockEntity.inventoryExecutor(grid,
                        GlobalPos.of(node.getLevel().dimension(), block.getBlockPos()),
                        node.getLevel(), node.getOwningPlayerProfileId());
                break;
            }
        }
        if (executor != null) executor.tickInventoryExecutor();
    }
}
