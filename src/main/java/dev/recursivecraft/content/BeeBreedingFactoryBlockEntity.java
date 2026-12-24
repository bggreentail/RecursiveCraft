package dev.recursivecraft.content;

import cy.jdkdigital.productivebees.ProductiveBees;
import cy.jdkdigital.productivebees.capabilities.attributes.BeeAttributesHandler;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredient;
import cy.jdkdigital.productivebees.common.item.BeeCage;
import cy.jdkdigital.productivebees.common.item.Gene;
import cy.jdkdigital.productivebees.common.entity.bee.ConfigurableBee;
import cy.jdkdigital.productivebees.common.recipe.BeeBreedingRecipe;
import cy.jdkdigital.productivebees.common.recipe.AdvancedBeehiveRecipe;
import cy.jdkdigital.productivebees.common.recipe.CentrifugeRecipe;
import cy.jdkdigital.productivebees.init.ModItems;
import cy.jdkdigital.productivebees.init.ModRecipeTypes;
import cy.jdkdigital.productivebees.util.BeeHelper;
import cy.jdkdigital.productivebees.util.GeneAttribute;
import cy.jdkdigital.productivebees.util.GeneValue;
import cy.jdkdigital.productivelib.common.recipe.TagOutputRecipe;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.MachineNetworkCache;
import dev.recursivecraft.network.BeeFactoryPayloads;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;

