package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.integration.modules.curios.CuriosIntegration;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.MeAutoLightItem;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.schematic.ProjectionBuildService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

/** Bounded once-per-second lighting pass for the first active utility in inventory. */
public final class AutoLightService {
    private static final int RADIUS = 8;
    // Automatic lights are a safety net for genuinely dark pockets, not a
    // decorative light-density pass. A threshold of two avoids placing beside
    // existing lamps or in normally illuminated rooms.
    private static final int MAX_LIGHT = 2;

    private AutoLightService() { }

    /** Curio slots do not invoke vanilla Item#inventoryTick, so tick the first utility here. */
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        IItemHandler curios = player.getCapability(CuriosIntegration.ITEM_HANDLER);
        if (curios == null) return;
        for (int slot = 0; slot < curios.getSlots(); slot++) {
            ItemStack stack = curios.getStackInSlot(slot);
            if (!stack.is(ModContent.ME_AUTO_LIGHT.get()) || !MeAutoLightItem.enabled(stack)) continue;
            tick(player, stack, -1);
            return;
        }
    }

    public static void tick(ServerPlayer player, ItemStack utility, int slot) {
        if (!MeAutoLightItem.enabled(utility) || !firstEnabled(player, slot)) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if ((now + player.getId()) % 20 != 0) return;
        boolean debug = ProjectionBuildService.isDebug(player);
        IGrid grid = AeNetworkLink.resolve(player.getServer(), utility)
                .filter(value -> AeNetworkLink.canAccess(player, value.grid()))
                .map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
        if (grid == null && !debug) return;

        ResourceLocation lightId = MeAutoLightItem.light(utility);
        Item lightItem = BuiltInRegistries.ITEM.getOptional(lightId).orElse(null);
        if (!(lightItem instanceof BlockItem blockItem)) return;
        BlockPos position = findDarkPosition(level, player.blockPosition(), blockItem);
        if (position == null) return;

        Source source = debug ? Source.DEBUG : takeFromPlayer(player, lightItem)
                ? Source.PLAYER : MeAutoLightItem.useAe(utility) && takeFromAe(player, grid, lightItem)
                ? Source.AE : Source.NONE;
        if (source == Source.NONE) return;
        BlockState state = blockItem.getBlock().defaultBlockState();
        if (!level.setBlock(position, state, 3)) refund(player, grid, lightItem, source);
    }

    private static boolean firstEnabled(ServerPlayer player, int currentSlot) {
        for (int index = 0; index < player.getInventory().getContainerSize(); index++) {
            ItemStack stack = player.getInventory().getItem(index);
            if (stack.is(ModContent.ME_AUTO_LIGHT.get()) && MeAutoLightItem.enabled(stack)) {
                return index == currentSlot;
            }
        }
        return true;
    }

    private static BlockPos findDarkPosition(
            ServerLevel level, BlockPos center, BlockItem light) {
        BlockState state = light.getBlock().defaultBlockState();
        if (state.getLightEmission() <= 0) return null;
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = -3; y <= 3; y++) for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                cursor.setWithOffset(center, x, y, z);
                if (!level.hasChunkAt(cursor) || !level.getBlockState(cursor).canBeReplaced()
                        || level.getMaxLocalRawBrightness(cursor) > MAX_LIGHT
                        || !state.canSurvive(level, cursor)) continue;
                double distance = cursor.distSqr(center);
                if (distance < 2.0 || distance >= bestDistance) continue;
                bestDistance = distance;
                best = cursor.immutable();
            }
        }
        return best;
    }

    private static boolean takeFromPlayer(ServerPlayer player, Item item) {
        for (int index = 0; index < player.getInventory().getContainerSize(); index++) {
            ItemStack stack = player.getInventory().getItem(index);
            if (!stack.is(item)) continue;
            stack.shrink(1);
            return true;
        }
        return false;
    }

    private static boolean takeFromAe(ServerPlayer player, IGrid grid, Item item) {
        if (grid == null) return false;
        AEItemKey key = AEItemKey.of(item.getDefaultInstance());
        return key != null && AeStorageAccess.extractUnpowered(grid, key, 1, false, player) == 1;
    }

    private static void refund(ServerPlayer player, IGrid grid, Item item, Source source) {
        if (source == Source.PLAYER) player.getInventory().add(item.getDefaultInstance());
        else if (source == Source.AE && grid != null) {
            AEItemKey key = AEItemKey.of(item.getDefaultInstance());
            if (key != null) AeStorageAccess.insertUnpowered(grid, key, 1, false, player);
        }
    }

    private enum Source { NONE, DEBUG, PLAYER, AE }
}
