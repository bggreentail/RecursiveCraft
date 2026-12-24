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

public final class ChunkMinerMenu extends AbstractContainerMenu {
    /** 34 = 自动回传开关（0/1），见 {@link ChunkMinerBlockEntity#toggleAutoFlush}。 */
    public static final int DATA_COUNT = 35;
    public static final int RANGE_BUTTON_BASE = 1_000;
    private static final int UPGRADE_START = 0;
    private static final int MACHINE_SLOT_COUNT = UPGRADE_START + ChunkMinerBlockEntity.UPGRADE_SLOTS;
    private static final int PLAYER_START = MACHINE_SLOT_COUNT;

    /**
     * 版式锚点 —— <b>屏幕画装饰、菜单放槽位的唯一真值</b>（skill §13.5 / §12.17）。
     *
     * <p>坐标都是相对面板左上角的。第一版这套数字在 {@code ChunkMinerScreen} 里另抄了一份，
     * 改版式时两边一漂移就是「数量压在槽边上」那种错位，所以现在只留这里。
     */
    /** 升级卡 2 格竖排在**面板右缘那根侧栏**里（书签探出面板 22px，见 Screen 的剪影常量）。 */
    public static final int UPGRADE_X = 361;
    public static final int UPGRADE_Y = 6;
    /** 槽位节距：就是贴图尺寸，槽面之间那 2px 缝由贴图自带的透明边撑开。 */
    public static final int SLOT_PITCH = 18;
    /**
     * 玩家物品栏**在面板之外**（面板下沿留 6px 缝再起一块 166×80 的槽组，AE 机器的惯例）。
     *
     * <p>{@code INVENTORY_X = 101} 不是随手写的：9 格 ×18 的可见槽面是 101..260，中心正好落在
     * 面板（362 宽，中心 180.5）的正中；下段的槽组框跟着这条中线走。
     */
    public static final int INVENTORY_X = 101;
    public static final int INVENTORY_Y = 359;
    public static final int HOTBAR_Y = 417;

    private final ChunkMinerBlockEntity miner;
    private final ContainerData data;

