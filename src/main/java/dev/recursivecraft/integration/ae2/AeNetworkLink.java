package dev.recursivecraft.integration.ae2;

import appeng.api.AECapabilities;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.ids.AEComponents;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Stores a stable wireless-access-point anchor and resolves its live AE2 grid on demand. */
public final class AeNetworkLink {
    private static final String ROOT = "recursivecraft_network";
    private static final String DIMENSION = "dimension";
    private static final String POSITION = "position";

    private AeNetworkLink() {
    }

    public static Optional<GlobalPos> read(ItemStack stack) {
        GlobalPos ae2Link = stack.get(AEComponents.WIRELESS_LINK_TARGET);
        if (ae2Link != null) {
            return Optional.of(ae2Link);
        }
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null) {
            return Optional.empty();
        }
        CompoundTag root = customData.copyTag();
        if (!root.contains(ROOT, Tag.TAG_COMPOUND)) {
            return Optional.empty();
        }
        CompoundTag link = root.getCompound(ROOT);
        ResourceLocation dimension = ResourceLocation.tryParse(link.getString(DIMENSION));
        if (dimension == null || !link.contains(POSITION, Tag.TAG_LONG)) {
            return Optional.empty();
        }
        return Optional.of(GlobalPos.of(
                ResourceKey.create(Registries.DIMENSION, dimension),
                BlockPos.of(link.getLong(POSITION))));
    }

    public static void write(ItemStack stack, GlobalPos position) {
        stack.set(AEComponents.WIRELESS_LINK_TARGET, position);
        CompoundTag root = customTag(stack);
        dev.recursivecraft.content.ContainerPlannerBlockEntity.clearMarker(root);
        CompoundTag link = new CompoundTag();
        link.putString(DIMENSION, position.dimension().location().toString());
        link.putLong(POSITION, position.pos().asLong());
        root.put(ROOT, link);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    public static boolean clear(ItemStack stack) {
        boolean hadAe2Link = stack.remove(AEComponents.WIRELESS_LINK_TARGET) != null;
        CompoundTag root = customTag(stack);
        dev.recursivecraft.content.ContainerPlannerBlockEntity.clearMarker(root);
        if (!root.contains(ROOT)) {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
            return hadAe2Link;
        }
        root.remove(ROOT);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return true;
    }

    public static Optional<ResolvedNetwork> resolve(MinecraftServer server, GlobalPos anchor) {
        // AE2 crafting calculations call their requester from a background
        // calculator thread. World/chunk access from that thread can wait for
        // the server thread while the server thread waits for the calculation,
        // producing a permanent deadlock. Callers that need a network during
        // asynchronous work must capture the node/grid on the server thread.
        if (!server.isSameThread()) {
            return Optional.empty();
        }
        ServerLevel level = server.getLevel(anchor.dimension());
        if (level == null) {
            return Optional.empty();
        }
        // The link itself is the remote anchor, so make its chunk available on demand.
        // This is deliberately not a permanent forced-chunk ticket: normal server
        // unloading can still reclaim it when nobody uses the terminal.
        level.getChunk(anchor.pos().getX() >> 4, anchor.pos().getZ() >> 4);
        IGridNode node = gridNode(level, anchor.pos());
        if (node == null || node.getGrid() == null || !node.isActive()) {
            return Optional.empty();
        }
        IWirelessAccessPoint accessPoint = level.getBlockEntity(anchor.pos())
                instanceof IWirelessAccessPoint value ? value : null;
        return Optional.of(new ResolvedNetwork(anchor, level, accessPoint, node, node.getGrid()));
    }

    /** Finds the live AE node exposed at a stored anchor or during controller validation. */
    public static IGridNode gridNode(ServerLevel level, BlockPos position) {
        if (level.getBlockEntity(position) instanceof dev.recursivecraft.content.ContainerPlannerBlockEntity planner)
            return planner.healthy() ? planner.getActionableNode() : null;
        if (level.getBlockEntity(position) instanceof IWirelessAccessPoint accessPoint
                && accessPoint.isActive()) {
            return accessPoint.getActionableNode();
        }
        IInWorldGridNodeHost host = level.getCapability(
                AECapabilities.IN_WORLD_GRID_NODE_HOST, position, null);
        if (host == null) return null;
        IGridNode unsided = host.getGridNode(null);
        if (unsided != null) return unsided;
        for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
            IGridNode node = host.getGridNode(direction);
            if (node != null) return node;
        }
        return null;
    }

    public static Optional<ResolvedNetwork> resolve(MinecraftServer server, ItemStack linker) {
        if (dev.recursivecraft.content.ContainerPlannerBlockEntity.linked(linker)) {
            var planner = read(linker).map(anchor -> dev.recursivecraft.content.ContainerPlannerBlockEntity.find(server, anchor)).orElse(null);
            if (planner == null || !planner.healthy() || !planner.matches(linker)) return Optional.empty();
        }
        return read(linker).flatMap(anchor -> resolve(server, anchor));
    }

    /** Physical pairing grants shared access without changing AE node ownership. */
    public static boolean canAccess(ServerPlayer player, IGrid grid) {
        if (player.hasPermissions(2)) {
            return true;
        }
        UUID playerId = player.getUUID();
        var data = dev.recursivecraft.data.CraftlineSavedData.get(player.server);
        for (var node : grid.getNodes()) {
            if (node.getOwner() instanceof dev.recursivecraft.content.ContainerPlannerBlockEntity planner
                    && planner.canUse(player)) return true;
            if (playerId.equals(node.getOwningPlayerProfileId())) {
                return true;
            }
            if (node.getOwner() instanceof net.minecraft.world.level.block.entity.BlockEntity block
                    && block.getLevel() != null && data.isNetworkMember(
                            GlobalPos.of(block.getLevel().dimension(), block.getBlockPos()), playerId)) return true;
        }
        return false;
    }

    /** Network equivalence never loads another anchor's chunk during a binding scan. */
    public static boolean sameNetwork(MinecraftServer server, GlobalPos left, GlobalPos right) {
        if (left == null || right == null) return false;
        if (same(left, right)) return true;
        var a = loadedNode(server, left); var b = loadedNode(server, right);
        return a != null && b != null && a.getGrid() != null && a.getGrid() == b.getGrid();
    }

    public static IGridNode loadedNode(MinecraftServer server, GlobalPos anchor) {
        if (anchor == null || !server.isSameThread()) return null;
        var level = server.getLevel(anchor.dimension());
        return level != null && level.hasChunkAt(anchor.pos()) ? gridNode(level, anchor.pos()) : null;
    }

    public static boolean same(GlobalPos left, GlobalPos right) {
        return left.dimension().equals(right.dimension()) && left.pos().equals(right.pos());
    }

    private static CompoundTag customTag(ItemStack stack) {
        CustomData current = stack.get(DataComponents.CUSTOM_DATA);
        return current == null ? new CompoundTag() : current.copyTag();
    }

    public record ResolvedNetwork(
            GlobalPos anchor,
            ServerLevel level,
            IWirelessAccessPoint accessPoint,
            IGridNode actionableNode,
            IGrid grid) {
    }
}
