package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

public final class VillagerTradeStationMenu extends AbstractContainerMenu {
    private final VillagerTradeStationBlockEntity station;

    public VillagerTradeStationMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, find(inventory, buffer.readBlockPos()));
    }

    public VillagerTradeStationMenu(
            int containerId, Inventory inventory, VillagerTradeStationBlockEntity station) {
        super(ModContent.VILLAGER_TRADE_STATION_MENU.get(), containerId);
        this.station = station;
    }

    private static VillagerTradeStationBlockEntity find(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos) instanceof VillagerTradeStationBlockEntity station) {
            return station;
        }
        throw new IllegalStateException("Villager trade station menu opened without a station at " + pos);
    }

    public BlockPos blockPosition() { return station.getBlockPos(); }

    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer serverPlayer) {
            station.clearViewer(serverPlayer);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return !station.isRemoved()
                && player.level().getBlockEntity(station.getBlockPos()) == station
                && player.distanceToSqr(station.getBlockPos().getCenter()) <= 64.0;
    }
}