    public ChunkMinerMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, findMiner(inventory, buffer.readBlockPos()),
                new SimpleContainerData(DATA_COUNT));
    }

    public ChunkMinerMenu(int containerId, Inventory inventory, ChunkMinerBlockEntity miner) {
        this(containerId, inventory, miner, miner.menuData());
    }

    private ChunkMinerMenu(
            int containerId, Inventory inventory, ChunkMinerBlockEntity miner, ContainerData data) {
        super(ModContent.CHUNK_MINER_MENU.get(), containerId);
        this.miner = miner;
        this.data = data;
        checkContainerDataCount(data, DATA_COUNT);
        addDataSlots(data);
        addMachineSlots();
        addPlayerSlots(inventory);
    }

    private void addMachineSlots() {
        for (int slot = 0; slot < ChunkMinerBlockEntity.UPGRADE_SLOTS; slot++) {
            addSlot(new Slot(miner.upgrades(), slot,
                    UPGRADE_X, UPGRADE_Y + slot * SLOT_PITCH) {
                @Override public boolean mayPlace(ItemStack stack) { return miner.canInstallUpgrade(stack) && TieredUpgradeCards.canPlace(container,getContainerSlot(),stack); }
                @Override public int getMaxStackSize() { return ChunkMinerBlockEntity.CARD_LIMIT; }
                @Override public int getMaxStackSize(ItemStack stack) { return TieredUpgradeCards.slotLimit(stack,ChunkMinerBlockEntity.CARD_LIMIT); }
            });
        }
        // 过滤列表**没有** Slot：它是搜索点选出来的虚拟标记，做成槽位就能被玩家取走 → 凭空刷物品。
        // 界面改为只读列表渲染，增删都走网络包。
    }

    private void addPlayerSlots(Inventory inventory) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        INVENTORY_X + column * SLOT_PITCH,
                        INVENTORY_Y + row * SLOT_PITCH));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, INVENTORY_X + column * SLOT_PITCH, HOTBAR_Y));
        }
    }

    private static ChunkMinerBlockEntity findMiner(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos) instanceof ChunkMinerBlockEntity miner) {
            return miner;
        }
        throw new IllegalStateException("Chunk miner menu opened without a chunk miner at " + pos);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (miner == null || !stillValid(player)) return false;
        int span = rangeSpan();
        if (id >= RANGE_BUTTON_BASE && id < RANGE_BUTTON_BASE + span * span * span * span) {
            int packed = id - RANGE_BUTTON_BASE;
            int bias = maxRangeRadius();
            int maxZ = packed % span - bias;
            packed /= span;
            int minZ = packed % span - bias;
            packed /= span;
            int maxX = packed % span - bias;
            packed /= span;
            int minX = packed % span - bias;
            miner.configureRange(player, minX, maxX, minZ, maxZ);
            return true;
        }
        return switch (id) {
            case 100 -> miner.adjustMinY(player, -10);
            case 101 -> miner.adjustMinY(player, -1);
            case 102 -> miner.adjustMinY(player, 1);
            case 103 -> miner.adjustMinY(player, 10);
            case 104 -> miner.adjustMaxY(player, -10);
            case 105 -> miner.adjustMaxY(player, -1);
            case 106 -> miner.adjustMaxY(player, 1);
            case 107 -> miner.adjustMaxY(player, 10);
            case 110 -> miner.toggleRunning(player);
            case 111 -> miner.resetProgress(player);
            case 112 -> miner.togglePreview(player);
            case 113 -> miner.toggleFilterMode(player);
            case 114 -> miner.toggleMiningHologram(player);
            case 115 -> miner.toggleAutoFlush(player);
            default -> false;
        };
    }

    /**
     * 可框选范围的半径（区块数）。直接读方块实体的常量 —— 范围一旦调大，网格边长、
     * 按钮 id 的进制、矩形反解都会跟着走，不会再出现「范围改了但界面还按 9×9 反解」的错位。
     */
    public static int maxRangeRadius() {
        return ChunkMinerBlockEntity.MAX_RANGE_RADIUS;
    }

    /** 一个方向上有几格（半径 ±4 → 9 格）。 */
    public static int rangeSpan() {
        return maxRangeRadius() * 2 + 1;
    }

    public int data(int index) {
        return data.get(index);
    }

    public BlockPos minerPos() {
        return miner.getBlockPos();
    }

    public ItemStack currentPreviewStack() {
        if (miner == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(miner.miningHologramState().getBlock().asItem());
        return stack.isEmpty() ? ItemStack.EMPTY : stack;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if (index < MACHINE_SLOT_COUNT) {
            if (!moveItemStackTo(source, PLAYER_START, slots.size(), true)) return ItemStack.EMPTY;
        } else if (miner.canInstallUpgrade(source)) {
            if (!moveItemStackTo(source, UPGRADE_START, MACHINE_SLOT_COUNT, false)) return ItemStack.EMPTY;
        } else if (index < PLAYER_START + 27) {
            if (!moveItemStackTo(source, PLAYER_START + 27, PLAYER_START + 36, false)) return ItemStack.EMPTY;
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
        return miner != null && !miner.isRemoved()
                && player.level().getBlockEntity(miner.getBlockPos()) == miner
                && player.distanceToSqr(
                        miner.getBlockPos().getX() + 0.5,
                        miner.getBlockPos().getY() + 0.5,
                        miner.getBlockPos().getZ() + 0.5) <= 64.0;
    }

    public static int packRange(int minX, int maxX, int minZ, int maxZ) {
        int span = rangeSpan();
        int bias = maxRangeRadius();
        int packed = minX + bias;
        packed = packed * span + maxX + bias;
        packed = packed * span + minZ + bias;
        packed = packed * span + maxZ + bias;
        return RANGE_BUTTON_BASE + packed;
    }
}
