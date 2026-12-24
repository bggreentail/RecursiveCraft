package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;

public final class AutoFarmMenu extends AbstractContainerMenu {
    public static final int NETWORK_ONLINE = 53;
    public static final int DATA_COUNT = 54;
    /**
     * 版式锚点 —— <b>屏幕与槽位的唯一真值</b>。
     *
     * <p>坐标都是相对面板左上角的：种源 16 格按 18px 紧挨排成 4×4（贴图自带的 1px 透明边
     * 合起来正好是视觉上的 2px 缝），基底 3 格横排，升级 2 格在面板右缘那根侧栏里竖排。
     * 以前这套坐标在 {@code AutoFarmScreen} 里再抄了一份，两边一改版式就错位；现在只留这里，
     * 屏幕画装饰、菜单放槽位都引这一份。
     */
    public static final int SEED_X = 15;
    public static final int SEED_Y = 56;
    public static final int CONDITION_X = 17;
    public static final int CONDITION_Y = 158;
    /**
     * 升级槽在面板右缘那根侧栏里竖排。
     *
     * <p>整块剪影（面板 + 左右两根凸出的侧栏）必须塞进 MC 的最小逻辑界面宽度，
     * 否则 GUI 缩放一旦取到让窗口逻辑宽度接近面板宽度的档位，侧栏就会整条被切到屏幕外
     * —— 槽位点不到。所以侧栏探出面板的部分很克制，坐标都是算过的，改版式要连着
     * {@code AutoFarmScreen} 的侧栏常量一起改。
     */
    public static final int UPGRADE_X = 361;
    public static final int UPGRADE_Y = 6;
    /** 槽位节距：就是贴图尺寸，槽面之间那 2px 缝由贴图自带的透明边撑开。 */
    public static final int SLOT_PITCH = 18;
    /**
     * 玩家背包锚点。
     *
     * <p>{@code INVENTORY_X = 101} 不是随手写的：9 格 ×18 的可见槽面是 101..260，
     * 中心正好落在面板（362 宽，中心 180.5）的正中；此前写 100 时整块背包相对面板
     * 偏左 1px，面板底部那条「物品栏」窄段跟着一起偏。
     */
    public static final int INVENTORY_X = 101;
    public static final int INVENTORY_Y = 254;
    public static final int HOTBAR_Y = 312;

    private static final int SEED_START = 0;
    private static final int CONDITION_START = SEED_START + AutoFarmBlockEntity.SEED_SLOTS;
    private static final int UPGRADE_START = CONDITION_START + AutoFarmBlockEntity.CONDITION_SLOTS;
    private static final int MACHINE_SLOTS = UPGRADE_START + AutoFarmBlockEntity.UPGRADE_SLOTS;
    private static final int PLAYER_START = MACHINE_SLOTS;
    private static final int OUTPUT_START=PLAYER_START+36;

    private final AutoFarmBlockEntity farm;
    private final ContainerData data;
    private final Container output;
    private final FarmOutputContainer outputWindow;
    public static final int SCROLL_TO = 300;
    private int outputScroll,outputCount;
    private boolean automaticExport = true;

