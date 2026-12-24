package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.GridHelper;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AECableType;
import dev.recursivecraft.compat.ISimulationBridge;
import dev.recursivecraft.compat.ISimulationBridge.ModelView;
import dev.recursivecraft.compat.SimulationBridges;
import dev.recursivecraft.config.RecursiveCraftConfig;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.MachineNetworkCache;
import dev.recursivecraft.network.SimChamberPayloads;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * H1 自迭代模拟室。
 *
 * <p>16 个模型槽各自维护 {@code {模型, data, 剩余刻数}}，**按每个模型自己的等级自动分派**
 * HNN 6.5.0 拆开的两种模式：未满级走训练分支（消耗 1.2 倍能量、速度 100%、+1 data），
 * 满级走产出分支（消耗 1.0 倍、速度 125%、掷怪物预测产出）。玩家不需要手动切模式，
 * 也可以把整台机器钉死在「仅训练」或「仅产出」。
 *
 * <p>与原版逐项对齐的量：单轮能耗 = {@code ceil(sim_cost × 模式系数) × 名义刻数}，
 * 名义刻数取 HNN 的 {@code BASE_RUNTIME}(300) 与其模式速度倍率。加速卡只缩短周期并
 * **等比抬高 FE/t**，单轮能耗恒定，不破坏「sim_cost 就是每刻成本」这一原版锚点。
 */
