package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import com.mojang.authlib.GameProfile;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Virtual 4x4 farm. Seed slots are reusable planting sources. All supported
 * slots share one cycle and settle together using authoritative loot tables.
 */
public final class AutoFarmBlockEntity extends BlockEntity implements MenuProvider {
    public static final int SEED_SLOTS = 16;
    public static final int CONDITION_SLOTS = 3;
    /** 升级槽只有 2 格，加速/增收按卡片等级生效，其他卡保留原堆叠（见 {@link #CARD_LIMIT}）。 */
    public static final int UPGRADE_SLOTS = 2;

    /** 同一种卡最多生效 / 堆叠的数量。 */
    public static final int CARD_LIMIT = ModContent.UPGRADE_CARD_LIMIT;
    /** 内部水槽容量（mB）。原值 64000，配置默认 128000（2 倍）。 */
    public static int waterCapacity() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineFarmWaterCapacity();
    }
    /** 每轮收获的耗水量（mB）。成本类数值，默认维持原值 800。 */
    public static int waterPerHarvest() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineFarmWaterPerHarvest();
    }
    /** FE 缓存容量。原值 2000000，配置默认 4000000（2 倍）。 */
    public static int energyCapacity() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineFarmEnergyCapacity();
    }
    /** 每轮收获的耗电量（FE）。成本类数值，默认维持原值 500。 */
    public static int energyPerHarvest() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineFarmEnergyPerHarvest();
    }
    /** 一轮生长的基础刻数。原值 400，配置默认 200（生长速度 2 倍）。 */
    public static int growthTicks() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineFarmGrowthTicks();
    }
    /** 机内产出缓存的容量（组）；界面上的缓存条按它换算占比。 */
    public static final int MAX_BUFFER_STACKS = 2_048;
    /** 每刻最多回传 AE 的产出组数基准（逻辑矩阵倍率会乘在它上面）。 */
    private static final int FLUSH_STACKS_PER_TICK = 16;
    private static final ResourceLocation AE_SPEED_CARD =
            ResourceLocation.fromNamespaceAndPath("ae2", "speed_card");
    private static final TagKey<Item> SEED_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "seeds"));

    private UUID owner;
    private GlobalPos networkAnchor;
    private boolean running;
    private final MachineWorkAnimation workAnimation = new MachineWorkAnimation(3);
    private int visualMode = MachineWorkAnimation.STOPPED;
    private long lastVisualCompletion;
    private long nextVisualPulseTick;
    private static final int WORK_MODE_EVENT = 91, WORK_PULSE_EVENT = 92;
    private FarmStatus status = FarmStatus.UNBOUND;
    private EnergySource lastEnergySource = EnergySource.NONE;
    private int lastFeUsed;
    private int lastAeUsed;
    private int cycleProgress;
    private final int[] bedStateIds = new int[SEED_SLOTS];
    private int bedProgress;
    private int growingBedMask;
    private float displayedBedProgress, previousBedProgress;
    private long nextBedVisualTick;

    public BlockState bedState(int slot) { return Block.stateById(bedStateIds[slot]); }
    public ItemStack bedSeed(int slot) { return seeds.getItem(slot); }
    public float bedGrowth() { return FarmBedLayout.progress(bedProgress, growthTicks()); }
    public float bedGrowth(float partial) {
        return Math.clamp((previousBedProgress+(displayedBedProgress-previousBedProgress)
                *Math.clamp(partial,0,1))/growthTicks(),0,1);
    }
    public float bedGrowth(int slot,float partial) {
        return (growingBedMask & (1<<slot)) == 0 ? 0 : bedGrowth(partial);
    }
    public void acceptBedVisual(int[] values) {
        if (level == null || !level.isClientSide || values.length != 18) return;
        bedProgress = Mth.clamp(values[0],0,growthTicks());
        growingBedMask = values[1] & 0xFFFF;
        System.arraycopy(values,2,bedStateIds,0,SEED_SLOTS);
    }

    private void updateBedVisuals(ServerLevel level) {
        if (level.getGameTime() < nextBedVisualTick) return;
        nextBedVisualTick = level.getGameTime() + 5;
        int progress = Mth.clamp(cycleProgress, 0, growthTicks());
        boolean changed = bedProgress != progress;
        bedProgress = progress;
        int mask = 0;
        for (int slot=0;slot<SEED_SLOTS;slot++) {
            ItemStack seed = seeds.getItem(slot);
            boolean eligible = !seed.isEmpty() && seedConditionStatus(seed) == 1;
            if (eligible) mask |= 1<<slot;
            int id = Block.getId(seed.isEmpty() ? Blocks.AIR.defaultBlockState()
                    : plantVisualState(seed, eligible ? progress : 0, growthTicks()));
            if (bedStateIds[slot] != id) {
                bedStateIds[slot] = id;
                changed = true;
            }
        }
        if (mask != growingBedMask) {
            growingBedMask = mask;
            changed = true;
        }
        if (changed) {
            int[] snapshot = new int[18];
            snapshot[0] = bedProgress; snapshot[1] = growingBedMask;
            System.arraycopy(bedStateIds,0,snapshot,2,SEED_SLOTS);
            dev.recursivecraft.network.MachineVisualPayload.send(level,worldPosition,1,snapshot);
        }
    }
    private int hologramSlot = -1;
    private int hologramStage;
    private int hologramStateId = Block.getId(Blocks.AIR.defaultBlockState());
    private long nextHologramSwitchTick;
    private long totalHarvests;
    private final SimpleContainer seeds = watchedContainer(SEED_SLOTS);
    private final SimpleContainer conditions = watchedContainer(CONDITION_SLOTS);
    private final SimpleContainer upgrades = watchedContainer(UPGRADE_SLOTS);
    /** 对外物品接口（21 格）。字段顺序必须在这三个容器之后。 */
    private final IItemHandler itemHandler =
            new AutoFarmItemHandler(this, seeds, conditions, upgrades);
    private final List<ItemStack> outputBuffer = new ArrayList<>();
    private final FarmOutputSettings outputSettings = new FarmOutputSettings();
    /** Output window exposes only surplus; protected seed deficits stay in the machine. */
    FarmOutputContainer outputWindow() {
        return new FarmOutputContainer(outputBuffer,
                stack -> (int)retention.exportable(stack,seeds,hasSeedRetentionCard()),this::setChanged);
    }
    private final java.util.ArrayDeque<ItemStack> harvestSeeds = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<ItemStack> harvestDrops = new java.util.ArrayDeque<>();
    private int harvestMultiplier = 1;
    private boolean harvestSeedOutputEnabled;
    private final SeedRetentionInventory retention = new SeedRetentionInventory(this::setChanged);
    public SeedRetentionInventory retention() { return retention; }
    public boolean hasSeedRetentionCard() { return countUpgrade(TieredUpgradeCards::isSeedRetention)>0; }
    public boolean canConfigureRetention(Player player) { return canConfigure(player); }
    public int retentionTemplates(int index) { return retention.templateCount(index,seeds); }
    public int retentionHeld(int index) { return retention.held(index,seeds); }
    public int retentionAvailable(int index) {
        ItemStack key=retention.keys.getItem(index);long amount=0;
        if(key.isEmpty())return 0;
        for(ItemStack stack:outputBuffer)if(ItemStack.isSameItemSameComponents(key,stack))amount+=stack.getCount();
        for(ItemStack stack:harvestDrops)if(ItemStack.isSameItemSameComponents(key,stack))amount+=stack.getCount();
        return clampLong(hasSeedRetentionCard()?Math.max(0,amount-Math.max(0,retention.minimum(index)-retentionHeld(index))):amount);
    }
    public boolean retentionSetKey(Player player,int index,ItemStack key) {
        if(!canConfigure(player)||!hasSeedRetentionCard())return false;
        return retention.setKey(index,key,seeds);
    }
    public void observeRetentionTemplates() { retention.observeTemplates(seeds); }
    public boolean openRetention(ServerPlayer player) {
        if(!canConfigure(player))return false;
        observeRetentionTemplates();
        player.openMenu(new MenuProvider() {
            @Override public Component getDisplayName() { return Component.translatable("item.recursivecraft.seed_retention_card"); }
            @Override public AbstractContainerMenu createMenu(int id,Inventory inventory,Player viewer) {
                return new FarmRetentionMenu(id,inventory,AutoFarmBlockEntity.this);
            }
        },worldPosition);
        return true;
    }
    public void openMain(ServerPlayer player) {
        if(!dev.recursivecraft.compat.AuiCompat.openAutoFarm(player,worldPosition))player.openMenu(this,worldPosition);
    }
    private Object plantRecipeManager;
    private final Map<Item, PlantDefinition> plantCache = new HashMap<>();
    private final Map<ResourceLocation, Component> conditionHintCache = new HashMap<>();
    private final FarmEnergyStorage energy = new FarmEnergyStorage();
    private final FluidTank water = new FluidTank(
            waterCapacity(), stack -> !stack.isEmpty() && stack.getFluid() == Fluids.WATER) {
        @Override
        protected void onContentsChanged() {
            AutoFarmBlockEntity.this.setChanged();
        }
    };

    private final ContainerData menuData = new ContainerData() {
        @Override
        public int get(int index) {
            if (index >= 20 && index < 36) {
                ItemStack seed = seeds.getItem(index - 20);
                return seedConditionStatus(seed) == 1
                        ? Mth.clamp(cycleProgress * 100 / growthTicks(), 0, 100) : 0;
            }
            if (index >= 36 && index < 52) {
                ItemStack seed = seeds.getItem(index - 36);
                return seedConditionStatus(seed);
            }
            return switch (index) {
                case 0 -> running ? 1 : 0;
                case 1 -> status.ordinal();
                case 2 -> water.getFluidAmount();
                case 3 -> water.getCapacity();
                case 4 -> energy.getEnergyStored();
                case 5 -> energy.getMaxEnergyStored();
                case 6 -> lastEnergySource.ordinal();
                case 7 -> lastFeUsed;
                case 8 -> lastAeUsed;
                case 9 -> clampLong(totalHarvests);
                case 10 -> growthEfficiencyPermille();
                case 11 -> outputBuffer.size();
                case 12 -> clampLong(bufferedItemCount());
                case 13 -> installedSpeedCards();
                case 14 -> installedFortuneCards();
                case 15 -> installedEfficiencyCards();
                case 16 -> effectiveEnergyCost();
                case 17 -> supportedSeedCount();
                case 18 -> unsupportedSeedCount();
                case 19 -> Math.max(1, (int) Math.ceil(
                        growthTicks() * 1_000.0
                                / ((1 << installedSpeedCards()) * growthEfficiencyPermille())));
                case 52 -> conditionBlockedSeedCount();
                case AutoFarmMenu.NETWORK_ONLINE -> level != null && !level.isClientSide && networkAnchor != null
                        && dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(level.getServer(), networkAnchor).isPresent() ? 1 : 0;
                default -> 0;
            };
        }

        @Override public void set(int index, int value) { }
        @Override public int getCount() { return AutoFarmMenu.DATA_COUNT; }
    };

    public AutoFarmBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.AUTO_FARM_ENTITY.get(), pos, state);
    }

    private SimpleContainer watchedContainer(int size) {
        SimpleContainer container = new SimpleContainer(size);
        container.addListener(ignored -> {
            plantCache.clear();
            conditionHintCache.clear();
            setChanged();
            if (level != null && !level.isClientSide) sync();
        });
        return container;
    }

    public IEnergyStorage energyStorage() { return energy; }
    public IFluidHandler fluidHandler() { return water; }

    /**
     * 对外物品接口：16 种源（0-15）+ 3 植株基底（16-18）+ 2 升级（19-20）。
     *
     * <p>ApricityUI 的 {@code block_entity} 容器、漏斗、管道都走它；原生菜单
     * {@link AutoFarmMenu} 直接读写同一批容器，两边看到的是同一份库存。
     */
    public IItemHandler itemHandler() { return itemHandler; }

    /** 已绑定的 ME 网络锚点；未绑定为 null。 */
    @Nullable
    public GlobalPos networkAnchor() { return networkAnchor; }
    SimpleContainer seeds() { return seeds; }
    SimpleContainer conditions() { return conditions; }
    SimpleContainer upgrades() { return upgrades; }
    ContainerData menuData() { return menuData; }

    // ------------------------------------------------------------------
    // ApricityUI 页面读数（auto_farm.html 的数据源）
    //
    // 原生菜单靠 ContainerData 同步，AUI 菜单不暴露 addDataSlots 钩子，所以页面读数
    // 改走「客户端定时 Probe → 服务端回 Readout」的自定义包。本段只负责在服务端把
    // 当前状态拍成定长 int 数组，字段含义与 AutoFarmUiPayloads 里的常量一一对应。
    // ------------------------------------------------------------------

    /** {@link #fillUiSnapshot} 写入的 int 个数。 */
    public static final int UI_DATA_SIZE = 55;
    /** 快照里床码数组的起点。 */
    public static final int UI_BED_CODE_OFFSET = 22;
    /** 快照里床进度千分比数组的起点（16 格）。 */
    public static final int UI_BED_PROGRESS_OFFSET = 38;
    /** 快照里「客户端请求体检的床号」回显位置。 */
    public static final int UI_SELECTED_INDEX = 54;

    /** 床位状态码，客户端据此选卡片配色与筛选分组。 */
    public static final int BED_EMPTY = 0, BED_GROWING = 1, BED_MATURE = 2,
            BED_NO_SUBSTRATE = 3, BED_SUBSTRATE_MISMATCH = 4, BED_UNSUPPORTED = 5;

    /**
     * 把当前状态写进页面读数数组。只应在服务端调用。
     *
     * <p>{@code out} 长度必须 ≥ {@link #UI_DATA_SIZE}，客户端桥按同一套下标读取。
     */
    public void fillUiSnapshot(int[] out) {
        if (out.length < UI_DATA_SIZE) throw new IllegalArgumentException("snapshot buffer too small");
        int flags = 0;
        if (running) flags |= 1;
        if (networkAnchor != null) flags |= 2;
        if (menuData.get(AutoFarmMenu.NETWORK_ONLINE) != 0) flags |= 4;
        if (automaticExport()) flags |= 8;
        out[0] = flags;
        out[1] = status.ordinal();
        out[2] = energy.getEnergyStored();
        out[3] = energy.getMaxEnergyStored();
        out[4] = water.getFluidAmount();
        out[5] = water.getCapacity();
        out[6] = clampLong(totalHarvests);
        out[7] = growthEfficiencyPermille();
        out[8] = Math.max(1, (int) Math.ceil(
                growthTicks() * 1_000.0
                        / ((1 << installedSpeedCards()) * growthEfficiencyPermille())));
        out[9] = outputBuffer.size();
        out[10] = clampLong(bufferedItemCount());
        out[11] = installedSpeedCards();
        out[12] = installedFortuneCards();
        out[13] = installedEfficiencyCards();
        out[14] = effectiveEnergyCost();
        out[15] = supportedSeedCount();
        out[16] = unsupportedSeedCount();
        out[17] = conditionBlockedSeedCount();
        out[18] = lastEnergySource.ordinal();
        out[19] = lastFeUsed;
        out[20] = lastAeUsed;
        out[21] = SEED_SLOTS;
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            out[UI_BED_CODE_OFFSET + slot] = bedCode(slot);
            out[UI_BED_PROGRESS_OFFSET + slot] = bedProgressMilli(slot);
        }
        out[UI_SELECTED_INDEX] = -1;
    }

    /** 单张床的状态码（见 {@code BED_*} 常量）。 */
    public int bedCode(int slot) {
        ItemStack seed = seeds.getItem(slot);
        if (seed.isEmpty()) return BED_EMPTY;
        int state = seedConditionStatus(seed);
        if (state == 1) return cycleProgress >= growthTicks() ? BED_MATURE : BED_GROWING;
        return switch (state) {
            case -1 -> BED_UNSUPPORTED;
            case -2 -> BED_NO_SUBSTRATE;
            case -3 -> BED_SUBSTRATE_MISMATCH;
            default -> BED_EMPTY;
        };
    }

    /** 单张床的生长进度千分比（0..1000）；不生长的床一律 0。 */
    public int bedProgressMilli(int slot) {
        int code = bedCode(slot);
        if (code != BED_GROWING && code != BED_MATURE) return 0;
        return Mth.clamp(cycleProgress * 1_000 / Math.max(1, growthTicks()), 0, 1_000);
    }

    /**
     * 当前真正生效的基底名；没有匹配基底（或该作物不需要基底）时返回空串。
     *
     * <p>与 {@link #conditionRequirement} 的分工：那个说「需要什么」，这个说「现在吃的
     * 是哪一格」，AUI 体检面板两行都要。
     */
    public String bedActiveSubstrateName(int slot) {
        ItemStack substrate = activeSubstrate(slot);
        return substrate.isEmpty() ? "" : substrate.getHoverName().getString();
    }

    /**
     * 当前生效基底的物品 id（{@code ns:item}）；没有匹配基底时返回空串。
     *
     * <p>给 AUI 页面当图标用——那边只认标识符，名字由客户端自己查语言文件。
     */
    public String bedActiveSubstrateId(int slot) {
        ItemStack substrate = activeSubstrate(slot);
        return substrate.isEmpty() ? ""
                : BuiltInRegistries.ITEM.getKey(substrate.getItem()).toString();
    }

    /** 三格基底里第一个真正匹配当前作物的那一格；都不匹配时给空栈。 */
    private ItemStack activeSubstrate(int slot) {
        if (slot < 0 || slot >= SEED_SLOTS) return ItemStack.EMPTY;
        PlantDefinition plant = resolvePlant(seeds.getItem(slot));
        if (plant == null || plant.condition() == ConditionKind.NONE) return ItemStack.EMPTY;
        for (int index = 0; index < conditions.getContainerSize(); index++) {
            ItemStack substrate = conditions.getItem(index);
            if (!substrate.isEmpty() && matchesCondition(plant, substrate)) return substrate;
        }
        return ItemStack.EMPTY;
    }

    /**
     * 产出缓存前 {@code limit} 组，格式 {@code ns:item=count}。
     *
     * <p>只发标识符不发名字/贴图：客户端自己查语言与贴图，服务端不必关心显示层。
     */
    public List<String> cacheSnapshot(int limit) {
        if (outputBuffer.isEmpty() || limit <= 0) return List.of();
        int size = Math.min(limit, outputBuffer.size());
        List<String> entries = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            ItemStack stack = outputBuffer.get(index);
            entries.add(BuiltInRegistries.ITEM.getKey(stack.getItem()) + "=" + stack.getCount());
        }
        return entries;
    }

    public BlockState hologramState() {
        return Block.stateById(hologramStateId);
    }

    public int hologramStage() {
        return Mth.clamp(hologramStage, 0, 3);
    }

    public boolean hologramActive() {
        return running && !hologramState().isAir();
    }

    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        owner = player.getUUID();
        networkAnchor = anchor;
        status = FarmStatus.IDLE;
        sync();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        running = false;
        networkAnchor = null;
        status = FarmStatus.UNBOUND;
        sync();
        return true;
    }

    public boolean toggleRunning(Player player) {
        if (!canConfigure(player)) return false;
        if (running) {
            running = false;
            status = networkAnchor == null ? FarmStatus.UNBOUND : FarmStatus.IDLE;
        } else if (networkAnchor != null) {
            running = true;
            status = FarmStatus.RUNNING;
        } else {
            status = FarmStatus.UNBOUND;
            sync();
            return false;
        }
        sync();
        return true;
    }

    public boolean automaticExport() { return outputSettings.automatic(); }

    public boolean toggleAutomaticExport(Player player) {
        if (!canConfigure(player)) return false;
        outputSettings.toggle();
        sync();
        return true;
    }

    public boolean resetProgress(Player player) {
        if (!canConfigure(player)) return false;
        cycleProgress = 0;
        totalHarvests = 0;
        sync();
        return true;
    }

    public boolean acceptsSeed(ItemStack stack) {
        return !stack.isEmpty() && (resolvePlant(stack) != null || stack.is(SEED_TAG));
    }

    public boolean acceptsUpgrade(ItemStack stack) {
        return isSpeedCard(stack)
                || TieredUpgradeCards.isFortune(stack)
                || stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get())
                || TieredUpgradeCards.isSeedRetention(stack);
    }

    /** Installs one compatible card without requiring the machine screen. */
    public boolean tryInsertUpgrade(Player player, ItemStack held) {
        if (!canConfigure(player) || !acceptsUpgrade(held)) return false;
        if (!TieredUpgradeCards.canInsert(upgrades,held)) return false;
        // 等级卡每类只装一张；其他升级保留原有堆叠。
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack existing = upgrades.getItem(slot);
            if (existing.isEmpty() || existing.getCount() >= TieredUpgradeCards.slotLimit(held,CARD_LIMIT)) continue;
            if (!ItemStack.isSameItemSameComponents(existing, held)) continue;
            existing.grow(1);
            upgrades.setChanged();
            if (!player.getAbilities().instabuild) held.shrink(1);
            sync();
            return true;
        }
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            if (!upgrades.getItem(slot).isEmpty()) continue;
            upgrades.setItem(slot, held.copyWithCount(1));
            if (!player.getAbilities().instabuild) held.shrink(1);
            sync();
            return true;
        }
        return false;
    }

    public boolean acceptsCondition(ItemStack stack) {
        return !stack.isEmpty() && (Block.byItem(stack.getItem()) != Blocks.AIR
                || stack.is(Items.WATER_BUCKET));
    }

    private boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    public static void serverTick(Level ignored, BlockPos pos, BlockState state, AutoFarmBlockEntity farm) {
        if (!LargeMachineStructure.ready(ignored,pos)) return;
        if (farm.level instanceof ServerLevel serverLevel) {
            if (farm.running || !farm.outputBuffer.isEmpty()) {
                dev.recursivecraft.runtime.PerformanceWorkScheduler.submit(farm, () -> {
                    if (!LargeMachineStructure.ready(serverLevel, pos)) return;
                    farm.tickServer(serverLevel);
                    farm.updateVisualState(serverLevel);
                    farm.updateBedVisuals(serverLevel);
                });
            } else {
                dev.recursivecraft.runtime.PerformanceWorkScheduler.cancel(farm);
                farm.updateVisualState(serverLevel);
                farm.updateBedVisuals(serverLevel);
            }
        }
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, AutoFarmBlockEntity machine) {
        machine.workAnimation.tick(machine.visualMode);
        machine.previousBedProgress = machine.displayedBedProgress;
        if (machine.bedProgress < machine.displayedBedProgress - growthTicks()/2F)
            machine.displayedBedProgress = machine.bedProgress;
        else machine.displayedBedProgress += (machine.bedProgress-machine.displayedBedProgress)*.4F;
    }

    private void updateVisualState(ServerLevel serverLevel) {
        int next = MachineWorkAnimation.mode(running, status == FarmStatus.RUNNING);
        if (next != visualMode) {
            visualMode = next;
            serverLevel.blockEvent(worldPosition, getBlockState().getBlock(), WORK_MODE_EVENT, next);
        }
        long now = serverLevel.getGameTime();
        if (totalHarvests < lastVisualCompletion) lastVisualCompletion = totalHarvests;
        if (totalHarvests != lastVisualCompletion && now >= nextVisualPulseTick) {
            lastVisualCompletion = totalHarvests;
            nextVisualPulseTick = now + 5;
            if (visualMode == MachineWorkAnimation.ACTIVE)
                serverLevel.blockEvent(worldPosition, getBlockState().getBlock(), WORK_PULSE_EVENT, 0);
        }
    }

    @Override
    public boolean triggerEvent(int id, int value) {
        if (id == WORK_MODE_EVENT) {
            if (level != null && level.isClientSide) visualMode = Mth.clamp(value, 0, 2);
            return true;
        }
        if (id == WORK_PULSE_EVENT) {
            if (level != null && level.isClientSide) workAnimation.flash();
            return true;
        }
        return super.triggerEvent(id, value);
    }

    public MachineWorkAnimation workAnimation() { return workAnimation; }
    public int visualMode() { return visualMode; }

    private void tickServer(ServerLevel level) {
        observeRetentionTemplates();
        // Local seed reserves still fill when ME export is explicitly disabled.
        if (!outputSettings.automatic() && hasSeedRetentionCard()) {
            outputSettings.retain(outputBuffer, retention, seeds, flushStacksPerTick());
        }
        Optional<AeNetworkLink.ResolvedNetwork> resolved = networkAnchor == null
                ? Optional.empty() : dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(level.getServer(), networkAnchor);

        if (resolved.isPresent()) {
            refillWaterFromAe(resolved.get().grid());
            if (!outputBuffer.isEmpty() && !outputSettings.flush(() -> flushBuffer(resolved.get().grid()))) {
                setStatus(FarmStatus.PAUSED_STORAGE);
                return;
            }
        }
        if (!running) return;
        if (resolved.isEmpty()) {
            setStatus(networkAnchor == null ? FarmStatus.UNBOUND : FarmStatus.PAUSED_NETWORK);
            return;
        }
        if (!harvestSeeds.isEmpty() || !harvestDrops.isEmpty()) {
            // Grow the next cycle while distributing the paid harvest across ticks.
            cycleProgress = Math.min(growthTicks(), cycleProgress + Math.max(1,
                    ((1 << installedSpeedCards()) * growthEfficiencyPermille() + 999) / 1000));
            // One seed (including its original random loot rolls) per scheduled quantum.
            if (harvestDrops.isEmpty()) {
                harvestDrops.addAll(harvest(level, harvestSeeds.removeFirst(), harvestMultiplier, harvestSeedOutputEnabled));
            }
            int moved = 0;
            while (!harvestDrops.isEmpty() && outputBuffer.size() < MAX_BUFFER_STACKS && moved++ < 16) {
                ItemStack drop = harvestDrops.peekFirst();
                if (drop.isEmpty()) { harvestDrops.removeFirst(); continue; }
                int count = Math.min(drop.getCount(), drop.getMaxStackSize());
                outputBuffer.add(drop.copyWithCount(count));
                drop.shrink(count);
                if (drop.isEmpty()) harvestDrops.removeFirst();
            }
            if (harvestSeeds.isEmpty() && harvestDrops.isEmpty()) totalHarvests++;
            setStatus(outputBuffer.size() >= MAX_BUFFER_STACKS && !harvestDrops.isEmpty()
                    ? FarmStatus.PAUSED_STORAGE : FarmStatus.RUNNING);
            setChanged();
            return;
        }
        int activeSeeds = supportedSeedCount();
        if (activeSeeds == 0) {
            setStatus(conditionBlockedSeedCount() > 0 ? FarmStatus.PAUSED_CONDITION
                    : unsupportedSeedCount() > 0 ? FarmStatus.UNSUPPORTED_SEED : FarmStatus.NO_SEEDS);
            return;
        }
        int requiredWater = activeSeeds * waterPerHarvest();
        if (water.getFluidAmount() < requiredWater) {
            setStatus(FarmStatus.PAUSED_WATER);
            return;
        }

        int growthStep = Math.max(1, ((1 << installedSpeedCards())
                * growthEfficiencyPermille() + 999) / 1_000);
        cycleProgress = Math.min(growthTicks() * 2, cycleProgress + growthStep);
        if (cycleProgress < growthTicks()) {
            setStatus(FarmStatus.RUNNING);
            setChanged();
            return;
        }

        int energyCost = effectiveEnergyCost();
        if (!hasPower(resolved.get().grid(), energyCost)) {
            setStatus(FarmStatus.PAUSED_POWER);
            return;
        }
        if (outputBuffer.size() >= MAX_BUFFER_STACKS - 64) {
            setStatus(FarmStatus.PAUSED_STORAGE);
            return;
        }
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            ItemStack seed = seeds.getItem(slot);
            if (seedConditionStatus(seed) != 1) continue;
            harvestSeeds.addLast(seed.copyWithCount(1));
        }

        water.drain(requiredWater, IFluidHandler.FluidAction.EXECUTE);
        consumePower(resolved.get().grid(), energyCost);
        harvestMultiplier = 1 << installedFortuneCards();
        harvestSeedOutputEnabled = hasSeedRetentionCard();
        cycleProgress -= growthTicks();
        setStatus(FarmStatus.RUNNING);
        setChanged();
    }

    private void updateHologram(ServerLevel level) {
        if (!running) {
            clearHologram();
            return;
        }
        long gameTime = level.getGameTime();
        boolean selectedStillValid = hologramSlot >= 0 && hologramSlot < SEED_SLOTS
                && seedConditionStatus(seeds.getItem(hologramSlot)) == 1;
        if (selectedStillValid && gameTime < nextHologramSwitchTick) return;

        List<Integer> candidates = new ArrayList<>();
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            if (seedConditionStatus(seeds.getItem(slot)) == 1) candidates.add(slot);
        }
        if (candidates.isEmpty()) {
            clearHologram();
            return;
        }
        int nextSlot = candidates.get(level.random.nextInt(candidates.size()));
        if (candidates.size() > 1 && nextSlot == hologramSlot) {
            int current = candidates.indexOf(nextSlot);
            nextSlot = candidates.get((current + 1 + level.random.nextInt(candidates.size() - 1))
                    % candidates.size());
        }
        int nextStage = Mth.clamp(cycleProgress * 4 / growthTicks(), 0, 3);
        BlockState nextState = hologramStateForSeed(seeds.getItem(nextSlot), nextStage);
        int nextStateId = Block.getId(nextState);
        boolean changed = hologramSlot != nextSlot || hologramStage != nextStage
                || hologramStateId != nextStateId;
        hologramSlot = nextSlot;
        hologramStage = nextStage;
        hologramStateId = nextStateId;
        nextHologramSwitchTick = gameTime + 40;
        if (changed) sync();
    }

    private BlockState hologramStateForSeed(ItemStack seed, int stage) {
        return plantVisualState(seed, stage, 3);
    }

    private BlockState plantVisualState(ItemStack seed, int progress, int duration) {
        PlantDefinition plant = resolvePlant(seed);
        if (plant == null) return Blocks.AIR.defaultBlockState();
        // Render the planted block (for example a melon stem), not its harvested output.
        BlockState state = plant.conditionPlant() != null
                ? plant.conditionPlant().defaultBlockState() : plant.state();
        if (state.isAir()) return state;
        // 水晶类：每个阶段都是**不同高度/形状的独立模型**，按阶段逐级切换看起来就是「一上一下蹦」。
        // 所以固定用成熟态，生长完全交给渲染器那段连续的 Y 轴缩放（以底面为基点向上长）。
        boolean crystal = plant.condition() == ConditionKind.CRYSTAL;
        for (var property : state.getProperties()) {
            if (!(property instanceof IntegerProperty integer)) continue;
            if (!isGrowthProperty(property.getName())) continue;
            List<Integer> values = integer.getPossibleValues().stream().sorted().toList();
            if (state.is(Blocks.CHORUS_FLOWER)) values = values.stream().filter(age -> age < 5).toList();
            if (values.isEmpty()) continue;
            int index = crystal ? values.size()-1
                    : FarmBedLayout.stageIndex(progress,duration,values.size());
            state = state.setValue(integer, values.get(index));
        }
        return state;
    }

    /** 生长相关属性：原版用 age，部分模组用 stage / growth。 */
    private static boolean isGrowthProperty(String name) {
        return FarmPlantDetection.growthProperty(name);
    }

    private void clearHologram() {
        int air = Block.getId(Blocks.AIR.defaultBlockState());
        if (hologramSlot == -1 && hologramStateId == air) return;
        hologramSlot = -1;
        hologramStage = 0;
        hologramStateId = air;
        nextHologramSwitchTick = 0;
        sync();
    }

    private void refillWaterFromAe(IGrid grid) {
        int space = water.getSpace();
        if (space <= 0) return;
        long requested = space;
        AEFluidKey waterKey = AEFluidKey.of(Fluids.WATER);
        long simulated = AeStorageAccess.extract(
                grid, waterKey, requested, true, IActionSource.empty());
        if (simulated <= 0) return;
        long extracted = AeStorageAccess.extract(
                grid, waterKey, simulated, false, IActionSource.empty());
        if (extracted > 0) {
            water.fill(new FluidStack(Fluids.WATER, (int) Math.min(Integer.MAX_VALUE, extracted)),
                    IFluidHandler.FluidAction.EXECUTE);
        }
    }

    private List<ItemStack> harvest(ServerLevel level, ItemStack seed, int multiplier, boolean seedOutputEnabled) {
        PlantDefinition plant = resolvePlant(seed);
        if (plant == null) return List.of();
        RandomSource random = level.random;
        List<ItemStack> drops;
        if (plant.tree() != null) {
            drops = harvestTree(level, plant.tree());
        } else if (plant.directOutput() != null) {
            drops = List.of(new ItemStack(plant.directOutput(),
                    random.nextInt(plant.minDirectCount(), plant.maxDirectCount() + 1)));
        } else {
            FakePlayer fake = fakePlayer(level);
            ItemStack tool = new ItemStack(plant.condition() == ConditionKind.CRYSTAL
                    ? Items.DIAMOND_PICKAXE : Items.DIAMOND_HOE);
            drops = Block.getDrops(
                    plant.state(), level, worldPosition.above(), null, fake, tool);
        }
        List<ItemStack> multiplied = new ArrayList<>();
        for (ItemStack stack : FarmSeedOutputPolicy.filter(drops,seed,seedOutputEnabled,
                plant.directOutput()!=null,plant.tree()!=null)) {
            if (stack.isEmpty()) continue;
            ItemStack copy = stack.copy();
            copy.setCount(Math.multiplyExact(copy.getCount(), multiplier));
            mergeDrops(multiplied, List.of(copy));
        }
        return multiplied;
    }

    private List<ItemStack> harvestTree(ServerLevel level, TreeDefinition tree) {
        List<ItemStack> drops = new ArrayList<>();
        FakePlayer fake = fakePlayer(level);
        ItemStack tool = new ItemStack(Items.DIAMOND_AXE);
        int logBlocks = level.random.nextInt(4, 8);
        for (int index = 0; index < logBlocks; index++) {
            mergeDrops(drops, Block.getDrops(
                    tree.log().defaultBlockState(), level, worldPosition.above(), null, fake, tool));
        }
        if (tree.leaves() != null) {
            int leafBlocks = level.random.nextInt(18, 31);
            int collectedLeaves = Math.max(1, leafBlocks / 4);
            if (tree.leaves().asItem() != Items.AIR) {
                mergeDrops(drops, List.of(new ItemStack(tree.leaves().asItem(), collectedLeaves)));
            }
            for (int index = collectedLeaves; index < leafBlocks; index++) {
                mergeDrops(drops, Block.getDrops(
                        tree.leaves().defaultBlockState(), level, worldPosition.above(), null, fake, tool));
            }
        }
        return drops;
    }

    private static void mergeDrops(List<ItemStack> target, List<ItemStack> incoming) {
        for (ItemStack stack : incoming) {
            if (stack.isEmpty()) continue;
            ItemStack matching = target.stream()
                    .filter(existing -> ItemStack.isSameItemSameComponents(existing, stack))
                    .findFirst().orElse(null);
            if (matching == null) target.add(stack.copy());
            else matching.grow(stack.getCount());
        }
    }

    @Nullable
    private PlantDefinition resolvePlant(ItemStack seed) {
        if (seed.isEmpty()) return null;
        if (level != null && plantRecipeManager != level.getRecipeManager()) {
            plantRecipeManager = level.getRecipeManager(); plantCache.clear(); conditionHintCache.clear();
        }
        if (plantCache.containsKey(seed.getItem())) return plantCache.get(seed.getItem());
        PlantDefinition result = resolvePlantUncached(seed);
        plantCache.put(seed.getItem(), result);
        return result;
    }

    /**
     * 单格花：可收割、可骨粉催熟，且不跨格位。
     *
     * <p>以 {@code minecraft:small_flowers} 标签为准（它天然排除了两格高的向日葵/玫瑰丛等），
     * 再排除花盆这类装饰方块，避免破坏格位布局。
     */
    private static boolean isSingleBlockFlower(Item item, Block block) {
        if (item == Items.AIR) return false;
        if (block instanceof net.minecraft.world.level.block.DoublePlantBlock) return false;
        if (block instanceof net.minecraft.world.level.block.FlowerPotBlock) return false;
        return block instanceof net.minecraft.world.level.block.FlowerBlock
                || block.defaultBlockState().is(net.minecraft.tags.BlockTags.SMALL_FLOWERS);
    }

    private PlantDefinition resolvePlantUncached(ItemStack seed) {
        CrystalGrowingRecipe crystal = level == null ? null : level.getRecipeManager().getRecipeFor(
                ModContent.CRYSTAL_GROWING_TYPE.get(), new net.minecraft.world.item.crafting.SingleRecipeInput(seed), level)
                .map(net.minecraft.world.item.crafting.RecipeHolder::value).orElse(null);
        if (crystal == null) crystal = CrystalGrowingRecipe.compat(seed.getItem());
        if (crystal != null) {
            Block visual = BuiltInRegistries.BLOCK.get(crystal.displayBlock());
            if (visual == Blocks.AIR) visual = Blocks.AMETHYST_CLUSTER;
            return new PlantDefinition(visual.defaultBlockState(), crystal.result().getItem(),
                    crystal.result().getCount(), crystal.result().getCount(), visual, ConditionKind.CRYSTAL, null, crystal);
        }
        if (seed.is(Items.PUMPKIN_SEEDS)) return PlantDefinition.direct(
                Items.PUMPKIN, 1, 1, Blocks.PUMPKIN_STEM, ConditionKind.DIRT);
        if (seed.is(Items.MELON_SEEDS)) return new PlantDefinition(
                Blocks.MELON.defaultBlockState(), null, 0, 0,
                Blocks.MELON_STEM, ConditionKind.DIRT, null);
        if (seed.is(Items.SUGAR_CANE)) return PlantDefinition.direct(
                Items.SUGAR_CANE, 1, 3, Blocks.SUGAR_CANE, ConditionKind.SUGAR_CANE);
        if (seed.is(Items.CACTUS)) return PlantDefinition.direct(
                Items.CACTUS, 1, 3, Blocks.CACTUS, ConditionKind.SAND);
        if (seed.is(Items.BAMBOO)) return PlantDefinition.direct(
                Items.BAMBOO, 1, 3, Blocks.BAMBOO, ConditionKind.BAMBOO);
        if (seed.is(Items.KELP)) return PlantDefinition.direct(
                Items.KELP, 1, 3, Blocks.KELP, ConditionKind.WATER);
        // The reusable fruit template is a virtual propagation source. Harvest
        // chorus stems, not flowers: flower AGE=5 is dead and drops no fruit.
        if (FarmPlantDetection.chorus(seed)) return new PlantDefinition(
                Blocks.CHORUS_PLANT.defaultBlockState(), null, 0, 0,
                Blocks.CHORUS_FLOWER, ConditionKind.END_STONE, null);

        Block block = seed.getItem() instanceof BlockItem blockItem
                ? blockItem.getBlock() : Block.byItem(seed.getItem());
        if (block == Blocks.AIR) return null;
        // 花类：原版花没有 age 属性、也不是 CropBlock，所以会一路掉到最后的通用判定而被判为不支持。
        // 单格花（郁金香、蒲公英…）在游戏里可以骨粉催熟/复制、也能直接收割，这里按灌木作物接纳；
        // 两格高的花（向日葵、玫瑰丛…）会跨两个格位，不纳入。
        if (isSingleBlockFlower(seed.getItem(), block)) {
            return new PlantDefinition(block.defaultBlockState(), seed.getItem(), 1, 2,
                    block, ConditionKind.BUSH, null);
        }
        if (isMatureCrystalCluster(block)) {
            return new PlantDefinition(block.defaultBlockState(), null, 0, 0,
                    block, ConditionKind.CRYSTAL, null);
        }
        if (block instanceof SaplingBlock || BuiltInRegistries.BLOCK.getKey(block).getPath().endsWith("_sapling")
                || BuiltInRegistries.BLOCK.getKey(block).getPath().endsWith("_propagule")) {
            TreeDefinition tree = resolveTreeOutput(block);
            if (tree != null) {
                return PlantDefinition.tree(tree, block, ConditionKind.BUSH);
            }
            return null;
        }
        BlockState state = FarmPlantDetection.matureState(block);
        ConditionKind condition = block instanceof BushBlock ? ConditionKind.BUSH : ConditionKind.NONE;
        return state != null ? new PlantDefinition(state, null, 0, 0, block, condition, null) : null;
    }

    @Nullable
    private TreeDefinition resolveTreeOutput(Block sapling) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(sapling);
        String path = id.getPath();
        String base = path.endsWith("_sapling")
                ? path.substring(0, path.length() - "_sapling".length())
                : path.endsWith("_propagule")
                        ? path.substring(0, path.length() - "_propagule".length()) : path;
        Block log = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(
                id.getNamespace(), base + "_log"));
        if (log == Blocks.AIR || log.asItem() == Items.AIR) return null;
        Block leaves = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(
                id.getNamespace(), base + "_leaves"));
        return new TreeDefinition(log, leaves == Blocks.AIR ? null : leaves);
    }

    private int seedConditionStatus(ItemStack seed) {
        if (seed.isEmpty()) return 0;
        PlantDefinition plant = resolvePlant(seed);
        if (plant == null) return -1;
        if (plant.condition() == ConditionKind.NONE) return 1;
        boolean hasSubstrate = false;
        for (int slot = 0; slot < conditions.getContainerSize(); slot++) {
            ItemStack substrate = conditions.getItem(slot);
            if (substrate.isEmpty()) continue;
            hasSubstrate = true;
            if (matchesCondition(plant, substrate)) return 1;
        }
        return hasSubstrate ? -3 : -2;
    }

    public Component conditionRequirement(int slot) {
        if (slot < 0 || slot >= SEED_SLOTS) return Component.empty();
        ItemStack seed = seeds.getItem(slot);
        if (seed.isEmpty()) return Component.empty();
        PlantDefinition plant = resolvePlant(seed);
        if (plant == null) {
            return Component.translatable("gui.recursivecraft.auto_farm.seed_unsupported");
        }
        ResourceLocation seedId = BuiltInRegistries.ITEM.getKey(seed.getItem());
        return conditionHintCache.computeIfAbsent(seedId, ignored -> describeCondition(plant));
    }

    private Component describeCondition(PlantDefinition plant) {
        if (plant.crystalRecipe() != null) {
            var names = Component.empty();
            for (var stack : plant.crystalRecipe().substrate().getItems()) {
                if (!names.getString().isEmpty()) names.append(" / ");
                names.append(stack.getHoverName());
            }
            return Component.translatable("gui.recursivecraft.auto_farm.substrate.required", names);
        }
        Component substrates = switch (plant.condition()) {
            case NONE -> Component.translatable("gui.recursivecraft.auto_farm.substrate.none");
            case DIRT -> Component.translatable("gui.recursivecraft.auto_farm.substrate.dirt");
            case SAND -> Component.translatable("gui.recursivecraft.auto_farm.substrate.sand");
            case SUGAR_CANE -> Component.translatable("gui.recursivecraft.auto_farm.substrate.sugar_cane");
            case BAMBOO -> Component.translatable("gui.recursivecraft.auto_farm.substrate.bamboo");
            case WATER -> Component.translatable("gui.recursivecraft.auto_farm.substrate.water");
            case END_STONE -> new ItemStack(Items.END_STONE).getHoverName();
            case BUSH -> describeBushSubstrates(plant.conditionPlant());
            case CRYSTAL -> describeCrystalSubstrates(plant.conditionPlant());
        };
        return Component.translatable("gui.recursivecraft.auto_farm.substrate.required", substrates);
    }

    private Component describeBushSubstrates(Block plant) {
        if (plant instanceof CropBlock && !overridesCropSubstrate(plant)) {
            return Component.translatable("gui.recursivecraft.auto_farm.substrate.dirt");
        }
        var names = Component.empty();
        int found = 0;
        for (Block candidate : BuiltInRegistries.BLOCK) {
            if (candidate == Blocks.AIR || candidate.asItem() == Items.AIR) continue;
            if (!matchesBushCondition(plant, candidate.defaultBlockState())) continue;
            if (found > 0) names.append(Component.literal("、"));
            names.append(new ItemStack(candidate.asItem()).getHoverName());
            found++;
            if (found >= 6) {
                names.append(Component.literal("……"));
                break;
            }
        }
        return found == 0
                ? Component.translatable("gui.recursivecraft.auto_farm.substrate.custom") : names;
    }

    private Component describeCrystalSubstrates(Block cluster) {
        var names = Component.empty();
        int found = 0;
        for (Block candidate : BuiltInRegistries.BLOCK) {
            if (candidate == Blocks.AIR || candidate.asItem() == Items.AIR) continue;
            if (!matchesCrystalCondition(cluster, new ItemStack(candidate.asItem()))) continue;
            if (found > 0) names.append(Component.literal("、"));
            names.append(new ItemStack(candidate.asItem()).getHoverName());
            found++;
            if (found >= 6) {
                names.append(Component.literal("……"));
                break;
            }
        }
        return found == 0
                ? Component.translatable("gui.recursivecraft.auto_farm.substrate.crystal") : names;
    }

    private boolean matchesCondition(PlantDefinition plant, ItemStack condition) {
        if (plant.crystalRecipe() != null) return plant.crystalRecipe().substrate().test(condition);
        if (plant.condition() == ConditionKind.WATER) return condition.is(Items.WATER_BUCKET);
        Block substrate = Block.byItem(condition.getItem());
        if (substrate == Blocks.AIR) return false;
        BlockState state = substrate.defaultBlockState();
        return switch (plant.condition()) {
            case NONE -> true;
            case DIRT -> isDirtLike(state);
            case SAND -> isSandLike(state);
            case SUGAR_CANE -> isDirtLike(state) || isSandLike(state) || state.is(Blocks.MUD);
            case BAMBOO -> isDirtLike(state) || isSandLike(state) || state.is(Blocks.GRAVEL);
            case WATER -> false;
            case END_STONE -> state.is(Blocks.END_STONE);
            case BUSH -> matchesBushCondition(plant.conditionPlant(), state);
            case CRYSTAL -> matchesCrystalCondition(plant.conditionPlant(), condition);
        };
    }

    private static boolean isMatureCrystalCluster(Block block) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        String path = id.getPath().toLowerCase(java.util.Locale.ROOT);
        return path.contains("cluster") && !path.contains("budding") && !path.contains("mother");
    }

    private static boolean matchesCrystalCondition(Block cluster, ItemStack condition) {
        Block substrate = Block.byItem(condition.getItem());
        if (substrate == Blocks.AIR) return false;
        String clusterFamily = crystalFamily(cluster);
        String substrateFamily = crystalFamily(substrate);
        if (clusterFamily.isBlank() || !clusterFamily.equals(substrateFamily)) return false;
        String path = BuiltInRegistries.BLOCK.getKey(substrate).getPath()
                .toLowerCase(java.util.Locale.ROOT);
        return isCrystalMotherPath(path) || isCrystalBlockPath(path);
    }

    private static String crystalFamily(Block block) {
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath()
                .toLowerCase(java.util.Locale.ROOT);
        StringBuilder family = new StringBuilder();
        for (String token : path.split("_")) {
            if (token.isBlank() || switch (token) {
                case "small", "medium", "large", "bud", "buds", "budding",
                        "cluster", "clusters", "crystal", "crystals", "block", "blocks",
                        "flawless", "flawed", "chipped", "damaged", "pristine", "perfect",
                        "mother", "rock", "source", "shard", "shards" -> true;
                default -> false;
            }) continue;
            if (!family.isEmpty()) family.append('_');
            family.append(token);
        }
        return family.toString();
    }

    private static boolean isCrystalMotherPath(String path) {
        return path.contains("budding") || path.contains("mother")
                || path.contains("crystal_source") || path.contains("cluster_source");
    }

    private static boolean isCrystalBlockPath(String path) {
        return path.endsWith("_block") || path.startsWith("block_of_")
                || path.contains("crystal_block");
    }

    /** 1.0x..4.0x, represented as permille and averaged across active channels. */
    private int growthEfficiencyPermille() {
        long total = 0;
        int active = 0;
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            ItemStack seed = seeds.getItem(slot);
            if (seedConditionStatus(seed) != 1) continue;
            PlantDefinition plant = resolvePlant(seed);
            int efficiency = plant != null && plant.crystalRecipe() == null && plant.condition() == ConditionKind.CRYSTAL
                    ? bestCrystalSubstrateEfficiency(plant.conditionPlant()) : 1_000;
            total += Math.max(1_000, efficiency);
            active++;
        }
        return active == 0 ? 1_000 : Mth.clamp((int) (total / active), 1_000, 4_000);
    }

    private int bestCrystalSubstrateEfficiency(Block cluster) {
        int best = 0;
        for (int slot = 0; slot < conditions.getContainerSize(); slot++) {
            best = Math.max(best, crystalSubstrateEfficiency(cluster, conditions.getItem(slot)));
        }
        return best;
    }

    private static int crystalSubstrateEfficiency(Block cluster, ItemStack condition) {
        if (!matchesCrystalCondition(cluster, condition)) return 0;
        Block substrate = Block.byItem(condition.getItem());
        String path = BuiltInRegistries.BLOCK.getKey(substrate).getPath()
                .toLowerCase(java.util.Locale.ROOT);
        if (isCrystalMotherPath(path)) {
            if (path.contains("damaged")) return 1_000;
            if (path.contains("chipped")) return 2_000;
            if (path.contains("flawed")) return 3_000;
            if (path.contains("flawless") || path.contains("pristine")
                    || path.contains("perfect")) return 4_000;
            return 4_000;
        }
        int blocks = Mth.clamp(condition.getCount(), 1, 64);
        return 1_000 + (blocks - 1) * 3_000 / 63;
    }

    private boolean matchesBushCondition(Block plant, BlockState substrate) {
        if (plant instanceof CropBlock && !overridesCropSubstrate(plant)) {
            return isDirtLike(substrate);
        }
        return mayPlantOn(plant, substrate);
    }

    private static boolean overridesCropSubstrate(Block plant) {
        Class<?> type = plant.getClass();
        while (type != null && type != CropBlock.class) {
            try {
                type.getDeclaredMethod("mayPlaceOn", BlockState.class, BlockGetter.class, BlockPos.class);
                return true;
            } catch (NoSuchMethodException ignored) {
                type = type.getSuperclass();
            }
        }
        return false;
    }

    private boolean mayPlantOn(Block plant, BlockState substrate) {
        if (level == null) return false;
        Class<?> type = plant.getClass();
        while (type != null && Block.class.isAssignableFrom(type)) {
            try {
                Method method = type.getDeclaredMethod(
                        "mayPlaceOn", BlockState.class, BlockGetter.class, BlockPos.class);
                method.setAccessible(true);
                Object result = method.invoke(plant, substrate, level, worldPosition.above());
                if (result instanceof Boolean allowed) return allowed;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Continue with a conservative dirt-like fallback below.
            }
            type = type.getSuperclass();
        }
        return isDirtLike(substrate);
    }

    private static boolean isDirtLike(BlockState state) {
        return state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.PODZOL)
                || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.MYCELIUM)
                || state.is(Blocks.FARMLAND) || state.is(Blocks.MUD);
    }

    private static boolean isSandLike(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND);
    }

    private FakePlayer fakePlayer(ServerLevel level) {
        UUID id = owner == null ? UUID.nameUUIDFromBytes(
                ("recursivecraft:farm:" + worldPosition.asLong())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)) : owner;
        FakePlayer fake = FakePlayerFactory.get(level, new GameProfile(id, "AutoFarm"));
        fake.setPos(worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5);
        return fake;
    }

    private boolean hasPower(IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededAe = amount - fromFe;
        if (neededAe <= 0) return true;
        return grid.getEnergyService().extractAEPower(
                neededAe, Actionable.SIMULATE, PowerMultiplier.CONFIG) + 0.0001 >= neededAe;
    }

    private void consumePower(IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededAe = amount - fromFe;
        lastFeUsed = fromFe;
        lastAeUsed = (int) Math.ceil(neededAe);
        lastEnergySource = fromFe > 0 && neededAe > 0 ? EnergySource.HYBRID
                : fromFe > 0 ? EnergySource.FE : neededAe > 0 ? EnergySource.AE : EnergySource.NONE;
        energy.consume(fromFe);
        dev.recursivecraft.runtime.AePowerTelemetry.feUsed(this, fromFe);
        if (neededAe > 0) {
            dev.recursivecraft.runtime.AePowerTelemetry.extract(this, grid.getEnergyService(),
                    neededAe, Actionable.MODULATE, PowerMultiplier.CONFIG);
        }
    }

    private int countUpgrade(Predicate<ItemStack> test) {
        int count = 0;
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack stack = upgrades.getItem(slot);
            if (test.test(stack)) count += stack.getCount();
        }
        return Mth.clamp(count, 0, CARD_LIMIT);
    }

    private boolean isSpeedCard(ItemStack stack) {
        return TieredUpgradeCards.isSpeed(stack);
    }

    private int installedSpeedCards() {
        return TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.SPEED);
    }
    private int installedFortuneCards() {
        return TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.FORTUNE);
    }
    private int installedEfficiencyCards() {
        return countUpgrade(stack -> stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get()));
    }
    private int effectiveEnergyCost() {
        return Math.max(62, energyPerHarvest() >> installedEfficiencyCards());
    }

    private int supportedSeedCount() {
        int count = 0;
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            ItemStack seed = seeds.getItem(slot);
            if (seedConditionStatus(seed) == 1) count++;
        }
        return count;
    }

    private int unsupportedSeedCount() {
        int count = 0;
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            ItemStack seed = seeds.getItem(slot);
            if (!seed.isEmpty() && resolvePlant(seed) == null) count++;
        }
        return count;
    }

    private int conditionBlockedSeedCount() {
        int count = 0;
        for (int slot = 0; slot < SEED_SLOTS; slot++) {
            int state = seedConditionStatus(seeds.getItem(slot));
            if (state == -2 || state == -3) count++;
        }
        return count;
    }

    private boolean canBuffer(List<ItemStack> drops) {
        return outputBuffer.size() + drops.size() < MAX_BUFFER_STACKS;
    }

    private void enqueue(ItemStack incoming) {
        ItemStack remaining = incoming.copy();
        for (ItemStack existing : outputBuffer) {
            if (!ItemStack.isSameItemSameComponents(existing, remaining)) continue;
            int moved = Math.min(remaining.getCount(), existing.getMaxStackSize() - existing.getCount());
            existing.grow(moved);
            remaining.shrink(moved);
            if (remaining.isEmpty()) return;
        }
        while (!remaining.isEmpty() && outputBuffer.size() < MAX_BUFFER_STACKS) {
            int moved = Math.min(remaining.getCount(), remaining.getMaxStackSize());
            outputBuffer.add(remaining.copyWithCount(moved));
            remaining.shrink(moved);
        }
    }

    private boolean flushBuffer(IGrid grid) {
        int visited = 0;
        for (int index = 0; index < outputBuffer.size() && visited++ < flushStacksPerTick();) {
            ItemStack stack = outputBuffer.get(index);
            boolean protect=hasSeedRetentionCard();
            if(protect)retention.retain(stack,seeds);
            if(stack.isEmpty()){outputBuffer.remove(index);continue;}
            long available=retention.exportable(stack,seeds,protect);
            if(available==0){index++;continue;}
            long inserted = AeStorageAccess.insert(
                    grid, stack, available, false, IActionSource.empty());
            if (inserted <= 0) return false;
            stack.shrink((int)inserted);
            if(stack.isEmpty())outputBuffer.remove(index);else index++;
            if(inserted<available){setChanged();return false;}
        }
        setChanged();
        return true;
    }

    /**
     * 每刻最多回传 AE 的产出组数：{@value #FLUSH_STACKS_PER_TICK} × **加速卡加成**
     * （{@code 1 << 加速卡数}，与生长提速用的是同一个倍率）。逻辑矩阵加成留给自动合成里的工作机器。
     */
    public int flushStacksPerTick() {
        return FLUSH_STACKS_PER_TICK * (1 << Math.min(20, installedSpeedCards()));
    }

    private long bufferedItemCount() {
        long amount = 0;
        for (ItemStack stack : outputBuffer) amount += stack.getCount();
        return amount;
    }

    public void dropContents(ServerLevel level) {
        for (ItemStack stack : harvestDrops) Block.popResource(level, worldPosition, stack.copy());
        harvestDrops.clear();
        harvestSeeds.clear();
        for (ItemStack stack : outputBuffer) Block.popResource(level, worldPosition, stack.copy());
        outputBuffer.clear();
        dropContainer(level, seeds);
        dropContainer(level, conditions);
        dropContainer(level, upgrades);
        dropContainer(level, retention.reserves);
        setChanged();
    }

    private void dropContainer(ServerLevel level, SimpleContainer container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.removeItemNoUpdate(slot);
            if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack);
        }
    }

    private void setStatus(FarmStatus next) {
        if (status == next) return;
        status = next;
        setChanged();
    }

    private void sync() {
        setChanged();
        if (level != null) level.sendBlockUpdated(
                worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private static int clampLong(long value) {
        return (int) Mth.clamp(value, 0L, Integer.MAX_VALUE);
    }

    @Override public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.auto_farm");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new AutoFarmMenu(containerId, inventory, this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        plantCache.clear();
        harvestSeeds.clear();
        harvestDrops.clear();
        for (var value : tag.getList("pending_harvest_seeds", Tag.TAG_COMPOUND))
            ItemStack.parse(registries, value).filter(stack -> !stack.isEmpty()).ifPresent(harvestSeeds::addLast);
        for (var value : tag.getList("pending_harvest_drops", Tag.TAG_COMPOUND))
            ItemStack.parse(registries, value).filter(stack -> !stack.isEmpty()).ifPresent(harvestDrops::addLast);
        harvestMultiplier = Mth.clamp(tag.getInt("harvest_multiplier"), 1, 16);
        harvestSeedOutputEnabled = !tag.contains("harvest_seed_output",Tag.TAG_BYTE) || tag.getBoolean("harvest_seed_output");
        retention.load(tag.getCompound("seed_retention"),registries);
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.contains("network_dimension", Tag.TAG_STRING)
                && tag.contains("network_position", Tag.TAG_LONG)) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("network_dimension"));
            if (dimension != null) networkAnchor = GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(tag.getLong("network_position")));
        } else networkAnchor = null;
        running = tag.getBoolean("running");
        outputSettings.load(tag);
        visualMode = tag.contains("work_visual_mode", Tag.TAG_INT)
                ? Mth.clamp(tag.getInt("work_visual_mode"), 0, 2) : MachineWorkAnimation.STOPPED;
        status = FarmStatus.values()[Mth.clamp(tag.getInt("status"), 0, FarmStatus.values().length - 1)];
        lastEnergySource = EnergySource.values()[Mth.clamp(
                tag.getInt("last_energy_source"), 0, EnergySource.values().length - 1)];
        lastFeUsed = tag.getInt("last_fe_used");
        lastAeUsed = tag.getInt("last_ae_used");
        totalHarvests = tag.getLong("total_harvests");
        lastVisualCompletion = totalHarvests;
        if (tag.contains("cycle_progress")) {
            cycleProgress = Mth.clamp(tag.getInt("cycle_progress"), 0, growthTicks() * 2);
        } else {
            int[] storedGrowth = tag.getIntArray("growth");
            for (int value : storedGrowth) cycleProgress = Math.max(cycleProgress, value);
            cycleProgress = Mth.clamp(cycleProgress, 0, growthTicks() * 2);
        }
        hologramSlot = tag.contains("hologram_slot") ? tag.getInt("hologram_slot") : -1;
        hologramStage = Mth.clamp(tag.getInt("hologram_stage"), 0, 3);
        hologramStateId = tag.contains("hologram_state")
                ? tag.getInt("hologram_state") : Block.getId(Blocks.AIR.defaultBlockState());
        energy.setEnergy(tag.getInt("energy"));
        if (tag.contains("water", Tag.TAG_COMPOUND)) water.readFromNBT(registries, tag.getCompound("water"));
        loadContainer(tag, "seeds", seeds, registries);
        loadContainer(tag, "conditions", conditions, registries);
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"upgrades",upgrades,registries,true);
        else loadContainer(tag, "upgrades", upgrades, registries);
        if (tag.contains("bed_states")) {
            int[] states = tag.getIntArray("bed_states");
            java.util.Arrays.fill(bedStateIds,0);
            System.arraycopy(states,0,bedStateIds,0,Math.min(states.length,SEED_SLOTS));
            bedProgress = Mth.clamp(tag.getInt("bed_progress"),0,growthTicks());
            growingBedMask = tag.getInt("bed_mask") & 0xFFFF;
        }
        if (tag.contains("output_buffer", Tag.TAG_LIST)) {
            outputBuffer.clear();
            ListTag buffer = tag.getList("output_buffer", Tag.TAG_COMPOUND);
            for (int index = 0; index < buffer.size() && index < MAX_BUFFER_STACKS; index++) {
                ItemStack.parse(registries, buffer.getCompound(index)).ifPresent(stack -> {
                    if (!stack.isEmpty()) outputBuffer.add(stack);
                });
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag pendingSeeds = new ListTag();
        for (ItemStack stack : harvestSeeds) pendingSeeds.add(stack.save(registries));
        tag.put("pending_harvest_seeds", pendingSeeds);
        ListTag pendingDrops = new ListTag();
        for (ItemStack stack : harvestDrops) pendingDrops.add(stack.save(registries));
        tag.put("pending_harvest_drops", pendingDrops);
        tag.putInt("harvest_multiplier", harvestMultiplier);
        tag.putBoolean("harvest_seed_output",harvestSeedOutputEnabled);
        tag.put("seed_retention",retention.save(registries));
        if (owner != null) tag.putUUID("owner", owner);
        if (networkAnchor != null) {
            tag.putString("network_dimension", networkAnchor.dimension().location().toString());
            tag.putLong("network_position", networkAnchor.pos().asLong());
        }
        tag.putBoolean("running", running);
        outputSettings.save(tag);
        tag.putInt("status", status.ordinal());
        tag.putInt("last_energy_source", lastEnergySource.ordinal());
        tag.putInt("last_fe_used", lastFeUsed);
        tag.putInt("last_ae_used", lastAeUsed);
        tag.putLong("total_harvests", totalHarvests);
        tag.putInt("cycle_progress", cycleProgress);
        tag.putInt("hologram_slot", hologramSlot);
        tag.putInt("hologram_stage", hologramStage);
        tag.putInt("hologram_state", hologramStateId);
        tag.putInt("energy", energy.getEnergyStored());
        tag.put("water", water.writeToNBT(registries, new CompoundTag()));
        saveContainer(tag, "seeds", seeds, registries);
        saveContainer(tag, "conditions", conditions, registries);
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        ListTag buffer = new ListTag();
        for (ItemStack stack : outputBuffer) buffer.add(stack.save(registries));
        tag.put("output_buffer", buffer);
    }

    private static void loadContainer(
            CompoundTag root, String key, SimpleContainer container, HolderLookup.Provider registries) {
        if (!root.contains(key, Tag.TAG_LIST)) return;
        container.removeAllItems();
        ListTag list = root.getList(key, Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            int slot = entry.getInt("slot");
            if (slot < 0 || slot >= container.getContainerSize()) continue;
            ItemStack.parse(registries, entry.getCompound("stack"))
                    .ifPresent(stack -> container.setItem(slot, stack));
        }
    }

    private static void saveContainer(
            CompoundTag root, String key, SimpleContainer container, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("slot", slot);
            entry.put("stack", stack.save(registries));
            list.add(entry);
        }
        root.put(key, list);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("bed_states", bedStateIds);
        tag.putInt("bed_progress", bedProgress);
        tag.putInt("bed_mask", growingBedMask);
        tag.putInt("work_visual_mode", running ? visualMode : MachineWorkAnimation.STOPPED);
        tag.putBoolean("running", running);
        outputSettings.save(tag);
        tag.putInt("status", status.ordinal());
        tag.putInt("hologram_slot", hologramSlot);
        tag.putInt("hologram_stage", hologramStage);
        tag.putInt("hologram_state", hologramStateId);
        saveContainer(tag, "seeds", seeds, registries);
        saveContainer(tag, "conditions", conditions, registries);
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        tag.put("seed_retention",retention.save(registries));
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public enum FarmStatus {
        UNBOUND, IDLE, RUNNING, NO_SEEDS, UNSUPPORTED_SEED, PAUSED_CONDITION,
        PAUSED_NETWORK, PAUSED_STORAGE, PAUSED_WATER, PAUSED_POWER
    }

    public enum EnergySource { NONE, FE, AE, HYBRID }

    private enum ConditionKind { NONE, DIRT, SAND, SUGAR_CANE, BAMBOO, WATER, END_STONE, BUSH, CRYSTAL }

    private record PlantDefinition(
            BlockState state,
            Item directOutput,
            int minDirectCount,
            int maxDirectCount,
            Block conditionPlant,
            ConditionKind condition,
            TreeDefinition tree, CrystalGrowingRecipe crystalRecipe) {
        PlantDefinition(BlockState state, Item output, int minimum, int maximum, Block conditionPlant,
                        ConditionKind condition, TreeDefinition tree) {
            this(state, output, minimum, maximum, conditionPlant, condition, tree, null);
        }
        static PlantDefinition direct(
                Item item, int minimum, int maximum, Block conditionPlant, ConditionKind condition) {
            return new PlantDefinition(
                    Blocks.AIR.defaultBlockState(), item, minimum, maximum, conditionPlant, condition, null);
        }

        static PlantDefinition tree(TreeDefinition tree, Block conditionPlant, ConditionKind condition) {
            return new PlantDefinition(
                    Blocks.AIR.defaultBlockState(), null, 0, 0, conditionPlant, condition, tree);
        }
    }

    private record TreeDefinition(Block log, @Nullable Block leaves) { }

    private final class FarmEnergyStorage implements IEnergyStorage {
        private int stored;
        @Override public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(Math.max(0, maxReceive), energyCapacity() - stored);
            if (!simulate && accepted > 0) {
                stored += accepted;
                AutoFarmBlockEntity.this.setChanged();
            }
            if (!simulate && accepted > 0) dev.recursivecraft.runtime.AePowerTelemetry.feInput(AutoFarmBlockEntity.this, accepted);
            return accepted;
        }
        @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return energyCapacity(); }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return true; }
        void consume(int amount) { stored = Math.max(0, stored - amount); }
        void setEnergy(int amount) { stored = Mth.clamp(amount, 0, energyCapacity()); }
    }
}
