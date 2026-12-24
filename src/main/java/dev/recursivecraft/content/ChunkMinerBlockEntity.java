package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import com.mojang.authlib.GameProfile;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Persistent top-down scanner. One X/Z column is spread across twenty active
 * server ticks, so the configured speed cannot cause a single-tick world spike.
 */
public final class ChunkMinerBlockEntity extends BlockEntity implements MenuProvider {
    public static final int MAX_RANGE_RADIUS = 4;
    /** FE 缓存容量。原值 10000000，配置默认 20000000（2 倍）。 */
    public static int energyCapacity() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineMinerEnergyCapacity();
    }
    /** 每破坏一格耗电（FE）。成本类数值，默认维持原值 200。 */
    public static int energyPerBlock() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineMinerEnergyPerBlock();
    }
    /** 扫完一列所需刻数。原值 20，配置默认 10（速度 2 倍）。 */
    public static int columnTicks() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineMinerColumnTicks();
    }
    /** 每刻最多开采方块数。原值 4，配置默认 8（2 倍）。 */
    public static int minedBlocksPerTick() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineMinerBlocksPerTick();
    }
    private static final long MAX_WORK_NANOS_PER_TICK = 2_000_000L;
    /**
     * 每刻最多回传 AE 的产出组数：配置基准 × **加速卡加成**（{@code 1 << 加速卡数}，与「采矿速度」
     * 用的是同一个倍率）。本模组自己的机器吃加速卡，逻辑矩阵加成留给自动合成里的工作机器。
     */
    public int flushStacksPerTick() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineMinerFlushStacks()
                * (1 << Math.min(20, installedSpeedCards()));
    }
    private static final int MAX_BUFFER_STACKS = 4_096;
    /** 升级槽只有 2 格，加速/增收按卡片等级生效，其他卡保留原堆叠（见 {@link #CARD_LIMIT}）。 */
    public static final int UPGRADE_SLOTS = 2;

    /** 同一种卡最多生效 / 堆叠的数量。 */
    public static final int CARD_LIMIT = ModContent.UPGRADE_CARD_LIMIT;
    /**
     * 方块过滤的容量。
     *
     * <p>界面是「自适应框 + 滚动条」（skill §14.1：一屏 9 列 × 3 行 = 27 格，超出滚轮按整行翻），
     * 所以容器得比一屏大：原值 9 是固定九宫格时代的数。过滤项是**虚拟标记**，多存几个不占物品栏。
     */
    public static final int FILTER_SLOTS = 64;
    private static final ResourceLocation AE_SPEED_CARD = ResourceLocation.fromNamespaceAndPath("ae2", "speed_card");
    private static final TagKey<Block> BLACKLIST = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(RecursiveCraftMod.MOD_ID, "chunk_miner_blacklist"));

    private UUID owner;
    private GlobalPos networkAnchor;
    private int minChunkX;
    private int maxChunkX;
    private int minChunkZ;
    private int maxChunkZ;
    private int minY = -64;
    private int maxY = 319;
    private int cursorChunkX;
    private int cursorChunkZ;
    private int cursorLocalX;
    private int cursorLocalZ;
    private int cursorY = 319;
    private int columnTick;
    private long minedBlocks;
    private long skippedFiltered;
    private long skippedProtected;
    private boolean running;
    private final MachineWorkAnimation workAnimation = new MachineWorkAnimation(12);
    private final SingularityAnimation singularityAnimation = new SingularityAnimation();
    private int lastMinedVisualState;
    private int visualMode = MachineWorkAnimation.STOPPED;
    private long lastVisualCompletion;
    private long nextVisualPulseTick;
    private static final int WORK_MODE_EVENT = 91, WORK_PULSE_EVENT = 92;
    private boolean previewVisible = true;
    /**
     * 自动回传：开（默认）= 产物照常回传 AE；关 = 产物只往机内缓存里堆，等重新打开再回传。
     *
     * <p>就是「待回传产物」卡片右上角那颗开关。默认值与「本模组机器无条件回传」的老口径一致，
     * 所以老存档读进来照旧是开着的。
     */
    private boolean autoFlush = true;
    private MinerStatus status = MinerStatus.UNBOUND;
    private EnergySource lastEnergySource = EnergySource.NONE;
    private int lastFeUsed;
    private int lastAeUsed;
    /**
     * 最近一次取电时 AE 网络里的存量 / 容量。
     *
     * <p>AE 侧没有「机器自己的缓冲」，能读的只有网络的能量服务，所以量槽画的是**网络存量**；
     * 长期不取电（停机）时保留最后一次读数，和 {@code lastFeUsed} 同一套口径。
     */
    private long lastAeStored;
    private long lastAeCapacity;
    private final MinerEnergyStorage energy = new MinerEnergyStorage();
    private int speedCardCount;
    private int fortuneCardCount;
    private int silkCardCount;
    private int efficiencyCardCount;
    private Set<Block> cachedFilterBlocks = Set.of();
    private final SimpleContainer upgrades = watchedContainer(UPGRADE_SLOTS);
    private final SimpleContainer filters = watchedContainer(FILTER_SLOTS);
    private FilterMode filterMode = FilterMode.BLACKLIST;
    private final ArrayDeque<ItemStack> outputBuffer = new ArrayDeque<>();
    private long bufferedItems;
    private int forcedTargetX = Integer.MIN_VALUE;
    private int forcedTargetZ = Integer.MIN_VALUE;
    private boolean homeTicket;
    private int miningHologramStateId = Block.getId(Blocks.AIR.defaultBlockState());
    private boolean miningHologramVisible = true;
    private long lastMiningHologramSyncTick = Long.MIN_VALUE;
    private long lastBreakEffectTick = Long.MIN_VALUE;
    private IGrid cachedGrid;
    private long nextNetworkResolveTick;

    private final ContainerData menuData = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> minChunkX;
                case 1 -> maxChunkX;
                case 2 -> minChunkZ;
                case 3 -> maxChunkZ;
                case 4 -> minY;
                case 5 -> maxY;
                case 6 -> running ? 1 : 0;
                case 7 -> status.ordinal();
                case 8 -> energy.getEnergyStored();
                case 9 -> energy.getMaxEnergyStored();
                case 10 -> cursorChunkX;
                case 11 -> cursorChunkZ;
                case 12 -> cursorLocalX;
                case 13 -> cursorLocalZ;
                case 14 -> cursorY;
                case 15 -> completedColumns();
                case 16 -> totalColumns();
                case 17 -> previewVisible ? 1 : 0;
                case 18 -> lastEnergySource.ordinal();
                case 19 -> lastFeUsed;
                case 20 -> lastAeUsed;
                case 21 -> installedSpeedCards();
                case 22 -> installedFortuneCards();
                case 23 -> installedSilkCards();
                case 24 -> installedEfficiencyCards();
                case 25 -> filterMode.ordinal();
                case 26 -> clampLong(minedBlocks);
                case 27 -> outputBuffer.size();
                case 28 -> clampLong(bufferedItems);
                case 29 -> effectiveEnergyPerBlock();
                case 30 -> 1 << installedSpeedCards();
                case 31 -> clampLong(skippedFiltered);
                case 32 -> clampLong(skippedProtected);
                case 33 -> miningHologramVisible ? 1 : 0;
                case 34 -> autoFlush ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return ChunkMinerMenu.DATA_COUNT;
        }
    };

    public ChunkMinerBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.CHUNK_MINER_ENTITY.get(), pos, state);
        cursorY = maxY;
    }

    public IEnergyStorage energyStorage() {
        return energy;
    }

    SimpleContainer upgrades() {
        return upgrades;
    }

    SimpleContainer filters() {
        return filters;
    }

    private SimpleContainer watchedContainer(int size) {
        SimpleContainer container = new SimpleContainer(size);
        container.addListener(ignored -> {
            if (container == upgrades) refreshUpgradeCache();
            if (container == filters) refreshFilterCache();
            setChanged();
            if (level != null && !level.isClientSide) sync();
        });
        return container;
    }

    ContainerData menuData() {
        return menuData;
    }

    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        networkAnchor = anchor;
        invalidateNetworkCache();
        owner = player.getUUID();
        status = MinerStatus.IDLE;
        sync();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        running = false;
        networkAnchor = null;
        invalidateNetworkCache();
        status = MinerStatus.UNBOUND;
        releaseTickets();
        sync();
        return true;
    }

    public boolean configureRange(Player player, int firstX, int secondX, int firstZ, int secondZ) {
        if (!canConfigure(player)) return false;
        int newMinX = Mth.clamp(Math.min(firstX, secondX), -MAX_RANGE_RADIUS, MAX_RANGE_RADIUS);
        int newMaxX = Mth.clamp(Math.max(firstX, secondX), -MAX_RANGE_RADIUS, MAX_RANGE_RADIUS);
        int newMinZ = Mth.clamp(Math.min(firstZ, secondZ), -MAX_RANGE_RADIUS, MAX_RANGE_RADIUS);
        int newMaxZ = Mth.clamp(Math.max(firstZ, secondZ), -MAX_RANGE_RADIUS, MAX_RANGE_RADIUS);
        minChunkX = newMinX;
        maxChunkX = newMaxX;
        minChunkZ = newMinZ;
        maxChunkZ = newMaxZ;
        resetCursor();
        sync();
        return true;
    }

    public boolean adjustMinY(Player player, int delta) {
        if (!canConfigure(player) || level == null) return false;
        minY = Mth.clamp(minY + delta, level.getMinBuildHeight(), maxY);
        resetCursor();
        sync();
        return true;
    }

    public boolean adjustMaxY(Player player, int delta) {
        if (!canConfigure(player) || level == null) return false;
        maxY = Mth.clamp(maxY + delta, minY, level.getMaxBuildHeight() - 1);
        resetCursor();
        sync();
        return true;
    }

    public boolean toggleRunning(Player player) {
        if (!canConfigure(player)) return false;
        if (running) {
            running = false;
            status = networkAnchor == null ? MinerStatus.UNBOUND : MinerStatus.IDLE;
            releaseTickets();
        } else {
            if (networkAnchor == null) {
                status = MinerStatus.UNBOUND;
                sync();
                return false;
            }
            if (status == MinerStatus.COMPLETE) resetCursor();
            running = true;
            status = MinerStatus.RUNNING;
        }
        sync();
        return true;
    }

    public boolean resetProgress(Player player) {
        if (!canConfigure(player)) return false;
        boolean resume = running;
        releaseTickets();
        resetCursor();
        running = resume;
        status = networkAnchor == null ? MinerStatus.UNBOUND
                : running ? MinerStatus.RUNNING : MinerStatus.IDLE;
        sync();
        return true;
    }

    public boolean togglePreview(Player player) {
        if (!canConfigure(player)) return false;
        previewVisible = !previewVisible;
        sync();
        return true;
    }

    public boolean toggleMiningHologram(Player player) {
        if (!canConfigure(player)) return false;
        miningHologramVisible = !miningHologramVisible;
        sync();
        return true;
    }

    public boolean toggleFilterMode(Player player) {
        if (!canConfigure(player)) return false;
        filterMode = filterMode == FilterMode.BLACKLIST ? FilterMode.WHITELIST : FilterMode.BLACKLIST;
        sync();
        return true;
    }

    public boolean toggleAutoFlush(Player player) {
        if (!canConfigure(player)) return false;
        autoFlush = !autoFlush;
        sync();
        return true;
    }

    public boolean acceptsUpgrade(ItemStack stack) {
        return isSpeedCard(stack)
                || TieredUpgradeCards.isFortune(stack)
                || stack.is(ModContent.SILK_TOUCH_CARD.get())
                || stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get());
    }

    public boolean acceptsFilter(ItemStack stack) {
        return !stack.isEmpty() && Block.byItem(stack.getItem()) != Blocks.AIR;
    }

    /**
     * 拼音搜索点选：把某个方块加进过滤槽。黑/白名单共用同一份列表，模式由 {@link #filterMode}
     * 决定，所以这里只负责入列、不区分模式。已存在或列表已满时返回 {@code false}。
     */
    public boolean addFilterBlock(Player player, ItemStack stack) {
        if (!canConfigure(player) || !acceptsFilter(stack)) return false;
        ItemStack single = stack.copyWithCount(1);
        for (int slot = 0; slot < filters.getContainerSize(); slot++) {
            if (ItemStack.isSameItemSameComponents(filters.getItem(slot), single)) return false;
        }
        for (int slot = 0; slot < filters.getContainerSize(); slot++) {
            if (!filters.getItem(slot).isEmpty()) continue;
            filters.setItem(slot, single);
            sync();
            return true;
        }
        return false;
    }

    /**
     * 过滤列表的只读快照，供界面把它**渲染成列表**而不是可交互槽位。
     *
     * <p>过滤项是「搜索点选」产生的虚拟标记（不消耗玩家物品），因此**绝不能**让玩家像槽位那样
     * 取走——那等于凭空刷物品。所以过滤列表不进 `Menu` 的 `Slot`，只通过这个只读视图同步到客户端。
     */
    public java.util.List<ItemStack> filterStacks() {
        java.util.List<ItemStack> values = new java.util.ArrayList<>(FILTER_SLOTS);
        for (int slot = 0; slot < filters.getContainerSize(); slot++) {
            ItemStack stack = filters.getItem(slot);
            if (!stack.isEmpty()) values.add(stack.copyWithCount(1));
        }
        return values;
    }

    /**
     * 界面「待回传产物」那一栏的**渲染快照**：产出缓存的前 {@code limit} 组，写成 {@code id=数量}。
     *
     * <p>它只负责「画什么」：格子不进 {@code Menu} 的槽位（槽位能被取走，而这里要的是
     * 服务端逐次复核的取出），所以取物另走 {@link #pickUpBufferedOutput}，由
     * {@code ChunkMinerPayloads.TakeOutput} 触发。格式沿用自动种植站 {@code cacheSnapshot} 的写法。
     */
    public java.util.List<String> outputSnapshot(int limit) {
        if (outputBuffer.isEmpty() || limit <= 0) return java.util.List.of();
        java.util.List<String> entries = new java.util.ArrayList<>(Math.min(limit, outputBuffer.size()));
        // outputBuffer 是 ArrayDeque（按 FIFO 出队），只能迭代取前 N 个，没有按位取的 get。
        for (ItemStack stack : outputBuffer) {
            if (entries.size() >= limit) break;
            entries.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem())
                    + "=" + stack.getCount());
        }
        return entries;
    }

    /**
     * 从产出缓存里**拿起**一组（界面点那一格），逻辑照**原版槽位**：物品先上光标，
     * 玩家再自己点物品栏放下 —— 不做「一键进背包」。
     *
     * <p>与 {@code AbstractContainerMenu} 的原版取出对齐：
     * <ul>
     *   <li>手上空 → 左键拿**一整组**、右键拿**一半**（原版右键盘是 {@code (n+1)/2}）；</li>
     *   <li>手上已经拿着**同一种**物品 → 往光标上叠，叠到堆叠上限为止；</li>
     *   <li>手上拿着**别的东西**、或光标已经叠满 → 这一下什么都不做（原版也是拒绝，不硬塞）。</li>
     * </ul>
     *
     * @param index 按缓存顺序的下标，与 {@link #outputSnapshot} 的排列一致
     * @param half  true = 右键（拿一半）
     * @return 实际上了光标的那些；什么都没拿到返回空
     */
    public ItemStack pickUpBufferedOutput(ServerPlayer player, int index, boolean half) {
        if (player == null || index < 0) return ItemStack.EMPTY;
        var menu = player.containerMenu;
        if (menu == null) return ItemStack.EMPTY;
        ItemStack offered = bufferedAt(index);
        if (offered.isEmpty()) return ItemStack.EMPTY;
        ItemStack carried = menu.getCarried();
        // 手上有别的种类 = 原版里的"不匹配"，这一下不吃（既不取也不丢）
        if (!carried.isEmpty() && !ItemStack.isSameItemSameComponents(carried, offered)) {
            return ItemStack.EMPTY;
        }
        int room = offered.getMaxStackSize() - carried.getCount();
        if (room <= 0) return ItemStack.EMPTY;
        int want = half ? (offered.getCount() + 1) / 2 : offered.getCount();
        ItemStack taken = takeBufferedAt(index, Math.min(want, room));
        if (taken.isEmpty()) return ItemStack.EMPTY;
        if (carried.isEmpty()) menu.setCarried(taken);
        else carried.grow(taken.getCount());
        menu.broadcastChanges();
        return taken;
    }

    /** 缓存里第 {@code index} 组（只读，不改动）。 */
    private ItemStack bufferedAt(int index) {
        int seen = 0;
        for (ItemStack stack : outputBuffer) {
            if (seen++ == index) return stack;
        }
        return ItemStack.EMPTY;
    }

    /**
     * **Shift + 点击**：原版槽位的「快捷转移」—— 整组直接进玩家背包，塞不下掉在脚边。
     *
     * <p>它是原版那三种手势里的第三种（另两种见 {@link #pickUpBufferedOutput}）：
     * 左键整组 / 右键一半上光标、Shift 快捷转移；原版的 Shift 不看左右键，两个键等价。
     */
    public ItemStack quickMoveBufferedOutput(ServerPlayer player, int index) {
        if (player == null || index < 0) return ItemStack.EMPTY;
        ItemStack offered = bufferedAt(index);
        if (offered.isEmpty()) return ItemStack.EMPTY;
        // 原版 QuickMove 的口径是「装不下 = 这一下什么都不做」（物品留在原槽里，不会掉地上），
        // 所以先算清楚有没有整组的空间，再决定动不动。
        if (inventoryRoom(player, offered) < offered.getCount()) return ItemStack.EMPTY;
        ItemStack taken = takeBufferedAt(index, offered.getCount());
        if (taken.isEmpty()) return ItemStack.EMPTY;
        if (!player.getInventory().add(taken)) {
            // 兜底：真出现装不下（上面算漏了），把剩下的放回缓存 —— 绝不凭空吃掉玩家的产出
            returnBuffered(taken);
            return ItemStack.EMPTY;
        }
        return taken;
    }

    /** 背包还能再塞下多少个这种物品（只算主背包 + 快捷栏 0..35，与原版快捷转移的目标区间一致）。 */
    private static int inventoryRoom(ServerPlayer player, ItemStack stack) {
        int room = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack existing = player.getInventory().getItem(slot);
            if (existing.isEmpty()) room += stack.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(existing, stack)) {
                room += Math.max(0, existing.getMaxStackSize() - existing.getCount());
            }
            if (room >= stack.getCount()) return room;
        }
        return room;
    }

    /** 兜底回滚：把没进背包的那部分放回缓存尾部（顺序与 {@link #outputSnapshot} 一致）。 */
    private void returnBuffered(ItemStack stack) {
        if (stack.isEmpty()) return;
        outputBuffer.addLast(stack.copy());
        bufferedItems += stack.getCount();
        setChanged();
        sync();
    }

    /**
     * 从第 {@code index} 组里扣掉 {@code amount} 个（可能只扣一半，剩下的留在原位）。
     *
     * <p>{@code ArrayDeque} 没有按下标改的接口，所以整条重建成 {@code ArrayList} 再写回去 ——
     * 迭代顺序就是 {@link #outputSnapshot} 的排列顺序，重建后顺序不变。
     */
    private ItemStack takeBufferedAt(int index, int amount) {
        if (amount <= 0) return ItemStack.EMPTY;
        java.util.List<ItemStack> list = new java.util.ArrayList<>(outputBuffer);
        if (index >= list.size()) return ItemStack.EMPTY;
        ItemStack stack = list.get(index);
        int taken = Math.min(amount, stack.getCount());
        if (taken <= 0) return ItemStack.EMPTY;
        if (taken >= stack.getCount()) list.remove(index);
        else list.set(index, stack.copyWithCount(stack.getCount() - taken));
        outputBuffer.clear();
        outputBuffer.addAll(list);
        bufferedItems = Math.max(0, bufferedItems - taken);
        setChanged();
        sync();
        return stack.copyWithCount(taken);
    }

    /** 最近一帧读数：AE 网络存量（界面 AE 量槽用，见 {@link #lastAeStored}）。 */
    public int aeStored() {
        return clampLong(lastAeStored);
    }

    /** 最近一帧读数：AE 网络容量。 */
    public int aeCapacity() {
        return clampLong(lastAeCapacity);
    }

    /**
     * 产出缓存里的**物品总数**（界面「缓存」那一格）。
     *
     * <p>走读数包而不是 {@code ContainerData}：菜单同步把它截成 short，4096 组满仓时数值会翻负。
     */
    public int bufferedItemCount() {
        return clampLong(bufferedItems);
    }

    /** 从过滤列表里移除一个方块（黑/白名单共用同一份列表）。 */
    public boolean removeFilterBlock(Player player, ItemStack stack) {
        if (!canConfigure(player) || stack == null || stack.isEmpty()) return false;
        ItemStack single = stack.copyWithCount(1);
        for (int slot = 0; slot < filters.getContainerSize(); slot++) {
            if (!ItemStack.isSameItemSameComponents(filters.getItem(slot), single)) continue;
            filters.setItem(slot, ItemStack.EMPTY);
            compactFilters();
            sync();
            return true;
        }
        return false;
    }

    /** 靠左压实过滤项，让「列表顺序」稳定、不会因为中间挖空而出现空洞。 */
    private void compactFilters() {
        int write = 0;
        for (int read = 0; read < filters.getContainerSize(); read++) {
            ItemStack stack = filters.getItem(read);
            if (stack.isEmpty()) continue;
            if (write != read) {
                filters.setItem(write, stack);
                filters.setItem(read, ItemStack.EMPTY);
            }
            write++;
        }
    }

    public boolean canInstallUpgrade(ItemStack stack) {
        if (!acceptsUpgrade(stack)) return false;
        if (TieredUpgradeCards.isFortune(stack)) return installedSilkCards() == 0;
        if (stack.is(ModContent.SILK_TOUCH_CARD.get())) return installedFortuneCards() == 0;
        return true;
    }

    /** Installs one compatible card without requiring the machine screen. */
    public boolean tryInsertUpgrade(Player player, ItemStack held) {
        if (!canConfigure(player) || !canInstallUpgrade(held)) return false;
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

    private boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    public static void serverTick(Level ignored, BlockPos pos, BlockState state, ChunkMinerBlockEntity miner) {
        if (!(miner.level instanceof ServerLevel level)) return;
        if (!miner.running && miner.outputBuffer.isEmpty()) {
            dev.recursivecraft.runtime.PerformanceWorkScheduler.cancel(miner);
            miner.clearMiningHologram();
            if (miner.homeTicket || miner.forcedTargetX != Integer.MIN_VALUE) miner.releaseTickets();
            miner.updateVisualState(level);
            return;
        }
        dev.recursivecraft.runtime.PerformanceWorkScheduler.submit(miner, () -> {
            if (miner.running && miner.getBlockState().getValue(LargeMachineBlock.FORMED)) miner.ensureTickets(level);
            if (!LargeMachineStructure.ready(level, pos)) return;
            miner.tickServer(level);
            miner.updateVisualState(level);
        });
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, ChunkMinerBlockEntity machine) {
        machine.workAnimation.tick(machine.visualMode);
        machine.singularityAnimation.tick();
    }

    private void updateVisualState(ServerLevel serverLevel) {
        int next = MachineWorkAnimation.mode(running, status == MinerStatus.RUNNING);
        if (next != visualMode) {
            visualMode = next;
            serverLevel.blockEvent(worldPosition, getBlockState().getBlock(), WORK_MODE_EVENT, next);
        }
        long now = serverLevel.getGameTime();
        if (minedBlocks < lastVisualCompletion) lastVisualCompletion = minedBlocks;
        if (minedBlocks != lastVisualCompletion && now >= nextVisualPulseTick) {
            lastVisualCompletion = minedBlocks;
            nextVisualPulseTick = now + 5;
            if (visualMode == MachineWorkAnimation.ACTIVE)
                dev.recursivecraft.network.MachineVisualPayload.send(serverLevel,worldPosition,0,new int[]{lastMinedVisualState});
        }
    }

    @Override
    public boolean triggerEvent(int id, int value) {
        if (id == WORK_MODE_EVENT) {
            if (level != null && level.isClientSide) visualMode = Mth.clamp(value, 0, 2);
            return true;
        }
        if (id == WORK_PULSE_EVENT) {
            if (level != null && level.isClientSide) {
                workAnimation.flash();
            }
            return true;
        }
        return super.triggerEvent(id, value);
    }

    public MachineWorkAnimation workAnimation() { return workAnimation; }
    public SingularityAnimation singularityAnimation() { return singularityAnimation; }
    public void acceptMinedVisual(int state) {
        if (level == null || !level.isClientSide) return;
        workAnimation.flash();
        singularityAnimation.capture(state);
    }
    public int visualMode() { return visualMode; }

    private void tickServer(ServerLevel level) {
        IGrid grid = resolveGrid(level);

        // 自动回传关掉时**连一格都不回传**：产物留在缓存里，重新打开再按原序续传。
        if (autoFlush && grid != null && !outputBuffer.isEmpty()) {
            if (!flushBuffer(grid)) {
                setStatus(MinerStatus.PAUSED_STORAGE);
                if (running) ensureTickets(level);
                return;
            }
        }

        if (!running) {
            clearMiningHologram();
            releaseTickets();
            return;
        }
        if (grid == null) {
            setStatus(networkAnchor == null ? MinerStatus.UNBOUND : MinerStatus.PAUSED_NETWORK);
            ensureTickets(level);
            return;
        }

        ensureTickets(level);
        int absoluteChunkX = homeChunkX() + cursorChunkX;
        int absoluteChunkZ = homeChunkZ() + cursorChunkZ;
        if (!level.hasChunk(absoluteChunkX, absoluteChunkZ)) {
            setStatus(MinerStatus.PAUSED_CHUNK);
            return;
        }

        setStatus(MinerStatus.RUNNING);
        int height = maxY - minY + 1;
        int speedMultiplier = 1 << installedSpeedCards();
        long scaledBudget = (long) height * speedMultiplier + columnTick;
        int scanBudget = (int) Math.min(dev.recursivecraft.config.RecursiveCraftConfig.MINER_SCAN_QUANTUM.get(), scaledBudget / columnTicks());
        columnTick = (int) (scaledBudget % columnTicks());
        long deadline = System.nanoTime() + MAX_WORK_NANOS_PER_TICK;
        BlockPos.MutableBlockPos scanPos = new BlockPos.MutableBlockPos();
        boolean cursorChanged = false;
        int checked = 0;
        int minedThisTick = 0;
        while (scanBudget > 0 && running) {
            if (System.nanoTime() >= deadline) break;
            if (cursorY < minY) {
                advanceColumn();
                cursorChanged = true;
                if (!running) break;
                absoluteChunkX = homeChunkX() + cursorChunkX;
                absoluteChunkZ = homeChunkZ() + cursorChunkZ;
                ensureTickets(level);
                if (!level.hasChunk(absoluteChunkX, absoluteChunkZ)) {
                    setStatus(MinerStatus.PAUSED_CHUNK);
                    return;
                }
            }
            scanPos.set(
                    (absoluteChunkX << 4) + cursorLocalX,
                    cursorY,
                    (absoluteChunkZ << 4) + cursorLocalZ);
            BlockState targetState = level.getBlockState(scanPos);
            MineResult result = targetState.isAir() ? MineResult.SKIPPED
                    : mineOne(level, grid, scanPos.immutable(), targetState);
            if (result == MineResult.NO_POWER) {
                if (cursorChanged) setChanged();
                setStatus(MinerStatus.PAUSED_POWER);
                return;
            }
            if (result == MineResult.BUFFER_FULL) {
                if (cursorChanged) setChanged();
                setStatus(MinerStatus.PAUSED_STORAGE);
                return;
            }
            cursorY--;
            scanBudget--;
            checked++;
            cursorChanged = true;
            if (result == MineResult.MINED && ++minedThisTick >= minedBlocksPerTick()) break;
        }
        if (cursorChanged) setChanged();
    }

    private MineResult mineOne(
            ServerLevel level, IGrid grid, BlockPos target, BlockState state) {
        if (target.equals(worldPosition)) return MineResult.SKIPPED;
        if (networkAnchor != null && networkAnchor.dimension().equals(level.dimension())
                && networkAnchor.pos().equals(target)) return MineResult.SKIPPED;

        if (state.is(BLACKLIST) || filteredOut(state)) {
            skippedFiltered++;
            return MineResult.SKIPPED;
        }
        if (state.getDestroySpeed(level, target) < 0) {
            skippedProtected++;
            return MineResult.SKIPPED;
        }
        BlockEntity targetEntity = level.getBlockEntity(target);
        if (targetEntity != null && !(targetEntity instanceof Container)) {
            // Unknown machine/configuration inventories may contain non-item data.
            // Leave them untouched unless a datapack explicitly replaces this rule later.
            skippedProtected++;
            return MineResult.SKIPPED;
        }
        if (outputBuffer.size() >= MAX_BUFFER_STACKS - 128) return MineResult.BUFFER_FULL;
        int energyCost = effectiveEnergyPerBlock();
        if (!hasPower(grid, energyCost)) return MineResult.NO_POWER;

        FakePlayer fakePlayer = fakePlayer(level);
        fakePlayer.setPos(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5);
        ItemStack tool = new ItemStack(Items.NETHERITE_PICKAXE);
        if (installedSilkCards() > 0) {
            tool.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.SILK_TOUCH), 1);
        }
        fakePlayer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tool);
        BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, target, state, fakePlayer);
        NeoForge.EVENT_BUS.post(breakEvent);
        if (breakEvent.isCanceled()) {
            skippedProtected++;
            return MineResult.SKIPPED;
        }
        consumePower(grid, energyCost);

        List<ItemStack> recovered = new ArrayList<>();
        if (targetEntity instanceof RandomizableContainer lootable) {
            lootable.unpackLootTable(fakePlayer);
        }
        if (targetEntity instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack contents = container.getItem(slot);
                if (!contents.isEmpty()) recovered.add(contents.copy());
            }
            // Clear before evaluating the block drop. This prevents shulker-like
            // blocks from embedding a second copy of the already recovered loot.
            container.clearContent();
            container.setChanged();
        }
        int yieldMultiplier = installedSilkCards() > 0 ? 1 : 1 << installedFortuneCards();
        for (ItemStack drop : Block.getDrops(state, level, target, targetEntity, fakePlayer, tool)) {
            ItemStack multiplied = drop.copy();
            multiplied.setCount(Math.multiplyExact(multiplied.getCount(), yieldMultiplier));
            recovered.add(multiplied);
        }
        for (ItemStack stack : recovered) enqueue(stack);

        updateMiningHologram(level, state);
        state.getBlock().playerWillDestroy(level, target, state, fakePlayer);
        level.setBlock(target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
        if (lastBreakEffectTick != level.getGameTime()) {
            lastBreakEffectTick = level.getGameTime();
            level.levelEvent(2001, target, Block.getId(state));
        }
        minedBlocks++;
        return MineResult.MINED;
    }

    private IGrid resolveGrid(ServerLevel level) {
        if (networkAnchor == null) return null;
        long now = level.getGameTime();
        if (now < nextNetworkResolveTick) return cachedGrid;
        cachedGrid = AeNetworkLink.resolve(level.getServer(), networkAnchor)
                .map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
        nextNetworkResolveTick = now + 20;
        return cachedGrid;
    }

    private void invalidateNetworkCache() {
        cachedGrid = null;
        nextNetworkResolveTick = 0L;
    }

    private void updateMiningHologram(ServerLevel level, BlockState state) {
        lastMinedVisualState = Block.getId(state);
        long gameTime = level.getGameTime();
        // A speed-upgraded miner may break many blocks in one tick. Synchronize
        // the first block actually broken in that tick, giving a live sample
        // without flooding every tracking client with thousands of packets.
        if (lastMiningHologramSyncTick != Long.MIN_VALUE
                && gameTime - lastMiningHologramSyncTick < 4) return;
        lastMiningHologramSyncTick = gameTime;
        int stateId = Block.getId(state);
        if (miningHologramStateId == stateId) return;
        miningHologramStateId = stateId;
        sync();
    }

    private void clearMiningHologram() {
        int air = Block.getId(Blocks.AIR.defaultBlockState());
        if (miningHologramStateId == air) return;
        miningHologramStateId = air;
        lastMiningHologramSyncTick = Long.MIN_VALUE;
        sync();
    }

    private FakePlayer fakePlayer(ServerLevel level) {
        UUID identity = owner == null ? UUID.nameUUIDFromBytes(
                ("recursivecraft:" + worldPosition.asLong()).getBytes(java.nio.charset.StandardCharsets.UTF_8)) : owner;
        return FakePlayerFactory.get(level, new GameProfile(identity, "ChunkMiner"));
    }

    private boolean hasPower(IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededFromAe = amount - fromFe;
        if (neededFromAe <= 0) return true;
        double available = grid.getEnergyService().extractAEPower(
                neededFromAe, Actionable.SIMULATE, PowerMultiplier.CONFIG);
        return available + 0.0001 >= neededFromAe;
    }

    private void consumePower(IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededFromAe = amount - fromFe;
        lastFeUsed = fromFe;
        lastAeUsed = (int) Math.ceil(neededFromAe);
        lastAeStored = Math.max(0, (long) Math.ceil(grid.getEnergyService().getStoredPower()));
        lastAeCapacity = Math.max(0, (long) Math.ceil(grid.getEnergyService().getMaxStoredPower()));
        lastEnergySource = fromFe > 0 && neededFromAe > 0 ? EnergySource.HYBRID
                : fromFe > 0 ? EnergySource.FE
                : neededFromAe > 0 ? EnergySource.AE : EnergySource.NONE;
        energy.consume(fromFe);
        dev.recursivecraft.runtime.AePowerTelemetry.feUsed(this, fromFe);
        if (neededFromAe > 0) {
            dev.recursivecraft.runtime.AePowerTelemetry.extract(this, grid.getEnergyService(),
                    neededFromAe, Actionable.MODULATE, PowerMultiplier.CONFIG);
        }
    }

    private boolean filteredOut(BlockState state) {
        if (cachedFilterBlocks.isEmpty()) return false;
        boolean matched = false;
        for (Block block : cachedFilterBlocks) {
            if (state.is(block)) {
                matched = true;
                break;
            }
        }
        return filterMode == FilterMode.BLACKLIST ? matched : !matched;
    }

    private boolean isSpeedCard(ItemStack stack) {
        return TieredUpgradeCards.isSpeed(stack);
    }

    private int countUpgrade(java.util.function.Predicate<ItemStack> predicate) {
        int count = 0;
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack stack = upgrades.getItem(slot);
            if (predicate.test(stack)) count += stack.getCount();
        }
        return Mth.clamp(count, 0, CARD_LIMIT);
    }

    private int installedSpeedCards() {
        return speedCardCount;
    }

    private int installedFortuneCards() {
        return fortuneCardCount;
    }

    private int installedSilkCards() {
        return silkCardCount;
    }

    private int installedEfficiencyCards() {
        return efficiencyCardCount;
    }

    private void refreshUpgradeCache() {
        speedCardCount = TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.SPEED);
        fortuneCardCount = TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.FORTUNE);
        silkCardCount = countUpgrade(stack -> stack.is(ModContent.SILK_TOUCH_CARD.get()));
        efficiencyCardCount = countUpgrade(stack -> stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get()));
    }

    private void refreshFilterCache() {
        HashSet<Block> blocks = new HashSet<>();
        for (int slot = 0; slot < filters.getContainerSize(); slot++) {
            Block block = Block.byItem(filters.getItem(slot).getItem());
            if (block != Blocks.AIR) blocks.add(block);
        }
        cachedFilterBlocks = Set.copyOf(blocks);
    }

    private int effectiveEnergyPerBlock() {
        return Math.max(25, energyPerBlock() >> installedEfficiencyCards());
    }

    private static int clampLong(long value) {
        return (int) Mth.clamp(value, 0L, Integer.MAX_VALUE);
    }

    public void dropBufferedOutputs(ServerLevel level) {
        for (ItemStack stack : outputBuffer) {
            Block.popResource(level, worldPosition, stack.copy());
        }
        outputBuffer.clear();
        bufferedItems = 0;
        setChanged();
    }

    public void dropInstalledItems(ServerLevel level) {
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack stack = upgrades.removeItemNoUpdate(slot);
            if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack);
        }
        // 过滤项是「搜索点选」生成的虚拟标记、从未消耗过玩家物品，所以**不掉落**——
        // 否则拆机就能把它们掏出来，等价于凭空刷物品。清空即可。
        for (int slot = 0; slot < filters.getContainerSize(); slot++) {
            filters.removeItemNoUpdate(slot);
        }
        setChanged();
    }

    private void enqueue(ItemStack incoming) {
        if (incoming.isEmpty()) return;
        ItemStack remaining = incoming.copy();
        for (ItemStack existing : outputBuffer) {
            if (!ItemStack.isSameItemSameComponents(existing, remaining)) continue;
            int moved = Math.min(remaining.getCount(), existing.getMaxStackSize() - existing.getCount());
            if (moved > 0) {
                existing.grow(moved);
                remaining.shrink(moved);
                bufferedItems += moved;
                if (remaining.isEmpty()) return;
            }
        }
        while (!remaining.isEmpty() && outputBuffer.size() < MAX_BUFFER_STACKS) {
            int moved = Math.min(remaining.getCount(), remaining.getMaxStackSize());
            outputBuffer.add(remaining.copyWithCount(moved));
            remaining.shrink(moved);
            bufferedItems += moved;
        }
    }

    private boolean flushBuffer(IGrid grid) {
        boolean changed = false;
        int visited = 0;
        while (!outputBuffer.isEmpty() && visited++ < flushStacksPerTick()) {
            ItemStack stack = outputBuffer.peekFirst();
            long inserted = AeStorageAccess.insert(
                    grid, stack, stack.getCount(), false, IActionSource.empty());
            if (inserted <= 0) {
                if (changed) setChanged();
                return false;
            }
            changed = true;
            bufferedItems = Math.max(0, bufferedItems - inserted);
            if (inserted >= stack.getCount()) outputBuffer.removeFirst();
            else {
                stack.shrink((int) inserted);
                if (changed) setChanged();
                return false;
            }
        }
        if (changed) setChanged();
        return true;
    }

    private void advanceColumn() {
        cursorY = maxY;
        cursorLocalX++;
        if (cursorLocalX < 16) {
            return;
        }
        cursorLocalX = 0;
        cursorLocalZ++;
        if (cursorLocalZ < 16) {
            return;
        }
        cursorLocalZ = 0;
        cursorChunkX++;
        if (cursorChunkX > maxChunkX) {
            cursorChunkX = minChunkX;
            cursorChunkZ++;
        }
        if (cursorChunkZ > maxChunkZ) {
            running = false;
            status = MinerStatus.COMPLETE;
            releaseTickets();
            sync();
        } else {
            // The enclosing tick batches cursor persistence into one chunk-dirty update.
        }
    }

    private void resetCursor() {
        cursorChunkX = minChunkX;
        cursorChunkZ = minChunkZ;
        cursorLocalX = 0;
        cursorLocalZ = 0;
        cursorY = maxY;
        columnTick = 0;
        minedBlocks = 0;
        skippedFiltered = 0;
        skippedProtected = 0;
        if (status == MinerStatus.COMPLETE) status = networkAnchor == null
                ? MinerStatus.UNBOUND : MinerStatus.IDLE;
        setChanged();
    }

    private int completedColumns() {
        int width = maxChunkX - minChunkX + 1;
        int chunkIndex = (cursorChunkZ - minChunkZ) * width + (cursorChunkX - minChunkX);
        return Mth.clamp(chunkIndex * 256 + cursorLocalZ * 16 + cursorLocalX, 0, totalColumns());
    }

    private int totalColumns() {
        return (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1) * 256;
    }

    private int homeChunkX() {
        return worldPosition.getX() >> 4;
    }

    private int homeChunkZ() {
        return worldPosition.getZ() >> 4;
    }

    private boolean isHomeChunk(int x,int z) {
        return x>=((worldPosition.getX()-1)>>4) && x<=((worldPosition.getX()+1)>>4)
                && z>=((worldPosition.getZ()-1)>>4) && z<=((worldPosition.getZ()+1)>>4);
    }
    private void homeTickets(ServerLevel level,boolean add) {
        for(int x=(worldPosition.getX()-1)>>4;x<=((worldPosition.getX()+1)>>4);x++)
            for(int z=(worldPosition.getZ()-1)>>4;z<=((worldPosition.getZ()+1)>>4);z++)
                ModContent.CHUNK_MINER_TICKETS.forceChunk(level,worldPosition,x,z,add,true);
    }
    private void ensureTickets(ServerLevel level) {
        if (!homeTicket) {
            homeTickets(level,true);
            homeTicket = true;
        }
        int targetX = homeChunkX() + cursorChunkX;
        int targetZ = homeChunkZ() + cursorChunkZ;
        if (forcedTargetX == targetX && forcedTargetZ == targetZ) return;
        if (forcedTargetX != Integer.MIN_VALUE
                && !isHomeChunk(forcedTargetX,forcedTargetZ)) {
            ModContent.CHUNK_MINER_TICKETS.forceChunk(
                    level, worldPosition, forcedTargetX, forcedTargetZ, false, true);
        }
        if (!isHomeChunk(targetX,targetZ)) {
            ModContent.CHUNK_MINER_TICKETS.forceChunk(
                    level, worldPosition, targetX, targetZ, true, true);
        }
        forcedTargetX = targetX;
        forcedTargetZ = targetZ;
        setChanged();
    }

    private void releaseTickets() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        if (forcedTargetX != Integer.MIN_VALUE
                && !isHomeChunk(forcedTargetX,forcedTargetZ)) {
            ModContent.CHUNK_MINER_TICKETS.forceChunk(
                    serverLevel, worldPosition, forcedTargetX, forcedTargetZ, false, true);
        }
        forcedTargetX = Integer.MIN_VALUE;
        forcedTargetZ = Integer.MIN_VALUE;
        if (homeTicket) {
            homeTickets(serverLevel,false);
            homeTicket = false;
        }
        setChanged();
    }

    private void setStatus(MinerStatus next) {
        if (status == next) return;
        status = next;
        setChanged();
    }

    private void sync() {
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public int minChunkX() { return minChunkX; }
    public int maxChunkX() { return maxChunkX; }
    public int minChunkZ() { return minChunkZ; }
    public int maxChunkZ() { return maxChunkZ; }
    public int minY() { return minY; }
    public int maxY() { return maxY; }
    public boolean previewVisible() { return previewVisible; }
    public boolean isBound() { return networkAnchor != null; }
    public BlockState miningHologramState() { return Block.stateById(miningHologramStateId); }
    public boolean miningHologramActive() {
        return miningHologramVisible && running && !miningHologramState().isAir();
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.chunk_miner");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new ChunkMinerMenu(containerId, inventory, this);
    }

    @Override
    public void setRemoved() {
        releaseTickets();
        super.setRemoved();
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.contains("network_dimension", Tag.TAG_STRING)
                && tag.contains("network_position", Tag.TAG_LONG)) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("network_dimension"));
            if (dimension != null) {
                networkAnchor = GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
                        BlockPos.of(tag.getLong("network_position")));
            }
        } else networkAnchor = null;
        minChunkX = tag.getInt("min_chunk_x");
        maxChunkX = tag.getInt("max_chunk_x");
        minChunkZ = tag.getInt("min_chunk_z");
        maxChunkZ = tag.getInt("max_chunk_z");
        if (tag.contains("min_y")) minY = tag.getInt("min_y");
        if (tag.contains("max_y")) maxY = tag.getInt("max_y");
        cursorChunkX = tag.getInt("cursor_chunk_x");
        cursorChunkZ = tag.getInt("cursor_chunk_z");
        cursorLocalX = tag.getInt("cursor_local_x");
        cursorLocalZ = tag.getInt("cursor_local_z");
        cursorY = tag.contains("cursor_y") ? tag.getInt("cursor_y") : maxY;
        columnTick = tag.getInt("column_tick");
        minedBlocks = tag.getLong("mined_blocks");
        lastVisualCompletion = minedBlocks;
        skippedFiltered = tag.getLong("skipped_filtered");
        skippedProtected = tag.getLong("skipped_protected");
        running = tag.getBoolean("running");
        visualMode = tag.contains("work_visual_mode", Tag.TAG_INT)
                ? Mth.clamp(tag.getInt("work_visual_mode"), 0, 2) : MachineWorkAnimation.STOPPED;
        previewVisible = !tag.contains("preview") || tag.getBoolean("preview");
        // 老存档没有这个键：默认开，保持「机器本来无条件回传」的既有手感。
        autoFlush = !tag.contains("auto_flush") || tag.getBoolean("auto_flush");
        int statusId = tag.getInt("status");
        status = MinerStatus.values()[Mth.clamp(statusId, 0, MinerStatus.values().length - 1)];
        int sourceId = tag.getInt("last_energy_source");
        lastEnergySource = EnergySource.values()[Mth.clamp(
                sourceId, 0, EnergySource.values().length - 1)];
        lastFeUsed = tag.getInt("last_fe_used");
        lastAeUsed = tag.getInt("last_ae_used");
        int filterModeId = tag.getInt("filter_mode");
        filterMode = FilterMode.values()[Mth.clamp(filterModeId, 0, FilterMode.values().length - 1)];
        if (tag.contains("energy")) energy.setEnergy(tag.getInt("energy"));
        forcedTargetX = tag.contains("forced_target_x") ? tag.getInt("forced_target_x") : Integer.MIN_VALUE;
        forcedTargetZ = tag.contains("forced_target_z") ? tag.getInt("forced_target_z") : Integer.MIN_VALUE;
        homeTicket = tag.getBoolean("home_ticket");
        miningHologramStateId = tag.contains("mining_hologram_state")
                ? tag.getInt("mining_hologram_state") : Block.getId(Blocks.AIR.defaultBlockState());
        miningHologramVisible = !tag.contains("mining_hologram_visible")
                || tag.getBoolean("mining_hologram_visible");
        lastMiningHologramSyncTick = Long.MIN_VALUE;
        outputBuffer.clear();
        bufferedItems = 0;
        ListTag buffer = tag.getList("output_buffer", Tag.TAG_COMPOUND);
        for (int index = 0; index < buffer.size() && index < MAX_BUFFER_STACKS; index++) {
            ItemStack.parse(registries, buffer.getCompound(index)).ifPresent(stack -> {
                if (!stack.isEmpty()) {
                    outputBuffer.addLast(stack);
                    bufferedItems += stack.getCount();
                }
            });
        }
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"upgrades",upgrades,registries,true);
        else loadContainer(tag, "upgrades", upgrades, registries);
        loadContainer(tag, "filters", filters, registries);
        refreshUpgradeCache();
        refreshFilterCache();
        invalidateNetworkCache();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("owner", owner);
        if (networkAnchor != null) {
            tag.putString("network_dimension", networkAnchor.dimension().location().toString());
            tag.putLong("network_position", networkAnchor.pos().asLong());
        }
        tag.putInt("min_chunk_x", minChunkX);
        tag.putInt("max_chunk_x", maxChunkX);
        tag.putInt("min_chunk_z", minChunkZ);
        tag.putInt("max_chunk_z", maxChunkZ);
        tag.putInt("min_y", minY);
        tag.putInt("max_y", maxY);
        tag.putInt("cursor_chunk_x", cursorChunkX);
        tag.putInt("cursor_chunk_z", cursorChunkZ);
        tag.putInt("cursor_local_x", cursorLocalX);
        tag.putInt("cursor_local_z", cursorLocalZ);
        tag.putInt("cursor_y", cursorY);
        tag.putInt("column_tick", columnTick);
        tag.putLong("mined_blocks", minedBlocks);
        tag.putLong("skipped_filtered", skippedFiltered);
        tag.putLong("skipped_protected", skippedProtected);
        tag.putBoolean("running", running);
        tag.putBoolean("preview", previewVisible);
        tag.putBoolean("auto_flush", autoFlush);
        tag.putInt("status", status.ordinal());
        tag.putInt("last_energy_source", lastEnergySource.ordinal());
        tag.putInt("last_fe_used", lastFeUsed);
        tag.putInt("last_ae_used", lastAeUsed);
        tag.putInt("filter_mode", filterMode.ordinal());
        tag.putInt("energy", energy.getEnergyStored());
        tag.putInt("forced_target_x", forcedTargetX);
        tag.putInt("forced_target_z", forcedTargetZ);
        tag.putBoolean("home_ticket", homeTicket);
        tag.putInt("mining_hologram_state", miningHologramStateId);
        tag.putBoolean("mining_hologram_visible", miningHologramVisible);
        ListTag buffer = new ListTag();
        for (ItemStack stack : outputBuffer) buffer.add(stack.save(registries));
        tag.put("output_buffer", buffer);
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        saveContainer(tag, "filters", filters, registries);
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
        tag.putInt("work_visual_mode", running ? visualMode : MachineWorkAnimation.STOPPED);
        tag.putInt("min_chunk_x", minChunkX);
        tag.putInt("max_chunk_x", maxChunkX);
        tag.putInt("min_chunk_z", minChunkZ);
        tag.putInt("max_chunk_z", maxChunkZ);
        tag.putInt("min_y", minY);
        tag.putInt("max_y", maxY);
        tag.putBoolean("preview", previewVisible);
        tag.putBoolean("running", running);
        tag.putInt("status", status.ordinal());
        tag.putInt("mining_hologram_state", miningHologramStateId);
        tag.putBoolean("mining_hologram_visible", miningHologramVisible);
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        saveContainer(tag, "filters", filters, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public enum MinerStatus {
        UNBOUND,
        IDLE,
        RUNNING,
        PAUSED_NETWORK,
        PAUSED_STORAGE,
        PAUSED_POWER,
        PAUSED_CHUNK,
        COMPLETE
    }

    public enum EnergySource {
        NONE,
        FE,
        AE,
        HYBRID
    }

    public enum FilterMode {
        BLACKLIST,
        WHITELIST
    }

    private enum MineResult {
        SKIPPED,
        MINED,
        NO_POWER,
        BUFFER_FULL
    }

    private final class MinerEnergyStorage implements IEnergyStorage {
        private int stored;

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(Math.max(0, maxReceive), energyCapacity() - stored);
            if (!simulate && accepted > 0) {
                stored += accepted;
                ChunkMinerBlockEntity.this.setChanged();
            }
            if (!simulate && accepted > 0) dev.recursivecraft.runtime.AePowerTelemetry.feInput(ChunkMinerBlockEntity.this, accepted);
            return accepted;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            return stored;
        }

        @Override
        public int getMaxEnergyStored() {
            return energyCapacity();
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return true;
        }

        private void consume(int amount) {
            if (amount <= 0) return;
            stored = Math.max(0, stored - amount);
            ChunkMinerBlockEntity.this.setChanged();
        }

        private void setEnergy(int amount) {
            stored = Mth.clamp(amount, 0, energyCapacity());
        }
    }
}