public final class SelfIteratingSimChamberBlockEntity extends BlockEntity
        implements MenuProvider, SmallMachineBlock.Host, IInWorldGridNodeHost {
    public static final int MODEL_COLUMNS = 4;
    public static final int MODEL_SLOTS = 16;
    public static final int CATALYST_SLOT = 16;
    /** 本地产出的**虚拟**容量：不再是界面槽位，界面按实际产物自适应铺格子。 */
    public static final int OUTPUT_CAPACITY = 128;
    /** 升级槽位数（v0.25.24 起 3 → 2 格）。 */
    public static final int UPGRADE_SLOTS = 2;
    /** 单格同种升级卡的上限。 */
    public static final int CARD_LIMIT = ModContent.UPGRADE_CARD_LIMIT;
    /** 某种升级卡真正计入效果的上限（两格都塞满同理）。 */
    public static final int CARD_CAP = UPGRADE_SLOTS * CARD_LIMIT;
    /** 菜单里机器槽位的总数（模型 16 + 矩阵 1 + 升级 2；产出改为虚拟网格，不再占槽位）。 */
    public static final int MACHINE_SLOTS = MODEL_SLOTS + 1 + UPGRADE_SLOTS;

    /** 产出分支的速度倍率（HNN {@code SimMode.INFERENCE.speedMultiplier}）。 */
    private static final float PRODUCTION_SPEED = 1.25F;
    /** 训练分支的能量系数（HNN {@code SimMode.TRAINING.costMultiplier} = 1.2）。 */
    private static final float TRAINING_COST = 1.2F;
    /** 加速卡最多把周期压到多少刻，避免高倍率下周期变成 0。 */
    private static final int MIN_CYCLE_TICKS = 5;
    /** 「自动补充矩阵」一次喂到多少个（开启时实时维持在这个数量）。 */
    private static final int CATALYST_TARGET = 64;
    /** 自动补充失败后的重试间隔（tick，避免网络里真没货时每刻都去打网络事务）。 */
    private static final int CATALYST_RETRY_TICKS = 10;

    private static final ResourceLocation AE_SPEED_CARD =
            ResourceLocation.fromNamespaceAndPath("ae2", "speed_card");
    private static final ResourceLocation AE_CAPACITY_CARD =
            ResourceLocation.fromNamespaceAndPath("ae2", "capacity_card");
    private static final String GRID_NODE_TAG = "grid_node";

    /** 运行模式：自迭代（按等级自动分派）/ 仅训练 / 仅产出。 */
    public enum RunMode {
        AUTO, TRAINING, PRODUCTION
    }

    /** 回传模式：自动（产物自动回传 AE 网络）/ 输出本地（产物留在本地网格，玩家自取）。 */
    public enum OutputMode {
        AUTO, LOCAL
    }

    /** 新状态一律追加在末尾：旧存档存的是 ordinal，插在中间会让老档读成别的状态。 */
    public enum ChamberStatus {
        IDLE, RUNNING, NO_MODEL, NO_CATALYST, PAUSED_POWER, PAUSED_OUTPUT,
        PAUSED_NETWORK, TRAINING_DISABLED, FAULTY_LOCKED,
        /** 基本开关关闭：整台机器停机。 */
        STOPPED
    }

    private enum Branch {
        TRAINING, PRODUCTION
    }

    private static final IGridNodeListener<SelfIteratingSimChamberBlockEntity> NODE_LISTENER =
            new IGridNodeListener<>() {
                @Override public void onSaveChanges(
                        SelfIteratingSimChamberBlockEntity owner, IGridNode node) {
                    owner.setChanged();
                }
            };

    private final SimpleContainer models = watched(new SimpleContainer(MODEL_SLOTS));
    private final SimpleContainer catalyst = watched(new SimpleContainer(1));
    private final SimpleContainer outputs = watched(new SimpleContainer(OUTPUT_CAPACITY));
    private final SimpleContainer upgrades = watched(new SimpleContainer(UPGRADE_SLOTS));

    private final IManagedGridNode mainNode = GridHelper.createManagedNode(this, NODE_LISTENER)
            .setInWorldNode(true)
            .setFlags(GridFlags.REQUIRE_CHANNEL)
            .setIdlePowerUsage(1.0)
            .setTagName(GRID_NODE_TAG);

    private final int[] runtime = new int[MODEL_SLOTS];
    private final int[] total = new int[MODEL_SLOTS];
    private final int[] pendingPredictions = new int[MODEL_SLOTS];
    private final boolean[] producing = new boolean[MODEL_SLOTS];
    private final ModelView[] viewCache = new ModelView[MODEL_SLOTS];
    private final ItemStack[] viewStacks = new ItemStack[MODEL_SLOTS];

    private final SelfIteratingEnergyStorage energy = new SelfIteratingEnergyStorage();

    private UUID owner;
    private GlobalPos networkAnchor;
    private RunMode runMode = RunMode.AUTO;
    private OutputMode outputMode = OutputMode.AUTO;
    private ChamberStatus status = ChamberStatus.NO_MODEL;
    private int selectedSlot = -1;
    private long completedRounds;
    private int lastFeUsed;
    private int lastAeUsed;
    /** 缺料时是否自动到 AE 网络里补「矩阵」。默认开（保持旧行为），关掉后完全靠玩家手喂。 */
    private boolean autoRefillCatalyst = true;
    /** 下一次允许尝试自动补充矩阵的时刻（tick）。 */
    private long nextCatalystRefill;
    /** 基本开关（界面右上角）：关掉后整台机器停机 —— 不取料、不耗能、不推进，产物也不再回传。 */
    private boolean enabled = true;

    private IGrid cachedGrid;
    private long nextGridResolve;
    private long revision;

    private final ContainerData menuData = new ContainerData() {
        @Override public int get(int index) {
            if (index == 0) return status.ordinal();
            if (index == 1) return runMode.ordinal();
            if (index == 2) return outputMode.ordinal();
            if (index == 3) return energyPercentPermille();
            if (index == 4) return activeCount();
            if (index == 5) return catalyst.getItem(0).getCount();
            if (index == 6) return clampShort(powerPerTick());
            if (index == 7) return clampShort((int) Math.min(Integer.MAX_VALUE, completedRounds));
            if (index == 8) return selectedSlot;
            if (index == 9) {
                ModelView view = selectedView();
                return view.valid() ? view.tier().index() : -1;
            }
            if (index == 10) {
                ModelView view = selectedView();
                return view.valid() ? view.tier().count() : 0;
            }
            if (index == 11) {
                ModelView view = selectedView();
                return view.valid() ? Math.round(view.tier().accuracy() * 1000F) : 0;
            }
            if (index == 12) {
                ModelView view = selectedView();
                return view.valid() ? Math.min(32767, view.simCost()) : 0;
            }
            if (index == 13) return outputStacks();
            if (index == 14) return (int) Math.min(32767L, revision);
            if (index == 47) return clampShort(lastAeUsed);
            if (index == 48) return autoRefillCatalyst ? 1 : 0;
            // 49：基本开关（界面右上角按钮）。
            if (index == 49) return enabled ? 1 : 0;
            if (index >= 15 && index < 15 + MODEL_SLOTS) {
                int slot = index - 15;
                if (models.getItem(slot).isEmpty()) return 0;
                if (runtime[slot] > 0) return producing[slot] ? 2 : 1;
                return 4;
            }
            int progressIndex = index - 15 - MODEL_SLOTS;
            if (progressIndex >= 0 && progressIndex < MODEL_SLOTS) {
                int slot = progressIndex;
                if (models.getItem(slot).isEmpty()) return 0;
                if (total[slot] <= 0) return 0;
                int done = total[slot] - runtime[slot];
                return Mth.clamp(done * 1000 / Math.max(1, total[slot]), 0, 1000);
            }
            return 0;
        }

        @Override public void set(int index, int value) {
        }

        @Override public int getCount() {
            return SelfIteratingSimChamberMenu.DATA_COUNT;
        }
    };

    public SelfIteratingSimChamberBlockEntity(BlockPos pos, BlockState state) {
        super(HnnMachineContent.SIM_CHAMBER_ENTITY.get(), pos, state);
        mainNode.setVisualRepresentation(HnnMachineContent.SIM_CHAMBER_ITEM.get());
    }

    // ------------------------------------------------------------------ 对外接口

    public IEnergyStorage energyStorage() {
        return energy;
    }

    ContainerData menuData() {
        return menuData;
    }

    public RunMode runMode() {
        return runMode;
    }

    public OutputMode outputMode() {
        return outputMode;
    }

    /** 缺「矩阵」时是否自动从 AE 网络补货。 */
    public boolean autoRefillCatalyst() {
        return autoRefillCatalyst;
    }

    /** 基本开关是否打开。 */
    public boolean runEnabled() {
        return enabled;
    }

    @Override
    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    /** 是否已用网络连接器绑定到某个 AE 网络（绑定后取料 / 回传都不再需要贴线缆）。 */
    public boolean isBound() {
        return networkAnchor != null;
    }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        owner = player.getUUID();
        networkAnchor = anchor;
        invalidateNetworkCache();
        if (status == ChamberStatus.PAUSED_NETWORK) status = ChamberStatus.IDLE;
        sync();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        networkAnchor = null;
        invalidateNetworkCache();
        sync();
        return true;
    }

    public boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    @Override
    public boolean acceptsUpgrade(ItemStack stack) {
        return isSpeedCard(stack) || isCapacityCard(stack)
                || stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get())
                || TieredUpgradeCards.isFortune(stack);
    }

    /**
     * 催化槽放不放得下这个物品。
     *
     * <p>判定不看具体某个模型，而是「当前任意一个模型吃它」——空机（还没放模型）时一律放行，
     * 否则玩家没法先把催化物放进去。放进后每轮开始前仍会按槽里那个模型复核（见
     * {@code ensureCatalyst}），塞错物品只会让机器停在「缺少催化物」，不会静默跑错。
     */
    public boolean acceptsCatalyst(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        boolean anyModel = false;
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            ItemStack modelStack = models.getItem(slot);
            if (modelStack.isEmpty()) continue;
            anyModel = true;
            if (bridge().matchesInput(modelStack, stack)) return true;
        }
        return !anyModel;
    }

    /** 打包 16 个模型槽的界面明细（供 {@code SimChamberPayloads} 下发）。 */
    public List<SimChamberPayloads.SlotView> slotViews() {
        List<SimChamberPayloads.SlotView> views = new ArrayList<>(MODEL_SLOTS);
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            views.add(SimChamberPayloads.SlotView.of(viewFor(slot)));
        }
        return views;
    }

    @Override
    public boolean insertUpgrade(Player player, ItemStack held) {
        if (!canConfigure(player) || !acceptsUpgrade(held)) return false;
        if (!TieredUpgradeCards.canInsert(upgrades,held)) return false;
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

    @Override
    public void dropContents(ServerLevel level) {
        for (int slot = 0; slot < MODEL_SLOTS; slot++) pop(level, models.removeItemNoUpdate(slot));
        pop(level, catalyst.removeItemNoUpdate(0));
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) pop(level, outputs.removeItemNoUpdate(slot));
        for (int slot = 0; slot < UPGRADE_SLOTS; slot++) pop(level, upgrades.removeItemNoUpdate(slot));
        setChanged();
    }

    @Override
    public void onMenuOpened(ServerPlayer player) {
        SimChamberPayloads.send(player, worldPosition);
    }

    private void pop(ServerLevel level, ItemStack stack) {
        if (!stack.isEmpty()) net.minecraft.world.level.block.Block.popResource(level, worldPosition, stack);
    }

    public boolean selectSlot(Player player, int slot) {
        if (!canConfigure(player) || slot < -1 || slot >= MODEL_SLOTS) return false;
        selectedSlot = slot == selectedSlot ? -1 : slot;
        sync();
        return true;
    }

    public boolean setRunMode(Player player, RunMode mode) {
        if (!canConfigure(player)) return false;
        runMode = mode;
        sync();
        return true;
    }

    public boolean setOutputMode(Player player, OutputMode mode) {
        if (!canConfigure(player)) return false;
        outputMode = mode;
        sync();
        return true;
    }

    /** 切换「自动补充矩阵」；关掉后缺料只会停在 {@code NO_CATALYST}，等玩家手喂。 */
    public boolean setAutoRefill(Player player, boolean enabled) {
        if (!canConfigure(player)) return false;
        if (autoRefillCatalyst == enabled) return false;
        autoRefillCatalyst = enabled;
        sync();
        return true;
    }

    /** 基本开关（界面右上角）：关掉后整台机器停机 —— 不取料、不耗能、不推进。 */
    public boolean setEnabled(Player player, boolean value) {
        if (!canConfigure(player) || enabled == value) return false;
        enabled = value;
        for (int slot = 0; slot < MODEL_SLOTS; slot++) resetSlot(slot);
        if (!enabled) setStatus(ChamberStatus.STOPPED);
        sync();
        return true;
    }

    // ------------------------------------------------------------------ 逐刻逻辑

    public static void serverTick(
            Level ignored, BlockPos pos, BlockState state, SelfIteratingSimChamberBlockEntity chamber) {
        if (!(chamber.level instanceof ServerLevel serverLevel)) return;
        if (chamber.enabled && chamber.hasWork()) {
            dev.recursivecraft.runtime.PerformanceWorkScheduler.submit(
                    chamber, () -> chamber.tickServer(serverLevel));
        } else {
            dev.recursivecraft.runtime.PerformanceWorkScheduler.cancel(chamber);
            SmallMachineBlock.setLit(chamber.level, pos, false);
        }
    }

    private boolean hasWork() {
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            if (!models.getItem(slot).isEmpty()) return true;
        }
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) {
            if (!outputs.getItem(slot).isEmpty()) return true;
        }
        return false;
    }

    /**
     * 单刻逻辑。
     *
     * <p>包内可见：服务端 ticker 走 {@link #serverTick} 投递到共享调度器，开发期烟测
     * （{@code src/hnnTest}）直接调用它来快进整轮。
     */
    void tickServer(ServerLevel level) {
        if (!enabled) {
            setStatus(ChamberStatus.STOPPED);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        IGrid grid = grid(level);
        flush(grid);
        refillCatalyst(level, grid);

        int active = 0;
        int tickPower = 0;
        int[] powers = new int[MODEL_SLOTS];
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            ItemStack stack = models.getItem(slot);
            if (stack.isEmpty()) {
                resetSlot(slot);
                continue;
            }
            ModelView view = viewFor(slot);
            if (!view.valid()) {
                resetSlot(slot);
                continue;
            }
            if (runtime[slot] == 0) {
                startRound(level, slot, stack, view, grid);
            }
            if (runtime[slot] > 0) {
                Branch branch = producing[slot] ? Branch.PRODUCTION : Branch.TRAINING;
                powers[slot] = tickPowerFor(view, branch);
                tickPower = saturatedAdd(tickPower, powers[slot]);
                active++;
            }
        }

        if (active == 0) {
            if (status != ChamberStatus.NO_CATALYST && status != ChamberStatus.PAUSED_OUTPUT
                    && status != ChamberStatus.PAUSED_POWER && status != ChamberStatus.FAULTY_LOCKED
                    && status != ChamberStatus.TRAINING_DISABLED && status != ChamberStatus.PAUSED_NETWORK) {
                setStatus(models.getItem(0).isEmpty() ? ChamberStatus.NO_MODEL : ChamberStatus.IDLE);
            }
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }

        if (!hasPower(grid, tickPower)) {
            setStatus(ChamberStatus.PAUSED_POWER);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        consumePower(grid, tickPower);
        setStatus(ChamberStatus.RUNNING);
        SmallMachineBlock.setLit(level, worldPosition, true);

        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            if (runtime[slot] <= 0) continue;
            if (--runtime[slot] > 0) continue;
            completeRound(slot);
        }
        if ((level.getGameTime() & 15) == 0) setChanged();
    }

    private void startRound(
            ServerLevel level, int slot, ItemStack modelStack, ModelView view, @Nullable IGrid grid) {
        Branch branch = branchFor(view);
        if (branch == null) {
            setStatus(view.tier().canSim() ? ChamberStatus.TRAINING_DISABLED : ChamberStatus.FAULTY_LOCKED);
            return;
        }
        if (!ensureCatalyst(modelStack)) {
            setStatus(ChamberStatus.NO_CATALYST);
            return;
        }
        // 训练与产出都按模型**当前等级的准确率**掷怪物预测：整数部分必出、小数部分按概率补 1
        // （与 HNN {@code DataModelInstance#rollPredictions} 一致）。所以「概率产物」会随等级
        // 从偶尔 0 个一路涨到满级必出 1 个，而不是只有产出分支才掉。
        int rolled = bridge().rollPredictions(view, level.random);
        int fortune = 1 << installedFortuneCards();
        if (!outputsCanAccept(view.baseDrop(), fortune)
                || rolled > 0 && !outputsCanAccept(view.prediction(), rolled * fortune)) {
            setStatus(ChamberStatus.PAUSED_OUTPUT);
            return;
        }
        int power = tickPowerFor(view, branch);
        if (!hasPower(grid, power)) {
            setStatus(ChamberStatus.PAUSED_POWER);
            return;
        }
        consumeCatalyst();
        total[slot] = ticksFor(branch);
        runtime[slot] = total[slot];
        producing[slot] = branch == Branch.PRODUCTION;
        pendingPredictions[slot] = rolled;
        selectedSlot = selectedSlot < 0 ? slot : selectedSlot;
        setChanged();
    }

    private void completeRound(int slot) {
        ItemStack stack = models.getItem(slot);
        ModelView view = viewFor(slot);
        if (stack.isEmpty() || !view.valid()) {
            resetSlot(slot);
            return;
        }
        boolean produced = producing[slot];
        int predictions = pendingPredictions[slot];
        resetSlot(slot);
        // 增收卡口径与原版战利品制造器一致：产物份数 × 2^卡数（能耗同步抬高，见 tickPowerFor）。
        int fortune = 1 << installedFortuneCards();
        // 设计文档 §1.3 / §1.4：训练分支同样产出 base_drop（HNN 原版训练模式不产出，此处按文档从宽）。
        enqueue(view.baseDrop().copyWithCount(fortune));
        // 概率产物两个分支都掉 —— 数量由上一刻按等级准确率掷出的 {@code predictions} 决定。
        if (predictions > 0) {
            enqueue(view.prediction().copyWithCount(predictions * fortune));
        }
        if (!produced) {
            // 训练进度按**当前等级**的「每次击杀获取数据」累加（HNN 提示里那个 18），而不是恒 +1。
            bridge().setData(stack, view.data() + view.dataGained());
        }
        bridge().setIters(stack, bridge().iters(stack) + 1);
        completedRounds++;
        invalidation(slot);
        setChanged();
    }

    /** 训练 / 产出分支的判定；null 表示当前不允许跑这个模型。 */
    @Nullable
    private Branch branchFor(ModelView view) {
        boolean simulatable = view.tier().canSim();
        boolean training = bridge().trainingAllowedByConfig();
        if (!simulatable) {
            // 缺陷级：旧版 HNN 不允许进模拟室；本机器默认放行并自动练到基础级。
            if (RecursiveCraftConfig.simChamberStrictRules()) return null;
            if (runMode == RunMode.PRODUCTION) return null;
            return training ? Branch.TRAINING : null;
        }
        return switch (runMode) {
            case TRAINING -> view.tier().max() ? null : Branch.TRAINING;
            case PRODUCTION -> Branch.PRODUCTION;
            case AUTO -> view.tier().max() || !training ? Branch.PRODUCTION : Branch.TRAINING;
        };
    }

    /** HNN 名义刻数：训练 300（BASE_RUNTIME），产出 300 / 1.25 = 240。 */
    private int nominalTicks(Branch branch) {
        int base = Math.max(1, RecursiveCraftConfig.simChamberCycleTicks());
        return branch == Branch.PRODUCTION
                ? Math.max(1, Math.round(base / PRODUCTION_SPEED)) : base;
    }

    private int ticksFor(Branch branch) {
        int nominal = nominalTicks(branch);
        return Math.max(MIN_CYCLE_TICKS, nominal >> installedSpeedCards());
    }

    /**
     * 本刻功率（FE/t）。
     *
     * <p>单轮能耗 = {@code ceil(sim_cost × 模式系数) × 名义刻数}，再按实际周期摊回每刻，
     * 于是加速卡缩短周期时功率等比抬高、**单轮能耗不变**（与原版「sim_cost 就是每刻成本」等价）。
     */
    private int tickPowerFor(ModelView view, Branch branch) {
        long perTick = Math.max(1L, Math.round(view.simCost() * (branch == Branch.TRAINING ? TRAINING_COST : 1.0F)));
        long perRound = perTick * nominalTicks(branch);
        perRound = Math.max(1L, perRound >> installedEfficiencyCards())
                * (1L << installedFortuneCards());
        int ticks = ticksFor(branch);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, (perRound + ticks - 1) / ticks));
    }

    private int powerPerTick() {
        int sum = 0;
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            if (runtime[slot] <= 0) continue;
            sum = saturatedAdd(sum, tickPowerFor(viewFor(slot), producing[slot] ? Branch.PRODUCTION : Branch.TRAINING));
        }
        return sum;
    }

    private int activeCount() {
        int count = 0;
        for (int slot = 0; slot < MODEL_SLOTS; slot++) if (runtime[slot] > 0) count++;
        return count;
    }

    private void resetSlot(int slot) {
        runtime[slot] = 0;
        total[slot] = 0;
        pendingPredictions[slot] = 0;
        producing[slot] = false;
    }

    // ------------------------------------------------------------------ 矩阵 / 产出

    /** 该模型吃不吃得下矩阵槽里当前的物品（空槽视为吃不下）。 */
    private boolean ensureCatalyst(ItemStack modelStack) {
        ItemStack existing = catalyst.getItem(0);
        if (existing.isEmpty()) return false;
        return bridge().matchesInput(modelStack, existing);
    }

    /**
     * 「自动补充矩阵」：开启时**每刻**把矩阵槽补到 {@link #CATALYST_TARGET} 个并实时维持。
     *
     * <p>槽里已有物品 → 就地补同类；槽空 → 取第一个有产出需求的模型所需的矩阵。补充走 AE 的
     * **无电抽取**（机器自己按 FE 结算）。失败按 {@link #CATALYST_RETRY_TICKS} 退避，避免网络
     * 里真没货时每刻都去打网络事务。
     */
    private void refillCatalyst(ServerLevel level, @Nullable IGrid grid) {
        if (!autoRefillCatalyst || grid == null) return;
        ItemStack existing = catalyst.getItem(0);
        ItemStack needed;
        if (!existing.isEmpty()) {
            if (existing.getCount() >= CATALYST_TARGET) return;
            needed = existing;
        } else {
            needed = firstDemandedCatalyst();
            if (needed.isEmpty()) return;
        }
        long now = level.getGameTime();
        if (now < nextCatalystRefill) return;
        AEItemKey key = AEItemKey.of(needed);
        if (key == null) return;
        int room = CATALYST_TARGET - existing.getCount();
        if (room <= 0) return;
        long taken = AeStorageAccess.extractUnpowered(
                grid, key, room, false, IActionSource.empty());
        nextCatalystRefill = now + CATALYST_RETRY_TICKS;
        if (taken <= 0) return;
        if (existing.isEmpty()) {
            catalyst.setItem(0, needed.copyWithCount((int) Math.min(CATALYST_TARGET, taken)));
        } else {
            existing.grow((int) taken);
            catalyst.setChanged();
        }
        setChanged();
    }

    /** 16 路里第一个「有模型、能解析出矩阵」的模型所需的矩阵物品。 */
    private ItemStack firstDemandedCatalyst() {
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            if (models.getItem(slot).isEmpty()) continue;
            ModelView view = viewFor(slot);
            if (!view.valid()) continue;
            ItemStack catalystNeeded = view.catalyst();
            if (!catalystNeeded.isEmpty()) return catalystNeeded;
        }
        return ItemStack.EMPTY;
    }

    private void consumeCatalyst() {
        ItemStack stack = catalyst.getItem(0);
        if (stack.isEmpty()) return;
        stack.shrink(1);
        if (stack.isEmpty()) catalyst.setItem(0, ItemStack.EMPTY);
        catalyst.setChanged();
        setChanged();
    }

    /** 本地网格还装不装得下 {@code count} 个该物品。 */
    private boolean outputsCanAccept(ItemStack target, int count) {
        if (target.isEmpty() || count <= 0) return true;
        return freeSpace(target) >= count;
    }

    /** 本地网格还能装下多少个目标物品（同物品合并 + 空槽）。 */
    private int freeSpace(ItemStack target) {
        if (target.isEmpty()) return 0;
        int free = 0;
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) {
            ItemStack existing = outputs.getItem(slot);
            if (existing.isEmpty()) free += target.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(existing, target)) {
                free += Math.max(0, existing.getMaxStackSize() - existing.getCount());
            }
        }
        return free;
    }

    /** 把产出入队：同物品向后合并，装不下的占新格（容量 {@link #OUTPUT_CAPACITY} 格）。 */
    private void enqueue(ItemStack incoming) {
        if (incoming.isEmpty()) return;
        ItemStack remaining = incoming.copy();
        for (int slot = 0; slot < OUTPUT_CAPACITY && !remaining.isEmpty(); slot++) {
            ItemStack existing = outputs.getItem(slot);
            if (existing.isEmpty()) {
                int moved = Math.min(remaining.getCount(), remaining.getMaxStackSize());
                outputs.setItem(slot, remaining.copyWithCount(moved));
                remaining.shrink(moved);
                continue;
            }
            if (!ItemStack.isSameItemSameComponents(existing, remaining)) continue;
            int moved = Math.min(remaining.getCount(),
                    existing.getMaxStackSize() - existing.getCount());
            if (moved <= 0) continue;
            existing.grow(moved);
            remaining.shrink(moved);
            outputs.setChanged();
        }
    }

    /** 本地网格里现有多少「组」产物（非空格子数，供界面标签）。 */
    private int outputStacks() {
        int count = 0;
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) {
            if (!outputs.getItem(slot).isEmpty()) count++;
        }
        return count;
    }

    /** 打包本地网格（压实成非空列表）供界面自适应铺格 / 点击取物。 */
    public List<ItemStack> outputViews() {
        List<ItemStack> list = new ArrayList<>();
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) {
            ItemStack stack = outputs.getItem(slot);
            if (!stack.isEmpty()) list.add(stack.copy());
        }
        return list;
    }

    /** 玩家点格子取物：按压实下标移出一件（{@code amount<=0} 表示整叠）到背包。 */
    public boolean takeOutput(ServerPlayer player, int index, ItemStack expected, int mode) {
        if (!canConfigure(player) || !(player.containerMenu instanceof SelfIteratingSimChamberMenu menu)
                || menu.chamber() != this || !menu.stillValid(player)) return false;
        boolean changed = dev.recursivecraft.runtime.MachineOutputTransfer.take(
                outputs, index, expected, mode, menu, player.getInventory());
        if (changed) sync();
        return changed;
    }

    // ------------------------------------------------------------------ AE 回传

    /**
     * 把本地网格里的产物回传 AE。
     *
     * <p>{@link OutputMode#LOCAL} 时直接返回（产物全留在本地网格等玩家 / 管道取）；
     * {@link OutputMode#AUTO} 时按 {@code simChamberFlushStacks} 的每刻预算往网络里塞，塞不进去的
     * 留着下一 tick 继续（网络离线则落到 {@code PAUSED_NETWORK}）。
     */
    private void flush(@Nullable IGrid grid) {
        if (outputMode == OutputMode.LOCAL) return;
        boolean hasLocal = false;
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) {
            if (!outputs.getItem(slot).isEmpty()) {
                hasLocal = true;
                break;
            }
        }
        if (!hasLocal) return;
        if (grid == null) {
            setStatus(ChamberStatus.PAUSED_NETWORK);
            return;
        }
        int budget = Math.max(1, RecursiveCraftConfig.simChamberFlushStacks());
        int visits = 0;
        for (int slot = 0; slot < OUTPUT_CAPACITY && visits < budget; slot++) {
            ItemStack stack = outputs.getItem(slot);
            if (stack.isEmpty()) continue;
            visits++;
            long inserted = AeStorageAccess.insert(
                    grid, stack, stack.getCount(), false, IActionSource.empty());
            if (inserted <= 0) continue;
            stack.shrink((int) inserted);
            outputs.setChanged();
            if (stack.isEmpty()) outputs.setItem(slot, ItemStack.EMPTY);
        }
        if (visits > 0) setChanged();
    }


    /**
     * 取工作网络：优先用网络连接器绑定的 AE 网络（走 {@link MachineNetworkCache} 的 20 tick
     * 主线程缓存），没绑定时退回贴在线缆上的自身 grid node。两路都没有 → {@code null}
     * （状态机落到 {@code PAUSED_NETWORK}）。
     */
    @Nullable
    private IGrid grid(ServerLevel level) {
        if (networkAnchor != null) {
            long now = level.getGameTime();
            if (now >= nextGridResolve) {
                cachedGrid = MachineNetworkCache.resolve(level.getServer(), networkAnchor)
                        .map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
                nextGridResolve = now + 20;
            }
            if (cachedGrid != null) return cachedGrid;
        }
        if (mainNode.isOnline() && mainNode.getGrid() != null) return mainNode.getGrid();
        return null;
    }

    /** 绑定 / 解绑后立刻作废解析缓存，别让旧网络缓存再撑最多 20 tick。 */
    private void invalidateNetworkCache() {
        cachedGrid = null;
        nextGridResolve = 0L;
    }

    private boolean hasPower(@Nullable IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededAe = amount - fromFe;
        return neededAe <= 0 || grid != null && grid.getEnergyService().extractAEPower(
                neededAe, Actionable.SIMULATE, PowerMultiplier.CONFIG) + 0.0001 >= neededAe;
    }

    private void consumePower(@Nullable IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededAe = amount - fromFe;
        lastFeUsed = fromFe;
        lastAeUsed = (int) Math.ceil(neededAe);
        energy.consume(fromFe);
        dev.recursivecraft.runtime.AePowerTelemetry.feUsed(this, fromFe);
        if (neededAe > 0 && grid != null) {
            dev.recursivecraft.runtime.AePowerTelemetry.extract(this, grid.getEnergyService(),
                    neededAe, Actionable.MODULATE, PowerMultiplier.CONFIG);
        }
    }

    // ------------------------------------------------------------------ 视图与升级卡

    private ISimulationBridge bridge() {
        return SimulationBridges.get();
    }

    /**
     * 带缓存的模型快照：只有模型堆的组件真的变了（data / 等级 / 换模型）才重新解析。
     * 16 路并行时这一步每刻都会走，缓存掉注册表查询与物品堆分配是必要的。
     */
    private ModelView viewFor(int slot) {
        ItemStack stack = models.getItem(slot);
        if (stack.isEmpty()) {
            viewStacks[slot] = null;
            viewCache[slot] = null;
            return ModelView.INVALID;
        }
        ItemStack cached = viewStacks[slot];
        if (cached != null && ItemStack.matches(cached, stack)) {
            ModelView view = viewCache[slot];
            return view == null ? ModelView.INVALID : view;
        }
        ModelView view = bridge().view(stack);
        viewStacks[slot] = stack.copy();
        viewCache[slot] = view;
        return view;
    }

    private void invalidation(int slot) {
        viewStacks[slot] = null;
        viewCache[slot] = null;
    }

    private ModelView selectedView() {
        return selectedSlot < 0 ? ModelView.INVALID : viewFor(selectedSlot);
    }

    private SimpleContainer watched(SimpleContainer container) {
        container.addListener(ignored -> {
            setChanged();
            if (level != null && !level.isClientSide) {
                revision++;
                sync();
            }
        });
        return container;
    }

    private int countUpgrade(Predicate<ItemStack> predicate) {
        int count = 0;
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack stack = upgrades.getItem(slot);
            if (predicate.test(stack)) count += stack.getCount();
        }
        return Mth.clamp(count, 0, CARD_CAP);
    }

    private boolean isSpeedCard(ItemStack stack) {
        return TieredUpgradeCards.isSpeed(stack);
    }

    private boolean isCapacityCard(ItemStack stack) {
        return AE_CAPACITY_CARD.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private int installedSpeedCards() {
        return TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.SPEED);
    }

    private int installedCapacityCards() {
        return countUpgrade(this::isCapacityCard);
    }

    private int installedEfficiencyCards() {
        return countUpgrade(stack -> stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get()));
    }

    /** 增收卡数量（产物份数与单轮能耗同倍率放大：× 2^卡数）。 */
    public int installedFortuneCards() {
        return TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.FORTUNE);
    }

    public int energyCapacity() {
        int base = RecursiveCraftConfig.simChamberEnergyCapacity();
        return (int) Math.min(Integer.MAX_VALUE, (long) base * (4 + installedCapacityCards()) / 4L);
    }

    private int energyPercentPermille() {
        int max = Math.max(1, energy.getMaxEnergyStored());
        return Mth.clamp((int) ((long) energy.getEnergyStored() * 1000L / max), 0, 1000);
    }

    int flushStacksPerTick() {
        return Math.max(1, RecursiveCraftConfig.simChamberFlushStacks());
    }

    private static int saturatedAdd(int left, int right) {
        long sum = (long) left + right;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    private static int clampShort(int value) {
        return Mth.clamp(value, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private void setStatus(ChamberStatus next) {
        if (status == next) return;
        status = next;
        setChanged();
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    // ------------------------------------------------------------------ 菜单 / NBT

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.self_iterating_sim_chamber");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new SelfIteratingSimChamberMenu(containerId, inventory, this);
    }

    SimpleContainer models() {
        return models;
    }

    SimpleContainer catalyst() {
        return catalyst;
    }

    SimpleContainer outputs() {
        return outputs;
    }

    SimpleContainer upgrades() {
        return upgrades;
    }

    /** 供管道 / ME 输入总线抽取产出（只出不进，避免绕过取料逻辑）。 */
    public IItemHandler outputItemHandler() {
        return new IItemHandler() {
            @Override public int getSlots() {
                return OUTPUT_CAPACITY;
            }

            @Override public ItemStack getStackInSlot(int slot) {
                return slot < 0 || slot >= OUTPUT_CAPACITY ? ItemStack.EMPTY : outputs.getItem(slot);
            }

            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return stack;
            }

            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                if (slot < 0 || slot >= OUTPUT_CAPACITY || amount <= 0) return ItemStack.EMPTY;
                ItemStack stack = outputs.getItem(slot);
                if (stack.isEmpty()) return ItemStack.EMPTY;
                int taken = Math.min(amount, stack.getCount());
                ItemStack result = stack.copyWithCount(taken);
                if (!simulate) {
                    ItemStack remaining = stack.copy();
                    remaining.shrink(taken);
                    outputs.setItem(slot, remaining);
                }
                return result;
            }

            @Override public int getSlotLimit(int slot) {
                return 64;
            }

            @Override public boolean isItemValid(int slot, ItemStack stack) {
                return false;
            }
        };
    }

    @Nullable
    @Override
    public IGridNode getGridNode(Direction direction) {
        return mainNode.getNode();
    }

    @Override
    public AECableType getCableConnectionType(Direction direction) {
        return AECableType.SMART;
    }

    /**
     * 读取回传档。
     *
     * <p>新档存**枚举名**（{@code AUTO} / {@code LOCAL}）；旧档存的是三档 ordinal
     * （0 智能 / 1 全部 / 2 本地）——新二档的序号（AUTO=0 / LOCAL=1）与旧ordinal 会撞车
     * （旧 LOCAL=2 读成 1 会被误判成 AUTO），所以必须按存的是字符串还是整数区分。
     */
    private static OutputMode readOutputMode(CompoundTag tag) {
        String saved = tag.getString("output_mode");
        for (OutputMode mode : OutputMode.values()) {
            if (mode.name().equals(saved)) return mode;
        }
        // 旧档（整数 ordinal）：2 及以上归「输出本地」，0/1 归「自动回传」。
        return tag.getInt("output_mode") >= 2 ? OutputMode.LOCAL : OutputMode.AUTO;
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(GRID_NODE_TAG)) mainNode.loadFromNBT(tag.getCompound(GRID_NODE_TAG));
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.contains("network_dimension", Tag.TAG_STRING)
                && tag.contains("network_position", Tag.TAG_LONG)) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("network_dimension"));
            if (dimension != null) networkAnchor = GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(tag.getLong("network_position")));
        } else networkAnchor = null;
        runMode = RunMode.values()[Mth.clamp(tag.getInt("run_mode"), 0, RunMode.values().length - 1)];
        outputMode = readOutputMode(tag);
        status = ChamberStatus.values()[Mth.clamp(
                tag.getInt("status"), 0, ChamberStatus.values().length - 1)];
        selectedSlot = tag.contains("selected") ? tag.getInt("selected") : -1;
        completedRounds = tag.getLong("completed_rounds");
        autoRefillCatalyst = !tag.contains("auto_refill") || tag.getBoolean("auto_refill");
        enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        lastFeUsed = tag.getInt("last_fe_used");
        lastAeUsed = tag.getInt("last_ae_used");
        energy.setEnergy(tag.getInt("energy"));
        loadContainer(tag, "models", models, registries);
        loadContainer(tag, "catalyst", catalyst, registries);
        loadContainer(tag, "outputs", outputs, registries);
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"upgrades",upgrades,registries,true);
        else loadContainer(tag, "upgrades", upgrades, registries);
        // v0.25.23 及以前的内部「溢出缓冲」并入本地网格，避免旧存档产物丢失。
        ListTag legacy = tag.getList("overflow", Tag.TAG_COMPOUND);
        for (int index = 0; index < legacy.size(); index++) {
            ItemStack.parse(registries, legacy.getCompound(index)).ifPresent(this::enqueue);
        }
        for (int slot = 0; slot < MODEL_SLOTS; slot++) {
            invalidation(slot);
            resetSlot(slot);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        CompoundTag node = new CompoundTag();
        mainNode.saveToNBT(node);
        tag.put(GRID_NODE_TAG, node);
        if (owner != null) tag.putUUID("owner", owner);
        if (networkAnchor != null) {
            tag.putString("network_dimension", networkAnchor.dimension().location().toString());
            tag.putLong("network_position", networkAnchor.pos().asLong());
        }
        tag.putInt("run_mode", runMode.ordinal());
        // 存枚举名而非 ordinal：新二档 AUTO=0 / LOCAL=1 与旧三档（0/1/2）的序号会撞车。
        tag.putString("output_mode", outputMode.name());
        tag.putInt("status", status.ordinal());
        tag.putInt("selected", selectedSlot);
        tag.putLong("completed_rounds", completedRounds);
        tag.putBoolean("auto_refill", autoRefillCatalyst);
        tag.putBoolean("enabled", enabled);
        tag.putInt("last_fe_used", lastFeUsed);
        tag.putInt("last_ae_used", lastAeUsed);
        tag.putInt("energy", energy.getEnergyStored());
        saveContainer(tag, "models", models, registries);
        saveContainer(tag, "catalyst", catalyst, registries);
        saveContainer(tag, "outputs", outputs, registries);
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
    }

    private static void loadContainer(
            CompoundTag parent, String key, SimpleContainer container,
            HolderLookup.Provider registries) {
        container.clearContent();
        ListTag list = parent.getList(key, Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            int slot = entry.getInt("slot");
            if (slot < 0 || slot >= container.getContainerSize()) continue;
            ItemStack.parse(registries, entry.getCompound("stack"))
                    .ifPresent(stack -> container.setItem(slot, stack));
        }
    }

    private static void saveContainer(
            CompoundTag parent, String key, SimpleContainer container,
            HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("slot", slot);
            entry.put("stack", stack.save(registries));
            list.add(entry);
        }
        parent.put(key, list);
    }

    /** 每轮迭代需要的催化物数量（调试 / 界面用）。 */
    public int catalystPerRound() {
        return 1;
    }

    private final class SelfIteratingEnergyStorage implements IEnergyStorage {
        private int stored;

        @Override public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(Math.max(0, maxReceive), energyCapacity() - stored);
            if (!simulate && accepted > 0) {
                stored += accepted;
                setChanged();
            }
            if (!simulate && accepted > 0) dev.recursivecraft.runtime.AePowerTelemetry.feInput(SelfIteratingSimChamberBlockEntity.this, accepted);
            return accepted;
        }

        @Override public int extractEnergy(int maxExtract, boolean simulate) {
            return 0;
        }

        @Override public int getEnergyStored() {
            return stored;
        }

        @Override public int getMaxEnergyStored() {
            return energyCapacity();
        }

        @Override public boolean canExtract() {
            return false;
        }

        @Override public boolean canReceive() {
            return true;
        }

        void consume(int amount) {
            stored = Math.max(0, stored - amount);
        }

        void setEnergy(int amount) {
            stored = Mth.clamp(amount, 0, energyCapacity());
        }
    }
}
