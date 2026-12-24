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

/**
 * 多合一战利品制造器（I1）菜单。
 *
 * <p>槽位：只剩 2 个升级槽。**产出缓存不再占菜单槽位**（v0.25.24 起改为界面自适应虚拟网格，
 * 点击取物走网络包）；坐标与 {@code OmniLootFabricatorScreen} 的绘制一一对应（屏幕类读这里的常量）。
 * 通道输入不再暴露 —— 预测产物由机器按队列从 AE 网络自动补料。
 */
public final class OmniLootFabricatorMenu extends AbstractContainerMenu {
    /** 0..8 标量 + 9..12 通道进度 + 13..16 通道当前项 + 17 revision + 18 AE 网络指示灯 + 19 本刻 AE 用量 + 20 基本开关。 */
    public static final int DATA_COUNT = 21;

    /** 升级槽（3 → 2 格）挪到左下产出网格右侧。 */
    private static final int UPGRADE_X = 140;
    private static final int UPGRADE_Y = 200;
    private static final int UPGRADE_STEP = 18;
    /** 玩家背包三行 / 快捷栏的左上角（屏幕比标准箱屏高，坐标与 {@code Screen} 共用）。 */
    private static final int PLAYER_X = 124;
    private static final int PLAYER_Y = 244;
    private static final int HOTBAR_Y = 302;

    private static final int MACHINE_SLOT_COUNT = OmniLootFabricatorBlockEntity.MACHINE_SLOTS;
    private static final int PLAYER_START = MACHINE_SLOT_COUNT;

    private final OmniLootFabricatorBlockEntity fabricator;
    private final ContainerData data;

    public OmniLootFabricatorMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, find(inventory, buffer.readBlockPos()), new SimpleContainerData(DATA_COUNT));
    }

    public OmniLootFabricatorMenu(
            int id, Inventory inventory, OmniLootFabricatorBlockEntity fabricator) {
        this(id, inventory, fabricator, fabricator.menuData());
    }

    private OmniLootFabricatorMenu(
            int id, Inventory inventory, OmniLootFabricatorBlockEntity fabricator,
            ContainerData data) {
        super(HnnMachineContent.OMNI_FABRICATOR_MENU.get(), id);
        this.fabricator = fabricator;
        this.data = data;
        checkContainerDataCount(data, DATA_COUNT);
        addDataSlots(data);

        // 升级槽：2 格，单格同种卡上限 4（产出缓存已改虚拟网格，不再占菜单槽位）。
        for (int slot = 0; slot < OmniLootFabricatorBlockEntity.UPGRADE_SLOTS; slot++) {
            addSlot(new Slot(fabricator.upgrades(), slot,
                    UPGRADE_X + slot * UPGRADE_STEP, UPGRADE_Y) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return fabricator.acceptsUpgrade(stack) && TieredUpgradeCards.canPlace(container,getContainerSlot(),stack);
                }

                @Override public int getMaxStackSize() {
                    return OmniLootFabricatorBlockEntity.CARD_LIMIT;
                }
                @Override public int getMaxStackSize(ItemStack stack) { return TieredUpgradeCards.slotLimit(stack,OmniLootFabricatorBlockEntity.CARD_LIMIT); }
            });
        }

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        PLAYER_X + column * 18, PLAYER_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, PLAYER_X + column * 18, HOTBAR_Y));
        }
    }

    private static OmniLootFabricatorBlockEntity find(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos)
                instanceof OmniLootFabricatorBlockEntity fabricator) {
            return fabricator;
        }
        throw new IllegalStateException("Omni loot fabricator menu opened without block entity at " + pos);
    }

    public int data(int index) {
        return data.get(index);
    }

    public BlockPos blockPos() {
        return fabricator.getBlockPos();
    }

    public OmniLootFabricatorBlockEntity fabricator() {
        return fabricator;
    }

    public static int upgradeX() { return UPGRADE_X; }
    public static int upgradeY() { return UPGRADE_Y; }
    public static int upgradeStep() { return UPGRADE_STEP; }
    public static int playerX() { return PLAYER_X; }
    public static int playerY() { return PLAYER_Y; }
    public static int hotbarY() { return HOTBAR_Y; }
    public static int machineSlotCount() { return MACHINE_SLOT_COUNT; }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if (index < MACHINE_SLOT_COUNT) {
            if (!moveItemStackTo(source, PLAYER_START, slots.size(), true)) return ItemStack.EMPTY;
        } else if (fabricator.acceptsUpgrade(source)) {
            int start = MACHINE_SLOT_COUNT - OmniLootFabricatorBlockEntity.UPGRADE_SLOTS;
            if (!moveItemStackTo(source, start, MACHINE_SLOT_COUNT, false)) return ItemStack.EMPTY;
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

    @Override
    public boolean stillValid(Player player) {
        return !fabricator.isRemoved()
                && player.level().getBlockEntity(fabricator.getBlockPos()) == fabricator
                && player.distanceToSqr(fabricator.getBlockPos().getCenter()) <= 64.0;
    }
}
