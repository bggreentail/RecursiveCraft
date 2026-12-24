package dev.recursivecraft.content;

import dev.recursivecraft.integration.spawner.MythicSpawnerCompat.StatKey;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class MythicSpawnerMenu extends AbstractContainerMenu {
    public static final int TOGGLE_RUNNING = 100;
    public static final int CONFIRM_DRAFT = 101;
    public static final int RESET_DRAFT = 102;
    public static final int PULL_SIMULATION_CARD = 103;
    public static final int STORE_SIMULATION_CARD = 104;
    public static final int FABRICATOR_TOGGLE = 105;
    public static final int FABRICATOR_REFILL = 106;
    public static final int FABRICATOR_STORE_OUTPUT = 107;
    public static final int RECOVER_LEGACY_EGGS = 108;
    public static final int CRAFT_MISSING_MATERIALS = 109;
    public static final int TOGGLE_AUTO_RETURN = 110;
    public static final int DECREASE_BASE = 200;
    public static final int INCREASE_BASE = 220;
    public static final int TOGGLE_BASE = 240;
    /** 蛋槽数来自配置，只能在实例上取（菜单每次打开都会新建）。 */
    private final int CARD_SLOT = MythicSpawnerBlockEntity.eggSlots();
    private final int PREVIEW_START = CARD_SLOT + SpawnerCardPolicy.Kind.values().length;
    private final int PLAYER_START = PREVIEW_START + MythicSpawnerBlockEntity.MATERIAL_PREVIEW_SLOTS;
    private final int FABRICATOR_EGG_SLOT_INDEX = PLAYER_START + 36;
    private final int FABRICATOR_OUTPUT_SLOT_START = FABRICATOR_EGG_SLOT_INDEX + 1;
    private final int DROP_OUTPUT_START = FABRICATOR_OUTPUT_SLOT_START + MythicSpawnerBlockEntity.FABRICATOR_OUTPUT_SLOTS;

    private final MythicSpawnerBlockEntity spawner;
    private final ContainerData data;

    public MythicSpawnerMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, buffer.readBlockPos());
    }

    private MythicSpawnerMenu(int containerId, Inventory inventory, BlockPos position) {
        this(containerId, inventory, findSpawner(inventory, position),
                new SimpleContainerData(MythicSpawnerBlockEntity.DATA_COUNT),
                new SimpleContainer(MythicSpawnerBlockEntity.MATERIAL_PREVIEW_SLOTS));
    }

    public MythicSpawnerMenu(int containerId, Inventory inventory, MythicSpawnerBlockEntity spawner) {
        this(containerId, inventory, spawner, spawner.menuData(), spawner.materialPreview());
    }

    private MythicSpawnerMenu(
            int containerId, Inventory inventory,
            MythicSpawnerBlockEntity spawner, ContainerData data, Container materialPreview) {
        super(MythicSpawnerContent.ME_SPAWNER_MENU.get(), containerId);
        this.spawner = spawner;
        this.data = data;
        checkContainerDataCount(data, MythicSpawnerBlockEntity.DATA_COUNT);
        addDataSlots(data);
        addEggSlots();
        addUpgradeSlots(inventory.player);
        addPreviewSlots(materialPreview);
        addPlayerSlots(inventory);
        addFabricatorSlots();
        for(int index=0;index<SpawnerDropInventory.CAPACITY;index++)addSlot(new UiSlot(spawner.dropOutput(),index,-1000,-1000) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
            @Override public boolean mayPickup(Player player) { return player.level().isClientSide || spawner.canConfigure(player); }
        });
        if(inventory.player instanceof ServerPlayer serverPlayer && spawner.canConfigure(inventory.player)) {
            recoverLegacyEggs();
            spawner.refreshDraftMaterials(serverPlayer);
        }
    }

    private static MythicSpawnerBlockEntity findSpawner(Inventory inventory, BlockPos position) {
        if (inventory.player.level().getBlockEntity(position) instanceof MythicSpawnerBlockEntity spawner) {
            return spawner;
        }
        throw new IllegalStateException("ME mythic spawner menu opened without a block entity at " + position);
    }

    private void addEggSlots() {
        for (int index = 0; index < CARD_SLOT; index++) {
                addSlot(new UiSlot(spawner.eggs(), index,
                        -1000, -1000) {
                    @Override public boolean mayPlace(ItemStack stack) { return false; }
                    @Override public boolean mayPickup(Player player) { return false; }
                    @Override public boolean isActive() { return false; }
                    @Override public int getMaxStackSize() { return 1; }
                });
        }
    }

    private void addFabricatorSlots() {
        addSlot(new UiSlot(spawner.fabricatorEggs(), 0,
                -1000, -1000) {
            @Override public boolean mayPlace(ItemStack stack) {
                return spawner.fabricationUnlocked() && spawner.acceptsFabricatorEgg(stack);
            }
            @Override public boolean mayPickup(Player player) { return spawner.fabricationUnlocked() && spawner.canConfigure(player); }
        });
        for (int index = 0; index < MythicSpawnerBlockEntity.FABRICATOR_OUTPUT_SLOTS; index++) {
            addSlot(new UiSlot(spawner.fabricatorOutput(), index,
                    -1000, -1000) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return spawner.fabricationUnlocked() && spawner.canConfigure(player); }
            });
        }
    }

    private void addPlayerSlots(Inventory inventory) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new UiSlot(inventory, column + row * 9 + 9,
                        -1000, -1000));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new UiSlot(inventory, column, -1000, -1000));
        }
    }

    private void addUpgradeSlots(Player owner) {
        for (var kind : SpawnerCardPolicy.Kind.values()) {
        addSlot(new UiSlot(kind.ordinal()==0 ? spawner.simulationCard() : spawner.upgradeCards(),
                Math.max(0,kind.ordinal()-1), 6,8+kind.ordinal()*18) {
            @Override public boolean mayPlace(ItemStack stack) {
                return (owner.level().isClientSide || spawner.canConfigure(owner)) && spawner.acceptsUpgrade(kind.ordinal(),stack);
            }
            @Override public boolean mayPickup(Player player) { return player.level().isClientSide || spawner.canConfigure(player); }
            @Override public int getMaxStackSize() { return kind.limit; }
            @Override public int getMaxStackSize(ItemStack stack) { return Math.min(kind.limit,stack.getMaxStackSize()); }
        });
        }
    }

    private void addPreviewSlots(Container materialPreview) {
        for (int slot = 0; slot < MythicSpawnerBlockEntity.MATERIAL_PREVIEW_SLOTS; slot++) {
            int row = slot / 6;
            int column = slot % 6;
            addSlot(new UiSlot(materialPreview, slot,
                    443 + column * 22, 276 + row * 23) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
            });
        }
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player)) return false;
        if (id == TOGGLE_RUNNING) return spawner.toggleRunning(player);
        if (id == RESET_DRAFT) return spawner.resetDraft(player);
        if (!(player instanceof ServerPlayer serverPlayer)) return false;
        if (id == RECOVER_LEGACY_EGGS) return spawner.canConfigure(player) && recoverLegacyEggs();
        if (id == CONFIRM_DRAFT) return spawner.confirmDraft(serverPlayer);
        if (id == CRAFT_MISSING_MATERIALS) return spawner.craftMissingMaterials(serverPlayer);
        if (id == TOGGLE_AUTO_RETURN) return spawner.toggleAutoReturn(serverPlayer);
        if (id == PULL_SIMULATION_CARD) return spawner.pullSimulationCardFromAe(serverPlayer);
        if (id == STORE_SIMULATION_CARD) return spawner.storeSimulationCardInAe(serverPlayer);
        if (id == FABRICATOR_TOGGLE) return spawner.toggleFabricator(serverPlayer);
        if (id == FABRICATOR_REFILL) return spawner.toggleFabricatorRefill(serverPlayer);
        if (id == FABRICATOR_STORE_OUTPUT) return spawner.storeFabricatorOutputInAe(serverPlayer);
        StatKey[] keys = StatKey.values();
        if (id >= DECREASE_BASE && id < DECREASE_BASE + keys.length) {
            return spawner.planAdjust(serverPlayer, keys[id - DECREASE_BASE], -1);
        }
        if (id >= INCREASE_BASE && id < INCREASE_BASE + keys.length) {
            return spawner.planAdjust(serverPlayer, keys[id - INCREASE_BASE], 1);
        }
        if (id >= TOGGLE_BASE && id < TOGGLE_BASE + keys.length) {
            return spawner.planToggle(serverPlayer, keys[id - TOGGLE_BASE]);
        }
        return false;
    }

    public int data(int index) { return data.get(index); }
    public BlockPos blockPosition() { return spawner.getBlockPos(); }

    public int stat(StatKey key) {
        return data(MythicSpawnerBlockEntity.DRAFT_DATA_START + key.ordinal());
    }

    public int actualStat(StatKey key) {
        return switch (key) {
            case MIN_DELAY -> data(3);
            case MAX_DELAY -> data(4);
            case SPAWN_COUNT -> data(5);
            case MAX_NEARBY -> data(6);
            case PLAYER_RANGE -> data(7);
            case SPAWN_RANGE -> data(8);
            case INITIAL_HEALTH -> data(12);
            case ECHOING -> data(14);
            case IGNORE_PLAYERS, IGNORE_CONDITIONS, REDSTONE_CONTROL, IGNORE_LIGHT,
                    NO_AI, SILENT, YOUTHFUL, BURNING -> (data(13) >>> (key.ordinal()-StatKey.IGNORE_PLAYERS.ordinal())) & 1;
        };
    }

    public int sliderMinimum(StatKey key) {
        return data(MythicSpawnerBlockEntity.SLIDER_MIN_DATA_START + key.ordinal());
    }

    public int sliderMaximum(StatKey key) {
        return data(MythicSpawnerBlockEntity.SLIDER_MAX_DATA_START + key.ordinal());
    }

    public ItemStack eggStack(int slot) {
        if (slot < 0 || slot >= MythicSpawnerBlockEntity.eggSlots()) return ItemStack.EMPTY;
        return slots.get(slot).getItem();
    }

    /** Positive values are successful slot indexes + 1; negative values are failures. */
    public int recentSpawnEvent(int index) {
        return index < 0 || index >= 4 ? 0
                : data(MythicSpawnerBlockEntity.RECENT_DATA_START + index);
    }

    public boolean simulationMode() {
        return data(MythicSpawnerBlockEntity.SIMULATION_DATA_INDEX) != 0;
    }

    public boolean fabricationUnlocked() { return data(MythicSpawnerBlockEntity.UPGRADE_DATA_START+3)>0; }
    public int installedCards(SpawnerCardPolicy.Kind kind) {
        return kind.ordinal()==0 ? (simulationMode()?1:0)
                : data(MythicSpawnerBlockEntity.UPGRADE_DATA_START+kind.ordinal()-1);
    }
    public int cardStart() { return CARD_SLOT; }
    public int playerStart() { return PLAYER_START; }
    public int previewStart() { return PREVIEW_START; }
    public int factoryEggSlot() { return FABRICATOR_EGG_SLOT_INDEX; }
    public int factoryOutputStart() { return FABRICATOR_OUTPUT_SLOT_START; }
    public int dropOutputStart() { return DROP_OUTPUT_START; }
    public int dropOutputStacks() { int count=0;for(int i=DROP_OUTPUT_START;i<slots.size();i++)if(slots.get(i).hasItem())count++;return count; }
    public int legacyEggCount() {
        int count=0;for(int i=0;i<CARD_SLOT;i++)if(slots.get(i).hasItem())count+=slots.get(i).getItem().getCount();return count;
    }
    private boolean recoverLegacyEggs() {
        return LegacySpawnerEggRecovery.recover(spawner.eggs(),stack->moveItemStackTo(stack,PLAYER_START,PLAYER_START+36,true));
    }
    public void layoutSlots(SpawnerLayout layout,boolean dirty,int leftScroll,int rightScroll) {
        layoutSlots(layout,dirty,leftScroll,rightScroll,0);
    }
    public void layoutSlots(SpawnerLayout layout,boolean dirty,int leftScroll,int rightScroll,int outputScroll) {
        int outputOrdinal=0;
        for (int i=0;i<slots.size();i++) {
            UiSlot slot=(UiSlot)slots.get(i);SpawnerLayout.Rect rect=null;
            if(i<CARD_SLOT) rect=null;
            else if(i>=CARD_SLOT && i<PREVIEW_START) rect=layout.card(i-CARD_SLOT);
            else if(i>=PREVIEW_START && i<PLAYER_START && dirty && slot.hasItem() && (i-PREVIEW_START)%6<layout.materialVisibleSlots()) rect=layout.material(i-PREVIEW_START);
            else if(i>=PLAYER_START && i<PLAYER_START+36) rect=layout.player(i-PLAYER_START);
            else if(fabricationUnlocked() && i==FABRICATOR_EGG_SLOT_INDEX) rect=layout.factoryEgg(CARD_SLOT);
            else if(i>=DROP_OUTPUT_START && slot.hasItem()) {
                int cell=outputOrdinal++-outputScroll*layout.outputPageSize();
                if(cell>=0 && cell<layout.outputColumns()*layout.outputRows())rect=SpawnerLayout.shift(layout.outputCell(cell),-rightScroll);
            }
            else if(fabricationUnlocked() && i>=FABRICATOR_OUTPUT_SLOT_START && i<DROP_OUTPUT_START) rect=layout.factoryOutput(CARD_SLOT,i-FABRICATOR_OUTPUT_SLOT_START);
            if(rect!=null && (i<CARD_SLOT || i>=FABRICATOR_EGG_SLOT_INDEX && i<DROP_OUTPUT_START) && !SpawnerLayout.contains(layout.leftPanel(),rect))rect=null;
            if(rect!=null && i>=PREVIEW_START && i<PLAYER_START && !SpawnerLayout.contains(layout.rightBody(dirty),rect))rect=null;
            if(rect!=null && i>=DROP_OUTPUT_START && !SpawnerLayout.contains(layout.rightBody(dirty),rect))rect=null;
            slot.shown=rect!=null;int x=rect==null?-1000:rect.x(),y=rect==null?-1000:rect.y();
            // Vanilla coordinates are final. Keep the same container/index and policies;
            // replace only on layout changes, so normal drag/quick-craft identities stay stable.
            if(slot.x!=x || slot.y!=y)slots.set(i,new UiSlot(slot,x,y));
        }
    }
    static class UiSlot extends Slot {
        boolean shown=true;
        private final UiSlot policy;
        UiSlot(Container container,int slot,int x,int y) { super(container,slot,x,y);policy=null; }
        UiSlot(UiSlot source,int x,int y) {
            super(source.container,source.getContainerSlot(),x,y);
            policy=source.policy==null?source:source.policy;shown=source.shown;index=source.index;
        }
        @Override public boolean isActive() { return shown; }
        @Override public boolean mayPlace(ItemStack stack) { return policy==null?super.mayPlace(stack):policy.mayPlace(stack); }
        @Override public boolean mayPickup(Player player) { return policy==null?super.mayPickup(player):policy.mayPickup(player); }
        @Override public int getMaxStackSize() { return policy==null?super.getMaxStackSize():policy.getMaxStackSize(); }
        @Override public int getMaxStackSize(ItemStack stack) { return policy==null?super.getMaxStackSize(stack):policy.getMaxStackSize(stack); }
    }

    public int materialAmount(int slot) {
        return slot < 0 || slot >= MythicSpawnerBlockEntity.MATERIAL_PREVIEW_SLOTS ? 0
                : data(MythicSpawnerBlockEntity.MATERIAL_DATA_START + slot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();
        if (index < CARD_SLOT) {
            if (!moveItemStackTo(source, PLAYER_START, PLAYER_START+36, true)) return ItemStack.EMPTY;
        } else if (index < PREVIEW_START) {
            if (!moveItemStackTo(source, PLAYER_START, PLAYER_START+36, true)) return ItemStack.EMPTY;
        } else if (index < PLAYER_START) {
            return ItemStack.EMPTY;
        } else if (index >= FABRICATOR_EGG_SLOT_INDEX) {
            // 制造板块的鸡蛋缓存与产物缓冲：Shift 点击取回背包
            if (!moveItemStackTo(source, PLAYER_START, PLAYER_START + 36, true)) return ItemStack.EMPTY;
        } else if (cardKind(source)!=null) {
            int target=CARD_SLOT+cardKind(source).ordinal();
            if (!moveItemStackTo(source, target, target+1, false)) return ItemStack.EMPTY;
        } else if (spawner.fabricationUnlocked() && source.is(Items.EGG) && moveItemStackTo(source,
                FABRICATOR_EGG_SLOT_INDEX, FABRICATOR_EGG_SLOT_INDEX + 1, false)) {
            // 鸡蛋优先补进制造缓存；补不进去时继续走常规背包交换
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
        return (player.level().isClientSide || spawner.canConfigure(player)) && !spawner.isRemoved()
                && player.level().getBlockEntity(spawner.getBlockPos()) == spawner
                && player.distanceToSqr(
                        spawner.getBlockPos().getX() + 0.5,
                        spawner.getBlockPos().getY() + 0.5,
                        spawner.getBlockPos().getZ() + 0.5) <= 64.0;
    }
    private SpawnerCardPolicy.Kind cardKind(ItemStack stack) {
        for(var kind:SpawnerCardPolicy.Kind.values()) if(spawner.acceptsUpgrade(kind.ordinal(),stack))return kind;
        return null;
    }
}
