package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public final class LootFabricatorMenu extends AbstractContainerMenu {
    public static final int DATA_COUNT = 18;
    private static final int MACHINE_SLOTS = LootFabricatorBlockEntity.UPGRADE_SLOTS;
    private static final int PLAYER_START = MACHINE_SLOTS;
    private final LootFabricatorBlockEntity fabricator;
    private final ContainerData data;

    public LootFabricatorMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, find(inventory, buffer.readBlockPos()), new SimpleContainerData(DATA_COUNT));
    }

    public LootFabricatorMenu(int id, Inventory inventory, LootFabricatorBlockEntity fabricator) {
        this(id, inventory, fabricator, fabricator.menuData());
    }

    private LootFabricatorMenu(
            int id, Inventory inventory, LootFabricatorBlockEntity fabricator, ContainerData data) {
        super(ModContent.LOOT_FABRICATOR_MENU.get(), id);
        this.fabricator = fabricator;
        this.data = data;
        checkContainerDataCount(data, DATA_COUNT);
        addDataSlots(data);
        for (int slot = 0; slot < LootFabricatorBlockEntity.UPGRADE_SLOTS; slot++) {
            addSlot(new Slot(fabricator.upgrades(), slot, 437 + slot * 18, 13) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return fabricator.acceptsUpgrade(stack) && TieredUpgradeCards.canPlace(container,getContainerSlot(),stack);
                }
                @Override public int getMaxStackSize() { return LootFabricatorBlockEntity.CARD_LIMIT; }
                @Override public int getMaxStackSize(ItemStack stack) { return TieredUpgradeCards.slotLimit(stack,LootFabricatorBlockEntity.CARD_LIMIT); }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        12 + column * 18, 238 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 12 + column * 18, 296));
        }
    }

    private static LootFabricatorBlockEntity find(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos)
                instanceof LootFabricatorBlockEntity fabricator) return fabricator;
        throw new IllegalStateException("Loot fabricator menu opened without block entity at " + pos);
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player)) return false;
        return switch (id) {
            case 100 -> fabricator.toggleRunning(player);
            case 101 -> fabricator.toggleAdjacentOutput(player);
            case 102 -> {boolean changed=fabricator.toggleMode(player);if(player instanceof net.minecraft.server.level.ServerPlayer p)dev.recursivecraft.network.LootFabricatorPayloads.send(p,blockPos());yield changed;}
            default -> false;
        };
    }

    public int data(int index) { return data.get(index); }
    public BlockPos blockPos() { return fabricator.getBlockPos(); }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if (index < MACHINE_SLOTS) {
            if (!moveItemStackTo(source, PLAYER_START, slots.size(), true)) return ItemStack.EMPTY;
        } else if (fabricator.acceptsUpgrade(source)) {
            if (!moveItemStackTo(source, 0, LootFabricatorBlockEntity.UPGRADE_SLOTS, false)) return ItemStack.EMPTY;
        } else if (index < PLAYER_START + 27) {
            if (!moveItemStackTo(source, PLAYER_START + 27, PLAYER_START + 36, false)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(source, PLAYER_START, PLAYER_START + 27, false)) {
            return ItemStack.EMPTY;
        }
        if (source.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, source);
        return copy;
    }

    @Override public boolean stillValid(Player player) {
        return !fabricator.isRemoved()
                && player.level().getBlockEntity(fabricator.getBlockPos()) == fabricator
                && player.distanceToSqr(fabricator.getBlockPos().getCenter()) <= 64.0;
    }
}
