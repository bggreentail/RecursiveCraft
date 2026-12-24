package dev.recursivecraft.runtime;

import appeng.api.AECapabilities;
import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.parts.IPartHost;
import java.util.Collections;
import java.util.IdentityHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** Notify AE after a complete inventory transaction, without ticking machines
 * ourselves or changing recipe energy/time requirements. */
final class AeMachineWakeup {
    static void inventoryChanged(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return;
        var nodes = Collections.newSetFromMap(new IdentityHashMap<IGridNode, Boolean>());
        var host = level.getCapability(AECapabilities.IN_WORLD_GRID_NODE_HOST, position, null);
        if (host != null) for (Direction side : Direction.values()) {
            var node = host.getGridNode(side);
            if (node != null) nodes.add(node);
        }
        if (level.getBlockEntity(position) instanceof IPartHost parts) for (Direction side : Direction.values()) {
            var part = parts.getPart(side);
            if (part != null && part.getGridNode() != null) nodes.add(part.getGridNode());
        }
        nodes.forEach(AeMachineWakeup::notifyNode);
    }
    static void notifyNode(IGridNode node) {
        if (node.isActive() && node.getService(IGridTickable.class) != null)
            node.getGrid().getTickManager().alertDevice(node);
    }
}
