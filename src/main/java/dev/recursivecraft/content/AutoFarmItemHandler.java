package dev.recursivecraft.content;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * 自动种植站的对外物品接口：把 16 个种源槽 / 3 个植株基底槽 / 2 个升级槽拼成一个
 * 连续的 21 格 handler。
 *
 * <p>存在的首要理由是 ApricityUI：它的 {@code block_entity} 容器取方块实体的
 * {@code Capabilities.ItemHandler.BLOCK}（先 UP 后无方向）。没有这个能力，AUI 页面里
 * 手写的 21 个 {@code <slot slot-index="N">} 会全部退化成展示槽——能看不能拿。
 *
 * <p>顺带也让漏斗/管道可以正常读写这台机器。它与原生菜单 {@link AutoFarmMenu} 读写的是
 * 同一批 {@link SimpleContainer}，两侧视图永远一致，不存在影子库存。
 *
 * <p>槽位限制与原生菜单对齐：种源槽一格一株（
 * {@link AutoFarmBlockEntity#acceptsSeed} 判定的可种植来源），基底槽 64，升级槽
 * {@link AutoFarmBlockEntity#CARD_LIMIT}。
 */
public final class AutoFarmItemHandler implements IItemHandler {
    private static final int SEED_END = AutoFarmBlockEntity.SEED_SLOTS;
    private static final int CONDITION_END = SEED_END + AutoFarmBlockEntity.CONDITION_SLOTS;
    private static final int TOTAL = CONDITION_END + AutoFarmBlockEntity.UPGRADE_SLOTS;

    private final AutoFarmBlockEntity farm;
    private final SimpleContainer seeds;
    private final SimpleContainer conditions;
    private final SimpleContainer upgrades;

    public AutoFarmItemHandler(
            AutoFarmBlockEntity farm,
            SimpleContainer seeds,
            SimpleContainer conditions,
            SimpleContainer upgrades) {
        this.farm = farm;
        this.seeds = seeds;
        this.conditions = conditions;
        this.upgrades = upgrades;
    }

    @Override public int getSlots() { return TOTAL; }

    @Override public ItemStack getStackInSlot(int slot) {
        SimpleContainer container = container(slot);
        return container == null ? ItemStack.EMPTY : container.getItem(local(slot));
    }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || !isItemValid(slot, stack)) return stack;
        SimpleContainer container = container(slot);
        if (container == null) return stack;
        int index = local(slot);
        ItemStack existing = container.getItem(index);
        int limit = Math.min(getSlotLimit(slot),stack.getMaxStackSize());
        if(slot>=CONDITION_END)limit=Math.min(limit,TieredUpgradeCards.slotLimit(stack,AutoFarmBlockEntity.CARD_LIMIT));
        int room;
        if (existing.isEmpty()) room = limit;
        else if (ItemStack.isSameItemSameComponents(existing, stack)) room = limit - existing.getCount();
        else return stack;
        if (room <= 0) return stack;
        int moved = Math.min(room, stack.getCount());
        if (!simulate) {
            int base = existing.isEmpty() ? 0 : existing.getCount();
            container.setItem(index, stack.copyWithCount(base + moved));
        }
        return moved >= stack.getCount()
                ? ItemStack.EMPTY
                : stack.copyWithCount(stack.getCount() - moved);
    }

    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) return ItemStack.EMPTY;
        SimpleContainer container = container(slot);
        if (container == null) return ItemStack.EMPTY;
        int index = local(slot);
        ItemStack existing = container.getItem(index);
        if (existing.isEmpty()) return ItemStack.EMPTY;
        int taken = Math.min(amount, existing.getCount());
        if (!simulate) {
            container.setItem(index, existing.copyWithCount(existing.getCount() - taken));
        }
        return existing.copyWithCount(taken);
    }

    @Override public int getSlotLimit(int slot) {
        if (slot < 0 || slot >= TOTAL) return 0;
        if (slot < SEED_END) return 1;
        if (slot < CONDITION_END) return 64;
        return TieredUpgradeCards.slotLimit(upgrades.getItem(slot-CONDITION_END),AutoFarmBlockEntity.CARD_LIMIT);
    }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        if (slot < 0 || slot >= TOTAL || stack.isEmpty()) return false;
        if (slot < SEED_END) return farm.acceptsSeed(stack);
        if (slot < CONDITION_END) return farm.acceptsCondition(stack);
        return farm.acceptsUpgrade(stack) && TieredUpgradeCards.canPlace(upgrades,local(slot),stack);
    }

    private SimpleContainer container(int slot) {
        if (slot < 0 || slot >= TOTAL) return null;
        if (slot < SEED_END) return seeds;
        if (slot < CONDITION_END) return conditions;
        return upgrades;
    }

    private int local(int slot) {
        if (slot < SEED_END) return slot;
        if (slot < CONDITION_END) return slot - SEED_END;
        return slot - CONDITION_END;
    }
}
