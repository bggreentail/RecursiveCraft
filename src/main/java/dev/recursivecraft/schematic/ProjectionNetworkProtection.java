package dev.recursivecraft.schematic;

import appeng.api.AECapabilities;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.storage.StorageCells;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Mining protection predicate; projection reuses this classification for packed recovery. */
public final class ProjectionNetworkProtection {
    private ProjectionNetworkProtection() { }

    public static boolean mustKeep(ServerLevel level, BlockPos pos) {
        var entity = level.getBlockEntity(pos);
        if (entity instanceof IInWorldGridNodeHost
                || level.getCapability(AECapabilities.IN_WORLD_GRID_NODE_HOST, pos, null) != null) return true;
        // A loose populated cell cannot be stored inside another populated cell.
        // Keep its container as well, instead of draining it into its own network.
        if (entity instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++)
                if (StorageCells.isCellHandled(container.getItem(slot))) return true;
        }
        var unsided = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (containsCell(unsided)) return true;
        for (Direction side : Direction.values())
            if (containsCell(level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side))) return true;
        return false;
    }

    private static boolean containsCell(net.neoforged.neoforge.items.IItemHandler inventory) {
        if (inventory == null) return false;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
            if (StorageCells.isCellHandled(inventory.getStackInSlot(slot))) return true;
        return false;
    }
}
