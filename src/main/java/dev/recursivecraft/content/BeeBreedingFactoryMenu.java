package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public final class BeeBreedingFactoryMenu extends AbstractContainerMenu {
    // ---- 版式真值（设计稿坐标）------------------------------------------------
    public static final int PANEL_WIDTH = 752;

    public static final int PANEL_HEIGHT = 344;

    public static final int COLUMN_WELL_COLS = 13;
    /** 自适应槽：11 列 × 3 行，节距 18，框尺寸 = 列×18+2。 */
    public static final int WELL_COLS = COLUMN_WELL_COLS;
    public static final int WELL_ROWS = 3;
    public static final int SLOT_PITCH = 18;
    public static final int WELL_WIDTH = WELL_COLS * SLOT_PITCH + 2;
    public static final int WELL_HEIGHT = WELL_ROWS * SLOT_PITCH + 2;

    public static final int BEE_INPUT_ROWS =
            BeeBreedingFactoryBlockEntity.BEE_SLOTS / COLUMN_WELL_COLS;
    public static final int FOOD_INPUT_ROWS =
            BeeBreedingFactoryBlockEntity.FOOD_SLOTS / COLUMN_WELL_COLS;
    public static final int CENT_INPUT_ROWS =
            BeeBreedingFactoryBlockEntity.CENTRIFUGE_SLOTS / COLUMN_WELL_COLS;

    public static final int OUTPUT_COLS = BeeBreedingFactoryBlockEntity.OUTPUT_COLS;
    public static final int OUTPUT_ROWS = BeeBreedingFactoryBlockEntity.OUTPUT_VISIBLE_ROWS;
    /** 画面上一屏几格（菜单里真挂的 Slot 数）。 */
    public static final int OUTPUT_SLOTS = BeeBreedingFactoryBlockEntity.OUTPUT_VISIBLE_SLOTS;
    /** 底层实际几格、几行（滚动条按它算）。 */
    public static final int OUTPUT_TOTAL_SLOTS = BeeBreedingFactoryBlockEntity.OUTPUT_SLOTS;
    public static final int OUTPUT_TOTAL_ROWS = BeeBreedingFactoryBlockEntity.OUTPUT_ROWS_TOTAL;
    public static final int OUTPUT_WELL_WIDTH = OUTPUT_COLS * SLOT_PITCH + 2;
    public static final int OUTPUT_WELL_HEIGHT = OUTPUT_ROWS * SLOT_PITCH + 2;
    /** 一口槽的编号（绘制、命中、夹具都用这一份）。 */
    public static final int BLOCK_BEE_IN = 0;
    public static final int BLOCK_FOOD = 1;
    public static final int BLOCK_BEE_OUT = 2;
    public static final int BLOCK_CENT_IN = 3;
    public static final int BLOCK_CENT_OUT = 4;
    public static final int WELL_BLOCKS = 5;

    /** 左列起点（蜜蜂 / 饲料 / 蜜蜂产出）。 */
    public static final int COL_A = 14;
    /** 中列起点（蜜脾输入 / 输出 + 底部升级区）。 */
    public static final int COLUMN_GAP = 8;
    public static final int COL_MID = COL_A + WELL_WIDTH + COLUMN_GAP;
    /** 左列放几口槽（其余归中列）。 */
    public static final int BLOCKS_LEFT = 3;
    /** 槽块纵向节奏（标题 10 + 槽 56 + 间隙）。 */
    public static final int BLOCK_Y = 30;
    public static final int TITLE_HEIGHT = 10;
    /** 同列相邻两块之间的间隙：12 给槽留气，箭头（16 高）另加在需要流向的两处。 */
    public static final int BLOCK_GAP = 20;
    /** 兼容旧引用：同列统一间隙。 */
    public static final int[] BLOCK_GAPS = {BLOCK_GAP, BLOCK_GAP, BLOCK_GAP, BLOCK_GAP};

    public static final int UPGRADE_X = COL_A;
    public static final int UPGRADE_Y =
            BLOCK_Y + 3 * (TITLE_HEIGHT + WELL_HEIGHT + BLOCK_GAP) - BLOCK_GAP + 4;
    public static final int CENT_UPGRADE_X = COL_MID;

    public static final int CENT_UPGRADE_Y = UPGRADE_Y;
    public static final int UPGRADE_WIDTH = 68;
    /** 每组里 AE 那两格相对蜜蜂两格的横向偏移。 */
    public static final int UPGRADE_AE_DX = 46;
    /** 基因卡。 */
    public static final int CARD_X = COL_MID + WELL_WIDTH + COLUMN_GAP;
    public static final int CARD_Y = 30;
    public static final int CARD_WIDTH = PANEL_WIDTH - 14 - CARD_X;
    public static final int CARD_HEIGHT = 298;
    /** 槽内格子的锚点偏移：外框 1px + 白框 1px。 */
    private static final int CELL_INSET = 2;
    /** 玩家背包：面板下方（面板底 462）。 */
    public static final int INVENTORY_X = 296;
    public static final int INVENTORY_Y = 348;
    public static final int HOTBAR_Y = 402;
    /** 开机时需要把整块（面板 + 背包）居中，所以 imageHeight 到热键栏下沿。 */
    public static final int IMAGE_HEIGHT = 424;

    private final BeeBreedingFactoryBlockEntity machine;
    /** 两口产出的滑动窗口（画面一屏 S 行，底层 13 × 200 格）。 */
    private final Container beeOutputWindow;
    private final Container centrifugeOutputWindow;

    public BeeBreedingFactoryMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, find(inventory, buffer.readBlockPos()));
    }

    public BeeBreedingFactoryMenu(int containerId, Inventory inventory,
                                  BeeBreedingFactoryBlockEntity machine) {
        super(BeeFactoryContent.BEE_BREEDING_FACTORY_MENU.get(), containerId);
        this.machine = machine;
        this.beeOutputWindow = new OutputWindow(machine.beeOutput(), 0);
        this.centrifugeOutputWindow = new OutputWindow(machine.centrifugeOutput(), 1);
        addMachineSlots();
        addDataSlots(new ContainerData() {
            @Override public int get(int index) { return machine.outputScrollRow(index); }

            @Override public void set(int index, int value) { machine.setOutputScroll(index, value); }

            @Override public int getCount() { return 2; }
        });
        addPlayerSlots(inventory);
    }

    /** 第 window 口产出（0 = 蜜蜂 / 1 = 离心）当前滚到第几行。 */
    public int scrollRow(int window) {
        return machine.outputScrollRow(window);
    }

    /**
     * 把某口产出的窗口**按 delta 行**滚动（正 = 往后翻）。
     *
     * <p>★ 这里收的是**增量**不是绝对值：客户端每帧只知道自己"上次看到"的行号，
     * 连续快滚时如果发绝对值，同一 tick 内的几下都会算成同一个目标 → 被吞掉，
     * 表现就是「要滚好几次才动一下」。发增量后每一格滚轮都算数。
     */
    public void scrollOutput(int window, int delta) {
        int before = machine.outputScrollRow(window);
        machine.setOutputScroll(window, before + delta);
        if (machine.outputScrollRow(window) == before) return;
        broadcastChanges();
    }

    private final class OutputWindow implements Container {
        private final SimpleContainer backing;
        private final int window;

        private OutputWindow(SimpleContainer backing, int window) {
            this.backing = backing;
            this.window = window;
        }

        private int backingIndex(int slot) {
            return machine.outputScrollRow(window) * OUTPUT_COLS + slot;
        }

        @Override public int getContainerSize() { return OUTPUT_SLOTS; }

        @Override public boolean isEmpty() {
            for (int slot = 0; slot < OUTPUT_SLOTS; slot++) {
                if (!getItem(slot).isEmpty()) return false;
            }
            return true;
        }

        @Override public ItemStack getItem(int slot) {
            int index = backingIndex(slot);
            if (slot < 0 || slot >= OUTPUT_SLOTS
                    || index < 0 || index >= backing.getContainerSize()) {
                return ItemStack.EMPTY;
            }
            return backing.getItem(index);
        }

        @Override public ItemStack removeItem(int slot, int amount) {
            int index = backingIndex(slot);
            if (index < 0 || index >= backing.getContainerSize()) return ItemStack.EMPTY;
            return backing.removeItem(index, amount);
        }

        @Override public ItemStack removeItemNoUpdate(int slot) {
            int index = backingIndex(slot);
            if (index < 0 || index >= backing.getContainerSize()) return ItemStack.EMPTY;
            return backing.removeItemNoUpdate(index);
        }

        @Override public void setItem(int slot, ItemStack stack) {
            int index = backingIndex(slot);
            if (index < 0 || index >= backing.getContainerSize()) return;
            backing.setItem(index, stack);
        }

        @Override public void setChanged() { backing.setChanged(); }

        @Override public boolean stillValid(Player player) { return true; }

        @Override public void clearContent() { backing.clearContent(); }
    }

    private static BeeBreedingFactoryBlockEntity find(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos)
                instanceof BeeBreedingFactoryBlockEntity machine) {
            return machine;
        }
        throw new IllegalStateException("Bee breeding factory menu opened without a machine at " + pos);
    }

    public BeeBreedingFactoryBlockEntity machine() {
        return machine;
    }

    /** 第 index 口槽在哪一列（0 = 左列，1 = 中列）。 */
    public static int columnOf(int index) {
        return index < BLOCKS_LEFT ? 0 : 1;
    }

    /** 第 index 口槽的框左沿。 */
    public static int blockX(int index) {
        return columnOf(index) == 0 ? COL_A : COL_MID;
    }

    public static int blockY(int index) {
        return BLOCK_Y + blockRow(index) * (TITLE_HEIGHT + WELL_HEIGHT + BLOCK_GAP);
    }

    /** 第 index 口槽的行号（两列同一套：输入 / 次输入 / 产出）。 */
    public static int blockRow(int index) {
        return switch (index) {
            case BLOCK_BEE_IN, BLOCK_CENT_IN -> 0;
            case BLOCK_FOOD -> 1;
            case BLOCK_BEE_OUT, BLOCK_CENT_OUT -> 2;
            default -> 0;
        };
    }

    /** 第 index 口槽是输入口（能放东西）还是产出（只出不进）。 */
    public static boolean isInputBlock(int index) {
        return index == BLOCK_BEE_IN || index == BLOCK_FOOD || index == BLOCK_CENT_IN;
    }

    /** 第 index 口槽的行数（离心机输入是 6 行，其余都是 3 行）。 */
    public static int blockRows(int index) {
        return switch (index) {
            case BLOCK_BEE_IN -> BEE_INPUT_ROWS;
            case BLOCK_FOOD -> FOOD_INPUT_ROWS;
            case BLOCK_CENT_IN -> CENT_INPUT_ROWS;
            default -> OUTPUT_ROWS;
        };
    }

    /** 第 index 口槽的槽位数（13 列 × 行数）。 */
    public static int blockSlots(int index) {
        return blockRows(index) * OUTPUT_COLS;
    }

    /** 第 index 口槽画出来的框宽（所有口都是 13 列 → 236）。 */
    public static int blockFrameWidth(int index) {
        return WELL_WIDTH;
    }

    /** 第 index 口槽画出来的框高（行数 × 18 + 2）。 */
    public static int blockFrameHeight(int index) {
        return blockRows(index) * SLOT_PITCH + 2;
    }

    /** 第 index 口槽的框矩形（绘制、命中测试、夹具共用这一份几何）。 */
    public static int[] blockFrame(int index) {
        return new int[]{blockX(index), blockY(index) + TITLE_HEIGHT,
                blockFrameWidth(index), blockFrameHeight(index)};
    }

    /** 第 index 口槽第 cell 格（0 起，从左到右、排满换行）的槽位锚点 x。 */
    public static int cellX(int index, int cell) {
        return blockX(index) + CELL_INSET + (cell % OUTPUT_COLS) * SLOT_PITCH;
    }

    /** 第 index 口槽第 cell 格的槽位锚点 y。 */
    public static int cellY(int index, int cell) {
        return blockY(index) + TITLE_HEIGHT + CELL_INSET + (cell / OUTPUT_COLS) * SLOT_PITCH;
    }

    private void addMachineSlots() {
        for (int column = 0; column < BeeBreedingFactoryBlockEntity.BEE_SLOTS; column++) {
            addSlot(new Slot(machine.bees(), column,
                    cellX(BLOCK_BEE_IN, column), cellY(BLOCK_BEE_IN, column)) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return machine.acceptsBee(stack);
                }
            });
        }
        for (int column = 0; column < BeeBreedingFactoryBlockEntity.FOOD_SLOTS; column++) {
            addSlot(new Slot(machine.food(), column,
                    cellX(BLOCK_FOOD, column), cellY(BLOCK_FOOD, column)) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return machine.acceptsFood(stack);
                }
            });
        }
        for (int column = 0; column < BeeBreedingFactoryBlockEntity.CENTRIFUGE_SLOTS; column++) {
            addSlot(new Slot(machine.centrifugeIn(), column,
                    cellX(BLOCK_CENT_IN, column), cellY(BLOCK_CENT_IN, column)) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return machine.acceptsCentrifugeInput(stack);
                }
            });
        }
        // 两口产出：13 × 3 = 39 个**真槽位**，只出不进（mayPlace=false）。
        // 物品图标、悬停高亮、左键/右键/Shift 三种取物手势全部交回原版槽位层（规范 06）。
        for (int cell = 0; cell < OUTPUT_SLOTS; cell++) {
            addSlot(new Slot(beeOutputWindow, cell,
                    cellX(BLOCK_BEE_OUT, cell), cellY(BLOCK_BEE_OUT, cell)) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return false;
                }
            });
        }
        for (int cell = 0; cell < OUTPUT_SLOTS; cell++) {
            addSlot(new Slot(centrifugeOutputWindow, cell,
                    cellX(BLOCK_CENT_OUT, cell), cellY(BLOCK_CENT_OUT, cell)) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return false;
                }
            });
        }
        addUpgradeZone(UPGRADE_X, UPGRADE_Y, machine.beeUpgrades(), machine.beeAeUpgrades());
        addUpgradeZone(CENT_UPGRADE_X, CENT_UPGRADE_Y,
                machine.centrifugeUpgrades(), machine.centrifugeAeUpgrades());
        addSlot(new Slot(machine.geneTarget(), 0, geneTargetX(), geneTargetY()) {
            @Override public boolean mayPlace(ItemStack stack) {
                return machine.acceptsGeneTarget(stack);
            }
            @Override public int getMaxStackSize() { return 1; }
        });
    }

    private void addUpgradeZone(int zoneX, int zoneY, SimpleContainer beeCards,
                                SimpleContainer aeCards) {
        int y = zoneY + 12 + 3;
        for (int index = 0; index < BeeBreedingFactoryBlockEntity.BEE_UPGRADE_SLOTS; index++) {
            addSlot(new Slot(beeCards, index, zoneX + 3, y + index * SLOT_PITCH) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return machine.acceptsBeeUpgrade(stack);
                }
                @Override public int getMaxStackSize() {
                    return BeeBreedingFactoryBlockEntity.UPGRADE_STACK_LIMIT;
                }
            });
        }
        for (int index = 0; index < BeeBreedingFactoryBlockEntity.AE_UPGRADE_SLOTS; index++) {
            addSlot(new Slot(aeCards, index, zoneX + UPGRADE_AE_DX + 3,
                    y + index * SLOT_PITCH) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return machine.acceptsAeUpgrade(stack)&&TieredUpgradeCards.canPlace(container,getContainerSlot(),stack);
                }
                @Override public int getMaxStackSize() {
                    return BeeBreedingFactoryBlockEntity.AE_UPGRADE_STACK_LIMIT;
                }
            });
        }
    }

    /** 基因卡里那颗「注入目标」槽：设计稿画的是 22×22 的框 + 16×16 槽面。 */
    public static int geneTargetX() {
        return CARD_X + 73;
    }

    public static int geneTargetY() {
        return geneListBottom() + 46;
    }

    /** 基因列表下沿（设计稿的 bottom = list_y + 行数×行高）。 */
    public static int geneListBottom() {
        return CARD_Y + 70 + 6 * 22;
    }

    private void addPlayerSlots(Inventory inventory) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        INVENTORY_X + column * SLOT_PITCH, INVENTORY_Y + row * SLOT_PITCH));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, INVENTORY_X + column * SLOT_PITCH, HOTBAR_Y));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if (index < BeeBreedingFactoryBlockEntity.MACHINE_SLOTS) {
            // 机器里拿出来的（含 39 格产出里的每一格）→ 玩家背包
            if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.PLAYER_START,
                    slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (machine.acceptsBee(source)) {
            if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.BEE_START,
                    BeeBreedingFactoryBlockEntity.FOOD_START, false)) {
                return ItemStack.EMPTY;
            }
        } else if (machine.acceptsUpgrade(source)) {
            // 升级卡先于「食物」判：食物槽是「只挡蜂笼、别的都收」的宽口径，

            if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.UPGRADE_START,
                    BeeBreedingFactoryBlockEntity.GENE_TARGET_START, false)) {
                return ItemStack.EMPTY;
            }
        } else if (machine.acceptsCentrifugeInput(source)) {
            if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.CENTRIFUGE_START,
                    BeeBreedingFactoryBlockEntity.BEE_OUTPUT_START, false)) {
                return ItemStack.EMPTY;
            }
        } else if (machine.acceptsFood(source)) {
            if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.FOOD_START,
                    BeeBreedingFactoryBlockEntity.CENTRIFUGE_START, false)) {
                return ItemStack.EMPTY;
            }
        } else if (index < BeeBreedingFactoryBlockEntity.PLAYER_START + 27) {
            if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.PLAYER_START + 27,
                    BeeBreedingFactoryBlockEntity.PLAYER_START + 36, false)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(source, BeeBreedingFactoryBlockEntity.PLAYER_START,
                BeeBreedingFactoryBlockEntity.PLAYER_START + 27, false)) {
            return ItemStack.EMPTY;
        }
        if (source.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, source);
        return copy;
    }

    /** 夹具用：机器自带的空容器检查（避免在夹具里另抄一份坐标）。 */
    public static SimpleContainer emptyContainer(int size) {
        return new SimpleContainer(size);
    }

    @Override
    public boolean stillValid(Player player) {
        return !machine.isRemoved()
                && player.level().getBlockEntity(machine.getBlockPos()) == machine
                && player.distanceToSqr(
                        machine.getBlockPos().getX() + 0.5,
                        machine.getBlockPos().getY() + 0.5,
                        machine.getBlockPos().getZ() + 0.5) <= 64.0;
    }
}