public final class BeeBreedingFactoryBlockEntity extends BlockEntity
        implements MenuProvider, SmallMachineBlock.Host, ConnectorBindable {
    // ---------------------------------------------------------------- 槽位

    public static final int SLOT_COLS = 13;
    /** 蜜蜂输入：13 × 3 = 39 格（蜜蜂笼）。 */
    public static final int BEE_SLOTS = SLOT_COLS * 3;
    /**
     * 蜜蜂食物输入：13 × 3 = 39 格（**这只蜂要的花**，只校验不消耗）。
     *
     * <p>花 = JEI「蜜蜂采蜜」页里那只蜂的花，也就是 PB 蜂种数据里的
     * {@code flowerTag} / {@code flowerItem} / {@code flowerBlock}（没写 = 任意花）。
     */
    public static final int FOOD_SLOTS = SLOT_COLS * 3;
    /** 离心机输入：13 × 6 = 78 格。 */
    public static final int CENTRIFUGE_SLOTS = SLOT_COLS * 6;

    public static final int BEE_UPGRADE_SLOTS = 2;
    public static final int AE_UPGRADE_SLOTS = 2;
    /** 一组 = 蜜蜂 2 + AE 2；两台功能各一组，所以一共 8 格。 */
    public static final int UPGRADE_GROUP_SLOTS = BEE_UPGRADE_SLOTS + AE_UPGRADE_SLOTS;
    public static final int UPGRADE_SLOTS = 2 * UPGRADE_GROUP_SLOTS;

    public static final int UPGRADE_STACK_LIMIT = 5;

    public static final int AE_UPGRADE_STACK_LIMIT = 1;
    /** 基因注入目标：一个装满蜜蜂的蜂笼。 */
    public static final int GENE_TARGET_SLOTS = 1;

    public static final int OUTPUT_COLS = SLOT_COLS;
    public static final int OUTPUT_ROWS_TOTAL = 200;
    public static final int OUTPUT_SLOTS = OUTPUT_COLS * OUTPUT_ROWS_TOTAL;
    /** 画面上一屏几行、几格。 */
    public static final int OUTPUT_VISIBLE_ROWS = 3;
    public static final int OUTPUT_VISIBLE_SLOTS = OUTPUT_COLS * OUTPUT_VISIBLE_ROWS;
    /** 机器自己占用的**菜单**槽位总数（不含玩家背包；产出只算可见的 39 格）。 */
    public static final int MACHINE_SLOTS =
            BEE_SLOTS + FOOD_SLOTS + CENTRIFUGE_SLOTS + 2 * OUTPUT_VISIBLE_SLOTS
                    + UPGRADE_SLOTS + GENE_TARGET_SLOTS;

    /** 机器槽位在**菜单**里的起点。 */
    public static final int BEE_START = 0;
    public static final int FOOD_START = BEE_START + BEE_SLOTS;
    public static final int CENTRIFUGE_START = FOOD_START + FOOD_SLOTS;
    /** 蜜蜂产出：可见窗口 13 × 3 真槽位。 */
    public static final int BEE_OUTPUT_START = CENTRIFUGE_START + CENTRIFUGE_SLOTS;
    /** 离心产出：同样是 13 × 3 的可见窗口。 */
    public static final int CENT_OUTPUT_START = BEE_OUTPUT_START + OUTPUT_VISIBLE_SLOTS;
    public static final int UPGRADE_START = CENT_OUTPUT_START + OUTPUT_VISIBLE_SLOTS;
    /** 蜜蜂产出组 = 0,1（蜜蜂卡）+ 2,3（AE 卡）。 */
    public static final int HIVE_AE_START = UPGRADE_START + BEE_UPGRADE_SLOTS;
    /** 离心机组。 */
    public static final int CENT_UPGRADE_START = UPGRADE_START + UPGRADE_GROUP_SLOTS;
    public static final int CENT_AE_START = CENT_UPGRADE_START + BEE_UPGRADE_SLOTS;
    public static final int GENE_TARGET_START = UPGRADE_START + UPGRADE_SLOTS;
    public static final int PLAYER_START = MACHINE_SLOTS;

    // ---------------------------------------------------------------- 开关
    public static final int SW_RUNNING = 0;
    /** 提取基因：从备用蜂位取蜜蜂，榨出六类基因样本。 */
    public static final int SW_EXTRACT = 1;
    /** 自动回传（蜜蜂产物）。 */
    public static final int SW_BEE_RETURN = 2;
    /** 自动补充蜜脾。 */
    public static final int SW_REFILL = 3;
    /** 自动回传（离心产物）。 */
    public static final int SW_CENT_RETURN = 4;
    /** 自动提纯基因：同属性同取值的样本合成一份，纯度取和（封顶 100%，余量返还）。 */
    public static final int SW_PURIFY = 5;
    /** 蜂箱功能（繁育）总开关：关掉只停繁育，离心照跑。 */
    public static final int SW_HIVE = 6;
    /** 离心功能总开关。 */
    public static final int SW_CENTRIFUGE = 7;
    public static final int SWITCH_COUNT = 8;

    // ---------------------------------------------------------------- 缓存
    /** 机内流体缓存（mB）。 */
    public static final int FLUID_CAPACITY = 16_000;

    public static final int GENE_LIST_LIMIT = 512;
    /** 基因卡自动重拉间隔（刻）：面板开着时每 5 秒看一眼网络，新样本不用手点刷新。 */
    private static final int GENE_REFRESH_TICKS = 100;
    /** 周期性重拉的倒计时（只在有观众时走）。 */
    private int geneRefreshCooldown;
    /**
     * 蜜蜂产蜜脾的周期（刻）。速度升级会按倍率缩短 —— 与离心那条线同样的口径。
     *
     * <p>PB 的蜂箱产出配方（{@code AdvancedBeehiveRecipe}）本身只写「产出什么」，不写时长，
     * 时长是蜂箱自己的节奏，所以这里用机器参数（不是配方数据）。
     */
    private static final int PRODUCE_CYCLE_TICKS = 200;
    /**
     * 进度的内部刻度：**千分之一刻**。
     *
     * <p>叠卡现在是乘算，倍率会出现 ×1.2 / ×1.5 这种小数 —— 若进度按整「刻」累加，
     * ×1.2 会被取整回 1，卡片等于白放。所以内部按毫刻累加，界面上再除回去（两边同尺度，
     * 进度条比例不变）。
     */
    private static final int TICK_SCALE = 1000;

    private static final java.util.Map<String, Double> CARD_MULTIPLIERS = java.util.Map.of(
            "upgrade_time", 1.2,
            "upgrade_time_2", 1.5,
            "upgrade_productivity", 1.2,
            "upgrade_productivity_2", 1.5,
            "upgrade_productivity_3", 2.0,
            "upgrade_productivity_4", 2.6);

    private static final double AE_CARD_FACTOR = 2.0;

    private static final TagKey<net.minecraft.world.item.Item> C_FLOWERS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "flowers"));
    private static final ResourceLocation HONEY_TREAT =
            ResourceLocation.fromNamespaceAndPath("productivebees", "honey_treat");

    public enum Status {
        IDLE, RUNNING, NO_PARENTS, NO_RECIPE, NO_FOOD, OUT_OF_SPACE, UNBOUND, PAUSED,

        RESTING
    }

    private UUID owner;
    private GlobalPos networkAnchor;
    private final boolean[] switches = new boolean[SWITCH_COUNT];
    private Status status = Status.IDLE;

    private final SimpleContainer bees = watched(BEE_SLOTS);
    private final SimpleContainer food = watched(FOOD_SLOTS);
    private final SimpleContainer centrifugeIn = watched(CENTRIFUGE_SLOTS);
    /** 蜜蜂产出组：蜜蜂卡 2 + AE 卡 2。 */
    private final SimpleContainer beeUpgrades = watched(BEE_UPGRADE_SLOTS);
    private final SimpleContainer beeAeUpgrades = watched(AE_UPGRADE_SLOTS);
    /** 离心机组：蜜蜂卡 2 + AE 卡 2。 */
    private final SimpleContainer centrifugeUpgrades = watched(BEE_UPGRADE_SLOTS);
    private final SimpleContainer centrifugeAeUpgrades = watched(AE_UPGRADE_SLOTS);
    private final SimpleContainer geneTarget = watched(GENE_TARGET_SLOTS);
    private final ItemHandler itemHandler = new ItemHandler();
    private final FluidHandler fluidHandler = new FluidHandler();
    private final List<FluidStack> fluidOutput = new ArrayList<>();

    /** 蜜蜂产出：39 个可见真槽位（底层 13 × 200 = 2600 格）。 */
    private final SimpleContainer beeOutput = watched(OUTPUT_SLOTS);
    /** 离心产出：39 个可见真槽位（底层 13 × 200 = 2600 格）。 */
    private final SimpleContainer centrifugeOutput = watched(OUTPUT_SLOTS);

    private final List<ItemStack> beeOutputOverflow = new ArrayList<>();
    private final List<ItemStack> centrifugeOutputOverflow = new ArrayList<>();
    /** 待注入的基因样本（提取基因的产物，也是基因卡的列表来源）。 */
    private final List<ItemStack> geneSamples = new ArrayList<>();

    private final List<ItemStack> favoriteGenes = new ArrayList<>();
    /**
     * 基因列表的**版本号 + 脏标记**。
     *
     * <p>基因列表最长 512 条，每 tick 全量重发太重；只在列表变化时发一次，
     * 客户端按版本号认（版本一样就保留本地那份）。
     */
    private int geneRevision;
    private boolean geneListDirty = true;

    private final int[] beeProgress = new int[BEE_SLOTS];
    private final int[] beeTime = new int[BEE_SLOTS];
    /**
     * **烟测专用**的周期覆盖（刻）：{@code <= 0} = 用 PB 的正规周期公式。
     *
     * <p>PB 的 {@code timeInHive} 是配置值（默认 2400 刻），烟测等不起；夹具会调
     * {@link #setDebugCycleTicks(int)} 把它压到几十刻。正式玩法里没人调它，行为不变。
     */
    private int debugCycleTicks;
    /** 蜂箱线的产出次数（每次结算一组蜜脾）。 */
    private int producedTotal;
    private int centrifugedTotal;
    private int extractedTotal;
    private int injectedTotal;
    private final int[] centrifugeProgress = new int[CENTRIFUGE_SLOTS];
    private final int[] centrifugeTime = new int[CENTRIFUGE_SLOTS];

    // --------------------------------------------------------- 客户端快照
    private List<FluidStack> clientFluids = List.of();
    private List<ItemStack> clientGeneSamples = List.of();
    private List<ItemStack> clientFavoriteGenes = List.of();
    private int clientGeneRevision = -1;
    /** 两口产出的虚拟数据标记存储（>2600 格溢出的那份），同步给客户端展示。 */
    private List<ItemStack> clientBeeOverflow = List.of();
    private List<ItemStack> clientCentrifugeOverflow = List.of();
    /** 客户端镜像：两口产出**整仓**（2600 格）里各占了多少格（帧头显示 x / 2600 用）。 */
    private int clientOutputCells;
    private int[] clientBeeProgress = new int[BEE_SLOTS];
    private int[] clientBeeTime = new int[BEE_SLOTS];
    private int clientCentrifugeProgress;
    private int clientCentrifugeTime;
    private int clientStatus;
    private int clientFlags;
    private int clientSelected;
    private int clientCounters;

    public BeeBreedingFactoryBlockEntity(BlockPos pos, BlockState state) {
        super(BeeFactoryContent.BEE_BREEDING_FACTORY_ENTITY.get(), pos, state);
        switches[SW_RUNNING] = true;
        switches[SW_BEE_RETURN] = true;
        switches[SW_REFILL] = true;
        switches[SW_CENT_RETURN] = true;
        switches[SW_PURIFY] = true;
        switches[SW_HIVE] = true;
        switches[SW_CENTRIFUGE] = true;
    }

    private SimpleContainer watched(int size) {
        SimpleContainer container = new SimpleContainer(size);
        container.addListener(ignored -> {
            setChanged();
            if (level != null && !level.isClientSide) {
                syncToViewers(true);
            }
        });
        return container;
    }

    // ------------------------------------------------------------- 访问器
    public SimpleContainer bees() { return bees; }

    public SimpleContainer food() { return food; }

    public SimpleContainer centrifugeIn() { return centrifugeIn; }

    /** 蜜蜂那两格（产量 / 速度升级）。 */
    public SimpleContainer beeUpgrades() { return beeUpgrades; }

    /** 蜜蜂产出组的 AE 两格。 */
    public SimpleContainer beeAeUpgrades() { return beeAeUpgrades; }

    /** 离心机组的蜜蜂卡两格。 */
    public SimpleContainer centrifugeUpgrades() { return centrifugeUpgrades; }

    /** 离心机组的 AE 两格。 */
    public SimpleContainer centrifugeAeUpgrades() { return centrifugeAeUpgrades; }

    /** 对外物品接口：蜜蜂 / 食物 / 离心输入 / 升级 / 注入目标（供漏斗、管道、AUI 容器取用）。 */
    public net.neoforged.neoforge.items.IItemHandler itemHandler() { return itemHandler; }

    /** 对外流体接口：产出液体是**只出不进**的（这台机器不消耗液体）。 */
    public net.neoforged.neoforge.fluids.capability.IFluidHandler fluidHandler() {
        return fluidHandler;
    }

    public SimpleContainer geneTarget() { return geneTarget; }

    /** 蜜蜂产出的 2600 个真槽位（界面只显示其中 39 格）。 */
    public SimpleContainer beeOutput() { return beeOutput; }

    /** 离心产出的 2600 个真槽位（界面只显示其中 39 格）。 */
    public SimpleContainer centrifugeOutput() { return centrifugeOutput; }

    /** 蜜蜂产出的虚拟数据标记存储（超过 2600 格的那份）。 */
    public List<ItemStack> beeOutputOverflow() { return beeOutputOverflow; }

    /** 离心产出的虚拟数据标记存储（超过 2600 格的那份）。 */
    public List<ItemStack> centrifugeOutputOverflow() { return centrifugeOutputOverflow; }

    public List<FluidStack> fluidOutput() { return fluidOutput; }

    public List<ItemStack> geneSamples() { return geneSamples; }

    public boolean switchOn(int index) {
        return index >= 0 && index < SWITCH_COUNT && switches[index];
    }

    public Status status() { return status; }

    /** 第 slot 只蜜蜂的繁育进度（刻）。 */
    public int beeProgress(int slot) {
        return beeProgress[Math.clamp(slot, 0, BEE_SLOTS - 1)];
    }

    public int beeTime(int slot) {
        return beeTime[Math.clamp(slot, 0, BEE_SLOTS - 1)];
    }

    /** 客户端镜像：第 slot 只蜜蜂的进度（0~1 由屏幕自己换算）。 */
    public int clientBeeProgress(int slot) {
        return slot >= 0 && slot < clientBeeProgress.length ? clientBeeProgress[slot] : 0;
    }

    public int clientBeeTime(int slot) {
        return slot >= 0 && slot < clientBeeTime.length ? clientBeeTime[slot] : 0;
    }

    public int producedTotal() { return producedTotal; }

    public int centrifugedTotal() { return centrifugedTotal; }

    public int extractedTotal() { return extractedTotal; }

    public int injectedTotal() { return injectedTotal; }

    public int centrifugeProgress(int slot) {
        return centrifugeProgress[Math.clamp(slot, 0, CENTRIFUGE_SLOTS - 1)];
    }

    public int centrifugeTime(int slot) {
        return centrifugeTime[Math.clamp(slot, 0, CENTRIFUGE_SLOTS - 1)];
    }

    @Nullable
    public GlobalPos networkAnchor() { return networkAnchor; }

    /** 已绑定的 AE 网络锚点（用于界面上的「已连 AE 网络」状态灯）。 */
    public boolean bound() { return networkAnchor != null; }

    public void bindNetwork(GlobalPos anchor) {
        networkAnchor = anchor;
        setChanged();
        syncToViewers(true);
    }

    /** 解绑（无线连接器中键 + Shift）。 */
    public void clearNetwork() {
        networkAnchor = null;
        setChanged();
        syncToViewers(true);
    }

    /**
     * 无线连接器绑定这台机器 —— <b>右键</b>（{@code NetworkLinkerItem.useOn}）与
     * <b>中键</b>（{@code MachineBindingMouseHandler}）两条路最终都落到这里。
     *
     * <p>口径与其它机器一致：连接器上得先有网络锚点，锚点要能解析成在线网络、玩家还得有权限；
     * 三条任一不满足就按既有文案报错，不做「静默绑上但用不了」。
     */
    @Override
    public boolean bindConnector(ServerPlayer player, ItemStack connector) {
        if (!canConfigure(player)) {
            player.displayClientMessage(
                    Component.translatable("error.recursivecraft.machine_permission"), false);
            return false;
        }
        Optional<GlobalPos> anchor = AeNetworkLink.read(connector);
        if (anchor.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("error.recursivecraft.network_not_linked"), false);
            return false;
        }
        Optional<AeNetworkLink.ResolvedNetwork> network =
                AeNetworkLink.resolve(player.getServer(), anchor.get());
        if (network.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("error.recursivecraft.network_offline"), false);
            return false;
        }
        if (!AeNetworkLink.canAccess(player, network.get().grid())) {
            player.displayClientMessage(
                    Component.translatable("error.recursivecraft.network_permission"), false);
            return false;
        }
        bindNetwork(anchor.get());
        player.displayClientMessage(
                Component.translatable("message.recursivecraft.bee_factory.bound"), false);
        return true;
    }

    @Override
    public boolean unbindConnector(ServerPlayer player) {
        if (!canConfigure(player)) {
            player.displayClientMessage(
                    Component.translatable("error.recursivecraft.machine_permission"), false);
            return false;
        }
        if (networkAnchor == null) return false;
        clearNetwork();
        player.displayClientMessage(
                Component.translatable("message.recursivecraft.machine_unbound"), false);
        return true;
    }

    // ---------------------------------------------------- 客户端读取的快照
    public List<FluidStack> clientFluids() { return clientFluids; }

    public List<ItemStack> clientGeneSamples() { return clientGeneSamples; }

    /** 客户端：收藏的基因（列表里自动置顶的那几条）。 */
    public List<ItemStack> clientFavoriteGenes() { return clientFavoriteGenes; }

    /** 客户端：本地这份基因列表的版本号（注入时回传给服务端校验，防手速快带来的过期下标）。 */
    public int clientGeneRevision() { return clientGeneRevision; }

    /** 客户端：蜜蜂产出的虚拟数据（超过 2600 格的那份）。 */
    public List<ItemStack> clientBeeOutputOverflow() { return clientBeeOverflow; }

    /** 客户端：离心产出的虚拟数据（超过 2600 格的那份）。 */
    public List<ItemStack> clientCentrifugeOutputOverflow() { return clientCentrifugeOverflow; }

    /** 整仓占格数（蜜蜂产出 / 离心产出），给帧头 "x / 2600" 用。 */
    public int clientBeeOutputCells() { return clientOutputCells & 0xFFFF; }

    public int clientCentrifugeOutputCells() { return (clientOutputCells >>> 16) & 0xFFFF; }

    public int clientCentrifugeProgress() { return clientCentrifugeProgress; }

    public int clientCentrifugeTime() { return clientCentrifugeTime; }

    public Status clientStatus() {
        Status[] values = Status.values();
        return clientStatus >= 0 && clientStatus < values.length ? values[clientStatus] : Status.IDLE;
    }

    public boolean clientRunning() { return (clientFlags & 1) != 0; }

    public boolean clientBound() { return (clientFlags & 2) != 0; }

    public boolean clientSwitch(int index) { return (clientFlags & (1 << (index + 2))) != 0; }

    public int clientSelected() { return clientSelected; }

    public int clientBredTotal() { return clientCounters & 0xFFFF; }

    public int clientExtractedTotal() { return (clientCounters >>> 16) & 0xFFFF; }

    /** 客户端：把服务端下发的快照塞进本地方块实体（屏幕直接读这里）。 */
    public void acceptState(BeeFactoryPayloads.State state) {
        if (level == null || !level.isClientSide) return;
        clientFluids = state.fluids();
        // 基因列表只在服务端**变了**的时候才带过来（见 snapshot）：版本号没变就保留本地那份
        if (state.geneRevision() != clientGeneRevision) {
            clientGeneRevision = state.geneRevision();
            clientGeneSamples = state.geneSamples();
        }
        clientFavoriteGenes = state.favoriteGenes();
        clientBeeOverflow = state.beeOverflow();
        clientCentrifugeOverflow = state.centrifugeOverflow();
        clientOutputCells = state.outputCells();
        clientBeeProgress = state.beeProgress();
        clientBeeTime = state.beeTime();
        clientCentrifugeProgress = state.centrifugeProgress();
        clientCentrifugeTime = state.centrifugeTime();
        clientStatus = state.status();
        clientFlags = state.flags();
        clientSelected = state.selected();
        clientCounters = state.counters();
    }

    // ------------------------------------------------------------- 服务端
    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  BeeBreedingFactoryBlockEntity machine) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        machine.tickServer(serverLevel);
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state,
                                  BeeBreedingFactoryBlockEntity machine) {
        // World decoration is driven by game time in the renderer. Production stays server-only.
    }

    private List<ItemStack> visualBees = List.of(), lastVisualBees = List.of();
    private boolean visualWorking, lastVisualWorking;
    private int visualRevision;
    public List<ItemStack> visualBees() { return visualBees; }
    public boolean visualWorking() { return visualWorking; }
    public int visualRevision() { return visualRevision; }
    private List<ItemStack> visualSnapshot() {
        List<ItemStack> result = new ArrayList<>();
        for (int i=0;i<BEE_SLOTS;i++) if(!bees.getItem(i).isEmpty()) result.add(bees.getItem(i).copyWithCount(1));
        return List.copyOf(result);
    }
    private void syncVisuals(ServerLevel server) {
        if(server.getGameTime()%10!=0)return;
        var current=visualSnapshot();boolean working=status==Status.RUNNING;
        boolean same=current.size()==lastVisualBees.size();
        for(int i=0;same&&i<current.size();i++)same=ItemStack.isSameItemSameComponents(current.get(i),lastVisualBees.get(i));
        if(same&&working==lastVisualWorking)return;
        lastVisualBees=current;lastVisualWorking=working;
        server.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag=new CompoundTag();ListTag list=new ListTag();
        for(var stack:visualSnapshot())list.add(stack.save(registries));
        tag.put("VisualBees",list);tag.putBoolean("VisualWorking",status==Status.RUNNING);return tag;
    }
    @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }
    @Override public void handleUpdateTag(CompoundTag tag,HolderLookup.Provider registries) {
        List<ItemStack> result=new ArrayList<>();var list=tag.getList("VisualBees",10);
        for(int i=0;i<Math.min(BEE_SLOTS,list.size());i++)ItemStack.parse(registries,list.getCompound(i)).ifPresent(result::add);
        boolean same=result.size()==visualBees.size();
        for(int i=0;same&&i<result.size();i++)same=ItemStack.isSameItemSameComponents(result.get(i),visualBees.get(i));
        visualBees=List.copyOf(result);visualWorking=tag.getBoolean("VisualWorking");if(!same)visualRevision++;
    }
    @Override public void onDataPacket(net.minecraft.network.Connection connection,net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet,HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(),registries);
    }

    private void tickServer(ServerLevel level) {
        // 自愈：任何来源留下的**空液体栈**在这里清掉（空栈上包会直接把客户端踢下线）
        fluidOutput.removeIf(FluidStack::isEmpty);
        Optional<AeNetworkLink.ResolvedNetwork> network = network();
        if (!switches[SW_RUNNING]) {
            status = Status.PAUSED;
            syncVisuals(level);
            pushToViewers(level);
            return;
        }
        status = Status.IDLE;

        if (network.isPresent()) {
            IGrid grid = network.get().grid();
            if (switches[SW_BEE_RETURN]) flush(grid, beeOutput, beeOutputOverflow, true);
            if (switches[SW_CENT_RETURN]) {
                flush(grid, centrifugeOutput, centrifugeOutputOverflow, false);
                flushFluids(grid);
            }
            if (switches[SW_REFILL]) refillCentrifugeFromNetwork(grid);
        }

        // 真槽位腾出空间（回传 / 玩家取走）后，把虚拟数据里的份额**回填**进真槽位 ——
        // 界面上的格子才是「先来先出」的那 2600 格。
        refillOutputsFromOverflow();

        tickBreeding(level);
        tickCentrifuge(level);
        // 「提取基因」现在挂在每只蜜蜂自己的结算里（见 tickBee），这里不再单独扫 AC 库存。
        if (switches[SW_PURIFY]) purifyGenes();
        // 基因卡是「AE 网络视图」：面板开着时**定期自己重拉一次** ——
        // 不然新提取的样本要玩家手点「刷新」才出现，看起来就是「有些样本不在列表里」

        if (hasViewer(level)) {
            if (++geneRefreshCooldown >= GENE_REFRESH_TICKS) {
                geneRefreshCooldown = 0;
                refreshGenes();
            }
        } else {
            geneRefreshCooldown = 0;
        }
        SmallMachineBlock.setLit(level, worldPosition, status == Status.RUNNING);
        syncVisuals(level);
        pushToViewers(level);
        setChanged();
    }

    /** 现在有没有人开着这台机器的面板（没有就别做周期性重拉）。 */
    private boolean hasViewer(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (player.containerMenu instanceof BeeBreedingFactoryMenu menu
                    && menu.machine() == this) {
                return true;
            }
        }
        return false;
    }

    private Optional<AeNetworkLink.ResolvedNetwork> network() {
        if (networkAnchor == null || level == null || level.getServer() == null) {
            return Optional.empty();
        }
        return MachineNetworkCache.resolve(level.getServer(), networkAnchor);
    }

    // ------------------------------------------------------------- 蜂箱（产蜜脾）

    private void tickBreeding(ServerLevel level) {
        if (!switches[SW_HIVE]) {
            note(Status.PAUSED);
            return;
        }
        // 每个蜂位各跑各的进度条（异步结算）。
        // ★ 配方查找**一 tick 只算一次**（同一蜂种缓存），别每个蜂位查一遍。
        //   产出不再有「槽满就不结算」的闸门：2600 格真槽位装不下就进虚拟数据标记存储

        java.util.Map<String, RecipeHolder<AdvancedBeehiveRecipe>> recipeCache =
                new java.util.HashMap<>();
        for (int slot = 0; slot < BEE_SLOTS; slot++) {
            tickBee(level, slot, recipeCache);
        }
    }

    /** 推进第 slot 只蜜蜂自己的进度；条满就按蜂箱配方出货（花只校验不消耗），各自独立。 */
    private void tickBee(ServerLevel level, int slot,
                         java.util.Map<String, RecipeHolder<AdvancedBeehiveRecipe>> recipeCache) {
        ItemStack cage = bees.getItem(slot);
        if (!isFilledCage(cage)) {
            resetBee(slot);
            note(Status.NO_PARENTS);
            return;
        }
        String beeType = BeeCage.getBeeType(cage);
        if (beeType == null) {
            resetBee(slot);
            note(Status.NO_PARENTS);
            return;
        }

        if (geneExtractedCages.add(ItemStack.hashItemAndComponents(cage))) {
            extractAllGenes(level, cage);
            setChanged();
        }
        RecipeHolder<AdvancedBeehiveRecipe> recipe = recipeCache.get(beeType);
        if (recipe == null) {
            recipe = findProduceRecipe(level, beeType);
            if (recipe != null) recipeCache.put(beeType, recipe);
        }
        if (recipe == null) {
            resetBee(slot);
            note(Status.NO_RECIPE);
            return;
        }

        // 只校验不消耗
        Bee beeEntity = beeForSlot(level, slot, cage);
        if (beeEntity == null) {
            resetBee(slot);
            note(Status.NO_PARENTS);
            return;
        }
        if (!hasFlowerFor(beeEntity)) {
            note(Status.NO_FOOD);
            return;
        }

        // 判定直接调 PB 自己的三个方法（和它在蜂箱里的口径一字不差）：
        //   夜晚：require canOperateDuringNight()（昼行蜂晚上不干活）
        //   下雨：require canOperateDuringRain()（天气耐受 = 无 / 仅雨 的差别）
        //   雷暴：require canOperateDuringThunder()（要「任何」天气才扛得住雷）
        if (!canWorkNow(level, beeEntity)) {
            note(Status.RESTING);
            return;
        }
        beeTime[slot] = hiveCycleTicks() * TICK_SCALE;
        beeProgress[slot] += hiveWorkRate();
        note(Status.RUNNING);
        if (beeProgress[slot] < beeTime[slot]) return;
        // 出货：**直接调 PB 自己的方法**（连掷骰口径一起复用），再按 PB 那样补 productivity 基因加成
        List<ItemStack> produced = new ArrayList<>();
        for (ItemStack stack : BeeHelper.getBeeProduce(
                level, beeEntity, hiveBlockUpgrade(), hiveUpgradeModifier())) {
            applyProductivityGene(beeEntity, stack);

            // 加在 PB 那一整套（蜂箱升级的产量修正 + 产量基因）算完之后的总产出上；
            // PB 那几张产量升级卡已经由 getBeeProduce 的第 4 个参数生效了，这里只乘 AE 卡。
            produced.add(scaleCount(stack, hiveAeYieldFactor()));
        }
        beeProgress[slot] = 0;

        for (ItemStack stack : produced) {
            ItemStack leftover = enqueue(beeOutput, stack);
            if (!leftover.isEmpty()) addOverflow(beeOutputOverflow, leftover);
        }
        producedTotal++;
        // 「提取基因」= 每产出一次，就把**这只蜜蜂自身**的一份基因样本放进基因卡
        if (switches[SW_EXTRACT]) extractBeeGene(level, cage);
        setChanged();
    }

    private void resetBee(int slot) {
        beeProgress[slot] = 0;
        beeTime[slot] = 0;
    }

    /** 把一份产物的数量按倍率放大（取整、至少 1 个，绝不因为四舍五入把产物抹掉）。 */
    private static ItemStack scaleCount(ItemStack stack, double multiplier) {
        if (stack.isEmpty() || multiplier <= 1.0) return stack;
        ItemStack scaled = stack.copy();
        scaled.setCount((int) Math.max(1, Math.min(
                Math.round(stack.getCount() * multiplier), Integer.MAX_VALUE)));
        return scaled;
    }

    /**
     * 第 slot 个蜂位那只蜂的实体缓存。
     *
     * <p>{@code BeeCage.getEntityFromStack(..., true)} 每次都要反序列化一遍笼子的 NBT；
     * 蜂位放大到 39 个之后，每 tick 反序列化 39 次是纯浪费 —— 笼子没换就复用同一个实体。
     */
    private final ItemStack[] beeEntityCage = new ItemStack[BEE_SLOTS];
    private final Bee[] beeEntityCache = new Bee[BEE_SLOTS];

    @Nullable
    private Bee beeForSlot(ServerLevel level, int slot, ItemStack cage) {
        ItemStack cached = beeEntityCage[slot];
        if (cached != null && ItemStack.isSameItemSameComponents(cached, cage)) {
            return beeEntityCache[slot];
        }
        Bee bee = BeeCage.getEntityFromStack(cage, level, true);
        beeEntityCage[slot] = cage.copyWithCount(1);
        beeEntityCache[slot] = bee;
        return bee;
    }

    /** 按蜂种找 PB 的蜂箱产出配方（`AdvancedBeehiveRecipe`，运行时由 PB 生成 → 只能从配方表读）。 */
    @Nullable
    private RecipeHolder<AdvancedBeehiveRecipe> findProduceRecipe(ServerLevel level, String beeType) {
        // 走配方索引：建表时按蜂种 id 建好，之后 O(1)（原来是**每 tick 每个蜂位**扫 506 条配方）
        return dev.recursivecraft.compat.bee.BeeRecipeIndex.produce(level, beeType);
    }

    /**
     * 花位 = **食物槽里的花**，只校验不消耗。
     *
     * <p>判定对齐 **JEI「蜜蜂采蜜」页里那只蜂要的花** —— 也就是 PB 蜂种数据里的
     * {@code flowerTag} / {@code flowerItem} / {@code flowerBlock}
     * （蜂种没写花 = 默认 {@code #minecraft:flowers}）：
     *
     * <ul>
     *   <li>先用 PB 自己的 {@link ConfigurableBee#isFlowerItem(ItemStack)}：它管
     *       {@code flowerTag} / {@code flowerItem} / {@code flowerFluid}，
     *       语义就是「这蜂认不认这种花」，不是我发明的「花族物品就行」。</li>
     *   <li>★ 它**漏了 {@code flowerBlock}**：440 个蜂种里有 176 个只写 {@code flowerBlock}
     *       （thorium / brown_shroom …），这些蜂 {@code isFlowerItem} 对**任何**物品都返回
     *       false —— 机器于是永远 NO_FOOD，而 JEI「蜜蜂采蜜」页明明白白画着那块方块。
     *       这里按同一份数据补上这一支：物品是那个方块的物品形态（{@link BlockItem}）就认。</li>
     * </ul>
     *
     * <p>机器视为自带模拟升级（PB 的 {@code isSim()==true} 那一路），
     * 所以蜂不用外出采蜜，昼夜/天气闸门不参与。
     */
    private boolean hasFlowerFor(Bee bee) {
        for (int slot = 0; slot < FOOD_SLOTS; slot++) {
            ItemStack stack = food.getItem(slot);
            if (stack.isEmpty()) continue;
            if (bee instanceof ConfigurableBee configurable) {
                if (configurable.isFlowerItem(stack)) return true;
                if (matchesFlowerBlock(configurable, stack)) return true;
            } else if (stack.is(ItemTags.FLOWERS)) {
                return true;
            }
        }
        return false;
    }

    /** JEI「蜜蜂采蜜」页 {@code flowerBlock} 那一支：物品是这块方块的物品形态就算数。 */
    private static boolean matchesFlowerBlock(ConfigurableBee bee, ItemStack stack) {
        CompoundTag data = bee.getNBTData();
        if (data == null || !(stack.getItem() instanceof BlockItem blockItem)) return false;
        ResourceLocation flowerBlock = ResourceLocation.tryParse(data.getString("flowerBlock"));
        return flowerBlock != null
                && flowerBlock.equals(BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()));
    }

    private static boolean canWorkNow(ServerLevel level, Bee bee) {
        if (!(bee instanceof cy.jdkdigital.productivebees.common.entity.bee.ProductiveBee productive)) {
            return true;
        }
        // 固定时间的维度（下界 / 末地）PB 自己也不做昼夜判定 —— 照抄它的口径
        if (level.dimensionType().hasFixedTime()) return true;
        if (level.isNight() && !productive.canOperateDuringNight()) return false;
        if (level.isRaining() && !productive.canOperateDuringRain()) return false;
        if (level.isThundering() && !productive.canOperateDuringThunder()) return false;
        return true;
    }

    private int hiveCycleTicks() {
        if (debugCycleTicks > 0) return debugCycleTicks;
        int cycle;
        // PB 的特例：囤积蜂 / 采集蜂在蜂箱里的周期固定 100 刻
        // （AdvancedBeehiveBlockEntityAbstract#getTimeInHive 里的那两条判断）
        String hoarder = "productivebees:hoarder_bee";
        String collector = "productivebees:collector_bee";
        cycle = -1;
        for (int slot = 0; slot < BEE_SLOTS; slot++) {
            String type = BeeCage.getBeeType(bees.getItem(slot));
            if (hoarder.equals(type) || collector.equals(type)) {
                cycle = 100;
                break;
            }
        }
        if (cycle < 0) {
            int base = cy.jdkdigital.productivebees.ProductiveBeesConfig.GENERAL.timeInHive.get() / 4;
            double timeBonus =
                    cy.jdkdigital.productivebees.ProductiveBeesConfig.UPGRADES.timeBonus.get();
            int timeUpgrades = hiveUpgradeCount("upgrade_time_2");
            double modifier = Math.max(0.0, 1.0 - timeBonus * timeUpgrades);
            cycle = (int) (base * modifier + 20);
        }

        //   上面那一整段（PB 的 base÷4 + 速度升级Ⅱ 缩周期 + 特例 100 刻）算出来的周期一起除。
        return (int) Math.max(1,
                Math.round(cycle / aeCardFactor(beeAeUpgrades, "speed_card")));
    }

    /** 烟测夹具专用：覆盖产出周期（刻）。{@code <=0} 恢复成 PB 的正规公式。 */
    public void setDebugCycleTicks(int ticks) {
        debugCycleTicks = Math.max(0, ticks);
    }

    /** 当前实际使用的产出周期（刻）—— 夹具拿来断言/打印。 */
    public int cycleTicks() {
        return hiveCycleTicks();
    }

    /** 产量倍率：抄 PB 的 {@code 1 + 配置值 × 各档产量升级数量}（不再用我自己那套倍数）。 */
    private double hiveUpgradeModifier() {
        var upgrades = cy.jdkdigital.productivebees.ProductiveBeesConfig.UPGRADES;
        return 1.0
                + upgrades.productivityMultiplier.get() * hiveUpgradeCount("upgrade_productivity")
                + upgrades.productivityMultiplier2.get() * hiveUpgradeCount("upgrade_productivity_2")
                + upgrades.productivityMultiplier3.get() * hiveUpgradeCount("upgrade_productivity_3")
                + upgrades.productivityMultiplier4.get() * hiveUpgradeCount("upgrade_productivity_4");
    }

    /** PB 的蜜脾块带出条件：{@code U_block + U_prod4 > 0}。 */
    private boolean hiveBlockUpgrade() {
        return hiveUpgradeCount("upgrade_block") + hiveUpgradeCount("upgrade_productivity_4") > 0;
    }

    /** 数一数某个容器里某个 PB 升级装了几张（按注册名 path）。 */
    private static int upgradeCount(SimpleContainer container, String path) {
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            if (path.equals(stack.getItem().builtInRegistryHolder().key().location().getPath())) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 数一数「蜜蜂产出组」里某个 PB 升级装了几张。 */
    private int hiveUpgradeCount(String path) {
        return upgradeCount(beeUpgrades, path);
    }

    /** PB 的产量基因加成（逐字抄 {@code AdvancedBeehiveBlockEntity} 里那段）。 */
    private static void applyProductivityGene(Bee bee, ItemStack stack) {
        if (!bee.hasData(ProductiveBees.ATTRIBUTE_HANDLER)) return;
        BeeAttributesHandler data = bee.getData(ProductiveBees.ATTRIBUTE_HANDLER.get());
        GeneValue productivity = data.getAttributeValue(GeneAttribute.PRODUCTIVITY);
        if (productivity == null || productivity.getValue() <= 0) return;
        if (stack.getCount() == 1) {
            stack.grow(productivity.getValue());
        } else {
            float modifier = (1.0F / ((float) productivity.getValue() + 2.0F)
                    + ((float) productivity.getValue() + 1.0F) / 2.0F) * (float) stack.getCount();
            stack.grow(Math.round(modifier));
        }
    }

    // ------------------------------------------------------------- 离心
    private void tickCentrifuge(ServerLevel level) {

        // ★ 之前漏了这一句 —— 开关关了进度条照样推，「关闭离心机」是个假开关（已修）。
        if (!switches[SW_CENTRIFUGE]) {
            note(Status.PAUSED);
            return;
        }
        // 78 个输入位：产出不再有「槽满就停」的闸门 —— 2600 格装不下就进虚拟数据标记存储。
        for (int slot = 0; slot < CENTRIFUGE_SLOTS; slot++) {
            ItemStack input = centrifugeIn.getItem(slot);
            if (input.isEmpty()) {
                centrifugeProgress[slot] = 0;
                centrifugeTime[slot] = 0;
                continue;
            }
            CentrifugeRecipe recipe = centrifugeRecipe(level, slot, input);
            // 折算倍率：输入没直接配方时，按**它自己的配方**折算（蜜脾块 → 4 蜜脾）走那一份的离心

            // 折算只影响"这一次产出多少"，槽里始终还是玩家放进去的那个块。
            int units = 1;
            if (recipe == null) {
                ItemStack converted = convertForCentrifuge(level, input);
                if (!converted.isEmpty()) {
                    recipe = findCentrifugeRecipe(level, converted);
                    units = Math.max(1, converted.getCount());
                }
            }
            if (recipe == null) {
                centrifugeProgress[slot] = 0;
                centrifugeTime[slot] = 0;
                continue;
            }
            // 速度升级Ⅱ 缩总周期（base 先 ÷4），速度升级Ⅰ 走速度倍率（见 centrifugeSpeedMultiplier）
            centrifugeTime[slot] = centrifugeCycleTicks(recipe) * TICK_SCALE;

            int batch = Math.max(1, Math.min(Math.min(input.getCount(), 64),
                    centrifugeBatchModifier()));

            //   物品则永远有落点（真槽位 → 虚拟数据标记存储），所以这里没有空间闸门。
            centrifugeProgress[slot] += centrifugeWorkRate();
            note(Status.RUNNING);
            if (centrifugeProgress[slot] < centrifugeTime[slot]) continue;
            centrifugeProgress[slot] = 0;
            rollCentrifugeOutputs(level, recipe, units, batch);
            input.shrink(batch);
            if (input.isEmpty()) centrifugeIn.setItem(slot, ItemStack.EMPTY);
            centrifugeIn.setChanged();
            centrifugedTotal++;
            break;
        }
    }

    /** 离心一轮的时长：配方时间 ÷ 4，再乘速度升级Ⅱ 的线性减免，至少 1 刻。 */
    private int centrifugeCycleTicks(CentrifugeRecipe recipe) {
        int base = Math.max(1, recipe.getProcessingTime()) / 4;
        double timeBonus = cy.jdkdigital.productivebees.ProductiveBeesConfig.UPGRADES.timeBonus.get();
        int timeUpgrades = upgradeCount(centrifugeUpgrades, "upgrade_time_2");
        double modifier = Math.max(0.0, 1.0 - timeBonus * timeUpgrades);
        return Math.max(1, (int) (base * modifier));
    }

    /**
     * 一次处理几个输入（PB 的 "stack processing rate" 阶梯）：
     * {@code 1 + 4×产量Ⅰ + 8×产量Ⅱ + 16×产量Ⅲ + 32×产量Ⅳ}，上限 64（和 PB 一样）。
     */
    private int centrifugeBatchModifier() {
        int batch = Math.max(1, 1
                + 4 * upgradeCount(centrifugeUpgrades, "upgrade_productivity")
                + 8 * upgradeCount(centrifugeUpgrades, "upgrade_productivity_2")
                + 16 * upgradeCount(centrifugeUpgrades, "upgrade_productivity_3")
                + 32 * upgradeCount(centrifugeUpgrades, "upgrade_productivity_4"));

        //   和速度倍率是两码事：速度管"多久跑完一轮"，批次管"一轮同时处理几个输入"。
        double factor = aeCardFactor(centrifugeAeUpgrades, "speed_card");
        return (int) Math.max(1, Math.round(batch * factor));
    }

    /**
     * 不能直接离心的输入，按**它自己的配方**折算出能被离心的东西（典型：PB 的蜜脾块 → 4 蜜脾）。
     *
     * <p>份数读**合成配方**（JEI 上画着的那条：1 蜜脾块 → 4 蜜脾），换出来的东西还必须真的能离心，
     * 否则不算数。这只是**产出检测**用的折算，不改输入槽 —— 槽里始终还是玩家放进去的那个块。
     *
     * <p>数据包里没有那条合成配方时，退回资源蜜蜂自己的 {@code BeeHelper#getSingleComb}
     * （它按 {@code bee_type} 组件把「块」换算成「单份蜜脾」，连特殊蜜脾块一起管），按 1 份算。
     */
    private ItemStack convertForCentrifuge(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        if (findCentrifugeRecipe(level, stack) != null) return ItemStack.EMPTY;
        net.minecraft.world.item.crafting.CraftingInput input =
                net.minecraft.world.item.crafting.CraftingInput.of(
                        1, 1, List.of(stack.copyWithCount(1)));
        var holder = level.getRecipeManager()
                .getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
                .orElse(null);
        if (holder != null) {
            ItemStack converted = holder.value().assemble(input, level.registryAccess());
            if (!converted.isEmpty() && findCentrifugeRecipe(level, converted) != null) {
                return converted;
            }
        }
        ItemStack single = BeeHelper.getSingleComb(stack);
        if (!single.isEmpty() && findCentrifugeRecipe(level, single) != null) return single;
        return ItemStack.EMPTY;
    }

    @Nullable
    private CentrifugeRecipe findCentrifugeRecipe(ServerLevel level, ItemStack input) {
        // 走配方索引：建表时把 Ingredient 展开成「物品 + 组件 → 配方」，命中后由索引再复核一次。
        // ★ 这里原来是**每次全表扫 385 条** —— 离心处理、可离心判定、蜜脾块折算三条路都经过它。
        RecipeHolder<CentrifugeRecipe> holder =
                dev.recursivecraft.compat.bee.BeeRecipeIndex.centrifuge(level, input);
        return holder == null ? null : holder.value();
    }

    /** 第 slot 位的离心配方缓存：输入物品没变就不重查配方表（输入位有 78 个，必须省）。 */
    private final ItemStack[] centrifugeRecipeKey = new ItemStack[CENTRIFUGE_SLOTS];
    private final CentrifugeRecipe[] centrifugeRecipeCache = new CentrifugeRecipe[CENTRIFUGE_SLOTS];
    private final boolean[] centrifugeRecipeCached = new boolean[CENTRIFUGE_SLOTS];

    @Nullable
    private CentrifugeRecipe centrifugeRecipe(ServerLevel level, int slot, ItemStack input) {
        if (centrifugeRecipeCached[slot]
                && ItemStack.isSameItemSameComponents(centrifugeRecipeKey[slot], input)) {
            return centrifugeRecipeCache[slot];
        }
        CentrifugeRecipe recipe = findCentrifugeRecipe(level, input);
        centrifugeRecipeKey[slot] = input.copyWithCount(1);
        centrifugeRecipeCache[slot] = recipe;
        centrifugeRecipeCached[slot] = true;
        return recipe;
    }

    private void rollCentrifugeOutputs(ServerLevel level, CentrifugeRecipe recipe,
                                       int units, int batch) {
        double yield = centrifugeYieldMultiplier();
        int rolls = Math.max(1, units * Math.max(1, batch));
        for (int roll = 0; roll < rolls; roll++) {
            for (var entry : recipe.getRecipeOutputs().entrySet()) {
                TagOutputRecipe.ChancedOutput chanced = entry.getValue();
                // 每份独立掷骰：概率就是配方里的概率
                if (level.random.nextFloat() > chanced.chance()) continue;
                ItemStack[] candidates = chanced.ingredient().getItems();
                if (candidates.length == 0) continue;
                ItemStack picked = candidates[level.random.nextInt(candidates.length)].copy();
                int min = Math.max(1, chanced.min());
                int max = Math.max(min, chanced.max());
                // 数量也是每份独立掷（min..max），再乘产量升级倍率
                picked.setCount(min == max ? min : min + level.random.nextInt(max - min + 1));
                long boosted = Math.round(picked.getCount() * yield);
                // 2600 格真槽位先装；装不下的进虚拟数据标记存储（绝不为了塞进去改写数量）
                ItemStack rolled = picked.copyWithCount(
                        (int) Math.max(1, Math.min(boosted, Integer.MAX_VALUE)));
                ItemStack leftover = enqueue(centrifugeOutput, rolled);
                if (!leftover.isEmpty()) addOverflow(centrifugeOutputOverflow, leftover);
            }
        }
        FluidStack fluid = recipe.getFluidOutputs();
        if (fluid != null && !fluid.isEmpty()) {
            // 液体没有概率：按「份数 × 批次」线性换算，再乘同一个产量倍率

            long amount = Math.round(fluid.getAmount() * yield * rolls);
            acceptFluid(fluid.copyWithAmount(
                    (int) Math.max(1, Math.min(amount, Integer.MAX_VALUE))));
        }
    }

    private void acceptFluid(FluidStack incoming) {
        // ★ 空液体坚决不进列表：FluidStack.STREAM_CODEC 遇到空栈会直接抛
        //   EncoderException（Empty FluidStack not allowed），把玩家踢下线（实测踩过）。
        if (incoming == null || incoming.getAmount() <= 0) return;
        for (FluidStack existing : fluidOutput) {
            if (!FluidStack.isSameFluidSameComponents(existing, incoming)) continue;
            int room = FLUID_CAPACITY - fluidAmount();
            int moved = Math.min(Math.min(room, incoming.getAmount()), 64_000);
            existing.grow(moved);
            incoming.shrink(moved);
            if (incoming.isEmpty()) return;
        }
        int room = FLUID_CAPACITY - fluidAmount();
        if (room <= 0) return;
        fluidOutput.add(incoming.copyWithAmount(Math.min(room, incoming.getAmount())));
    }

    private int fluidAmount() {
        int amount = 0;
        for (FluidStack fluid : fluidOutput) amount += fluid.getAmount();
        return amount;
    }

    /**
     * 从 AE 里按离心配方拉原料，补满空着的离心输入槽（规范：不同蜜脾轮流获得机会）。
     *
     * <p>输入位放大到 78 格之后，**每 tick 最多补 4 格** —— 这个接口每格都要扫一遍配方表 +
     * AE 库存，不封顶会变成每 tick 几十次网络查询。
     */
    private static final int REFILL_SLOTS_PER_TICK = 4;

    private void refillCentrifugeFromNetwork(IGrid grid) {
        int budget = REFILL_SLOTS_PER_TICK;
        // ★ 一次补货只取**一份** AE 快照，这一 tick 的四个空槽共用（快照要建整张 ItemStack 表，
        //   原来每补一个槽就重取一次 = 最多 4 份/tick）。
        List<AeStorageAccess.StoredStack> stocked = null;
        for (int slot = 0; slot < CENTRIFUGE_SLOTS; slot++) {
            if (!centrifugeIn.getItem(slot).isEmpty()) continue;
            if (stocked == null) stocked = AeStorageAccess.snapshotStacks(grid);
            refillSlotFromNetwork(grid, slot, stocked);
            if (--budget <= 0) return;
        }
    }

    private boolean refillSlotFromNetwork(IGrid grid, int slot,
                                          List<AeStorageAccess.StoredStack> stocked) {
        // ① 配方直接认的原料（配方索引 O(1)，命中后由索引复核一次）
        for (AeStorageAccess.StoredStack stored : stocked) {
            ItemStack storedStack = stored.key();
            if (dev.recursivecraft.compat.bee.BeeRecipeIndex.centrifuge(
                    (ServerLevel) level, storedStack) == null) continue;
            if (putIntoCentrifugeSlot(grid, slot, storedStack, stored.amount())) return true;
        }
        // ② 兜底：配方里没有「直接离心的原料」，但有**能按自己配方折算**成离心原料的东西
        // （典型就是蜜脾块 → 单份蜜脾）。判据与加工时那条一模一样，所以拉进来的一定有人加工。
        for (AeStorageAccess.StoredStack stored : stocked) {
            ItemStack storedStack = stored.key();
            if (!isConvertibleToCentrifugeInput(storedStack)) continue;
            if (putIntoCentrifugeSlot(grid, slot, storedStack, stored.amount())) return true;
        }
        return false;
    }

    /** 把网络里那一摞里的前 64 个抽进离心输入槽；抽不动返回 {@code false}。 */
    private boolean putIntoCentrifugeSlot(IGrid grid, int slot, ItemStack storedStack, long amount) {
        long want = Math.min(64, amount);
        if (want <= 0) return false;
        AEItemKey key = AEItemKey.of(storedStack);
        if (key == null) return false;
        long taken = AeStorageAccess.extract(grid, key, want, false, IActionSource.empty());
        if (taken <= 0) return false;
        centrifugeIn.setItem(slot, key.toStack((int) Math.min(taken, 64)));
        setChanged();
        return true;
    }

    /**
     * 判定缓存：物品 → 能不能按自己的配方折算成离心原料。
     *
     * <p>★ 每条**自己**记时刻、过期（200 刻）了单独重算 —— 之前是「整张表一起 clear」，
     * 于是每 200 刻的那一次补货会把网络里**所有**物品重新折算一遍（每次折算都要查一遍
     * 合成配方表），刚好卡在最贵的那一 tick 上。
     */
    private record Convertible(boolean convertible, long tick) {
    }

    private final java.util.Map<Item, Convertible> convertibleCache = new java.util.HashMap<>();

    private boolean isConvertibleToCentrifugeInput(ItemStack stack) {
        if (!(level instanceof ServerLevel serverLevel) || stack.isEmpty()) return false;
        long now = serverLevel.getGameTime();
        Convertible cached = convertibleCache.get(stack.getItem());
        if (cached != null && now - cached.tick() <= 200) return cached.convertible();
        boolean convertible =
                !convertForCentrifuge(serverLevel, stack.copyWithCount(1)).isEmpty();
        convertibleCache.put(stack.getItem(), new Convertible(convertible, now));
        return convertible;
    }

    // ------------------------------------------------------------- 基因

    private void extractBeeGene(ServerLevel level, ItemStack cage) {
        if (!hasGeneRoom()) return;
        Bee bee = BeeCage.getEntityFromStack(cage, level, true);

        // 蜂种基因 1~4 个、属性基因 1 个；纯度跟 PB 一样 1~4（要靠提纯叠上去）。
        GeneAttribute[] all = GeneAttribute.values();
        GeneAttribute attribute = all[level.random.nextInt(all.length)];

        int purity = genePurity(level);
        ItemStack sample;
        if (attribute == GeneAttribute.TYPE) {
            String type = BeeCage.getBeeType(cage);
            if (type == null) return;
            // ★ 4 参版才是 (属性, 值, 数量, 纯度)；3 参版的第 3 个参数是**数量**，
            //   之前把纯度传进去，结果一个"样本"变成 15~54 个物品、纯度还随机（已修）。
            sample = Gene.getStack(GeneAttribute.TYPE, type,
                    1 + level.random.nextInt(4), purity);
        } else {
            BeeAttributesHandler data = bee == null
                    ? null : bee.getData(ProductiveBees.ATTRIBUTE_HANDLER.get());
            GeneValue value = data == null ? null : data.getAttributeValue(attribute);
            if (value == null || value == GeneValue.EMPTY) return;
            sample = Gene.getStack(attribute, value.getSerializedName(), 1, purity);
        }

        //   出来 → 可回传 AE → 基因卡再从 AE 里读。这里不再往虚拟列表里塞任何东西。
        ItemStack leftover = enqueue(beeOutput, sample);
        if (!leftover.isEmpty()) addOverflow(beeOutputOverflow, leftover);
        extractedTotal++;
        setChanged();
    }

    /** 已经做过「首次入槽全基因提取」的蜂笼（按物品哈希记，存 NBT，保证一只蜂只做一次）。 */
    private final java.util.Set<Integer> geneExtractedCages = new java.util.HashSet<>();

    /** 基因注入的目标蜂位（中键点蜜蜂格选中；-1 = 没选）。 */
    private int selectedBeeSlot = -1;

    public int selectedBeeSlot() { return selectedBeeSlot; }

    public int clientSelectedBeeSlot() { return clientSelected; }

    /** 中键点蜜蜂格：把这只蜂选成基因注入目标（不再搬动物品）。 */
    public boolean selectBeeSlot(Player player, int slot) {
        if (slot < 0 || slot >= BEE_SLOTS) return false;
        if (!canConfigure(player)) return false;
        if (!isFilledCage(bees.getItem(slot))) return false;
        selectedBeeSlot = selectedBeeSlot == slot ? -1 : slot;
        setChanged();
        syncToViewers(true);
        return true;
    }

    private void extractAllGenes(ServerLevel level, ItemStack cage) {
        List<ItemStack> samples = new ArrayList<>();
        String type = BeeCage.getBeeType(cage);
        if (type != null) {
            samples.add(Gene.getStack(GeneAttribute.TYPE, type, 1 + level.random.nextInt(4),
                    genePurity(level)));
        }
        Bee bee = BeeCage.getEntityFromStack(cage, level, true);
        BeeAttributesHandler data = bee == null
                ? null : bee.getData(ProductiveBees.ATTRIBUTE_HANDLER.get());
        if (data != null) {
            for (GeneAttribute attribute : GeneAttribute.values()) {
                if (attribute == GeneAttribute.TYPE) continue;
                GeneValue value = data.getAttributeValue(attribute);
                if (value == null || value == GeneValue.EMPTY) continue;
                samples.add(Gene.getStack(attribute, value.getSerializedName(), 1,
                        genePurity(level)));
            }
        }
        for (ItemStack sample : samples) {
            ItemStack leftover = enqueue(beeOutput, sample);
            if (!leftover.isEmpty()) addOverflow(beeOutputOverflow, leftover);
        }
        if (!samples.isEmpty()) extractedTotal += samples.size();
    }

    private static int genePurity(ServerLevel level) {
        return 18 + level.random.nextInt(34);
    }

    /** 从 AE 网络里扣掉一份这种基因；成功返回 true。 */
    private boolean extractGeneFromNetwork(ItemStack gene) {
        Optional<AeNetworkLink.ResolvedNetwork> resolved = network();
        if (resolved.isEmpty()) return false;
        AEItemKey key = AEItemKey.of(gene);
        if (key == null) return false;
        return AeStorageAccess.extract(resolved.get().grid(), key, 1, false,
                IActionSource.empty()) >= 1;
    }

    /** 把一份合成好的基因写回 AE 网络。 */
    private void insertGeneIntoNetwork(ItemStack gene) {
        Optional<AeNetworkLink.ResolvedNetwork> resolved = network();
        if (resolved.isEmpty()) return;
        AeStorageAccess.insert(resolved.get().grid(), gene, 1, false, IActionSource.empty());
    }

    public void refreshGenesFromNetwork(Player player) {
        if (!canConfigure(player)) return;
        refreshGenes();
    }

    /** 重拉基因列表（内部用：刷新按钮、面板打开、开着面板时的定期自动刷新）。 */
    private void refreshGenes() {
        Optional<AeNetworkLink.ResolvedNetwork> resolved = network();
        if (resolved.isEmpty()) return;
        List<ItemStack> found = new ArrayList<>();
        for (AeStorageAccess.StoredStack stored
                : AeStorageAccess.snapshotStacks(resolved.get().grid())) {
            ItemStack stack = stored.key();
            if (!isGene(stack)) continue;
            ItemStack entry = stack.copy();
            // 数量是**数据展示**用的（AE 里同 key 会并成一条），注入时仍按「一份」结算
            entry.setCount((int) Math.min(Math.max(1L, stored.amount()), Integer.MAX_VALUE));
            found.add(entry);
            if (found.size() >= GENE_LIST_LIMIT) break;
        }
        if (found.equals(geneSamples)) return;
        geneSamples.clear();
        geneSamples.addAll(found);
        syncGenes();
    }

    /** 基因列表变了：版本号 +1、打脏标记，并立刻推一帧给开着面板的人。 */
    private void syncGenes() {
        geneRevision++;
        geneListDirty = true;
        setChanged();
        syncToViewers(true);
    }

    public boolean toggleGeneFavorite(Player player, int index) {
        if (!canConfigure(player)) return false;
        if (index < 0 || index >= geneSamples.size()) return false;
        ItemStack sample = geneSamples.get(index);
        if (!isGene(sample)) return false;
        for (int slot = 0; slot < favoriteGenes.size(); slot++) {
            if (!ItemStack.isSameItemSameComponents(favoriteGenes.get(slot), sample)) continue;
            favoriteGenes.remove(slot);
            syncGenes();
            return true;
        }
        favoriteGenes.add(sample.copyWithCount(1));
        syncGenes();
        return true;
    }

    /** 这条样本收藏了没有（界面画标记/置顶用同一个判据）。 */
    public boolean isGeneFavorite(ItemStack sample) {
        for (ItemStack favorite : favoriteGenes) {
            if (ItemStack.isSameItemSameComponents(favorite, sample)) return true;
        }
        return false;
    }

    public List<ItemStack> favoriteGenes() { return favoriteGenes; }

    /** 自动提纯：同属性同取值的样本两份合成一份，纯度相加、封顶 100%，余量返还（原版合并口径）。 */
    private void purifyGenes() {
        for (int i = 0; i < geneSamples.size(); i++) {
            ItemStack left = geneSamples.get(i);
            if (!isGene(left)) continue;
            GeneAttribute attribute = Gene.getAttribute(left);
            String value = Gene.getValue(left);
            Integer purity = Gene.getPurity(left);
            if (attribute == null || value == null || purity == null || purity >= 100) continue;
            for (int j = i + 1; j < geneSamples.size(); j++) {
                ItemStack right = geneSamples.get(j);
                if (!isGene(right)) continue;
                if (Gene.getAttribute(right) != attribute) continue;
                if (!value.equals(Gene.getValue(right))) continue;
                Integer other = Gene.getPurity(right);
                if (other == null) continue;
                int merged = purity + other;
                // ★ 同样是 4 参版：(属性, 值, 数量, 纯度)；提纯后纯度 = 两份之和（封顶 100）
                // ★ 基因卡是 **AE 网络视图**：提纯要把两份**真样本从网络里扣掉**、再把合成的那份写回网络，

                if (!extractGeneFromNetwork(left) || !extractGeneFromNetwork(right)) return;
                ItemStack mergedStack = Gene.getStack(attribute, value, 1, Math.min(100, merged));
                insertGeneIntoNetwork(mergedStack);
                if (merged > 100) {
                    insertGeneIntoNetwork(Gene.getStack(attribute, value, 1, merged - 100));
                }
                geneSamples.set(i, mergedStack);
                if (merged > 100) {
                    geneSamples.set(j, Gene.getStack(attribute, value, 1, merged - 100));
                } else {
                    geneSamples.remove(j);
                }
                syncGenes();
                return;
            }
        }
    }

    /**
     * 基因注入：把选中的样本按纯度掷骰写进目标蜂笼里的蜜蜂（原版 {@code applyGenesToBee} 的口径）。
     *
     * @param indices 基因样本列表下标（客户端传回来的是它自己看到的那份列表的下标）
     * @param revision 客户端**解析这些下标时**看到的列表版本号 —— 和服务端当前版本不一致说明
     *                 列表已经变过（注入消耗 / 自动刷新），这批下标已经不可信，直接丢弃
     * @return 实际注入的属性条数；0 表示没有一条通过校验
     */
    public int injectGenes(ServerPlayer player, int[] indices, int revision) {

        int targetSlot = selectedBeeSlot;
        if (targetSlot < 0 || targetSlot >= BEE_SLOTS || !isFilledCage(bees.getItem(targetSlot))) {
            targetSlot = -1;
            for (int slot = 0; slot < BEE_SLOTS; slot++) {
                if (!isFilledCage(bees.getItem(slot))) continue;
                if (targetSlot >= 0) { targetSlot = -1; break; }
                targetSlot = slot;
            }
        }
        if (targetSlot < 0) {
            if (player != null) {
                player.displayClientMessage(
                        Component.translatable(
                                "message.recursivecraft.bee_factory.no_target"), true);
            }
            return 0;
        }

        //   下标（第一下注入已经把样本从列表里拿掉了），服务端按新列表解析当然一条都对不上。
        //   这里用版本号认：客户端解析下标时那份列表的版本对不上当前版本，就是过期批次 —— 静默丢弃，
        //   不弹提示、不误伤任何样本。
        if (revision != geneRevision) return 0;
        ItemStack cage = bees.getItem(targetSlot);
        if (!isFilledCage(cage) || level == null || level.isClientSide) return 0;
        if (indices.length == 0) return 0;
        int rolled = 0;
        Bee bee = BeeCage.getEntityFromStack(cage, level, true);
        if (bee == null) return 0;
        BeeAttributesHandler data = bee.getData(ProductiveBees.ATTRIBUTE_HANDLER.get());
        if (data == null) return 0;
        int applied = 0;
        List<ItemStack> used = new ArrayList<>();
        for (int index : indices) {
            if (index < 0 || index >= geneSamples.size()) continue;
            ItemStack sample = geneSamples.get(index);
            if (!isGene(sample)) continue;
            GeneAttribute attribute = Gene.getAttribute(sample);
            String value = Gene.getValue(sample);
            Integer purity = Gene.getPurity(sample);
            if (attribute == null || value == null || purity == null) continue;
            if (attribute == GeneAttribute.TYPE) continue;
            GeneValue geneValue = GeneValue.byName(value);
            if (geneValue == null) continue;
            rolled++;

            if (level.random.nextInt(100) < purity) {
                data.setAttributeValue(attribute, geneValue);
                applied++;
            }
            used.add(sample);
        }
        if (used.isEmpty()) {
            // 一条都没解析出来：要么选的全是「蜂种」样本（它不参与注入），要么样本已经不在列表里。

            if (player != null) {
                player.displayClientMessage(Component.translatable(
                        "message.recursivecraft.bee_factory.inject_empty"), true);
            }
            return 0;
        }
        bee.setData(ProductiveBees.ATTRIBUTE_HANDLER.get(), data);
        int originalCageHash = ItemStack.hashItemAndComponents(cage);
        BeeCage.captureEntity(bee, cage);
        // 注入会改写蜂笼组件；它仍是同一只蜂，不应在下一 tick 被当作新入槽蜂再次全量提取。
        if (geneExtractedCages.remove(originalCageHash)) {
            geneExtractedCages.add(ItemStack.hashItemAndComponents(cage));
        }
        bees.setItem(targetSlot, cage);   // 打回它自己那一格（不再搬去目标槽）
        geneSamples.removeAll(used);
        // 基因卡是 AE 网络视图：注入消耗的是**网络里的真样本**，别让它们留在网络里被重复利用
        for (ItemStack stack : used) extractGeneFromNetwork(stack);
        injectedTotal += applied;
        syncGenes();
        if (player != null) {

            player.displayClientMessage(Component.translatable(
                    applied > 0
                            ? "message.recursivecraft.bee_factory.injected"
                            : "message.recursivecraft.bee_factory.inject_failed",
                    applied, rolled), true);
        }
        return applied;
    }

    // ------------------------------------------------------------- 开关
    /** 切换一枚开关；返回切换后的状态。 */
    public boolean toggleSwitch(Player player, int index) {
        if (index < 0 || index >= SWITCH_COUNT) return false;
        if (!canConfigure(player)) return switches[index];
        switches[index] = !switches[index];
        setChanged();
        syncToViewers(true);
        return switches[index];
    }

    /** 直接压一枚开关（夹具 seed 用：世界是复用的，必须把状态压成已知值再断言）。 */
    public void setSwitch(int index, boolean on) {
        if (index < 0 || index >= SWITCH_COUNT) return;
        switches[index] = on;
        setChanged();
    }

    /**
     * 从第 {@code cellIndex} **格**倒一桶（界面是按格发下标的：一条 2000 mB 的液体堆占两格）。
     *
     * <p>只倒满桶：这一格不足 1000 mB 就不给，避免凭空造桶。
     */
    public ItemStack takeFluidBucket(Player player, int cellIndex) {
        if (cellIndex < 0 || !canConfigure(player)) return ItemStack.EMPTY;
        int cell = 0;
        for (int index = 0; index < fluidOutput.size(); index++) {
            FluidStack fluid = fluidOutput.get(index);
            int cells = Math.max(1, (fluid.getAmount() + 999) / 1000);
            if (cellIndex >= cell && cellIndex < cell + cells) {
                int offset = cellIndex - cell;
                int available = Math.min(1000, fluid.getAmount() - offset * 1000);
                if (available < 1000) return ItemStack.EMPTY;
                if (!(player instanceof ServerPlayer serverPlayer)) return ItemStack.EMPTY;
                ItemStack bucket = bucketFor(serverPlayer, fluid);
                if (bucket.isEmpty()) return ItemStack.EMPTY;
                fluid.shrink(1000);
                if (fluid.isEmpty()) fluidOutput.remove(index);
                setChanged();
                syncToViewers(true);
                return bucket;
            }
            cell += cells;
        }
        return ItemStack.EMPTY;
    }

    private ItemStack bucketFor(ServerPlayer player, FluidStack fluid) {
        ItemStack filled = fluid.getFluid().getBucket().getDefaultInstance();
        if (filled.isEmpty()) return ItemStack.EMPTY;
        if (network().isPresent()) {
            IGrid grid = network().get().grid();
            AEItemKey emptyKey = AEItemKey.of(new ItemStack(net.minecraft.world.item.Items.BUCKET));
            if (emptyKey != null
                    && AeStorageAccess.extract(grid, emptyKey, 1, false, IActionSource.empty()) >= 1) {
                return filled;
            }
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(net.minecraft.world.item.Items.BUCKET)) {
                stack.shrink(1);
                return filled;
            }
        }
        player.displayClientMessage(
                Component.translatable("message.recursivecraft.bee_factory.no_bucket"), false);
        return ItemStack.EMPTY;
    }

    /** 基因卡上的「清空选择 / 全选」由客户端自己算，这里只处理「注入」与「丢弃样本」。 */
    public boolean discardGeneSample(Player player, int index) {
        if (index < 0 || index >= geneSamples.size()) return false;
        if (!canConfigure(player)) return false;
        geneSamples.remove(index);
        syncGenes();
        return true;
    }

    public boolean setGeneTarget(Player player, int beeSlot) {
        return selectBeeSlot(player, beeSlot);
    }

    private boolean canConfigure(Player player) {
        return owner == null || player == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    // ------------------------------------------------------- 槽位准入规则
    public boolean acceptsBee(ItemStack stack) {
        return isFilledCage(stack) || stack.is(ModItems.BEE_CAGE.get())
                || stack.is(ModItems.STURDY_BEE_CAGE.get());
    }

    /**
     * 蜜蜂食物槽：**只挡蜂笼，别的都收**。
     *
     * <p>踩过的坑：原来按白名单收（花族 + 蜂蜜小食），但「这蜂吃什么」是按**蜂种**配的
     * （{@code breedingItem} 可能是花、是小食、也可能是别的模组物品），白名单必然漏 ——
     * 表现为「小食/食物放都放不进去」。原版繁育室的口径就是「槽 3/4 收任何不是蜂笼的东西」，
     * 照抄它：真正的判定交给蜂箱循环的 {@link #hasFlowerFor(Bee)}（= JEI「蜜蜂采蜜」页里
     * 那只蜂要的花；放错的只是占位、不会被消耗）。
     */
    public boolean acceptsFood(ItemStack stack) {
        return !stack.isEmpty() && !(stack.getItem() instanceof BeeCage);
    }

    /**
     * 离心输入：**只认「有配方的物品」**。
     *
     * <p>不把蜜脾块折算成蜜脾 —— 蜜脾块与蜜脾的产出不是一回事（PB 的配方是按
     * 物品 + {@code bee_type} 组件逐条配的：{@code configurable_honeycomb} 一套、
     * {@code configurable_comb} 另一套）。所以口径就是：配方认它，就能放、就能加工；
     * 配方不认，就挡在门外（放进去也只会占位）。
     */
    public boolean acceptsCentrifugeInput(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (level == null) return false;
        if (level.isClientSide) return true;
        ServerLevel serverLevel = (ServerLevel) level;
        // 配方直接认 → 收；否则能按**它自己的配方**折算成能被离心的东西（蜜脾块 → 4 蜜脾）→ 也收
        return findCentrifugeRecipe(serverLevel, stack) != null
                || !convertForCentrifuge(serverLevel, stack).isEmpty();
    }

    /**
     * 蜜蜂那两格：只吃资源蜜蜂的**产量升级**与**速度升级**（其余原版升级一律拒绝 ——
     * 「装进去也不生效」的假槽位是本模组一直要避免的）。
     */
    public boolean acceptsBeeUpgrade(ItemStack stack) {
        String path = path(stack);
        return switch (path) {
            case "upgrade_time", "upgrade_time_2", "upgrade_productivity",
                 "upgrade_productivity_2", "upgrade_productivity_3", "upgrade_productivity_4"
                    -> true;
            default -> false;
        };
    }

    public boolean acceptsAeUpgrade(ItemStack stack) {
        return TieredUpgradeCards.isSpeed(stack)||TieredUpgradeCards.isFortune(stack);
    }

    /** 任意一格升级位能吃下这张卡（菜单快速转移 / 潜行右键插卡共用）。 */
    public boolean acceptsUpgrade(ItemStack stack) {
        return acceptsBeeUpgrade(stack) || acceptsAeUpgrade(stack);
    }

    private static String path(ItemStack stack) {
        return stack.isEmpty() ? ""
                : stack.getItem().builtInRegistryHolder().key().location().getPath();
    }

    public boolean acceptsGeneTarget(ItemStack stack) {
        return isFilledCage(stack);
    }

    private static boolean isFilledCage(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BeeCage && BeeCage.isFilled(stack);
    }

    private static boolean isGene(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof Gene;
    }

    // --------------------------------------------------------- 缓存小工具
    /**
     * 每刻推进量（把「刻」换算成毫刻）：由蜜蜂模组的**速度升级**乘算而来。
     *
     * <p>每张卡乘一次 {@link #CARD_MULTIPLIERS} 里对应那条：1 张 {@code upgrade_time} = ×1.2、
     * 1 张 {@code upgrade_time_2} = ×1.5，同一个槽叠 4 张就乘 4 次。没有上限封顶，AE 那两格不参与。
     */
    /** 繁育每刻推进（蜜蜂产出组的倍率）。 */
    private int hiveWorkRate() {
        return (int) Math.round(TICK_SCALE * hiveSpeedMultiplier());
    }

    /** 离心每刻推进（离心机组的倍率）。 */
    private int centrifugeWorkRate() {
        return (int) Math.round(TICK_SCALE * centrifugeSpeedMultiplier());
    }

    private double hiveSpeedMultiplier() {
        return cardMultiplier(beeUpgrades, "upgrade_time", "upgrade_time_2")
                * aeCardFactor(beeAeUpgrades, "speed_card");
    }

    private double hiveAeYieldFactor() {
        return aeCardFactor(beeAeUpgrades, "fortune_card");
    }

    /** 离心机这组的速度倍率（同样：Ⅰ 只管倍率，Ⅱ 倍率 + 周期都管）。 */
    private double centrifugeSpeedMultiplier() {
        return cardMultiplier(centrifugeUpgrades, "upgrade_time", "upgrade_time_2")
                * aeCardFactor(centrifugeAeUpgrades, "speed_card");
    }

    /** 离心机这组的产量倍率（作用在离心产物数量上）。 */
    private double centrifugeYieldMultiplier() {
        return cardMultiplier(centrifugeUpgrades, "upgrade_productivity",
                "upgrade_productivity_2", "upgrade_productivity_3", "upgrade_productivity_4")
                * aeCardFactor(centrifugeAeUpgrades, "fortune_card");
    }

    /** 指定容器里出现的那张 AE 卡按 {@link #AE_CARD_FACTOR} 连乘（两张就是 ×4）。 */
    private static double aeCardFactor(SimpleContainer container, String path) {
        var kind=path.equals("speed_card")?TieredUpgradePolicy.Kind.SPEED:TieredUpgradePolicy.Kind.FORTUNE;
        return TieredUpgradePolicy.multiplier(TieredUpgradeCards.installedLevel(container,kind));
    }

    /** 把容器里出现的每一张卡按住它的乘数**连乘**（叠 4 张就是乘 4 次）。 */
    private static double cardMultiplier(SimpleContainer container, String... paths) {
        double factor = 1.0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            Double card = CARD_MULTIPLIERS.get(
                    stack.getItem().builtInRegistryHolder().key().location().getPath());
            if (card == null) continue;
            boolean wanted = false;
            for (String path : paths) {
                if (path.equals(stack.getItem().builtInRegistryHolder()
                        .key().location().getPath())) {
                    wanted = true;
                    break;
                }
            }
            if (!wanted) continue;
            for (int count = 0; count < stack.getCount(); count++) {
                factor *= card;
            }
        }
        return factor;
    }

    private boolean hasGeneRoom() {
        return geneSamples.size() < GENE_LIST_LIMIT;
    }

    // ------------------------------------------------- 39 格真槽位的装填小工具
    /**
     * 把物品并进**虚拟数据标记存储**：同物品同组件并成一条，count **不封 64**
     * （它是数据计数，不是槽位）。
     */
    private static void addOverflow(List<ItemStack> overflow, ItemStack incoming) {
        if (incoming.isEmpty()) return;
        for (int index = 0; index < overflow.size(); index++) {
            ItemStack existing = overflow.get(index);
            if (!ItemStack.isSameItemSameComponents(existing, incoming)) continue;
            long merged = (long) existing.getCount() + incoming.getCount();
            overflow.set(index, existing.copyWithCount(
                    (int) Math.min(merged, Integer.MAX_VALUE)));
            return;
        }
        overflow.add(incoming.copy());
    }

    /** 虚拟表里一共有多少**个**物品（界面上的「溢出 N」用的就是这个数）。 */
    public static long overflowCount(List<ItemStack> overflow) {
        long total = 0;
        for (ItemStack stack : overflow) total += Math.max(0, stack.getCount());
        return total;
    }

    /** 真槽位腾出空间后，把虚拟数据按先后顺序回填进真槽位（先来先回，绝不吞）。 */
    private void refillOutputsFromOverflow() {
        refillFromOverflow(beeOutput, beeOutputOverflow);
        refillFromOverflow(centrifugeOutput, centrifugeOutputOverflow);
    }

    private static void refillFromOverflow(SimpleContainer container, List<ItemStack> overflow) {
        for (int index = 0; index < overflow.size(); ) {
            ItemStack stack = overflow.get(index);
            if (stack.isEmpty()) {
                overflow.remove(index);
                continue;
            }
            int before = stack.getCount();
            ItemStack leftover = placeInto(container, stack, 0, container.getContainerSize());
            if (leftover.getCount() == before) return;   // 一格都进不去：等槽位腾空
            if (leftover.isEmpty()) overflow.remove(index);
            else overflow.set(index, leftover);
            if (!leftover.isEmpty()) return;
        }
    }

    /** 整仓（2600 格）里占了多少格 —— 帧头 "x / 2600" 用的就是这个数。 */
    private static int nonEmptyCells(SimpleContainer container) {
        int used = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (!container.getItem(slot).isEmpty()) used++;
        }
        return used;
    }

    // ------------------------------------------------- 产出落点（可见窗口优先）
    /** 每口产出当前滚到第几行（真值在服务端；菜单用 ContainerData 同步给客户端）。 */
    private final int[] outputScrollRow = new int[2];

    public int outputScrollRow(int window) {
        return window >= 0 && window < outputScrollRow.length ? outputScrollRow[window] : 0;
    }

    public void setOutputScroll(int window, int row) {
        if (window < 0 || window >= outputScrollRow.length) return;
        int clamped = Math.clamp(row, 0, Math.max(0, OUTPUT_ROWS_TOTAL - OUTPUT_VISIBLE_ROWS));
        if (clamped == outputScrollRow[window]) return;
        outputScrollRow[window] = clamped;
        setChanged();
    }

    private ItemStack enqueue(SimpleContainer container, ItemStack incoming) {
        ItemStack remaining = incoming.copy();
        if (remaining.isEmpty()) return ItemStack.EMPTY;
        return placeInto(container, remaining, 0, container.getContainerSize());
    }

    /** 在 {@code [from, to)} 这一段里**先并堆、再占空格**（一格最多 64）。 */
    private static ItemStack placeInto(SimpleContainer container, ItemStack incoming,
                                       int from, int to) {
        ItemStack remaining = incoming.copy();
        int low = Math.max(0, from);
        int high = Math.min(container.getContainerSize(), to);
        for (int slot = low; slot < high && !remaining.isEmpty(); slot++) {
            ItemStack existing = container.getItem(slot);
            if (existing.isEmpty()) continue;
            if (!ItemStack.isSameItemSameComponents(existing, remaining)) continue;
            int moved = Math.min(remaining.getCount(),
                    existing.getMaxStackSize() - existing.getCount());
            if (moved <= 0) continue;
            existing.grow(moved);
            remaining.shrink(moved);
            container.setChanged();
        }
        for (int slot = low; slot < high && !remaining.isEmpty(); slot++) {
            if (!container.getItem(slot).isEmpty()) continue;
            int moved = Math.min(remaining.getCount(), remaining.getMaxStackSize());
            container.setItem(slot, remaining.copyWithCount(moved));
            remaining.shrink(moved);
        }
        return remaining;
    }

    /** 每刻最多尝试回传多少格（产出是 2600 格 × 2 口，不能每 tick 全扫）。 */

    /**
     * 每条输出线**每 tick 最多处理多少格**。
     *
     * <p>原来是 {@code OUTPUT_SLOTS}（= 2600），也就是「每 tick 尽量把整张输出表推完」——
     * 输出越满、每 tick 的网络写入越多，机器挂久了就单调变卡。现在改成一个**常数预算**：
     * 每 tick 只取这么多个非空格（同种物品还会合并成一次写入），剩下的下一 tick 继续，
     * 2600 格全满也要 41 刻才轮完一圈 —— 足够快，但不再有「一次推几千次」的尖峰。
     */
    private static final int FLUSH_SLOTS_PER_TICK = 64;

    private static final int FLUSH_SLOTS_PER_TICK_BURST = OUTPUT_SLOTS;
    /** 回传游标（轮转推进，保证 2600 格里每一格都会轮到）。 */
    private int beeFlushCursor;
    private int centrifugeFlushCursor;

    /**
     * 自动回传：在这口产出的**真槽位**里轮转着往 AE 送，网络拒收就留在原位等下一轮（不吞物品）。
     *
     * <p>槽位是有限的（13 × 200 = 2600），所以没有「缓存条数上限」那条判断了；但也不能每 tick
     * 全扫一遍 —— 用游标每 tick 只尝试 {@link #FLUSH_SLOTS_PER_TICK} 格。
     */
    private void flush(IGrid grid, SimpleContainer container, List<ItemStack> overflow,
                       boolean beeLine) {
        // 溢出应急：这条线的虚拟溢出表非空 = 真槽位已经满了 → 这一 tick 临时放开到「尽力推完」，
        // 把积压追回去；没溢出时才走平时的 64/tick 匀速档。
        int budget = overflow.isEmpty() ? FLUSH_SLOTS_PER_TICK : FLUSH_SLOTS_PER_TICK_BURST;
        int size = container.getContainerSize();
        int cursor = beeLine ? beeFlushCursor : centrifugeFlushCursor;
        int scanned = 0;
        int taken = 0;
        // ★ ① 同种物品**合并成一次 insert**：这一轮扫到的格子先按 AEItemKey（含组件）分组，
        //   每组只发一次「这种物品 × 总数」，再把网络收下的量按槽序分回去。
        //   原来是一个非空格一次 insert（同种物品占 200 格就是 200 次网络写入），
        //   现在退化成「物品种数」次 —— 语义完全一样，只是次数从格数降到种数。
        java.util.Map<AEItemKey, java.util.List<Integer>> batches = new java.util.LinkedHashMap<>();
        while (size > 0 && scanned < size && taken < budget) {
            int slot = cursor;
            cursor = (cursor + 1) % size;
            scanned++;
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            AEItemKey key = AEItemKey.of(stack);
            if (key == null) continue;
            taken++;
            batches.computeIfAbsent(key, ignored -> new java.util.ArrayList<>()).add(slot);
        }
        if (beeLine) beeFlushCursor = cursor;
        else centrifugeFlushCursor = cursor;
        budget -= taken;
        for (java.util.Map.Entry<AEItemKey, java.util.List<Integer>> batch : batches.entrySet()) {
            long total = 0;
            for (int slot : batch.getValue()) total += container.getItem(slot).getCount();
            if (total <= 0) continue;
            long inserted = AeStorageAccess.insert(
                    grid, batch.getKey(), total, false, IActionSource.empty());
            if (inserted <= 0) continue;
            // 网络收下多少就从槽序里扣多少（先来先出，和原来的逐格语义一致）
            long left = inserted;
            for (int slot : batch.getValue()) {
                if (left <= 0) break;
                ItemStack stack = container.getItem(slot);
                if (stack.isEmpty()) continue;
                int took = (int) Math.min(left, stack.getCount());
                if (took >= stack.getCount()) container.setItem(slot, ItemStack.EMPTY);
                else stack.shrink(took);
                left -= took;
            }
            setChanged();
        }
        // 虚拟数据（>2600 格溢出的那份）跟着同一条路回传：槽位先送，再送虚拟表；**预算接着用**。
        for (int index = 0; index < overflow.size() && budget > 0; ) {
            ItemStack stack = overflow.get(index);
            if (stack.isEmpty()) {
                overflow.remove(index);
                continue;
            }
            budget--;
            long inserted = AeStorageAccess.insert(
                    grid, stack, stack.getCount(), false, IActionSource.empty());
            if (inserted <= 0) {
                index++;
                continue;
            }
            if (inserted >= stack.getCount()) overflow.remove(index);
            else {
                stack.shrink((int) inserted);
                index++;
            }
            setChanged();
        }
    }

    private void flushFluids(IGrid grid) {
        for (int index = 0; index < fluidOutput.size(); ) {
            FluidStack fluid = fluidOutput.get(index);
            if (fluid.isEmpty()) {
                fluidOutput.remove(index);
                continue;
            }
            AEFluidKey key = AEFluidKey.of(fluid);
            if (key == null) {
                index++;
                continue;
            }
            long inserted = AeStorageAccess.insert(
                    grid, key, fluid.getAmount(), false, IActionSource.empty());
            if (inserted <= 0) {
                index++;
                continue;
            }
            fluid.shrink((int) Math.min(Integer.MAX_VALUE, inserted));
            if (fluid.isEmpty()) fluidOutput.remove(index);
            else index++;
            setChanged();
        }
    }

    private void note(Status next) {
        if (next == Status.RUNNING || status == Status.IDLE || status == Status.RUNNING) {
            status = next;
        }
    }

    @Override
    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    @Override
    public boolean insertUpgrade(Player player, ItemStack held) {
        if (!canConfigure(player)) return false;
        // 两组各自独立的槽位：蜜蜂卡先塞蜜蜂产出组、塞不下再塞离心机组；AE 卡同理。
        if (acceptsBeeUpgrade(held)) {
            return insertInto(beeUpgrades, held, UPGRADE_STACK_LIMIT)
                    || insertInto(centrifugeUpgrades, held, UPGRADE_STACK_LIMIT);
        }
        if (acceptsAeUpgrade(held)) {
            return insertInto(beeAeUpgrades, held, AE_UPGRADE_STACK_LIMIT)
                    || insertInto(centrifugeAeUpgrades, held, AE_UPGRADE_STACK_LIMIT);
        }
        return false;
    }

    /** 往一组升级格里插卡；{@code limit} 是那一组的每格上限（蜜蜂 4 / AE 1），超出的留在手上。 */
    private static boolean insertInto(SimpleContainer container, ItemStack held, int limit) {
        if(!TieredUpgradeCards.canInsert(container,held))return false;
        limit=Math.min(limit,held.getMaxStackSize());
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack existing = container.getItem(slot);
            if (existing.isEmpty()) {
                ItemStack placed = held.copyWithCount(Math.min(held.getCount(), limit));
                container.setItem(slot, placed);
                held.shrink(placed.getCount());
                container.setChanged();
                return true;
            }
            if (ItemStack.isSameItemSameComponents(existing, held)
                    && existing.getCount() < limit) {
                int moved = Math.min(held.getCount(), limit - existing.getCount());
                existing.grow(moved);
                held.shrink(moved);
                container.setChanged();
                return true;
            }
        }
        return false;
    }

    @Override
    public void onMenuOpened(ServerPlayer player) {
        syncToViewers(true);
    }

    @Override
    public void dropContents(ServerLevel level) {
        drop(level, bees);
        drop(level, food);
        drop(level, centrifugeIn);
        drop(level, beeUpgrades);
        drop(level, beeAeUpgrades);
        drop(level, centrifugeUpgrades);
        drop(level, centrifugeAeUpgrades);
        drop(level, geneTarget);
        drop(level, beeOutput);
        drop(level, centrifugeOutput);
        for (ItemStack stack : beeOutputOverflow) pop(level, stack);
        beeOutputOverflow.clear();
        for (ItemStack stack : centrifugeOutputOverflow) pop(level, stack);
        centrifugeOutputOverflow.clear();
        for (ItemStack stack : geneSamples) pop(level, stack);
        geneSamples.clear();
        fluidOutput.clear();
    }

    private void drop(ServerLevel level, SimpleContainer container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) pop(level, stack);
            container.setItem(slot, ItemStack.EMPTY);
        }
    }

    private void pop(ServerLevel level, ItemStack stack) {
        if (!stack.isEmpty()) net.minecraft.world.level.block.Block.popResource(
                level, worldPosition, stack.copy());
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.bee_breeding_factory");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        // 新观众一进来就把基因列表整份发一次（他本地那份是空的）
        geneListDirty = true;
        return new BeeBreedingFactoryMenu(containerId, inventory, this);
    }

    // ------------------------------------------------------------- 快照发布
    private void pushToViewers(ServerLevel level) {
        if (level.getGameTime() % 5 != 0) return;
        syncToViewers(false);
    }

    private void syncToViewers(boolean force) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        List<ServerPlayer> viewers = new ArrayList<>();
        for (ServerPlayer player : serverLevel.players()) {
            if (player.containerMenu instanceof BeeBreedingFactoryMenu menu
                    && menu.machine() == this) {
                viewers.add(player);
            }
        }
        if (viewers.isEmpty()) return;
        if (Boolean.getBoolean("recursivecraft.beeUiSmoke")) {
            System.out.println("BEE_STATE_SEND viewers=" + viewers.size()
                    + " switches=" + java.util.Arrays.toString(switches));
        }
        BeeFactoryPayloads.State state = snapshot();
        // 这一帧已经把基因列表带上了：清掉脏标记，之后的帧只发一个空表 + 版本号
        geneListDirty = false;
        for (ServerPlayer player : viewers) {
            BeeFactoryPayloads.sendState(player, state);
        }
    }

    private BeeFactoryPayloads.State snapshot() {
        int flags = 0;
        if (switches[SW_RUNNING]) flags |= 1;
        if (networkAnchor != null) flags |= 2;
        for (int index = 0; index < SWITCH_COUNT; index++) {
            if (switches[index]) flags |= 1 << (index + 2);
        }
        int progress = 0;
        int time = 0;
        for (int slot = 0; slot < CENTRIFUGE_SLOTS; slot++) {
            if (centrifugeTime[slot] > progress) {
                progress = centrifugeProgress[slot];
                time = centrifugeTime[slot];
            }
        }
        return new BeeFactoryPayloads.State(
                flags,
                beeProgress.clone(), beeTime.clone(),
                progress, time,
                status.ordinal(),
                selectedBeeSlot,                 // 客户端拿它画「注入目标」标记
                (producedTotal & 0xFFFF) | ((extractedTotal & 0xFFFF) << 16),
                (nonEmptyCells(beeOutput) & 0xFFFF) | ((nonEmptyCells(centrifugeOutput) & 0xFFFF) << 16),
                // ★ 液体走**复制 + 过滤**的快照：编码在 netty 线程做，服务端线程同时在动
                //   fluidOutput（自动回传 add/remove）——直接发活表就是 ConcurrentModificationException，

                //   空栈同样会让 FluidStack.STREAM_CODEC 抛异常（同一天早先那次崩），一起挡掉。
                fluidSnapshot(),
                // 基因列表只在**变了**的那一帧带上（最长 512 条，每 tick 全量发太重）；
                // 客户端按 geneRevision 认：版本没变就保留本地那份。
                geneListDirty ? List.copyOf(geneSamples) : List.of(),
                geneRevision,
                List.copyOf(favoriteGenes),
                // 虚拟数据标记存储（>2600 格溢出的那份）：条目不会多（同物品并成一条），整份发
                List.copyOf(beeOutputOverflow),
                List.copyOf(centrifugeOutputOverflow));
    }

    /**
     * 液体快照：**复制一份**并只留非空。
     *
     * <p>状态包是异步编码的（netty 线程），把机内的活表（{@link #fluidOutput}）直接塞进去，
     * 服务端线程一旦在这期间增删就抛 {@code ConcurrentModificationException} —— 客户端当场掉线。
     */
    private List<FluidStack> fluidSnapshot() {
        List<FluidStack> snapshot = new ArrayList<>(fluidOutput.size());
        for (FluidStack fluid : fluidOutput) {
            if (fluid == null || fluid.isEmpty()) continue;
            snapshot.add(fluid.copy());
        }
        return List.copyOf(snapshot);
    }

    // ------------------------------------------------------------- NBT
    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        if (owner != null) tag.putUUID("Owner", owner);
        if (networkAnchor != null) {
            tag.putString("AnchorDim", networkAnchor.dimension().location().toString());
            tag.putLong("AnchorPos", networkAnchor.pos().asLong());
        }
        int switchBits = 0;
        for (int index = 0; index < SWITCH_COUNT; index++) {
            if (switches[index]) switchBits |= 1 << index;
        }
        tag.putInt("Switches", switchBits);
        tag.putIntArray("BeeProgress", beeProgress);
        tag.putIntArray("BeeTime", beeTime);
        tag.putInt("ProducedTotal", producedTotal);
        tag.putInt("CentrifugedTotal", centrifugedTotal);
        tag.putInt("ExtractedTotal", extractedTotal);
        tag.putInt("InjectedTotal", injectedTotal);
        tag.putIntArray("CentrifugeProgress", centrifugeProgress);
        tag.putIntArray("CentrifugeTime", centrifugeTime);
        tag.put("Bees", bees.createTag(registries));
        tag.put("Food", food.createTag(registries));
        tag.put("CentrifugeIn", centrifugeIn.createTag(registries));
        tag.put("BeeUpgrades", beeUpgrades.createTag(registries));
        tag.put("BeeAeUpgrades", beeAeUpgrades.createTag(registries));
        tag.put("CentrifugeUpgrades", centrifugeUpgrades.createTag(registries));
        tag.put("CentrifugeAeUpgrades", centrifugeAeUpgrades.createTag(registries));
        tag.put("GeneTarget", geneTarget.createTag(registries));
        // ★ 产出是 2600 格，**不能用 SimpleContainer.createTag**：它把下标写成
        //   `putByte("Slot", i)`、读回来 `& 255`，第 256 格之后的物品会被悄悄丢掉。
        //   这里用 int 下标自己的格式。
        tag.put("BeeOutputSlots", writeIndexed(beeOutput, registries));
        tag.put("CentrifugeOutputSlots", writeIndexed(centrifugeOutput, registries));
        // 虚拟数据标记存储（>2600 格溢出的那份）也要落盘，别让存档一读就丢
        tag.put("BeeOutputOverflow", writeStacks(beeOutputOverflow, registries));
        tag.put("CentrifugeOutputOverflow", writeStacks(centrifugeOutputOverflow, registries));
        tag.put("GeneSamples", writeStacks(geneSamples, registries));
        tag.put("FavoriteGenes", writeStacks(favoriteGenes, registries));
        ListTag fluids = new ListTag();
        for (FluidStack fluid : fluidOutput) {
            if (fluid.isEmpty()) continue;   // FluidStack.save 对空栈直接抛
            fluids.add(fluid.save(registries));
        }
        tag.put("Fluids", fluids);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner");
        if (tag.contains("AnchorDim")) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("AnchorDim"));
            if (dimension != null) {
                networkAnchor = GlobalPos.of(
                        net.minecraft.resources.ResourceKey.create(Registries.DIMENSION, dimension),
                        BlockPos.of(tag.getLong("AnchorPos")));
            }
        }
        int switchBits = tag.getInt("Switches");
        for (int index = 0; index < SWITCH_COUNT; index++) {
            switches[index] = (switchBits & (1 << index)) != 0;
        }
        copyInto(tag.getIntArray("BeeProgress"), beeProgress);
        copyInto(tag.getIntArray("BeeTime"), beeTime);
        producedTotal = tag.getInt("ProducedTotal");
        centrifugedTotal = tag.getInt("CentrifugedTotal");
        extractedTotal = tag.getInt("ExtractedTotal");
        injectedTotal = tag.getInt("InjectedTotal");
        copyInto(tag.getIntArray("CentrifugeProgress"), centrifugeProgress);
        copyInto(tag.getIntArray("CentrifugeTime"), centrifugeTime);
        bees.fromTag(tag.getList("Bees", Tag.TAG_COMPOUND), registries);
        food.fromTag(tag.getList("Food", Tag.TAG_COMPOUND), registries);
        centrifugeIn.fromTag(tag.getList("CentrifugeIn", Tag.TAG_COMPOUND), registries);
        beeUpgrades.fromTag(tag.getList("BeeUpgrades", Tag.TAG_COMPOUND), registries);
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"BeeAeUpgrades",beeAeUpgrades,registries,false);
        else beeAeUpgrades.fromTag(tag.getList("BeeAeUpgrades", Tag.TAG_COMPOUND), registries);
        centrifugeUpgrades.fromTag(
                tag.getList("CentrifugeUpgrades", Tag.TAG_COMPOUND), registries);
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"CentrifugeAeUpgrades",centrifugeAeUpgrades,registries,false);
        else centrifugeAeUpgrades.fromTag(tag.getList("CentrifugeAeUpgrades",Tag.TAG_COMPOUND),registries);
        geneTarget.fromTag(tag.getList("GeneTarget", Tag.TAG_COMPOUND), registries);
        // 产出是 39 个真槽位：优先读新格式；旧存档里是「一条一条缓存」的列表，按顺序倒进容器，
        // 保证升级过来不丢产出。
        if (tag.contains("BeeOutputSlots", Tag.TAG_LIST)) {
            readIndexed(tag.getList("BeeOutputSlots", Tag.TAG_COMPOUND), registries, beeOutput);
        } else {
            beeOutput.clearContent();
            for (ItemStack legacy : readStackList(
                    tag.getList("BeeOutput", Tag.TAG_COMPOUND), registries)) {
                enqueue(beeOutput, legacy);
            }
        }
        if (tag.contains("CentrifugeOutputSlots", Tag.TAG_LIST)) {
            readIndexed(tag.getList("CentrifugeOutputSlots", Tag.TAG_COMPOUND), registries,
                    centrifugeOutput);
        } else {
            centrifugeOutput.clearContent();
            for (ItemStack legacy : readStackList(
                    tag.getList("CentrifugeOutput", Tag.TAG_COMPOUND), registries)) {
                enqueue(centrifugeOutput, legacy);
            }
        }
        readStacks(tag.getList("GeneSamples", Tag.TAG_COMPOUND), registries, geneSamples);
        beeOutputOverflow.clear();
        readStacks(tag.getList("BeeOutputOverflow", Tag.TAG_COMPOUND), registries,
                beeOutputOverflow);
        centrifugeOutputOverflow.clear();
        readStacks(tag.getList("CentrifugeOutputOverflow", Tag.TAG_COMPOUND), registries,
                centrifugeOutputOverflow);
        favoriteGenes.clear();
        readStacks(tag.getList("FavoriteGenes", Tag.TAG_COMPOUND), registries, favoriteGenes);
        geneRevision++;
        geneListDirty = true;
        fluidOutput.clear();
        ListTag fluids = tag.getList("Fluids", Tag.TAG_COMPOUND);
        for (int index = 0; index < fluids.size(); index++) {
            FluidStack.parse(registries, fluids.getCompound(index))
                    .filter(fluid -> !fluid.isEmpty())
                    .ifPresent(fluidOutput::add);
        }
    }

    private static void copyInto(int[] source, int[] target) {
        for (int index = 0; index < Math.min(source.length, target.length); index++) {
            target[index] = source[index];
        }
    }

    private static ListTag writeStacks(List<ItemStack> stacks, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            for (int left = stack.getCount(); left > 0; ) {
                int chunk = Math.min(left, 99); // ItemStack codec hard limit
                list.add(stack.copyWithCount(chunk).save(registries));
                left -= chunk;
            }
        }
        return list;
    }

    private static void readStacks(ListTag list, HolderLookup.Provider registries,
                                   List<ItemStack> target) {
        target.clear();
        for (int index = 0; index < list.size(); index++) {
            ItemStack.parse(registries, list.getCompound(index))
                    .ifPresent(stack -> mergeInto(target, stack));
        }
    }

    /** 还原写盘时拆开的超量条目；物品和组件相同的栈合并，组件不同的栈保持分开。 */
    private static void mergeInto(List<ItemStack> target, ItemStack incoming) {
        for (int index = 0; index < target.size(); index++) {
            ItemStack existing = target.get(index);
            if (!ItemStack.isSameItemSameComponents(existing, incoming)) continue;
            long sum = (long) existing.getCount() + incoming.getCount();
            target.set(index, existing.copyWithCount((int) Math.min(sum, Integer.MAX_VALUE)));
            return;
        }
        target.add(incoming);
    }

    /** 只解析、不清空目标（旧存档的产出列表倒进真槽位时用）。 */
    private static List<ItemStack> readStackList(ListTag list, HolderLookup.Provider registries) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            ItemStack.parse(registries, list.getCompound(index)).ifPresent(stacks::add);
        }
        return stacks;
    }

    /**
     * 2600 格产出容器的存档格式：{@code {Slot: int, Item: {...}}}。
     *
     * <p>不用 {@link SimpleContainer#createTag} —— 它把下标压成 byte，第 256 格之后必丢。
     */
    private static ListTag writeIndexed(SimpleContainer container,
                                        HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("Slot", slot);
            entry.put("Item", stack.save(registries));
            list.add(entry);
        }
        return list;
    }

    private static void readIndexed(ListTag list, HolderLookup.Provider registries,
                                    SimpleContainer container) {
        container.clearContent();
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            int slot = entry.getInt("Slot");
            if (slot < 0 || slot >= container.getContainerSize()) continue;
            ItemStack.parse(registries, entry.getCompound("Item"))
                    .ifPresent(stack -> container.setItem(slot, stack));
        }
    }

    /** 供夹具读写内部容器（开发用）。 */
    public Container container(String name) {
        return switch (name) {
            case "bees" -> bees;
            case "food" -> food;
            case "centrifugeIn" -> centrifugeIn;
            case "beeUpgrades" -> beeUpgrades;
            case "beeAeUpgrades" -> beeAeUpgrades;
            case "centrifugeUpgrades" -> centrifugeUpgrades;
            case "centrifugeAeUpgrades" -> centrifugeAeUpgrades;
            case "geneTarget" -> geneTarget;
            case "beeOutput" -> beeOutput;
            case "centrifugeOutput" -> centrifugeOutput;
            default -> throw new IllegalArgumentException(name);
        };
    }

    /** {@link ContainerHelper} 在夹具里的等价物：把 39 个真槽位塞成演示内容。 */
    public void seedDemoOutput(boolean centrifuge, List<ItemStack> stacks) {
        SimpleContainer container = centrifuge ? centrifugeOutput : beeOutput;
        container.clearContent();
        for (ItemStack stack : stacks) enqueue(container, stack);
        setChanged();
    }

    public void seedGenes(List<ItemStack> stacks) {
        geneSamples.clear();
        geneSamples.addAll(stacks);
        syncGenes();
    }

    // ------------------------------------------------------- 对外能力
    /**
     * 对外接口（漏斗 / 管道 / AUI）里机器段的排布。
     *
     * <p>和菜单**不是同一套编号**：菜单里的产出只挂可见的 39 格（滑动窗口），对外接口则是
     * **全量 2600 格**，管道能把任何一格抽走。
     */
    public static final int HANDLER_BEE_START = 0;
    public static final int HANDLER_FOOD_START = HANDLER_BEE_START + BEE_SLOTS;
    public static final int HANDLER_CENTRIFUGE_START = HANDLER_FOOD_START + FOOD_SLOTS;
    public static final int HANDLER_BEE_OUTPUT_START =
            HANDLER_CENTRIFUGE_START + CENTRIFUGE_SLOTS;
    public static final int HANDLER_CENT_OUTPUT_START = HANDLER_BEE_OUTPUT_START + OUTPUT_SLOTS;
    public static final int HANDLER_UPGRADE_START = HANDLER_CENT_OUTPUT_START + OUTPUT_SLOTS;
    public static final int HANDLER_HIVE_AE_START = HANDLER_UPGRADE_START + BEE_UPGRADE_SLOTS;
    public static final int HANDLER_CENT_UPGRADE_START =
            HANDLER_UPGRADE_START + UPGRADE_GROUP_SLOTS;
    public static final int HANDLER_CENT_AE_START = HANDLER_CENT_UPGRADE_START + BEE_UPGRADE_SLOTS;
    public static final int HANDLER_GENE_START = HANDLER_UPGRADE_START + UPGRADE_SLOTS;
    public static final int HANDLER_SLOTS = HANDLER_GENE_START + GENE_TARGET_SLOTS;

    private SimpleContainer containerFor(int slot) {
        if (slot < HANDLER_FOOD_START) return bees;
        if (slot < HANDLER_CENTRIFUGE_START) return food;
        if (slot < HANDLER_BEE_OUTPUT_START) return centrifugeIn;
        if (slot < HANDLER_CENT_OUTPUT_START) return beeOutput;
        if (slot < HANDLER_UPGRADE_START) return centrifugeOutput;
        if (slot < HANDLER_HIVE_AE_START) return beeUpgrades;
        if (slot < HANDLER_CENT_UPGRADE_START) return beeAeUpgrades;
        if (slot < HANDLER_CENT_AE_START) return centrifugeUpgrades;
        if (slot < HANDLER_GENE_START) return centrifugeAeUpgrades;
        if (slot == HANDLER_GENE_START) return geneTarget;
        return null;
    }

    private static int containerLocal(int slot) {
        if (slot < HANDLER_FOOD_START) return slot - HANDLER_BEE_START;
        if (slot < HANDLER_CENTRIFUGE_START) return slot - HANDLER_FOOD_START;
        if (slot < HANDLER_BEE_OUTPUT_START) return slot - HANDLER_CENTRIFUGE_START;
        if (slot < HANDLER_CENT_OUTPUT_START) return slot - HANDLER_BEE_OUTPUT_START;
        if (slot < HANDLER_UPGRADE_START) return slot - HANDLER_CENT_OUTPUT_START;
        if (slot < HANDLER_HIVE_AE_START) return slot - HANDLER_UPGRADE_START;
        if (slot < HANDLER_CENT_UPGRADE_START) return slot - HANDLER_HIVE_AE_START;
        if (slot < HANDLER_CENT_AE_START) return slot - HANDLER_CENT_UPGRADE_START;
        if (slot < HANDLER_GENE_START) return slot - HANDLER_CENT_AE_START;
        return 0;
    }

    private static int slotLimit(int slot) {
        if (slot >= HANDLER_UPGRADE_START && slot < HANDLER_HIVE_AE_START) {
            return UPGRADE_STACK_LIMIT;
        }
        if (slot >= HANDLER_HIVE_AE_START && slot < HANDLER_CENT_UPGRADE_START) {
            return AE_UPGRADE_STACK_LIMIT;
        }
        if (slot >= HANDLER_CENT_UPGRADE_START && slot < HANDLER_CENT_AE_START) {
            return UPGRADE_STACK_LIMIT;
        }
        if (slot >= HANDLER_CENT_AE_START && slot < HANDLER_GENE_START) {
            return AE_UPGRADE_STACK_LIMIT;
        }
        if (slot == HANDLER_GENE_START) return 1;
        return 64;
    }

    private boolean isItemValid(int slot, ItemStack stack) {
        if (slot < HANDLER_FOOD_START) return acceptsBee(stack);
        if (slot < HANDLER_CENTRIFUGE_START) return acceptsFood(stack);
        if (slot < HANDLER_BEE_OUTPUT_START) return acceptsCentrifugeInput(stack);
        // 两口产出是**只出不进**的真槽位：漏斗 / 管道塞不进来，只能被抽走
        if (slot < HANDLER_UPGRADE_START) return false;
        if (slot < HANDLER_HIVE_AE_START) return acceptsBeeUpgrade(stack);
        if (slot < HANDLER_CENT_UPGRADE_START) return acceptsAeUpgrade(stack)&&TieredUpgradeCards.canPlace(beeAeUpgrades,containerLocal(slot),stack);
        if (slot < HANDLER_CENT_AE_START) return acceptsBeeUpgrade(stack);
        if (slot < HANDLER_GENE_START) return acceptsAeUpgrade(stack)&&TieredUpgradeCards.canPlace(centrifugeAeUpgrades,containerLocal(slot),stack);
        if (slot == HANDLER_GENE_START) return acceptsGeneTarget(stack);
        return false;
    }

    /** 漏斗 / 管道 / AUI 容器看到的物品面（含产出的全量 2600 × 2 格）。 */
    private final class ItemHandler implements net.neoforged.neoforge.items.IItemHandler {
        @Override
        public int getSlots() {
            return HANDLER_SLOTS;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            SimpleContainer container = containerFor(slot);
            return container == null ? ItemStack.EMPTY : container.getItem(containerLocal(slot));
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || !isItemValid(slot, stack)) return stack;
            SimpleContainer container = containerFor(slot);
            if (container == null) return stack;
            int local = containerLocal(slot);
            ItemStack existing = container.getItem(local);
            int limit = Math.min(slotLimit(slot),stack.getMaxStackSize());
            int room;
            if (existing.isEmpty()) room = limit;
            else if (ItemStack.isSameItemSameComponents(existing, stack)) {
                room = limit - existing.getCount();
            } else {
                return stack;
            }
            if (room <= 0) return stack;
            int moved = Math.min(room, stack.getCount());
            if (!simulate) {
                int base = existing.isEmpty() ? 0 : existing.getCount();
                container.setItem(local, stack.copyWithCount(base + moved));
                container.setChanged();
            }
            return moved >= stack.getCount() ? ItemStack.EMPTY
                    : stack.copyWithCount(stack.getCount() - moved);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) return ItemStack.EMPTY;
            SimpleContainer container = containerFor(slot);
            if (container == null) return ItemStack.EMPTY;
            int local = containerLocal(slot);
            ItemStack existing = container.getItem(local);
            if (existing.isEmpty()) return ItemStack.EMPTY;
            int taken = Math.min(amount, existing.getCount());
            if (!simulate) {
                container.setItem(local, existing.copyWithCount(existing.getCount() - taken));
                container.setChanged();
            }
            return existing.copyWithCount(taken);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot < 0 || slot >= HANDLER_SLOTS ? 0 : slotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot >= 0 && slot < HANDLER_SLOTS
                    && !stack.isEmpty() && BeeBreedingFactoryBlockEntity.this.isItemValid(slot, stack);
        }
    }

    /** 对外流体面：只出不进（产出液体可以被管道/容器抽走，机器自己不吃液体）。 */
    private final class FluidHandler
            implements net.neoforged.neoforge.fluids.capability.IFluidHandler {
        @Override
        public int getTanks() {
            return fluidOutput.size();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tank >= 0 && tank < fluidOutput.size()
                    ? fluidOutput.get(tank).copy() : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return FLUID_CAPACITY;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return false;
        }

        @Override
        public int fill(FluidStack resource,
                        net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource,
                                net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction action) {
            if (resource.isEmpty()) return FluidStack.EMPTY;
            for (int index = 0; index < fluidOutput.size(); index++) {
                FluidStack fluid = fluidOutput.get(index);
                if (!FluidStack.isSameFluidSameComponents(fluid, resource)) continue;
                int drained = Math.min(resource.getAmount(), fluid.getAmount());
                FluidStack out = fluid.copyWithAmount(drained);
                if (action.execute()) {
                    fluid.shrink(drained);
                    if (fluid.isEmpty()) fluidOutput.remove(index);
                    setChanged();
                    syncToViewers(true);
                }
                return out;
            }
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain,
                                net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction action) {
            if (maxDrain <= 0) return FluidStack.EMPTY;
            for (int index = 0; index < fluidOutput.size(); index++) {
                FluidStack fluid = fluidOutput.get(index);
                if (fluid.isEmpty()) continue;
                int drained = Math.min(maxDrain, fluid.getAmount());
                FluidStack out = fluid.copyWithAmount(drained);
                if (action.execute()) {
                    fluid.shrink(drained);
                    if (fluid.isEmpty()) fluidOutput.remove(index);
                    setChanged();
                    syncToViewers(true);
                }
                return out;
            }
            return FluidStack.EMPTY;
        }
    }
}