    public AutoFarmMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, findFarm(inventory, buffer.readBlockPos()),
                new SimpleContainerData(DATA_COUNT));
    }

    public AutoFarmMenu(int containerId, Inventory inventory, AutoFarmBlockEntity farm) {
        this(containerId, inventory, farm, farm.menuData());
    }

    private AutoFarmMenu(
            int containerId, Inventory inventory, AutoFarmBlockEntity farm, ContainerData data) {
        super(ModContent.AUTO_FARM_MENU.get(), containerId);
        this.farm = farm;
        this.data = data;
        outputWindow=farm.getLevel()!=null&&!farm.getLevel().isClientSide?farm.outputWindow():null;
        output=outputWindow==null?new SimpleContainer(FarmOutputLayout.CELLS):outputWindow;
        checkContainerDataCount(data, DATA_COUNT);
        addDataSlots(data);
        addMachineSlots();
        addPlayerSlots(inventory);
        for(int cell=0;cell<FarmOutputLayout.CELLS;cell++){
            addSlot(new Slot(output,cell,FarmOutputLayout.slotX(cell),FarmOutputLayout.slotY(cell)){
                @Override public boolean mayPlace(ItemStack stack){return false;}
                @Override public boolean isActive(){return hasItem();}
            });
        }
        addDataSlots(new ContainerData(){
            @Override public int getCount(){return 3;}
            @Override public int get(int index){return index==0?outputScroll:index==1?outputCount:farm.automaticExport()?1:0;}
            @Override public void set(int index,int value){if(index==0)outputScroll=value;else if(index==1)outputCount=value;else automaticExport=value!=0;}
        });
        refreshOutput();
    }

    private void refreshOutput(){
        if(outputWindow!=null){outputWindow.refresh(outputScroll);outputScroll=outputWindow.scroll();outputCount=outputWindow.total();}
    }
    public int outputScroll(){return outputScroll;}
    public int outputCount(){return outputCount;}
    public boolean automaticExport(){return outputWindow==null?automaticExport:farm.automaticExport();}
    public ItemStack outputStack(int cell){return output.getItem(cell);}
    public boolean isOutputSlot(Slot slot){return slot.index>=OUTPUT_START&&slot.index<OUTPUT_START+FarmOutputLayout.CELLS;}
    @Override public void broadcastChanges(){refreshOutput();super.broadcastChanges();}
    @Override public void clicked(int slot,int button,ClickType type,Player player){refreshOutput();super.clicked(slot,button,type,player);}

    private static AutoFarmBlockEntity findFarm(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos) instanceof AutoFarmBlockEntity farm) return farm;
        throw new IllegalStateException("Auto farm menu opened without a farm at " + pos);
    }

    private void addMachineSlots() {
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                addSlot(new Slot(farm.seeds(), row * 4 + column,
                        SEED_X + column * SLOT_PITCH, SEED_Y + row * SLOT_PITCH) {
                    @Override public boolean mayPlace(ItemStack stack) { return farm.acceptsSeed(stack); }
                    @Override public int getMaxStackSize() { return 1; }
                });
            }
        }
        for (int slot = 0; slot < AutoFarmBlockEntity.CONDITION_SLOTS; slot++) {
            addSlot(new Slot(farm.conditions(), slot,
                    CONDITION_X + slot * SLOT_PITCH, CONDITION_Y) {
                @Override public boolean mayPlace(ItemStack stack) { return farm.acceptsCondition(stack); }
            });
        }
        for (int slot = 0; slot < AutoFarmBlockEntity.UPGRADE_SLOTS; slot++) {
            addSlot(new Slot(farm.upgrades(), slot,
                    UPGRADE_X, UPGRADE_Y + slot * SLOT_PITCH) {
                @Override public boolean mayPlace(ItemStack stack) { return farm.acceptsUpgrade(stack) && TieredUpgradeCards.canPlace(container,getContainerSlot(),stack); }
                @Override public int getMaxStackSize() { return AutoFarmBlockEntity.CARD_LIMIT; }
                @Override public int getMaxStackSize(ItemStack stack) { return TieredUpgradeCards.slotLimit(stack,AutoFarmBlockEntity.CARD_LIMIT); }
            });
        }
    }

    private void addPlayerSlots(Inventory inventory) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        INVENTORY_X + column * SLOT_PITCH, INVENTORY_Y + row * SLOT_PITCH));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column,
                    INVENTORY_X + column * SLOT_PITCH, HOTBAR_Y));
        }
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player)) return false;
        if (id >= SCROLL_TO && id <= SCROLL_TO + FarmOutputLayout.maxScroll(outputCount)) {
            outputScroll = id - SCROLL_TO;
            broadcastChanges();
            return true;
        }
        if(id==200||id==201){outputScroll=Math.clamp(outputScroll+(id==200?-1:1),0,FarmOutputLayout.maxScroll(outputCount));broadcastChanges();return true;}
        return switch (id) {
            case 100 -> farm.toggleRunning(player);
            case 101 -> farm.resetProgress(player);
            case 102 -> player instanceof net.minecraft.server.level.ServerPlayer serverPlayer && farm.openRetention(serverPlayer);
            case 103 -> farm.toggleAutomaticExport(player);
            default -> false;
        };
    }

    public int data(int index) { return data.get(index); }

    public Component conditionRequirement(int slot) {
        return farm.conditionRequirement(slot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        refreshOutput();
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if(index>=OUTPUT_START){
            // Full-stack quick move is atomic when inventory capacity is insufficient.
            int room=0;
            for(int i=PLAYER_START;i<OUTPUT_START;i++){
                var dest=slots.get(i);var present=dest.getItem();
                if(dest.mayPlace(source)&&(present.isEmpty()||ItemStack.isSameItemSameComponents(present,source)))
                    room+=Math.max(0,Math.min(dest.getMaxStackSize(source),source.getMaxStackSize())-present.getCount());
            }
            if(room<source.getCount()||!moveItemStackTo(source,PLAYER_START,OUTPUT_START,true))return ItemStack.EMPTY;
        } else if (index < MACHINE_SLOTS) {
            if (!moveItemStackTo(source, PLAYER_START, OUTPUT_START, true)) return ItemStack.EMPTY;
        } else if (farm.acceptsUpgrade(source)) {
            if (!moveItemStackTo(source, UPGRADE_START, MACHINE_SLOTS, false)) return ItemStack.EMPTY;
        } else if (farm.acceptsSeed(source)) {
            if (!moveItemStackTo(source, SEED_START, CONDITION_START, false)) return ItemStack.EMPTY;
        } else if (farm.acceptsCondition(source)) {
            if (!moveItemStackTo(source, CONDITION_START, UPGRADE_START, false)) return ItemStack.EMPTY;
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
        return !farm.isRemoved()
                && player.level().getBlockEntity(farm.getBlockPos()) == farm
                && player.distanceToSqr(
                        farm.getBlockPos().getX() + 0.5,
                        farm.getBlockPos().getY() + 0.5,
                        farm.getBlockPos().getZ() + 0.5) <= 64.0;
    }
}
