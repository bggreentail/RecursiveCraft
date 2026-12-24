package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * I1 多合一战利品制造器。
 *
 * <p>把原版「战利品制造器」做成 4 通道合一 + 联网版：
 * <ul>
 *   <li><b>4 条通道</b>，每条 = 1 个怪物预测输入槽 + 1 个战利品输出槽；</li>
 *   <li><b>左侧列表</b>由 AE 网络里现有的怪物预测推导（生物 × 战利品），可勾选多项形成生产队列；</li>
 *   <li>队列按**通道数并行**推进：每条通道认领一项，四项互不重复；</li>
 *   <li>单轮能耗 = {@code 256 FE/t × 60gt = 15,360 FE}（HNN 实测锚点），加速卡只缩短周期并
 *       等比抬高 FE/t，**单轮能耗恒定**；</li>
 *   <li>产出照原版逻辑：**在产出那一刻消耗 1 个对应生物的预测**，产出该生物 {@code fabricator_drops}
 *       里选中的那一项（数量随数据包）。</li>
 * </ul>
 *
 * <p>队列有两种推进方式：{@code QUEUE}（按勾选顺序逐项推进，取不到料的项跳过）与
 * {@code ALL_OUTPUT}（整条队列一起开工：所有项的原料都齐了才推进，一个周期后同时产出）。
 * 右上角的总开关关掉后整台机器停机。
 */
