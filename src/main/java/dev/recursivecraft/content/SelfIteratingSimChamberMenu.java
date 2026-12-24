package dev.recursivecraft.content;

import dev.recursivecraft.compat.SimulationBridges;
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
 * 自迭代模拟室（H1）菜单。
 *
 * <p>槽位布局与 {@code SelfIteratingSimChamberScreen} 的绘制坐标一一对应：
 * 16 个模型槽（4×4）→ 1 个矩阵槽（在「自动补充矩阵」按钮右侧）→ 2 个升级槽。
 * **产出不再占菜单槽位**（v0.25.24 起改为界面自适应虚拟网格，点击取物走网络包）。
 * 界面上的坐标常量在这里定义，屏幕类直接用 {@code menu.xxxX()} 取值，避免两边写死两遍。
 */
public final class SelfIteratingSimChamberMenu extends AbstractContainerMenu {
    /** 0..14 标量 + 15..30 每槽状态 + 31..46 每槽进度 + 47 本刻 AE 用量 + 48 自动补充开关 + 49 基本开关。 */
    public static final int DATA_COUNT = 50;

    private static final int MODEL_STEP = 25;
    private static final int MODEL_X = 17;
    private static final int MODEL_Y = 58;
    /** 矩阵槽：紧跟在「自动补充矩阵」按钮（x=130，宽 94）右侧。 */
    private static final int CATALYST_X = 228;
    private static final int CATALYST_Y = 148;
    /** 升级槽（3 → 2 格）挪到左下产出网格右侧。 */
    private static final int UPGRADE_X = 140;
    private static final int UPGRADE_Y = 200;
    private static final int UPGRADE_STEP = 18;
    /** 玩家背包三行 / 快捷栏的左上角（屏幕比标准箱屏高，坐标与 {@code Screen} 共用，避免两边写死）。 */
    private static final int PLAYER_X = 124;
    private static final int PLAYER_Y = 244;
    private static final int HOTBAR_Y = 302;

    private static final int MACHINE_SLOT_COUNT = SelfIteratingSimChamberBlockEntity.MACHINE_SLOTS;
    private static final int PLAYER_START = MACHINE_SLOT_COUNT;

    private final SelfIteratingSimChamberBlockEntity chamber;
    private final ContainerData data;

    public SelfIteratingSimChamberMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, find(inventory, buffer.readBlockPos()), new SimpleContainerData(DATA_COUNT));
    }

    public SelfIteratingSimChamberMenu(
            int id, Inventory inventory, SelfIteratingSimChamberBlockEntity chamber) {
        this(id, inventory, chamber, chamber.menuData());
    }

    private SelfIteratingSimChamberMenu(
            int id, Inventory inventory, SelfIteratingSimChamberBlockEntity chamber,
            ContainerData data) {
        super(HnnMachineContent.SIM_CHAMBER_MENU.get(), id);
        this.chamber = chamber;
        this.data = data;
        checkContainerDataCount(data, DATA_COUNT);
        addDataSlots(data);

        for (int slot = 0; slot < SelfIteratingSimChamberBlockEntity.MODEL_SLOTS; slot++) {
            int column = slot % SelfIteratingSimChamberBlockEntity.MODEL_COLUMNS;
            int row = slot / SelfIteratingSimChamberBlockEntity.MODEL_COLUMNS;
            addSlot(new Slot(chamber.models(), slot,
                    MODEL_X + column * MODEL_STEP, MODEL_Y + row * MODEL_STEP) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return SimulationBridges.get().isModel(stack);
                }

                @Override public int getMaxStackSize() {
                    return 1;
                }
            });
        }
        addSlot(new Slot(chamber.catalyst(), 0, CATALYST_X, CATALYST_Y) {
            @Override public boolean mayPlace(ItemStack stack) {
                return chamber.acceptsCatalyst(stack);
            }
        });
        for (int slot = 0; slot < SelfIteratingSimChamberBlockEntity.UPGRADE_SLOTS; slot++) {
            addSlot(new Slot(chamber.upgrades(), slot,
                    UPGRADE_X + slot * UPGRADE_STEP, UPGRADE_Y) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return chamber.acceptsUpgrade(stack) && TieredUpgradeCards.canPlace(container,getContainerSlot(),stack);
                }

                @Override public int getMaxStackSize() {
                    return SelfIteratingSimChamberBlockEntity.CARD_LIMIT;
                }
                @Override public int getMaxStackSize(ItemStack stack) { return TieredUpgradeCards.slotLimit(stack,SelfIteratingSimChamberBlockEntity.CARD_LIMIT); }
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

    private static SelfIteratingSimChamberBlockEntity find(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos)
                instanceof SelfIteratingSimChamberBlockEntity chamber) {
            return chamber;
        }
        throw new IllegalStateException("Sim chamber menu opened without block entity at " + pos);
    }

    public int data(int index) {
        return data.get(index);
    }

    public BlockPos blockPos() {
        return chamber.getBlockPos();
    }

    public SelfIteratingSimChamberBlockEntity chamber() {
        return chamber;
    }

    public static int modelX() { return MODEL_X; }
    public static int modelY() { return MODEL_Y; }
    public static int modelStep() { return MODEL_STEP; }
    public static int catalystX() { return CATALYST_X; }
    public static int catalystY() { return CATALYST_Y; }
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
        } else if (SimulationBridges.get().isModel(source)) {
            if (!moveItemStackTo(source, 0, SelfIteratingSimChamberBlockEntity.MODEL_SLOTS, false)) {
                return ItemStack.EMPTY;
            }
        } else if (chamber.acceptsCatalyst(source)) {
            if (!moveItemStackTo(source,
                    SelfIteratingSimChamberBlockEntity.CATALYST_SLOT,
                    SelfIteratingSimChamberBlockEntity.CATALYST_SLOT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (chamber.acceptsUpgrade(source)) {
            int start = SelfIteratingSimChamberBlockEntity.MODEL_SLOTS + 1;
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
        return !chamber.isRemoved()
                && player.level().getBlockEntity(chamber.getBlockPos()) == chamber
                && player.distanceToSqr(chamber.getBlockPos().getCenter()) <= 64.0;
    }
}
