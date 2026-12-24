package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/** Bounded, permission-aware automatic lighting using the terminal's network. */
public final class TerminalLightingService {
    private static final Map<ServerPlayer, Integer> CURSORS = new WeakHashMap<>();
    private TerminalLightingService() {}
    public static boolean isLight(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item
                && item.getBlock().defaultBlockState().getLightEmission() > 0;
    }
    public static void tick(ServerPlayer player, IGrid grid, NetworkLinkerUpgradeData data) {
        if (!data.lightEnabled() || player.isSpectator()
                || (player.tickCount + player.getId()) % data.lightInterval() != 0) return;
        CraftResource resource = CraftResource.parse(data.lightSource());
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return;
        ItemStack stack = resource.itemStack(player.registryAccess());
        if (!isLight(stack)) return;
        var level = player.serverLevel();
        var state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        var key = AeStorageAccess.key(resource, player.registryAccess());
        var source = IActionSource.ofPlayer(player);
        if (key == null || AeStorageAccess.extractUnpowered(grid, key, 1, true, source) != 1) return;
        int radius = data.lightRadius(), side = 2 * radius + 1, volume = side * side * 3;
        int cursor = CURSORS.getOrDefault(player, 0);
        for (int n = 0; n < Math.min(144, volume); n++) {
            int index = cursor++ % volume;
            var pos = player.blockPosition().offset(index % side - radius, index / (side * side) - 1,
                    (index / side) % side - radius);
            if (!level.hasChunkAt(pos) || !level.isInWorldBounds(pos)
                    || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos).isAir() || !level.getFluidState(pos).isEmpty()
                    || level.getMaxLocalRawBrightness(pos) > data.lightThreshold()
                    // 放置范围：照得远、但只在自己身边放（与检测范围是两个独立的参数）
                    || player.blockPosition().distSqr(pos) > (double) data.lightPlaceRange() * data.lightPlaceRange()
                    || !state.canSurvive(level, pos) || !level.mayInteract(player, pos)
                    || !player.mayUseItemAt(pos, Direction.UP, stack)) continue;
            var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
            if (!level.setBlock(pos, state, 3)) continue;
            if (EventHooks.onBlockPlace(player, snapshot, Direction.UP)
                    || AeStorageAccess.extractUnpowered(grid, key, 1, false, source) != 1) {
                snapshot.restore();
            }
            break;
        }
        CURSORS.put(player, cursor % volume);
    }
}