public final class OmniLootFabricatorBlockEntity extends BlockEntity
        implements MenuProvider, SmallMachineBlock.Host, IInWorldGridNodeHost {
    /** 通道数（= 原版 4 台战利品制造器）。 */
    public static final int LANES = 4;
    /** 升级槽位数（v0.25.24 起 3 → 2 格）。 */
    public static final int UPGRADE_SLOTS = 2;
    /** 本地产出的**虚拟**容量：不再是界面槽位，界面按实际产物自适应铺格子。 */
    public static final int OUTPUT_CAPACITY = 128;
    /** 菜单里机器槽位总数：只剩 2 个升级槽（产出改为虚拟网格，不再占槽位）。 */
    public static final int MACHINE_SLOTS = UPGRADE_SLOTS;
    /** 单格同种升级卡的上限。 */
    public static final int CARD_LIMIT = ModContent.UPGRADE_CARD_LIMIT;
    /** 某种升级卡真正计入效果的上限（两格都塞满同理）。 */
    public static final int CARD_CAP = UPGRADE_SLOTS * CARD_LIMIT;
    /** 生产队列上限（防止界面无限堆）。 */
    public static final int MAX_JOBS = 256;

    /** 加速卡最多把周期压到多少刻。 */
    private static final int MIN_CYCLE_TICKS = 5;
    /** 一次从 AE 补预测的批量。 */
    private static final long PREDICTION_BATCH = 8L;
    /** 单条通道一次最多试几个候选项（跳过取不到料的项）。 */
    private static final int MAX_JOB_ATTEMPTS = 8;

    private static final ResourceLocation AE_SPEED_CARD =
            ResourceLocation.fromNamespaceAndPath("ae2", "speed_card");
    private static final ResourceLocation AE_CAPACITY_CARD =
            ResourceLocation.fromNamespaceAndPath("ae2", "capacity_card");
    private static final String GRID_NODE_TAG = "grid_node";

    /** 队列推进方式。 */
    public enum RunMode {
        /** 按序排队：通道从队列游标开始顺次认领，取不到料的项跳过、继续看后面的。 */
        QUEUE,
        /**
         * 全部产出：整条队列一起开工。
         *
         * <p>先按队列里每项所需的模型汇总原料需求，只要有任何一种料不齐就整体暂停（不消耗、
         * 不推进），直到料齐才开始计时；一个周期结束后把队列里所有产物**一次性同时产出**，
         * 并各扣 1 个对应的怪物预测。
         */
        ALL_OUTPUT
    }

    /** 回传模式：自动（产物自动回传 AE 网络）/ 输出本地（产物留在本地网格，玩家自取）。 */
    public enum OutputMode {
        AUTO, LOCAL
    }

    /** 新状态一律追加在末尾：旧存档存的是 ordinal，插在中间会让老档读成别的状态。 */
    public enum FabricatorStatus {
        IDLE, RUNNING, EMPTY_QUEUE, NO_PREDICTION, PAUSED_POWER, PAUSED_OUTPUT, PAUSED_NETWORK,
        /** 基本开关关闭：整台机器停机。 */
        STOPPED,
        /** 全部产出模式下「队列里还有项的原料没齐」，整批等待。 */
        PAUSED_MATERIAL
    }

    private static final IGridNodeListener<OmniLootFabricatorBlockEntity> NODE_LISTENER =
            new IGridNodeListener<>() {
                @Override public void onSaveChanges(
                        OmniLootFabricatorBlockEntity owner, IGridNode node) {
                    owner.setChanged();
                }
            };

    /** 队列里的一项：某生物的某个战利品。 */
    public record Job(String modelId, int dropIndex) {
    }

    private final SimpleContainer inputs = watched(new SimpleContainer(LANES));
    private final SimpleContainer outputs = watched(new SimpleContainer(OUTPUT_CAPACITY));
    private final SimpleContainer upgrades = watched(new SimpleContainer(UPGRADE_SLOTS));

    private final IManagedGridNode mainNode = GridHelper.createManagedNode(this, NODE_LISTENER)
            .setInWorldNode(true)
            .setFlags(GridFlags.REQUIRE_CHANNEL)
            .setIdlePowerUsage(1.0)
            .setTagName(GRID_NODE_TAG);

    private final int[] runtime = new int[LANES];
    private final int[] total = new int[LANES];
    private final int[] jobIndex = new int[LANES];

    private final List<Job> jobs = new ArrayList<>();
    private final OmniLootEnergyStorage energy = new OmniLootEnergyStorage();

    private UUID owner;
    private GlobalPos networkAnchor;
    private RunMode runMode = RunMode.QUEUE;
    private OutputMode outputMode = OutputMode.AUTO;
    private FabricatorStatus status = FabricatorStatus.EMPTY_QUEUE;
    private int cursor;
    private long completedRounds;
    private int lastFeUsed;
    private int lastAeUsed;
    private long revision;
    /** 基本开关（界面右上角）：关掉后整台机器停机 —— 不取料、不耗能、不推进，产物也不再回传。 */
    private boolean enabled = true;
    /** 「全部产出」整批周期的进度（{@code batchTotal<=0} 表示还没开工）。 */
    private int batchRuntime;
    private int batchTotal;

    private IGrid cachedGrid;
    private long nextGridResolve;

    private final ContainerData menuData = new ContainerData() {
        @Override public int get(int index) {
            if (index == 0) return status.ordinal();
            if (index == 1) return runMode.ordinal();
            if (index == 2) return outputMode.ordinal();
            if (index == 3) return energyPermille();
            if (index == 4) return activeLanes();
            if (index == 5) return jobs.size();
            if (index == 6) return clampShort(powerPerTick());
            if (index == 7) return clampShort((int) Math.min(Integer.MAX_VALUE, completedRounds));
            if (index == 8) return outputStacks();
            if (index >= 9 && index < 9 + LANES) {
                int lane = index - 9;
                // 「全部产出」没有通道概念，把整批进度挂在 0 号上给界面画条。
                if (runMode == RunMode.ALL_OUTPUT) {
                    if (lane != 0 || batchTotal <= 0) return 0;
                    return Mth.clamp(batchRuntime * 1000 / Math.max(1, batchTotal), 0, 1000);
                }
                if (total[lane] <= 0) return 0;
                return Mth.clamp(runtime[lane] * 1000 / Math.max(1, total[lane]), 0, 1000);
            }
            if (index >= 9 + LANES && index < 9 + LANES * 2) {
                int lane = index - 9 - LANES;
                return jobIndex[lane] + 1;
            }
            if (index == 9 + LANES * 2) return (int) Math.min(32767L, revision);
            // 18：AE 网络是否已探测到（绑定锚点或自身网格节点任一生效）——界面左上角的联网指示灯。
            if (index == 18) return networkOnline() ? 1 : 0;
            // 19：本刻由 AE 承担的用量（界面 AE 竖条用）。
            if (index == 19) return clampShort(lastAeUsed);
            // 20：基本开关（界面右上角按钮）。
            if (index == 20) return enabled ? 1 : 0;
            return 0;
        }

        @Override public void set(int index, int value) {
        }

        @Override public int getCount() {
            return OmniLootFabricatorMenu.DATA_COUNT;
        }
    };

    public OmniLootFabricatorBlockEntity(BlockPos pos, BlockState state) {
        super(HnnMachineContent.OMNI_FABRICATOR_ENTITY.get(), pos, state);
        mainNode.setVisualRepresentation(HnnMachineContent.OMNI_FABRICATOR_ITEM.get());
        for (int lane = 0; lane < LANES; lane++) jobIndex[lane] = -1;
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
        if (status == FabricatorStatus.PAUSED_NETWORK) status = FabricatorStatus.IDLE;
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

    /** 输入槽只吃怪物预测物品（HNN 的 prediction）。 */
    public boolean acceptsPrediction(ItemStack stack) {
        return bridge().isPrediction(stack);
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
        for (int slot = 0; slot < LANES; slot++) pop(level, inputs.removeItemNoUpdate(slot));
        for (int slot = 0; slot < OUTPUT_CAPACITY; slot++) {
            pop(level, outputs.removeItemNoUpdate(slot));
        }
        for (int slot = 0; slot < UPGRADE_SLOTS; slot++) pop(level, upgrades.removeItemNoUpdate(slot));
        setChanged();
    }

    @Override
    public void onMenuOpened(ServerPlayer player) {
        dev.recursivecraft.network.OmniLootFabricatorPayloads.send(player, worldPosition);
    }

    private void pop(ServerLevel level, ItemStack stack) {
        if (!stack.isEmpty()) net.minecraft.world.level.block.Block.popResource(level, worldPosition, stack);
    }

    public boolean setRunMode(Player player, RunMode mode) {
        if (!canConfigure(player)) return false;
        runMode = mode;
        // 换档时把整批周期与通道认领一并复位，避免带着上一档的中间态继续跑。
        batchRuntime = 0;
        batchTotal = 0;
        for (int lane = 0; lane < LANES; lane++) resetLane(lane);
        sync();
        return true;
    }

    /** 基本开关是否打开。 */
    public boolean runEnabled() {
        return enabled;
    }

    /** 基本开关（界面右上角）：关掉后整台机器停机 —— 不取料、不耗能、不推进。 */
    public boolean setEnabled(Player player, boolean value) {
        if (!canConfigure(player) || enabled == value) return false;
        enabled = value;
        batchRuntime = 0;
        batchTotal = 0;
        for (int lane = 0; lane < LANES; lane++) resetLane(lane);
        if (!enabled) setStatus(FabricatorStatus.STOPPED);
        sync();
        return true;
    }

    public boolean setOutputMode(Player player, OutputMode mode) {
        if (!canConfigure(player)) return false;
        outputMode = mode;
        sync();
        return true;
    }

    /** 勾选 / 取消勾选一项。返回是否真的改了队列。 */
    public boolean toggleJob(Player player, String modelId, int dropIndex) {
        if (!canConfigure(player) || modelId == null || modelId.isEmpty()) return false;
        ModelView view = bridge().byId(modelId);
        if (!view.valid() || dropIndex < 0 || dropIndex >= view.fabDrops().size()) return false;
        Job job = new Job(modelId, dropIndex);
        int existing = jobs.indexOf(job);
        if (existing >= 0) {
            jobs.remove(existing);
            releaseLaneFor(existing);
        } else {
            if (jobs.size() >= MAX_JOBS) return false;
            jobs.add(job);
        }
        if (jobs.isEmpty()) cursor = 0;
        else cursor = Math.floorMod(cursor, jobs.size());
        sync();
        return true;
    }

    public boolean clearJobs(Player player) {
        if (!canConfigure(player)) return false;
        jobs.clear();
        cursor = 0;
        for (int lane = 0; lane < LANES; lane++) jobIndex[lane] = -1;
        sync();
        return true;
    }

    /** 右键删除队列里的某一项（正在加工它的通道一并释放）。 */
    public boolean removeJob(Player player, int index) {
        if (!canConfigure(player) || index < 0 || index >= jobs.size()) return false;
        jobs.remove(index);
        releaseLaneFor(index);
        if (jobs.isEmpty()) cursor = 0;
        else cursor = Math.floorMod(cursor, jobs.size());
        sync();
        return true;
    }

    /**
     * 移除队列项后，把正在加工它的通道释放掉。
     *
     * <p>被移除项之后的项整体前移一位，所以所有更大的下标都要 -1；被移除项本身若在跑，
     * 直接让该通道作废（材料不退、也不用退——预测尚未消耗，产出也不会生成）。
     */
    private void releaseLaneFor(int removedIndex) {
        for (int lane = 0; lane < LANES; lane++) {
            if (jobIndex[lane] == removedIndex) {
                resetLane(lane);
            } else if (jobIndex[lane] > removedIndex) {
                jobIndex[lane]--;
            }
        }
    }

    /** 左侧列表：由 AE 网络的怪物预测推导出的「生物 × 战利品」。 */
    public List<dev.recursivecraft.network.OmniLootFabricatorPayloads.RowView> rows() {
        ISimulationBridge bridge = bridge();
        Map<String, Long> available = new LinkedHashMap<>(networkPredictions(gridAt()));
        for (int lane = 0; lane < LANES; lane++) {
            ItemStack stack = inputs.getItem(lane);
            if (!bridge.isPrediction(stack)) continue;
            ModelView view = bridge.view(stack);
            if (view.valid()) {
                available.merge(view.id(), (long) stack.getCount(),
                        OmniLootFabricatorBlockEntity::saturatingAdd);
            }
        }
        List<dev.recursivecraft.network.OmniLootFabricatorPayloads.RowView> rows = new ArrayList<>();
        for (var entry : available.entrySet()) {
            ModelView view = bridge.byId(entry.getKey());
            if (!view.valid()) continue;
            List<ItemStack> drops = view.fabDrops();
            for (int index = 0; index < drops.size(); index++) {
                rows.add(dev.recursivecraft.network.OmniLootFabricatorPayloads.RowView.of(
                        view, index, drops.get(index), entry.getValue(),
                        jobs.contains(new Job(view.id(), index))));
            }
        }
        rows.sort((left, right) -> {
            int byModel = left.modelId().compareTo(right.modelId());
            return byModel != 0 ? byModel : Integer.compare(left.dropIndex(), right.dropIndex());
        });
        return List.copyOf(rows);
    }

    /**
     * AE 网络里的怪物预测按「模型 id」汇总数量。
     *
     * <p>左侧列表的「可用 N」与「全部产出」模式的齐套判定共用这一个口径 —— 两边各算一遍
     * 是上一版「列表说可用、机器说缺料」的根源之一。
     */
    private Map<String, Long> networkPredictions(@Nullable IGrid grid) {
        Map<String, Long> available = new LinkedHashMap<>();
        if (grid == null) return available;
        ISimulationBridge bridge = bridge();
        for (var entry : AeStorageAccess.snapshotItemKeys(grid).entrySet()) {
            if (entry.getValue() <= 0) continue;
            ItemStack stack = entry.getKey().getReadOnlyStack();
            if (!bridge.isPrediction(stack)) continue;
            ModelView view = bridge.view(stack);
            if (view.valid()) {
                available.merge(view.id(), entry.getValue(),
                        OmniLootFabricatorBlockEntity::saturatingAdd);
            }
        }
        return available;
    }

    /** 生产队列快照（带「正在被哪条通道加工」）。 */
    public List<dev.recursivecraft.network.OmniLootFabricatorPayloads.QueueView> queueView() {
        List<dev.recursivecraft.network.OmniLootFabricatorPayloads.QueueView> view =
                new ArrayList<>(jobs.size());
        for (int index = 0; index < jobs.size(); index++) {
            Job job = jobs.get(index);
            ModelView model = bridge().byId(job.modelId());
            ItemStack drop = model.valid() && job.dropIndex() < model.fabDrops().size()
                    ? model.fabDrops().get(job.dropIndex()) : ItemStack.EMPTY;
            // 图标用战利品本身（与左侧列表一致：按产物呈现，不显示生物图标）。
            view.add(new dev.recursivecraft.network.OmniLootFabricatorPayloads.QueueView(
                    job.modelId(), drop, job.dropIndex(), drop, laneOf(index)));
        }
        return List.copyOf(view);
    }

    private int laneOf(int jobIndexValue) {
        for (int lane = 0; lane < LANES; lane++) {
            if (jobIndex[lane] == jobIndexValue) return lane;
        }
        return -1;
    }

    // ------------------------------------------------------------------ 逐刻逻辑

    public static void serverTick(
            Level ignored, BlockPos pos, BlockState state, OmniLootFabricatorBlockEntity fabricator) {
        if (!(fabricator.level instanceof ServerLevel serverLevel)) return;
        if (fabricator.enabled && fabricator.hasWork()) {
            dev.recursivecraft.runtime.PerformanceWorkScheduler.submit(
                    fabricator, () -> fabricator.tickServer(serverLevel));
        } else {
            dev.recursivecraft.runtime.PerformanceWorkScheduler.cancel(fabricator);
            SmallMachineBlock.setLit(fabricator.level, pos, false);
        }
    }

    private boolean hasWork() {
        if (!jobs.isEmpty()) return true;
        for (int lane = 0; lane < LANES; lane++) {
            if (jobIndex[lane] >= 0) return true;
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
     * （{@code src/hnnTest}）直接调用它来快进整轮，与 {@code MythicSpawnerBlockEntity}
     * 的 {@code tickFabricator} 同构。
     */
    void tickServer(ServerLevel level) {
        if (!enabled) {
            setStatus(FabricatorStatus.STOPPED);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        IGrid grid = grid(level);
        flush(grid);
        if (runMode == RunMode.ALL_OUTPUT) {
            tickBatch(level, grid);
            return;
        }
        releaseIdleInputs(grid);

        int active = 0;
        int tickPower = 0;
        for (int lane = 0; lane < LANES; lane++) {
            // 「通道忙不忙」看 jobIndex 而不是 runtime：认领那一 tick runtime 还是 0，
            // 若拿 runtime 判定，这条通道永远不会被计入运行、一轮也跑不完。
            if (jobIndex[lane] < 0) startRound(lane, grid);
            if (jobIndex[lane] >= 0) {
                tickPower = saturatedAdd(tickPower, tickPowerPerLane());
                active++;
            }
        }

        if (active == 0) {
            if (!isBlockedStatus()) {
                setStatus(jobs.isEmpty() ? FabricatorStatus.EMPTY_QUEUE : FabricatorStatus.IDLE);
            }
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        if (!hasPower(grid, tickPower)) {
            setStatus(FabricatorStatus.PAUSED_POWER);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        consumePower(grid, tickPower);
        setStatus(FabricatorStatus.RUNNING);
        SmallMachineBlock.setLit(level, worldPosition, true);

        for (int lane = 0; lane < LANES; lane++) {
            if (jobIndex[lane] < 0) continue;
            if (++runtime[lane] < total[lane]) continue;
            if (!completeRound(lane, grid)) continue;
            advanceCursor();
        }
        if ((level.getGameTime() & 15) == 0) setChanged();
    }

    private boolean isBlockedStatus() {
        return status == FabricatorStatus.NO_PREDICTION || status == FabricatorStatus.PAUSED_POWER
                || status == FabricatorStatus.PAUSED_OUTPUT || status == FabricatorStatus.PAUSED_NETWORK
                || status == FabricatorStatus.PAUSED_MATERIAL || status == FabricatorStatus.STOPPED;
    }

    /**
     * 给空闲通道认领一项并开始一轮。
     *
     * <p>从队列游标开始**顺次试候选项**，跳过「取不到料的项」继续看后面的：队列最上面那项
     * 暂时缺料时，原实现直接 {@code return} 会**卡住整个队列**，导致后面明明有料的项也不产出；
     * 现在缺料只跳过该项、继续检查后续（最多试 {@code MAX_JOB_ATTEMPTS} 项）。
     */
    private void startRound(int lane, @Nullable IGrid grid) {
        if (jobs.isEmpty()) {
            setStatus(FabricatorStatus.EMPTY_QUEUE);
            return;
        }
        int attempts = Math.min(jobs.size(), MAX_JOB_ATTEMPTS);
        boolean missingPrediction = false;
        for (int step = 0; step < attempts; step++) {
            int index = Math.floorMod(cursor + step, jobs.size());
            if (isClaimed(index)) continue;
            Job job = jobs.get(index);
            ModelView view = bridge().byId(job.modelId());
            if (!view.valid() || job.dropIndex() < 0 || job.dropIndex() >= view.fabDrops().size()) {
                // 数据包换了 / 模型没了：这一项永远不会成功，直接从队列里摘掉。
                jobs.remove(index);
                releaseLaneFor(index);
                if (jobs.isEmpty()) break;
                step--;
                attempts = Math.min(jobs.size(), MAX_JOB_ATTEMPTS);
                continue;
            }
            ItemStack drop = view.fabDrops().get(job.dropIndex());
            if (!outputCanAccept(drop, drop.getCount() * (1 << installedFortuneCards()))) {
                setStatus(FabricatorStatus.PAUSED_OUTPUT);
                return;
            }
            if (!ensurePrediction(lane, grid, view)) {
                // 该项暂时没料：标记后跳过它，继续看队列后面的项（否则整个队列会被卡死）。
                missingPrediction = true;
                continue;
            }
            if (!hasPower(grid, tickPowerPerLane())) {
                setStatus(FabricatorStatus.PAUSED_POWER);
                return;
            }
            runtime[lane] = 0;
            total[lane] = ticksPerRound();
            jobIndex[lane] = index;
            cursor = Math.floorMod(index + 1, jobs.size());
            setChanged();
            return;
        }
        if (missingPrediction) {
            setStatus(FabricatorStatus.NO_PREDICTION);
        } else if (!isBlockedStatus()) {
            setStatus(FabricatorStatus.IDLE);
        }
    }

    private boolean isClaimed(int index) {
        for (int lane = 0; lane < LANES; lane++) {
            if (jobIndex[lane] == index) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ 全部产出（整批）

    /**
     * 「全部产出」整批逻辑：队列里所有项一起开工。
     *
     * <p>先把队列里每项所需的模型汇总成原料需求（一项 = 1 个该模型的怪物预测），只要有任何
     * 一种料不齐就**整体暂停**（不消耗、不推进），直到料齐才开始计时；一个周期结束后把所有
     * 产物一次性同时产出，并各扣 1 个对应预测。四条通道在这档里不参与取料。
     */
    private void tickBatch(ServerLevel level, @Nullable IGrid grid) {
        pruneJobs();
        if (jobs.isEmpty()) {
            batchRuntime = 0;
            batchTotal = 0;
            setStatus(FabricatorStatus.EMPTY_QUEUE);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        // 这档统一从网络抽料：通道槽里上一档留下的预测先退回网络，否则会出现「料明明在机器里
        // 却算不齐」的假缺料。
        releaseAllLaneInputs(grid);

        int fortune = 1 << installedFortuneCards();
        for (Job job : jobs) {
            ModelView view = bridge().byId(job.modelId());
            if (!view.valid() || job.dropIndex() < 0 || job.dropIndex() >= view.fabDrops().size()) {
                continue;
            }
            ItemStack drop = view.fabDrops().get(job.dropIndex());
            if (!outputCanAccept(drop, drop.getCount() * fortune)) {
                setStatus(FabricatorStatus.PAUSED_OUTPUT);
                SmallMachineBlock.setLit(level, worldPosition, false);
                return;
            }
        }

        // 这两种「取不到料」的成因分开报：压根没连上 AE 网络 → 「网络离线」；连上了但队列里
        // 至少一项的模型预测不够 → 「原料不足，整批等待」。混成一个玩家查不出问题在哪。
        if (grid == null) {
            batchRuntime = 0;
            batchTotal = 0;
            setStatus(FabricatorStatus.PAUSED_NETWORK);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        Map<String, Long> need = batchNeed();
        if (!materialsReady(grid, need)) {
            batchRuntime = 0;
            batchTotal = 0;
            setStatus(FabricatorStatus.PAUSED_MATERIAL);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }

        int tickPower = saturatedMul(tickPowerPerLane(), jobs.size());
        if (!hasPower(grid, tickPower)) {
            setStatus(FabricatorStatus.PAUSED_POWER);
            SmallMachineBlock.setLit(level, worldPosition, false);
            return;
        }
        consumePower(grid, tickPower);
        setStatus(FabricatorStatus.RUNNING);
        SmallMachineBlock.setLit(level, worldPosition, true);

        if (batchTotal <= 0) batchTotal = ticksPerRound();
        if (++batchRuntime < batchTotal) return;
        // 周期末尾再确认一次：这一周期里料可能被别的东西抽走了。
        if (!materialsReady(grid, need)) {
            batchRuntime = 0;
            batchTotal = 0;
            setStatus(FabricatorStatus.PAUSED_MATERIAL);
            return;
        }
        completeBatch(grid);
        batchRuntime = 0;
        batchTotal = 0;
        if ((level.getGameTime() & 15) == 0) setChanged();
    }

    /** 整批的原料需求：每一项要 1 个「它所属模型的怪物预测」，按模型 id 汇总。 */
    private Map<String, Long> batchNeed() {
        Map<String, Long> need = new LinkedHashMap<>();
        for (Job job : jobs) need.merge(job.modelId(), 1L, Long::sum);
        return need;
    }

    /** 整批料是否齐（这档只认 AE 网络：通道槽已在开工前退回网络）。 */
    private boolean materialsReady(@Nullable IGrid grid, Map<String, Long> need) {
        if (need.isEmpty()) return true;
        Map<String, Long> available = networkPredictions(grid);
        for (var entry : need.entrySet()) {
            if (available.getOrDefault(entry.getKey(), 0L) < entry.getValue()) return false;
        }
        return true;
    }

    /** 一次性产出队列里所有项，每项各消耗 1 个对应模型的预测。 */
    private void completeBatch(@Nullable IGrid grid) {
        if (grid == null) {
            setStatus(FabricatorStatus.PAUSED_NETWORK);
            return;
        }
        for (Job job : jobs) {
            ModelView view = bridge().byId(job.modelId());
            if (!view.valid() || job.dropIndex() < 0 || job.dropIndex() >= view.fabDrops().size()) {
                continue;
            }
            if (takePrediction(grid, view, 1L) < 1L) {
                setStatus(FabricatorStatus.PAUSED_MATERIAL);
                return;
            }
        }
        int fortune = 1 << installedFortuneCards();
        for (Job job : jobs) {
            ModelView view = bridge().byId(job.modelId());
            if (!view.valid() || job.dropIndex() < 0 || job.dropIndex() >= view.fabDrops().size()) {
                continue;
            }
            ItemStack drop = view.fabDrops().get(job.dropIndex()).copy();
            if (fortune > 1) drop.setCount(drop.getCount() * fortune);
            if (!outputCanAccept(drop, drop.getCount())) {
                setStatus(FabricatorStatus.PAUSED_OUTPUT);
                return;
            }
            enqueue(drop);
            completedRounds++;
        }
    }

    /** 把「模型没了 / 掉落下标越界」的项从队列里摘掉（顺带释放占用它的通道）。 */
    private void pruneJobs() {
        for (int index = jobs.size() - 1; index >= 0; index--) {
            Job job = jobs.get(index);
            ModelView view = bridge().byId(job.modelId());
            if (view.valid() && job.dropIndex() >= 0 && job.dropIndex() < view.fabDrops().size()) {
                continue;
            }
            jobs.remove(index);
            releaseLaneFor(index);
        }
        if (jobs.isEmpty()) cursor = 0;
        else cursor = Math.floorMod(cursor, jobs.size());
    }

    // ------------------------------------------------------------------ 取料 / 退料

    /**
     * 把通道输入槽里的东西退回 AE 网络，腾出槽位。
     *
     * <p>旧实现在「槽里已有别的物品」时直接判失败：玩家取消勾选 A 改勾 B 之后，A 的预测还留在
     * 通道槽里，B 就**永远**取不到料（界面报「缺少对应的怪物预测」，左侧列表却还标着「可用 N」）。
     * 这里改成先把残留物退回网络。为了绝不吞物品，只有**模拟插入能整份放回**才真插 ——
     * 网络装不下就原样留着并返回 {@code false}。
     */
    private boolean releaseLaneInput(int lane, @Nullable IGrid grid) {
        ItemStack stack = inputs.getItem(lane);
        if (stack.isEmpty()) return true;
        if (grid == null) return false;
        AEItemKey key = AEItemKey.of(stack);
        if (key == null) return false;
        long room = AeStorageAccess.insertUnpowered(
                grid, key, stack.getCount(), true, IActionSource.empty());
        if (room < stack.getCount()) return false;
        AeStorageAccess.insertUnpowered(grid, key, stack.getCount(), false, IActionSource.empty());
        inputs.setItem(lane, ItemStack.EMPTY);
        inputs.setChanged();
        setChanged();
        return true;
    }

    /** 把四条通道的输入槽全部退回网络（「全部产出」开工前清台用）。 */
    private void releaseAllLaneInputs(@Nullable IGrid grid) {
        for (int lane = 0; lane < LANES; lane++) {
            if (!inputs.getItem(lane).isEmpty()) releaseLaneInput(lane, grid);
        }
    }

    /**
     * 通道空闲时把「队列里根本用不到的」预测退回网络。
     *
     * <p>队列被换过之后，旧料会长期占着通道槽；这台机器没有开放输入槽给玩家，不清掉只能一直
     * 卡着。只有「不是任何队列项所属模型」的预测才退，正在用的留着继续跑。
     */
    private void releaseIdleInputs(@Nullable IGrid grid) {
        if (grid == null) return;
        ISimulationBridge bridge = bridge();
        for (int lane = 0; lane < LANES; lane++) {
            if (jobIndex[lane] >= 0) continue;
            ItemStack stack = inputs.getItem(lane);
            if (stack.isEmpty() || !bridge.isPrediction(stack)) continue;
            ModelView view = bridge.view(stack);
            if (view.valid() && jobUsesModel(view.id())) continue;
            releaseLaneInput(lane, grid);
        }
    }

    private boolean jobUsesModel(String modelId) {
        for (Job job : jobs) {
            if (job.modelId().equals(modelId)) return true;
        }
        return false;
    }

    /**
     * 从网络抽 {@code want} 个该模型的怪物预测。
     *
     * <p>先用 {@code getPredictionDrop()} 造出来的「标准键」抽；取不满再退回网络快照，按模型 id
     * 找出**实际存着**的键继续抽 —— 只认标准键的话，一旦网络里的预测物品在组件 / NBT 上与标准键
     * 有细微差异，就会出现「左侧列表显示可用、机器却报缺少预测」的口径不一致。
     */
    private long takePrediction(@Nullable IGrid grid, ModelView view, long want) {
        if (grid == null || want <= 0) return 0;
        ItemStack wanted = view.prediction();
        AEItemKey canonical = wanted.isEmpty() ? null : AEItemKey.of(wanted);
        long taken = canonical == null ? 0
                : AeStorageAccess.extractUnpowered(
                        grid, canonical, want, false, IActionSource.empty());
        if (taken >= want) return taken;
        for (AEItemKey key : networkPredictionKeys(grid, view.id(), want - taken)) {
            if (key.equals(canonical)) continue;
            taken += AeStorageAccess.extractUnpowered(
                    grid, key, want - taken, false, IActionSource.empty());
            if (taken >= want) break;
        }
        return taken;
    }

    /** 网络快照里属于该模型的预测键（可能有多个，按快照顺序取到够 {@code want} 就停）。 */
    private List<AEItemKey> networkPredictionKeys(IGrid grid, String modelId, long want) {
        List<AEItemKey> keys = new ArrayList<>(2);
        long seen = 0;
        for (var entry : AeStorageAccess.snapshotItemKeys(grid).entrySet()) {
            if (entry.getValue() <= 0) continue;
            if (!isPredictionOf(entry.getKey().getReadOnlyStack(), modelId)) continue;
            keys.add(entry.getKey());
            seen += entry.getValue();
            if (seen >= want) break;
        }
        return keys;
    }

    /** 一轮完成：产出战利品、按原版时序**在产出这一刻消耗 1 个预测**。 */
    private boolean completeRound(int lane, @Nullable IGrid grid) {
        int index = jobIndex[lane];
        if (index < 0 || index >= jobs.size()) {
            resetLane(lane);
            return true;
        }
        Job job = jobs.get(index);
        ModelView view = bridge().byId(job.modelId());
        if (!view.valid() || job.dropIndex() >= view.fabDrops().size()) {
            jobs.remove(index);
            releaseLaneFor(index);
            resetLane(lane);
            return true;
        }
        ItemStack drop = view.fabDrops().get(job.dropIndex()).copy();
        // 增收卡口径与原版战利品制造器一致：产物份数 × 2^卡数（能耗同步抬高，见 tickPowerPerLane）。
        int fortune = 1 << installedFortuneCards();
        if (fortune > 1) drop.setCount(drop.getCount() * fortune);
        if (!outputCanAccept(drop, drop.getCount())) {
            setStatus(FabricatorStatus.PAUSED_OUTPUT);
            return false;
        }
        ItemStack prediction = inputs.getItem(lane);
        if (!isPredictionOf(prediction, view.id()) && !ensurePrediction(lane, grid, view)) {
            setStatus(FabricatorStatus.NO_PREDICTION);
            return false;
        }
        prediction = inputs.getItem(lane);
        if (prediction.isEmpty()) {
            setStatus(FabricatorStatus.NO_PREDICTION);
            return false;
        }
        prediction.shrink(1);
        inputs.setChanged();
        if (prediction.isEmpty()) inputs.setItem(lane, ItemStack.EMPTY);
        enqueue(drop);
        completedRounds++;
        resetLane(lane);
        setChanged();
        return true;
    }

    private void resetLane(int lane) {
        runtime[lane] = 0;
        total[lane] = 0;
        jobIndex[lane] = -1;
    }

    private void advanceCursor() {
        if (jobs.isEmpty()) {
            cursor = 0;
            return;
        }
        cursor = Math.floorMod(cursor, jobs.size());
    }

    /** 该通道的输入槽里是不是这个模型的预测。 */
    private boolean isPredictionOf(ItemStack stack, String modelId) {
        if (stack == null || stack.isEmpty()) return false;
        ISimulationBridge bridge = bridge();
        if (!bridge.isPrediction(stack)) return false;
        ModelView view = bridge.view(stack);
        return view.valid() && view.id().equals(modelId);
    }

    /**
     * 确保通道输入槽里有该模型的一个预测。
     *
     * <p>槽里已是同模型预测 → 直接可用；槽里是**别的模型**的预测（换过勾选留下的旧料）→
     * 先把它退回 AE 网络再取本模型的料。旧实现遇到这种残留直接判失败，通道会被永久卡死
     * （界面报「缺少对应的怪物预测」，左侧列表却还标着「可用 N」）；槽里是完全无关的物品
     * （玩家手动塞的）则不动，避免误吞。
     */
    private boolean ensurePrediction(int lane, @Nullable IGrid grid, ModelView view) {
        ItemStack existing = inputs.getItem(lane);
        if (!existing.isEmpty()) {
            if (isPredictionOf(existing, view.id())) return true;
            if (!bridge().isPrediction(existing)) return false;
            if (!releaseLaneInput(lane, grid)) return false;
        }
        if (grid == null) {
            setStatus(FabricatorStatus.PAUSED_NETWORK);
            return false;
        }
        long taken = takePrediction(grid, view, PREDICTION_BATCH);
        if (taken <= 0) return false;
        inputs.setItem(lane, view.prediction().copyWithCount((int) Math.min(64L, taken)));
        inputs.setChanged();
        setChanged();
        return true;
    }

    // ------------------------------------------------------------------ 能耗

    /** HNN 名义周期：60gt（{@code HostileConfig} 实测 {@code runtime >= 60}）。 */
    private int nominalTicks() {
        return Math.max(1, RecursiveCraftConfig.omniFabricatorCycleTicks());
    }

    private int ticksPerRound() {
        return Math.max(MIN_CYCLE_TICKS, nominalTicks() >> installedSpeedCards());
    }

    /**
     * 单条通道每刻功率（FE/t）。
     *
     * <p>单轮能耗 = {@code 256 × 60}，按实际周期摊回每刻：加速卡缩短周期时功率等比抬高，
     * **单轮能耗恒定**（与原版「256 FE/t 就是每刻成本」等价）。
     */
    private int tickPowerPerLane() {
        long perRound = (long) Math.max(1, RecursiveCraftConfig.omniFabricatorEnergyPerCycle())
                * nominalTicks();
        perRound = Math.max(1L, perRound >> installedEfficiencyCards())
                * (1L << installedFortuneCards());
        int ticks = ticksPerRound();
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, (perRound + ticks - 1) / ticks));
    }

    private int powerPerTick() {
        // 「全部产出」整批一起跑：队列里每项都算一条通道的功率。
        if (runMode == RunMode.ALL_OUTPUT) {
            return jobs.isEmpty() ? 0 : saturatedMul(tickPowerPerLane(), jobs.size());
        }
        int busy = activeLanes();
        long total = (long) tickPowerPerLane() * busy;
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    private int activeLanes() {
        int count = 0;
        for (int lane = 0; lane < LANES; lane++) if (jobIndex[lane] >= 0) count++;
        return count;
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

    // ------------------------------------------------------------------ 产出

    /** 本地网格还装不装得下 {@code count} 个该物品。 */
    private boolean outputCanAccept(ItemStack target, int count) {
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
        if (!canConfigure(player) || !(player.containerMenu instanceof OmniLootFabricatorMenu menu)
                || menu.fabricator() != this || !menu.stillValid(player)) return false;
        boolean changed = dev.recursivecraft.runtime.MachineOutputTransfer.take(
                outputs, index, expected, mode, menu, player.getInventory());
        if (changed) sync();
        return changed;
    }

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
            setStatus(FabricatorStatus.PAUSED_NETWORK);
            return;
        }
        int budget = Math.max(1, RecursiveCraftConfig.omniFabricatorFlushStacks());
        int visits = 0;
        for (int slot = 0; slot < OUTPUT_CAPACITY && visits < budget; slot++) {
            ItemStack stack = outputs.getItem(slot);
            if (stack.isEmpty()) continue;
            visits++;
            long inserted = AeStorageAccess.insert(grid, stack, stack.getCount(), false, IActionSource.empty());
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

    /** 列表推导用：允许在非 tick 路径（界面请求）里取网络。 */
    @Nullable
    private IGrid gridAt() {
        if (level instanceof ServerLevel serverLevel) {
            IGrid resolved = grid(serverLevel);
            if (resolved != null) return resolved;
        }
        return mainNode.isOnline() ? mainNode.getGrid() : null;
    }

    /** 界面左上角指示灯用：当前是否探测到 AE 网络（绑定锚点或自身网格节点任一生效）。 */
    private boolean networkOnline() {
        return gridAt() != null;
    }

    // ------------------------------------------------------------------ 视图与升级卡

    private ISimulationBridge bridge() {
        return SimulationBridges.get();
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
        int base = RecursiveCraftConfig.omniFabricatorEnergyCapacity();
        return (int) Math.min(Integer.MAX_VALUE, (long) base * (4 + installedCapacityCards()) / 4L);
    }

    private int energyPermille() {
        int max = Math.max(1, energy.getMaxEnergyStored());
        return Mth.clamp((int) ((long) energy.getEnergyStored() * 1000L / max), 0, 1000);
    }

    private static int saturatedAdd(int left, int right) {
        long sum = (long) left + right;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    private static int saturatedMul(int left, int right) {
        long product = (long) left * right;
        return product > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) product;
    }

    private static long saturatingAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private static int clampShort(int value) {
        return Mth.clamp(value, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private void setStatus(FabricatorStatus next) {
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
        return Component.translatable("block.recursivecraft.omni_loot_fabricator");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new OmniLootFabricatorMenu(containerId, inventory, this);
    }

    SimpleContainer inputs() {
        return inputs;
    }

    SimpleContainer outputs() {
        return outputs;
    }

    SimpleContainer upgrades() {
        return upgrades;
    }

    /** 供管道 / ME 输入总线抽取产出（只出不进）。 */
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
     * （0 智能 / 1 全部 / 2 本地）——新二档的序号（AUTO=0 / LOCAL=1）与旧 ordinal 会撞车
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

    /**
     * 读取运行档。
     *
     * <p>新档存**枚举名**；旧档存 ordinal —— 旧的 {@code ON_DEMAND}(1) 已并入「按序排队」
     * （两者代码路径本来就同构），旧档一律归 {@code QUEUE}，避免与新的 {@code ALL_OUTPUT}(1) 撞车。
     */
    private static RunMode readRunMode(CompoundTag tag) {
        String saved = tag.getString("run_mode");
        for (RunMode mode : RunMode.values()) {
            if (mode.name().equals(saved)) return mode;
        }
        return RunMode.QUEUE;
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
        runMode = readRunMode(tag);
        outputMode = readOutputMode(tag);
        status = FabricatorStatus.values()[Mth.clamp(
                tag.getInt("status"), 0, FabricatorStatus.values().length - 1)];
        cursor = tag.getInt("cursor");
        completedRounds = tag.getLong("completed_rounds");
        lastFeUsed = tag.getInt("last_fe_used");
        lastAeUsed = tag.getInt("last_ae_used");
        enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        energy.setEnergy(tag.getInt("energy"));
        loadContainer(tag, "inputs", inputs, registries);
        loadContainer(tag, "outputs", outputs, registries);
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"upgrades",upgrades,registries,true);
        else loadContainer(tag, "upgrades", upgrades, registries);
        jobs.clear();
        ListTag queue = tag.getList("jobs", Tag.TAG_COMPOUND);
        for (int index = 0; index < queue.size() && jobs.size() < MAX_JOBS; index++) {
            CompoundTag entry = queue.getCompound(index);
            String modelId = entry.getString("model");
            if (!modelId.isEmpty()) jobs.add(new Job(modelId, entry.getInt("drop")));
        }
        // v0.25.23 及以前的内部「溢出缓冲」并入本地网格，避免旧存档产物丢失。
        ListTag buffer = tag.getList("overflow", Tag.TAG_COMPOUND);
        for (int index = 0; index < buffer.size(); index++) {
            ItemStack.parse(registries, buffer.getCompound(index)).ifPresent(this::enqueue);
        }
        for (int lane = 0; lane < LANES; lane++) resetLane(lane);
        batchRuntime = 0;
        batchTotal = 0;
        if (jobs.isEmpty()) cursor = 0;
        else cursor = Math.floorMod(cursor, jobs.size());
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
        // 存枚举名而非 ordinal：运行档/回传档的档位数与含义都变过，序号会撞车。
        tag.putString("run_mode", runMode.name());
        tag.putString("output_mode", outputMode.name());
        tag.putInt("status", status.ordinal());
        tag.putInt("cursor", cursor);
        tag.putLong("completed_rounds", completedRounds);
        tag.putBoolean("enabled", enabled);
        tag.putInt("last_fe_used", lastFeUsed);
        tag.putInt("last_ae_used", lastAeUsed);
        tag.putInt("energy", energy.getEnergyStored());
        saveContainer(tag, "inputs", inputs, registries);
        saveContainer(tag, "outputs", outputs, registries);
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        ListTag queue = new ListTag();
        for (Job job : jobs) {
            CompoundTag entry = new CompoundTag();
            entry.putString("model", job.modelId());
            entry.putInt("drop", job.dropIndex());
            queue.add(entry);
        }
        tag.put("jobs", queue);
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

    private final class OmniLootEnergyStorage implements IEnergyStorage {
        private int stored;

        @Override public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(Math.max(0, maxReceive), energyCapacity() - stored);
            if (!simulate && accepted > 0) {
                stored += accepted;
                setChanged();
            }
            if (!simulate && accepted > 0) dev.recursivecraft.runtime.AePowerTelemetry.feInput(OmniLootFabricatorBlockEntity.this, accepted);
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
