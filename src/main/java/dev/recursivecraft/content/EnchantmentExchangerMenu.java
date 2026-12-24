package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public final class EnchantmentExchangerMenu extends AbstractContainerMenu {
    private static final int PLAYER_START = 1;
    private final EnchantmentExchangerBlockEntity exchanger;

    public EnchantmentExchangerMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, find(inventory, buffer.readBlockPos()));
    }

    public EnchantmentExchangerMenu(
            int id, Inventory inventory, EnchantmentExchangerBlockEntity exchanger) {
        super(ModContent.ENCHANTMENT_EXCHANGER_MENU.get(), id);
        this.exchanger = exchanger;
        addSlot(new Slot(exchanger.equipment(), 0, 474, 88) {
            @Override public int getMaxStackSize() { return 1; }
        });
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        115 + column * 18, 224 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 115 + column * 18, 282));
        }
    }

    private static EnchantmentExchangerBlockEntity find(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos)
                instanceof EnchantmentExchangerBlockEntity exchanger) return exchanger;
        throw new IllegalStateException("Enchantment exchanger menu opened without block entity at " + pos);
    }

    public BlockPos blockPos() { return exchanger.getBlockPos(); }
    public ItemStack equipmentStack() { return exchanger.equipmentStack(); }

    /** Change only client visual coordinates; container indices and all slot policies stay intact. */
    public void layoutSlots(EnchantmentExchangerLayout layout) {
        for (int i = 0; i < slots.size(); i++) {
            Slot source = slots.get(i);
            var r = i == 0 ? layout.equipment() : layout.player(i - PLAYER_START);
            if (source.x == r.x() && source.y == r.y()) continue;
            slots.set(i, new VisualSlot(source, r.x(), r.y()));
        }
    }

    static final class VisualSlot extends Slot {
        private final Slot original;
        VisualSlot(Slot source, int x, int y) {
            super(source.container, source.getContainerSlot(), x, y);
            original = source instanceof VisualSlot visual ? visual.original : source;
            index = source.index;
        }
        @Override public boolean isActive() { return original.isActive(); }
        @Override public boolean mayPlace(ItemStack stack) { return original.mayPlace(stack); }
        @Override public boolean mayPickup(Player player) { return original.mayPickup(player); }
        @Override public int getMaxStackSize() { return original.getMaxStackSize(); }
        @Override public int getMaxStackSize(ItemStack stack) { return original.getMaxStackSize(stack); }
        @Override public void onTake(Player player, ItemStack stack) { original.onTake(player, stack); }
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (id != 1 || slots.isEmpty()) return false;
        Slot equipmentSlot = slots.get(0);
        if (!equipmentSlot.hasItem()) return true;
        ItemStack source = equipmentSlot.getItem();
        if (!moveItemStackTo(source, PLAYER_START, slots.size(), true)) return false;
        if (source.isEmpty()) equipmentSlot.setByPlayer(ItemStack.EMPTY);
        else equipmentSlot.setChanged();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(source, PLAYER_START, slots.size(), true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(source, 0, 1, false)) {
            int hotbar = PLAYER_START + 27;
            if (index < hotbar) {
                if (!moveItemStackTo(source, hotbar, hotbar + 9, false)) return ItemStack.EMPTY;
            } else if (!moveItemStackTo(source, PLAYER_START, hotbar, false)) return ItemStack.EMPTY;
        }
        if (source.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
        slot.onTake(player, source);
        return copy;
    }

    @Override public boolean stillValid(Player player) {
        return !exchanger.isRemoved()
                && player.level().getBlockEntity(exchanger.getBlockPos()) == exchanger
                && player.distanceToSqr(exchanger.getBlockPos().getCenter()) <= 64.0;
    }
}
