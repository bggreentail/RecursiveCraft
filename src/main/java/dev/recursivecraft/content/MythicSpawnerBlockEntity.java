package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import com.mojang.authlib.GameProfile;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat.ModifierRule;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat.StatChange;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat.StatKey;
import dev.recursivecraft.integration.spawner.SpawnerEchoingService;
import dev.recursivecraft.data.EntityScanSavedData;
import dev.recursivecraft.data.ScannedEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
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
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * A sixteen-channel spawner. Normal mode creates entities without consuming
 * power. Installing an entity simulation card switches it to loot-table
 * settlement backed by FE/AE power and direct ME output.
 */
public final class MythicSpawnerBlockEntity extends BlockEntity implements MenuProvider {
    /** 刷怪蛋槽数的旧硬编码值；实际值由配置提供，见 {@link #eggSlots()}。 */
    public static final int EGG_SLOTS_DEFAULT = 16;

    /** 刷怪蛋槽数 = 可勾选实体上限（配置项「刷怪蛋槽数」，默认 32）。 */
    public static int eggSlots() {
        return dev.recursivecraft.config.RecursiveCraftConfig.spawnerEggSlots();
    }
    public static final int SIMULATION_CARD_SLOTS = 1;
    public static final int MATERIAL_PREVIEW_SLOTS = 18;
    /** 刷怪蛋制造的鸡蛋缓存槽数（E2/E3）。 */
    public static final int FABRICATOR_EGG_SLOTS = 1;
    /** 刷怪蛋制造的产物缓冲槽数；产物可取出或回传 AE。 */
    public static final int FABRICATOR_OUTPUT_SLOTS = 4;
    /** 每 40 tick（2 秒）消耗 1 个鸡蛋制造 1 个刷怪蛋。 */
    /** 造 1 个刷怪蛋所需刻数。原值 40，配置默认 20（速度 2 倍）。 */
    public static int fabricatorTicksPerEgg() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineSpawnerFabricatorTicks();
    }
    /** 鸡蛋缓存上限。保持 64——缓存只有 1 格，超过鸡蛋堆叠上限就没有意义。 */
    public static int fabricatorEggCap() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineSpawnerEggCap();
    }
    /** 自动补蛋重试间隔（刻）。原值 20，配置默认 10。 */
    public static int fabricatorRefillInterval() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineSpawnerRefillInterval();
    }
    public static final int DRAFT_DATA_START = 19;
    public static final int MATERIAL_DATA_START = 35;
    public static final int DIRTY_DATA_INDEX = 53;
    public static final int FAILED_DATA_INDEX = 54;
    public static final int RECENT_DATA_START = 55;
    public static final int SIMULATION_DATA_INDEX = 59;
    public static final int FE_STORED_DATA_INDEX = 60;
    public static final int FE_CAPACITY_DATA_INDEX = 61;
    public static final int AE_STORED_DATA_INDEX = 62;
    public static final int AE_CAPACITY_DATA_INDEX = 63;
    public static final int ENERGY_SOURCE_DATA_INDEX = 64;
    public static final int LAST_FE_USED_DATA_INDEX = 65;
    public static final int LAST_AE_USED_DATA_INDEX = 66;
    public static final int BUFFERED_ITEMS_DATA_INDEX = 67;
    public static final int SLIDER_MIN_DATA_START = 68;
    public static final int SLIDER_MAX_DATA_START = SLIDER_MIN_DATA_START + StatKey.values().length;
    public static final int FABRICATOR_PROGRESS_DATA_INDEX = SLIDER_MAX_DATA_START + StatKey.values().length;
    public static final int FABRICATOR_TARGET_DATA_INDEX = FABRICATOR_PROGRESS_DATA_INDEX + 1;
    public static final int FABRICATOR_ENABLED_DATA_INDEX = FABRICATOR_PROGRESS_DATA_INDEX + 2;
    public static final int FABRICATOR_REFILL_DATA_INDEX = FABRICATOR_PROGRESS_DATA_INDEX + 3;
    public static final int FABRICATOR_OUTPUT_DATA_INDEX = FABRICATOR_PROGRESS_DATA_INDEX + 4;
    public static final int FABRICATOR_STATUS_DATA_INDEX = FABRICATOR_PROGRESS_DATA_INDEX + 5;
    public static final int UPGRADE_DATA_START = FABRICATOR_STATUS_DATA_INDEX + 1;
    public static final int AUTO_RETURN_DATA_INDEX = UPGRADE_DATA_START + 4;
    public static final int CYCLE_DELAY_DATA_INDEX = AUTO_RETURN_DATA_INDEX + 1;
    public static final int BUFFERED_XP_DATA_INDEX = AUTO_RETURN_DATA_INDEX + 2;
    public static final int DATA_COUNT = AUTO_RETURN_DATA_INDEX + 3;
    /** 模拟模式 FE 缓存容量。原值 2000000，配置默认 4000000（2 倍）。 */
    public static int simulationFeCapacity() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineSpawnerFeCapacity();
    }
    /** 模拟模式每次结算耗电（FE）。成本类数值，默认维持原值。 */
    public static int simulationFePerRoll() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineSpawnerFePerRoll();
    }
    private static final TagKey<EntityType<?>> BLACKLIST = TagKey.create(
            Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("apothic_spawners", "blacklisted_from_spawners"));

    private final SimpleContainer eggs = watchedEggs();
    private final SimpleContainer simulationCard = watchedSimulationCard();
    private final SimpleContainer upgradeCards = watchedUpgradeCards();
    private final SimpleContainer materialPreview = new SimpleContainer(MATERIAL_PREVIEW_SLOTS);
    private final SimpleContainer fabricatorEggs = watchedFabricatorEggs();
    private final SimpleContainer fabricatorOutput = watchedFabricatorOutput();
    private final SpawnerEnergyStorage energy = new SpawnerEnergyStorage();
    private final int[] stats = defaults();
    private final int[] draftStats = defaults();
    private final int[] sliderMinimums = defaults();
    private final int[] sliderMaximums = defaults();
    private final int[] materialPreviewCounts = new int[MATERIAL_PREVIEW_SLOTS];
    private final int[] pendingSpawns = new int[eggSlots()];
    private final List<String> selectedScans = new ArrayList<>();
    private final List<ResourceLocation> clientSelectedTypes = new ArrayList<>();
    private final int[] recentSpawnEvents = new int[4];
    private final SpawnerDropInventory simulationBuffer = new SpawnerDropInventory(this::setChanged);
    private long simulationExperienceBuffer;
    /**
     * 经验结账失败（网络里没有经验流体、或没有流体存储）时置位。它**不影响**产物回传与继续刷怪，
     * 只用来把状态显示成「经验存不下」而不是含糊的「网络无法接收返还材料」。
     */
    private boolean experienceBlocked;
    /** 经验缓冲上限：存不下时防止无限堆积（每点经验都是实打实的产出，但也不能把内存吃光）。 */
    private static final long MAX_SIMULATION_EXPERIENCE = 10_000_000L;
    private final List<LedgerEntry> ledger = new ArrayList<>();
    private final List<LedgerEntry> draftLedger = new ArrayList<>();
    private UUID owner;
    private GlobalPos networkAnchor;
    private boolean running;
    private int delay = StatKey.MIN_DELAY.defaultValue();
    private int cycleDelay = StatKey.MIN_DELAY.defaultValue();
    private boolean autoReturn = true;
    private long totalSpawned;
    private long totalFailed;
    private SpawnerStatus status = SpawnerStatus.UNBOUND;
    private int lastRuleCount;
    private int lastMaterialCount;
    private boolean draftDirty;
    private double lastAeStored;
    private double lastAeCapacity;
    private int lastFeUsed;
    private int lastAeUsed;
    private EnergySource lastEnergySource = EnergySource.NONE;
    private boolean fabricatorEnabled;
    private boolean fabricatorRefill = true;
    private int fabricatorProgress;
    private int fabricatorTarget;
    private int fabricatorRefillCooldown;
    /** 中键指定的制作目标（扫描 key）；空串 = 回到「勾选实体轮转」。 */
    private String fabricatorTargetKey = "";
    private FabricatorStatus fabricatorStatus = FabricatorStatus.OFF;

    // Client-only animation state; it is deliberately not persisted.
    private int clientTicks;
    private final SpawnerAnimation animation = new SpawnerAnimation();
    private int visualMode = SpawnerAnimation.STOPPED;
    private long lastVisualSpawnTotal;
    private long lastVisualPulseTick;
    private static final int VISUAL_MODE_EVENT = 81;
    private static final int VISUAL_PULSE_EVENT = 82;
    private Entity displayEntity;
    private EntityType<?> displayType;

    private final ContainerData menuData = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> running ? 1 : 0;
                case 1 -> status.ordinal();
                case 2 -> delay;
                case 3 -> value(StatKey.MIN_DELAY);
                case 4 -> value(StatKey.MAX_DELAY);
                case 5 -> value(StatKey.SPAWN_COUNT);
                case 6 -> value(StatKey.MAX_NEARBY);
                case 7 -> value(StatKey.PLAYER_RANGE);
                case 8 -> value(StatKey.SPAWN_RANGE);
                case 9 -> filledTargets();
                case 10 -> (int) Math.min(Integer.MAX_VALUE, totalSpawned);
                case 11 -> ledger.size();
                case 12 -> value(StatKey.INITIAL_HEALTH);
                case 13 -> flagBits();
                case 14 -> value(StatKey.ECHOING);
                case 15 -> lastRuleCount;
                case 16 -> lastMaterialCount;
                case 17 -> queuedAttempts();
                case 18 -> networkAnchor == null ? 0 : 1;
                case DIRTY_DATA_INDEX -> draftDirty ? 1 : 0;
                case FAILED_DATA_INDEX -> saturatedInt(totalFailed);
                case SIMULATION_DATA_INDEX -> simulationMode() ? 1 : 0;
                case FE_STORED_DATA_INDEX -> energy.getEnergyStored();
                case FE_CAPACITY_DATA_INDEX -> energy.getMaxEnergyStored();
                case AE_STORED_DATA_INDEX -> saturatedInt((long) Math.floor(lastAeStored));
                case AE_CAPACITY_DATA_INDEX -> saturatedInt((long) Math.floor(lastAeCapacity));
                case ENERGY_SOURCE_DATA_INDEX -> lastEnergySource.ordinal();
                case LAST_FE_USED_DATA_INDEX -> lastFeUsed;
                case LAST_AE_USED_DATA_INDEX -> lastAeUsed;
                case BUFFERED_ITEMS_DATA_INDEX -> saturatedInt(bufferedItemCount());
                default -> {
                    if (index >= DRAFT_DATA_START
                            && index < DRAFT_DATA_START + StatKey.values().length) {
                        yield draftStats[index - DRAFT_DATA_START];
                    }
                    if (index >= MATERIAL_DATA_START
                            && index < MATERIAL_DATA_START + MATERIAL_PREVIEW_SLOTS) {
                        yield materialPreviewCounts[index - MATERIAL_DATA_START];
                    }
                    if (index >= RECENT_DATA_START
                            && index < RECENT_DATA_START + recentSpawnEvents.length) {
                        yield recentSpawnEvents[index - RECENT_DATA_START];
                    }
                    if (index >= SLIDER_MIN_DATA_START
                            && index < SLIDER_MIN_DATA_START + StatKey.values().length) {
                        yield sliderMinimums[index - SLIDER_MIN_DATA_START];
                    }
                    if (index >= SLIDER_MAX_DATA_START
                            && index < SLIDER_MAX_DATA_START + StatKey.values().length) {
                        yield sliderMaximums[index - SLIDER_MAX_DATA_START];
                    }
                    // 制造板块：这些下标依赖运行期的 StatKey 数量，不能作为 case 标签。
                    if (index == FABRICATOR_PROGRESS_DATA_INDEX) yield fabricatorProgress;
                    if (index == FABRICATOR_TARGET_DATA_INDEX) yield fabricatorTarget;
                    if (index == FABRICATOR_ENABLED_DATA_INDEX) yield fabricatorEnabled ? 1 : 0;
                    if (index == FABRICATOR_REFILL_DATA_INDEX) yield fabricatorRefill ? 1 : 0;
                    if (index == FABRICATOR_OUTPUT_DATA_INDEX) yield fabricatorOutputCount();
                    if (index == FABRICATOR_STATUS_DATA_INDEX) yield fabricatorStatus.ordinal();
                    if (index == AUTO_RETURN_DATA_INDEX) yield autoReturn ? 1 : 0;
                    if (index == CYCLE_DELAY_DATA_INDEX) yield cycleDelay;
                    if (index == BUFFERED_XP_DATA_INDEX) yield saturatedInt(simulationExperienceBuffer);
                    if (index >= UPGRADE_DATA_START && index < UPGRADE_DATA_START + 4)
                        yield installedCards(SpawnerCardPolicy.Kind.values()[index-UPGRADE_DATA_START+1]);
                    yield 0;
                }
            };
        }

        @Override public void set(int index, int value) { }
        @Override public int getCount() { return DATA_COUNT; }
    };

    public MythicSpawnerBlockEntity(BlockPos pos, BlockState state) {
        super(MythicSpawnerContent.ME_SPAWNER_ENTITY.get(), pos, state);
    }

    private SimpleContainer watchedEggs() {
        SimpleContainer container = new SimpleContainer(eggSlots());
        container.addListener(ignored -> {
            displayEntity = null;
            displayType = null;
            sync();
        });
        return container;
    }

    private SimpleContainer watchedSimulationCard() {
        SimpleContainer container = new SimpleContainer(SIMULATION_CARD_SLOTS);
        container.addListener(ignored -> {
            Arrays.fill(pendingSpawns, 0);
            delay = Math.min(delay, value(StatKey.MAX_DELAY));
            sync();
        });
        return container;
    }

    private SimpleContainer watchedFabricatorEggs() {
        SimpleContainer container = new SimpleContainer(FABRICATOR_EGG_SLOTS);
        container.addListener(ignored -> setChanged());
        return container;
    }

    private SimpleContainer watchedUpgradeCards() {
        var container = new SimpleContainer(4);
        container.addListener(ignored -> sync());
        return container;
    }

    SimpleContainer upgradeCards() { return upgradeCards; }
    public boolean acceptsUpgrade(int slot, ItemStack stack) {
        return slot >= 0 && slot < 5 && SpawnerCardPolicy.Kind.values()[slot]
                .accepts(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }
    public int installedCards(SpawnerCardPolicy.Kind kind) {
        ItemStack stack = kind == SpawnerCardPolicy.Kind.SIMULATION ? simulationCard.getItem(0)
                : upgradeCards.getItem(kind.ordinal()-1);
        if(!acceptsUpgrade(kind.ordinal(),stack))return 0;
        return kind==SpawnerCardPolicy.Kind.FORTUNE?TieredUpgradeCards.level(stack,TieredUpgradePolicy.Kind.FORTUNE):
                kind==SpawnerCardPolicy.Kind.SPEED?TieredUpgradeCards.level(stack,TieredUpgradePolicy.Kind.SPEED):Math.clamp(stack.getCount(),0,kind.limit);
    }
    public int yieldMultiplier() { return SpawnerCardPolicy.multiplier(simulationMode(), installedCards(SpawnerCardPolicy.Kind.FORTUNE)); }
    public int speedMultiplier() { return SpawnerCardPolicy.multiplier(simulationMode(), installedCards(SpawnerCardPolicy.Kind.SPEED)); }
    public boolean traversalEnabled() { return simulationMode() && installedCards(SpawnerCardPolicy.Kind.TRAVERSAL)>0; }
    public boolean fabricationUnlocked() { return installedCards(SpawnerCardPolicy.Kind.FABRICATION)>0; }

    private SimpleContainer watchedFabricatorOutput() {
        SimpleContainer container = new SimpleContainer(FABRICATOR_OUTPUT_SLOTS);
        container.addListener(ignored -> setChanged());
        return container;
    }

    SimpleContainer eggs() { return eggs; }
    SimpleContainer simulationCard() { return simulationCard; }
    SimpleContainer materialPreview() { return materialPreview; }
    SimpleContainer fabricatorEggs() { return fabricatorEggs; }
    SimpleContainer fabricatorOutput() { return fabricatorOutput; }
    ContainerData menuData() { return menuData; }
    public int value(StatKey key) { return stats[key.ordinal()]; }
    public void setOwner(UUID owner) { this.owner = owner; setChanged(); }
    public boolean acceptsEgg(ItemStack stack) { return stack.getItem() instanceof SpawnEggItem; }
    public boolean acceptsFabricatorEgg(ItemStack stack) { return stack.is(Items.EGG); }
    public boolean fabricatorEnabled() { return fabricatorEnabled; }
    public boolean fabricatorRefillEnabled() { return fabricatorRefill; }
    public String fabricatorTargetKey() { return fabricatorTargetKey; }
    public boolean acceptsSimulationCard(ItemStack stack) {
        return MythicSpawnerContent.ENTITY_SIMULATION_CARD != null
                && stack.is(MythicSpawnerContent.ENTITY_SIMULATION_CARD.get());
    }
    /** Installs the entity simulation card without requiring an inventory panel. */
    public boolean tryInsertSimulationCard(Player player, ItemStack held) {
        if (!canConfigure(player) || !acceptsSimulationCard(held)
                || !simulationCard.getItem(0).isEmpty()) return false;
        simulationCard.setItem(0, held.copyWithCount(1));
        if (!player.getAbilities().instabuild) held.shrink(1);
        sync();
        return true;
    }

    /** Atomically pulls one simulation card from the linked ME storage. */
    public boolean pullSimulationCardFromAe(ServerPlayer player) {
        if (!canConfigure(player) || !simulationCard.getItem(0).isEmpty()
                || MythicSpawnerContent.ENTITY_SIMULATION_CARD == null) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_pull_slot_full"), true);
            return false;
        }
        Optional<AeNetworkLink.ResolvedNetwork> resolved = resolveAccessibleNetwork(player);
        if (resolved.isEmpty()) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_pull_network"), true);
            return false;
        }
        ItemStack card = MythicSpawnerContent.ENTITY_SIMULATION_CARD.get().getDefaultInstance();
        AEItemKey key = AEItemKey.of(card);
        if (key == null || AeStorageAccess.extractUnpowered(
                resolved.get().grid(), key, 1, true, player) < 1) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_pull_missing"), true);
            return false;
        }
        if (AeStorageAccess.extractUnpowered(
                resolved.get().grid(), key, 1, false, player) < 1) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_pull_missing"), true);
            return false;
        }
        simulationCard.setItem(0, card.copyWithCount(1));
        player.displayClientMessage(Component.translatable(
                "message.recursivecraft.simulation_card_pulled"), true);
        sync();
        return true;
    }

    /** Atomically returns the installed simulation card to linked ME storage. */
    public boolean storeSimulationCardInAe(ServerPlayer player) {
        if (!canConfigure(player) || simulationCard.getItem(0).isEmpty()) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_store_empty"), true);
            return false;
        }
        Optional<AeNetworkLink.ResolvedNetwork> resolved = resolveAccessibleNetwork(player);
        if (resolved.isEmpty()) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_pull_network"), true);
            return false;
        }
        ItemStack card = simulationCard.getItem(0);
        AEItemKey key = AEItemKey.of(card);
        if (key == null || AeStorageAccess.insertUnpowered(
                resolved.get().grid(), key, 1, true, player) < 1) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_store_full"), true);
            return false;
        }
        if (AeStorageAccess.insertUnpowered(
                resolved.get().grid(), key, 1, false, player) < 1) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.simulation_card_store_full"), true);
            return false;
        }
        simulationCard.removeItemNoUpdate(0);
        player.displayClientMessage(Component.translatable(
                "message.recursivecraft.simulation_card_stored"), true);
        sync();
        return true;
    }
    /** 制造板块总开关：关闭后不再消耗鸡蛋制造。 */
    public boolean toggleFabricator(ServerPlayer player) {
        if (!canConfigure(player) || !fabricationUnlocked()) return false;
        fabricatorEnabled = !fabricatorEnabled;
        if (!fabricatorEnabled) fabricatorProgress = 0;
        setChanged();
        return true;
    }

    /**
     * 中键点选实体作为「刷怪蛋制造目标」：只造它一个，与左侧勾选无关（再点同一个 key 传空串取消）。
     * 勾选太多实体时，轮转制造没法确定到底在造哪一个，所以要一个显式的目标。
     */
    public boolean setFabricatorTarget(ServerPlayer player, String key) {
        if (!canConfigure(player) || !fabricationUnlocked()) return false;
        String next = key == null ? "" : key.trim();
        if (!next.isEmpty() && EntityScanSavedData.get(player.getServer()).find(next) == null) {
            return false;
        }
        if (fabricatorTargetKey.equals(next)) return false;
        fabricatorTargetKey = next;
        fabricatorProgress = 0;
        fabricatorTarget = 0;
        setChanged();
        return true;
    }

    /** 鸡蛋耗尽时自动从 AE 网络 / 相邻容器补入（E3）。 */
    public boolean toggleFabricatorRefill(ServerPlayer player) {
        if (!canConfigure(player) || !fabricationUnlocked()) return false;
        fabricatorRefill = !fabricatorRefill;
        setChanged();
        return true;
    }

    /** 把产物缓冲整体回传到已绑定的 AE 网络。 */
    public boolean storeFabricatorOutputInAe(ServerPlayer player) {
        if (!canConfigure(player) || !fabricationUnlocked()) return false;
        if (fabricatorOutputCount() <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.fabricator_store_empty"), true);
            return false;
        }
        Optional<AeNetworkLink.ResolvedNetwork> resolved = resolveAccessibleNetwork(player);
        if (resolved.isEmpty()) return false;
        IGrid grid = resolved.get().grid();
        boolean moved = false;
        for (int slot = 0; slot < fabricatorOutput.getContainerSize(); slot++) {
            ItemStack stack = fabricatorOutput.getItem(slot);
            if (stack.isEmpty()) continue;
            AEItemKey key = AEItemKey.of(stack);
            if (key == null) continue;
            long inserted = AeStorageAccess.insertUnpowered(
                    grid, key, stack.getCount(), false, IActionSource.empty());
            if (inserted <= 0) continue;
            moved = true;
            if (inserted >= stack.getCount()) fabricatorOutput.setItem(slot, ItemStack.EMPTY);
            else stack.shrink((int) inserted);
        }
        if (!moved) {
            player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.fabricator_store_full"), true);
            return false;
        }
        player.displayClientMessage(Component.translatable(
                "message.recursivecraft.fabricator_stored"), true);
        setChanged();
        return true;
    }

    public int fabricatorOutputCount() {
        int total = 0;
        for (int slot = 0; slot < fabricatorOutput.getContainerSize(); slot++) {
            total += fabricatorOutput.getItem(slot).getCount();
        }
        return total;
    }

    /** 独立于刷怪周期的制造节拍：暂停刷怪时仍会继续制造。 */
    void tickFabricator(ServerLevel level) {
        // Removing the upgrade pauses the cycle, preserving inputs, output and progress.
        if (!fabricationUnlocked()) { fabricatorStatus = FabricatorStatus.OFF; return; }
        FabricatorStatus next;
        if (fabricatorEnabled) {
            maybeRefillFabricatorEggs(level);
            next = advanceFabricator(level);
        } else {
            fabricatorProgress = 0;
            next = FabricatorStatus.OFF;
        }
        if (next != fabricatorStatus) {
            fabricatorStatus = next;
            setChanged();
        }
    }

    private FabricatorStatus advanceFabricator(ServerLevel level) {
        EntityScanSavedData scans = EntityScanSavedData.get(level.getServer());
        // 中键指定的目标优先级最高：只造它，且不受左侧勾选变化影响（勾选只管刷怪，不管制造）。
        ScannedEntity explicit = fabricatorTargetKey.isEmpty()
                ? null : scans.find(fabricatorTargetKey);
        if (!fabricatorTargetKey.isEmpty() && explicit == null) {
            fabricatorProgress = 0;
            return FabricatorStatus.NO_TARGET;               // 目标实体已被删除
        }
        if (explicit == null && selectedScans.isEmpty()) {
            fabricatorProgress = 0;
            return FabricatorStatus.NO_TARGET;
        }
        int size = selectedScans.size();
        int start = Math.floorMod(fabricatorTarget, Math.max(1, size));
        ItemStack egg = ItemStack.EMPTY;
        int chosen = -1;
        boolean anyEggExists = false;
        if (explicit != null) {
            ItemStack candidate = SpawnEggIndex.eggFor(
                    BuiltInRegistries.ENTITY_TYPE.get(explicit.entityType()));
            if (!candidate.isEmpty()) {
                anyEggExists = true;
                if (fabricatorOutputAccepts(candidate)) egg = candidate;
            }
        } else {
            for (int offset = 0; offset < size; offset++) {
                int index = (start + offset) % size;
                ScannedEntity scan = scans.find(selectedScans.get(index));
                if (scan == null) continue;
                ItemStack candidate = SpawnEggIndex.eggFor(
                        BuiltInRegistries.ENTITY_TYPE.get(scan.entityType()));
                if (candidate.isEmpty()) continue;
                anyEggExists = true;
                if (!fabricatorOutputAccepts(candidate)) continue;
                egg = candidate;
                chosen = index;
                break;
            }
        }
        if (egg.isEmpty()) {
            fabricatorProgress = 0;
            return anyEggExists ? FabricatorStatus.OUTPUT_FULL : FabricatorStatus.NO_SPAWN_EGG;
        }
        if (fabricatorEggCount() <= 0) {
            fabricatorProgress = 0;
            return FabricatorStatus.NEED_EGGS;
        }
        if (chosen >= 0) fabricatorTarget = chosen;
        if (++fabricatorProgress < fabricatorTicksPerEgg()) return FabricatorStatus.RUNNING;
        fabricatorProgress = 0;
        if (fabricatorEggs.removeItem(0, 1).isEmpty()) return FabricatorStatus.NEED_EGGS;
        insertFabricatorOutput(egg.copyWithCount(1));
        if (chosen >= 0) fabricatorTarget = (chosen + 1) % Math.max(1, size);
        setChanged();
        return FabricatorStatus.RUNNING;
    }

    private boolean fabricatorOutputAccepts(ItemStack stack) {
        int remaining = stack.getCount();
        for (int slot = 0; slot < fabricatorOutput.getContainerSize() && remaining > 0; slot++) {
            ItemStack existing = fabricatorOutput.getItem(slot);
            if (existing.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(existing, stack)) {
                remaining -= Math.max(0, existing.getMaxStackSize() - existing.getCount());
            }
        }
        return remaining <= 0;
    }

    private void insertFabricatorOutput(ItemStack stack) {
        int remaining = stack.getCount();
        for (int slot = 0; slot < fabricatorOutput.getContainerSize() && remaining > 0; slot++) {
            ItemStack existing = fabricatorOutput.getItem(slot);
            if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing, stack)) continue;
            int moved = Math.min(remaining, existing.getMaxStackSize() - existing.getCount());
            if (moved <= 0) continue;
            existing.grow(moved);
            remaining -= moved;
        }
        for (int slot = 0; slot < fabricatorOutput.getContainerSize() && remaining > 0; slot++) {
            if (!fabricatorOutput.getItem(slot).isEmpty()) continue;
            int moved = Math.min(remaining, stack.getMaxStackSize());
            fabricatorOutput.setItem(slot, stack.copyWithCount(moved));
            remaining -= moved;
        }
    }

    private int fabricatorEggCount() { return fabricatorEggs.getItem(0).getCount(); }

    private void insertFabricatorEggs(int amount) {
        if (amount <= 0) return;
        ItemStack slot = fabricatorEggs.getItem(0);
        int room = slot.isEmpty() ? fabricatorEggCap()
                : slot.is(Items.EGG) ? fabricatorEggCap() - slot.getCount() : 0;
        int moved = Math.min(room, amount);
        if (moved <= 0) return;
        if (slot.isEmpty()) fabricatorEggs.setItem(0, new ItemStack(Items.EGG, moved));
        else slot.grow(moved);
        setChanged();
    }

    private void maybeRefillFabricatorEggs(ServerLevel level) {
        if (!fabricatorRefill || fabricatorEggCount() >= fabricatorEggCap()) return;
        if (fabricatorRefillCooldown > 0) {
            fabricatorRefillCooldown--;
            return;
        }
        fabricatorRefillCooldown = fabricatorRefillInterval();
        int missing = fabricatorEggCap() - fabricatorEggCount();
        if (refillFabricatorFromNetwork(level, missing)) return;
        refillFabricatorFromContainers(level, missing);
    }

    private boolean refillFabricatorFromNetwork(ServerLevel level, int missing) {
        if (networkAnchor == null) return false;
        Optional<AeNetworkLink.ResolvedNetwork> resolved =
                dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(
                        level.getServer(), networkAnchor);
        if (resolved.isEmpty()) return false;
        AEItemKey key = AEItemKey.of(new ItemStack(Items.EGG));
        if (key == null) return false;
        long simulated = AeStorageAccess.extractUnpowered(
                resolved.get().grid(), key, missing, true, IActionSource.empty());
        if (simulated <= 0) return false;
        long extracted = AeStorageAccess.extractUnpowered(
                resolved.get().grid(), key, simulated, false, IActionSource.empty());
        if (extracted <= 0) return false;
        insertFabricatorEggs(saturatedInt(extracted));
        return true;
    }

    private void refillFabricatorFromContainers(ServerLevel level, int missing) {
        for (Direction direction : Direction.values()) {
            IItemHandler handler = level.getCapability(
                    Capabilities.ItemHandler.BLOCK,
                    worldPosition.relative(direction), direction.getOpposite());
            if (handler == null) continue;
            int moved = 0;
            for (int slot = 0; slot < handler.getSlots() && moved < missing; slot++) {
                ItemStack simulated = handler.extractItem(slot, missing - moved, true);
                if (simulated.isEmpty() || !simulated.is(Items.EGG)) continue;
                moved += handler.extractItem(slot, simulated.getCount(), false).getCount();
            }
            if (moved > 0) {
                insertFabricatorEggs(moved);
                return;
            }
        }
    }

    public List<String> selectedScans() { return List.copyOf(selectedScans); }

    public boolean toggleScannedEntity(ServerPlayer player, String key) {
        if (!canConfigure(player) || key == null || key.isBlank()) return false;
        if (EntityScanSavedData.get(player.getServer()).find(key) == null) return false;
        if (selectedScans.remove(key)) {
            Arrays.fill(pendingSpawns, 0);
            sync();
            return true;
        }
        if (selectedScans.size() >= eggSlots()) return false;
        selectedScans.add(key);
        Arrays.fill(pendingSpawns, 0);
        sync();
        return true;
    }
    public IEnergyStorage energyStorage() { return energy; }
    public boolean simulationMode() {
        return !simulationCard.getItem(0).isEmpty()
                && acceptsSimulationCard(simulationCard.getItem(0));
    }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        owner = player.getUUID();
        networkAnchor = anchor;
        running = true;
        status = filledTargets() == 0 ? SpawnerStatus.NO_EGGS : SpawnerStatus.RUNNING;
        refreshRules();
        sync();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        networkAnchor = null;
        status = running ? SpawnerStatus.NETWORK_OFFLINE : SpawnerStatus.UNBOUND;
        sync();
        return true;
    }

    public boolean toggleRunning(Player player) {
        if (!canConfigure(player)) return false;
        if (networkAnchor == null && !running) {
            status = SpawnerStatus.UNBOUND;
            sync();
            return false;
        }
        running = !running;
        status = running ? SpawnerStatus.RUNNING : SpawnerStatus.IDLE;
        sync();
        return true;
    }

    public boolean planAdjust(ServerPlayer player, StatKey key, int direction) {
        if (!canConfigure(player) || direction == 0 || level == null) return false;
        List<ModifierRule> rules = MythicSpawnerCompat.readRules(level);
        lastRuleCount = rules.size();
        if (rules.isEmpty()) {
            status = SpawnerStatus.MODIFIERS_UNAVAILABLE;
            sync();
            return false;
        }

        int undoIndex = findUndoIndex(draftLedger, key, direction);
        if (undoIndex >= 0) {
            List<LedgerEntry> rebuilt = withoutModifier(undoIndex,rules);
            if(rebuilt!=null) {
                int[] restored=rebuilt.isEmpty()?draftLedger.get(undoIndex).before():rebuilt.getLast().after();
                if(validProfile(restored)) {
                    System.arraycopy(restored,0,draftStats,0,draftStats.length);
                    draftLedger.clear();draftLedger.addAll(rebuilt);
                    finishDraftChange(player);
                    return true;
                }
            }
        }

        ModifierRule selected = rules.stream()
                .filter(rule -> changesInDirection(rule, key, direction, draftStats))
                .sorted((left, right) -> left.id().compareTo(right.id()))
                .findFirst().orElse(null);
        if (selected != null) {
            int[] before = draftStats.clone();
            int[] after = applyChanges(before, selected.changes());
            System.arraycopy(after, 0, draftStats, 0, draftStats.length);
            draftLedger.add(new LedgerEntry(
                    selected.id(), before, after,
                    sample(selected.mainHand()),
                    selected.consumesOffhand() && selected.offHand().isPresent()
                            ? sample(selected.offHand().get()) : ItemStack.EMPTY));
            finishDraftChange(player);
            return true;
        }
        status = SpawnerStatus.NO_MODIFIER_PATH;
        sync();
        return false;
    }

    /**
     * Resolves a slider position in one server action instead of making the
     * client emulate hundreds of +/- button clicks. Every step still uses a
     * real modifier rule and is recorded in the draft ledger, so material
     * accounting and refunds remain identical to individual adjustments.
     */
    public boolean planSetTarget(ServerPlayer player, StatKey key, int requestedTarget) {
        if (!canConfigure(player) || key.booleanValue() || level == null) return false;
        int index = key.ordinal();
        int target = Mth.clamp(key.clamp(requestedTarget), sliderMinimums[index], sliderMaximums[index]);
        if (draftStats[key.ordinal()] == target) return true;

        List<ModifierRule> rules = MythicSpawnerCompat.readRules(level);
        lastRuleCount = rules.size();
        if (rules.isEmpty()) {
            status = SpawnerStatus.MODIFIERS_UNAVAILABLE;
            sync();
            return false;
        }

        boolean changed = false;
        // A deliberately generous guard protects malformed data packs while
        // still allowing very wide delay ranges to be crossed in one drag.
        for (int operation = 0; operation < 8_192; operation++) {
            int current = draftStats[key.ordinal()];
            if (current == target) break;
            int direction = Integer.compare(target, current);
            long currentDistance = Math.abs((long) target - current);

            int undoIndex = findUndoIndex(draftLedger, key, direction);
            if (undoIndex >= 0) {
                List<LedgerEntry> rebuilt=withoutModifier(undoIndex,rules);
                int[] restored=rebuilt==null?draftStats:rebuilt.isEmpty()?draftLedger.get(undoIndex).before():rebuilt.getLast().after();
                long restoredDistance = Math.abs((long) target - restored[key.ordinal()]);
                if (rebuilt!=null && validProfile(restored) && restoredDistance < currentDistance) {
                    System.arraycopy(restored, 0, draftStats, 0, draftStats.length);
                    draftLedger.clear();draftLedger.addAll(rebuilt);
                    changed = true;
                    continue;
                }
            }

            ModifierRule selected = null;
            int[] selectedAfter = null;
            long selectedDistance = currentDistance;
            for (ModifierRule rule : rules) {
                if (!changesInDirection(rule, key, direction, draftStats)) continue;
                int[] after = applyChanges(draftStats, rule.changes());
                long distance = Math.abs((long) target - after[key.ordinal()]);
                if (distance < selectedDistance
                        || distance == selectedDistance && selected != null
                        && rule.id().compareTo(selected.id()) < 0) {
                    selected = rule;
                    selectedAfter = after;
                    selectedDistance = distance;
                }
            }
            if (selected == null || selectedAfter == null || selectedDistance >= currentDistance) break;

            int[] before = draftStats.clone();
            System.arraycopy(selectedAfter, 0, draftStats, 0, draftStats.length);
            draftLedger.add(new LedgerEntry(
                    selected.id(), before, selectedAfter,
                    sample(selected.mainHand()),
                    selected.consumesOffhand() && selected.offHand().isPresent()
                            ? sample(selected.offHand().get()) : ItemStack.EMPTY));
            changed = true;
        }

        if (changed) {
            finishDraftChange(player);
            return true;
        }
        status = SpawnerStatus.NO_MODIFIER_PATH;
        sync();
        return false;
    }

    public boolean planToggle(ServerPlayer player, StatKey key) {
        if (!key.booleanValue()) return false;
        return planAdjust(player, key, draftStats[key.ordinal()] == 0 ? 1 : -1);
    }

    public boolean resetDraft(Player player) {
        if (!canConfigure(player)) return false;
        resetDraftInternal();
        status = running ? SpawnerStatus.RUNNING : SpawnerStatus.IDLE;
        sync();
        return true;
    }

    public boolean confirmDraft(ServerPlayer player) {
        if (!canConfigure(player) || !draftDirty) return false;
        Optional<AeNetworkLink.ResolvedNetwork> resolved = resolveAccessibleNetwork(player);
        if (resolved.isEmpty()) return false;
        MaterialPlan plan = buildMaterialPlan(resolved.get().grid());
        publishMaterialPlan(plan);
        if (!plan.missing().isEmpty()) {
            status = SpawnerStatus.MATERIAL_MISSING;
            sync();
            return false;
        }
        for (var entry : plan.extract().entrySet()) {
            if (AeStorageAccess.extractUnpowered(
                    resolved.get().grid(), entry.getKey(), entry.getValue(), true, player) < entry.getValue()) {
                status = SpawnerStatus.MATERIAL_MISSING;
                sync();
                return false;
            }
        }
        for (var entry : plan.refund().entrySet()) {
            if (AeStorageAccess.insertUnpowered(
                    resolved.get().grid(), entry.getKey(), entry.getValue(), true, player) < entry.getValue()) {
                status = SpawnerStatus.NETWORK_FULL;
                sync();
                return false;
            }
        }
        for (var entry : plan.extract().entrySet()) {
            AeStorageAccess.extractUnpowered(
                    resolved.get().grid(), entry.getKey(), entry.getValue(), false, player);
        }
        for (var entry : plan.refund().entrySet()) {
            AeStorageAccess.insertUnpowered(
                    resolved.get().grid(), entry.getKey(), entry.getValue(), false, player);
        }

        boolean refunded = !plan.refund().isEmpty();
        System.arraycopy(draftStats, 0, stats, 0, stats.length);
        ledger.clear();
        ledger.addAll(plan.finalLedger());
        lastMaterialCount = saturatedInt(plan.extract().values().stream().mapToLong(Long::longValue).sum()
                + plan.refund().values().stream().mapToLong(Long::longValue).sum());
        delay = Math.min(delay, value(StatKey.MAX_DELAY));
        resetDraftInternal();
        status = refunded ? SpawnerStatus.REFUNDED : SpawnerStatus.ADJUSTED;
        sync();
        return true;
    }

    public SpawnerDropInventory dropOutput() { return simulationBuffer; }
    public boolean toggleAutoReturn(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        autoReturn = !autoReturn;sync();return true;
    }

    void refreshDraftMaterials(ServerPlayer player) {
        if (!draftDirty || !canConfigure(player)) return;
        resolveAccessibleNetwork(player).ifPresent(network -> publishMaterialPlan(buildMaterialPlan(network.grid())));
    }

    public boolean craftMissingMaterials(ServerPlayer player) {
        if (!canConfigure(player) || !draftDirty) return false;
        var resolved = resolveAccessibleNetwork(player);
        if (resolved.isEmpty()) return false;
        var grid = resolved.get().grid();
        MaterialPlan plan = buildMaterialPlan(grid);
        publishMaterialPlan(plan);
        sync();
        if (plan.missing().isEmpty()) return false;
        Map<dev.recursivecraft.runtime.CraftResource, Long> missing = new LinkedHashMap<>();
        plan.missing().forEach((key, amount) -> missing.merge(
                dev.recursivecraft.runtime.CraftResource.item(key.toStack()), amount, Math::addExact));
        // Direct unified goals already force fresh production; submit only the current shortfalls.
        return dev.recursivecraft.runtime.TerminalService.previewSelectionAtAnchor(player, networkAnchor,
                missing.entrySet().stream().map(entry -> new dev.recursivecraft.runtime.JeiSelectionPlanning.Goal(
                        entry.getKey(), entry.getValue())).toList());
    }

    private void finishDraftChange(ServerPlayer player) {
        draftDirty = !sameProfile(stats, draftStats) || !sameLedger(ledger, draftLedger);
        Optional<AeNetworkLink.ResolvedNetwork> resolved = resolveAccessibleNetwork(player);
        if (resolved.isPresent()) publishMaterialPlan(buildMaterialPlan(resolved.get().grid()));
        status = draftDirty ? SpawnerStatus.DRAFT_PENDING
                : running ? SpawnerStatus.RUNNING : SpawnerStatus.IDLE;
        sync();
    }

    private Optional<AeNetworkLink.ResolvedNetwork> resolveAccessibleNetwork(ServerPlayer player) {
        if (networkAnchor == null) {
            status = SpawnerStatus.UNBOUND;
            sync();
            return Optional.empty();
        }
        Optional<AeNetworkLink.ResolvedNetwork> resolved =
                AeNetworkLink.resolve(player.getServer(), networkAnchor);
        if (resolved.isEmpty()) {
            status = SpawnerStatus.NETWORK_OFFLINE;
            sync();
            return Optional.empty();
        }
        if (!AeNetworkLink.canAccess(player, resolved.get().grid())) {
            status = SpawnerStatus.PERMISSION_DENIED;
            sync();
            return Optional.empty();
        }
        return resolved;
    }

    private boolean changesInDirection(
            ModifierRule rule, StatKey key, int direction, int[] source) {
        int before = source[key.ordinal()];
        int[] simulated = applyChanges(source, rule.changes());
        if (!validProfile(simulated)) return false;
        return Integer.signum(simulated[key.ordinal()] - before) == Integer.signum(direction);
    }

    /** Remove only the selected modifier and replay later changes, preserving special flags and their costs. */
    private List<LedgerEntry> withoutModifier(int remove,List<ModifierRule> rules) {
        var byId=new java.util.HashMap<ResourceLocation,ModifierRule>();
        rules.forEach(rule -> byId.put(rule.id(),rule));
        return dev.recursivecraft.integration.spawner.SpawnerModifierHistory.remove(draftLedger, remove,
                LedgerEntry::before, LedgerEntry::after, (profile, old) -> {
                    var rule = byId.get(old.recipe());
                    if (rule == null) return null;
                    return new LedgerEntry(old.recipe(), profile, applyChanges(profile, rule.changes()),
                            old.mainMaterial(), old.offhandMaterial());
                });
    }

    private static int findUndoIndex(List<LedgerEntry> source, StatKey key, int direction) {
        for (int index = source.size() - 1; index >= 0; index--) {
            LedgerEntry entry = source.get(index);
            int delta = entry.before()[key.ordinal()] - entry.after()[key.ordinal()];
            if (Integer.signum(delta) == Integer.signum(direction)) return index;
        }
        return -1;
    }

    private static void addRefund(Map<AEItemKey, Long> refunds, ItemStack stack) {
        if (stack.isEmpty()) return;
        AEItemKey key = AEItemKey.of(stack);
        if (key != null) refunds.merge(key, 1L, Long::sum);
    }

    private MaterialPlan buildMaterialPlan(IGrid grid) {
        int common = commonPrefix(ledger, draftLedger);
        Map<AEItemKey, Long> grossRefund = new LinkedHashMap<>();
        for (int index = common; index < ledger.size(); index++) {
            addRefund(grossRefund, ledger.get(index).mainMaterial());
            addRefund(grossRefund, ledger.get(index).offhandMaterial());
        }

        Map<ResourceLocation, ModifierRule> rules = new LinkedHashMap<>();
        for (ModifierRule rule : MythicSpawnerCompat.readRules(level)) rules.put(rule.id(), rule);
        Map<AEItemKey, Long> reserved = new LinkedHashMap<>();
        Map<AEItemKey, Long> consumed = new LinkedHashMap<>();
        Map<AEItemKey, Long> missing = new LinkedHashMap<>();
        List<LedgerEntry> resolvedLedger = new ArrayList<>(draftLedger.size());
        for (int index = 0; index < common; index++) resolvedLedger.add(ledger.get(index));

        for (int index = common; index < draftLedger.size(); index++) {
            LedgerEntry draft = draftLedger.get(index);
            ModifierRule rule = rules.get(draft.recipe());
            if (rule == null) {
                addMissing(missing, draft.mainMaterial(), 1);
                continue;
            }
            Choice main = choose(grid, rule.mainHand(), grossRefund, reserved, 1, true);
            if (main.missing() > 0) missing.merge(main.key(), main.missing(), Long::sum);
            consumed.merge(main.key(), 1L, Long::sum);

            AEItemKey offhand = null;
            if (rule.offHand().isPresent()) {
                Choice off = choose(
                        grid, rule.offHand().get(), grossRefund, reserved, 1,
                        rule.consumesOffhand());
                offhand = off.key();
                if (off.missing() > 0) missing.merge(off.key(), off.missing(), Long::sum);
                if (rule.consumesOffhand()) consumed.merge(off.key(), 1L, Long::sum);
            }
            resolvedLedger.add(new LedgerEntry(
                    draft.recipe(), draft.before(), draft.after(), main.key().toStack(),
                    rule.consumesOffhand() && offhand != null
                            ? offhand.toStack() : ItemStack.EMPTY));
        }

        Map<AEItemKey, Long> extraction = new LinkedHashMap<>();
        Map<AEItemKey, Long> refund = new LinkedHashMap<>();
        Map<AEItemKey, Long> all = new LinkedHashMap<>(grossRefund);
        consumed.forEach((key, amount) -> all.putIfAbsent(key, 0L));
        for (AEItemKey key : all.keySet()) {
            long delta = consumed.getOrDefault(key, 0L) - grossRefund.getOrDefault(key, 0L);
            if (delta > 0) extraction.put(key, delta);
            else if (delta < 0) refund.put(key, -delta);
        }
        return new MaterialPlan(
                List.copyOf(resolvedLedger), Map.copyOf(extraction),
                Map.copyOf(refund), Map.copyOf(missing));
    }

    private static Choice choose(
            IGrid grid, Ingredient ingredient,
            Map<AEItemKey, Long> refunds, Map<AEItemKey, Long> reserved,
            long amount, boolean consume) {
        Map<AEItemKey, Long> available = new LinkedHashMap<>();
        for (AeStorageAccess.AvailableItem value : AeStorageAccess.matching(grid, ingredient)) {
            available.merge(value.key(), value.amount(), Long::sum);
        }
        for (var entry : refunds.entrySet()) {
            if (ingredient.test(entry.getKey().getReadOnlyStack())) available.putIfAbsent(entry.getKey(), 0L);
        }
        AEItemKey best = null;
        long bestRemaining = Long.MIN_VALUE;
        for (var entry : available.entrySet()) {
            long remaining = entry.getValue()
                    + refunds.getOrDefault(entry.getKey(), 0L)
                    - reserved.getOrDefault(entry.getKey(), 0L);
            if (remaining > bestRemaining) {
                best = entry.getKey();
                bestRemaining = remaining;
            }
        }
        if (best == null) {
            best = AEItemKey.of(sample(ingredient));
            bestRemaining = 0;
        }
        if (best == null) {
            best = AEItemKey.of(net.minecraft.world.item.Items.BARRIER.getDefaultInstance());
        }
        long shortage = Math.max(0, amount - Math.max(0, bestRemaining));
        if (consume) reserved.merge(best, amount, Long::sum);
        return new Choice(best, shortage);
    }

    private void publishMaterialPlan(MaterialPlan plan) {
        materialPreview.removeAllItems();
        Arrays.fill(materialPreviewCounts, 0);
        fillPreview(plan.extract(), 0, 6);
        fillPreview(plan.refund(), 6, 6);
        fillPreview(plan.missing(), 12, 6);
    }

    private void fillPreview(Map<AEItemKey, Long> values, int offset, int limit) {
        int slot = 0;
        List<Map.Entry<AEItemKey, Long>> sorted = new ArrayList<>(values.entrySet());
        sorted.sort((left, right) -> left.getKey().getDisplayName().getString()
                .compareToIgnoreCase(right.getKey().getDisplayName().getString()));
        for (var entry : sorted) {
            if (slot >= limit) break;
            materialPreview.setItem(offset + slot, entry.getKey().toStack());
            materialPreviewCounts[offset + slot] = saturatedInt(entry.getValue());
            slot++;
        }
    }

    private void resetDraftInternal() {
        System.arraycopy(stats, 0, draftStats, 0, stats.length);
        draftLedger.clear();
        draftLedger.addAll(ledger);
        draftDirty = false;
        materialPreview.removeAllItems();
        Arrays.fill(materialPreviewCounts, 0);
    }

    private static ItemStack sample(Ingredient ingredient) {
        ItemStack[] items = ingredient.getItems();
        return items.length == 0 ? net.minecraft.world.item.Items.BARRIER.getDefaultInstance()
                : items[0].copyWithCount(1);
    }

    private static void addMissing(Map<AEItemKey, Long> missing, ItemStack stack, long amount) {
        AEItemKey key = AEItemKey.of(stack);
        if (key != null) missing.merge(key, amount, Long::sum);
    }

    private static int commonPrefix(List<LedgerEntry> left, List<LedgerEntry> right) {
        int common = 0;
        while (common < left.size() && common < right.size()) {
            LedgerEntry a = left.get(common);
            LedgerEntry b = right.get(common);
            if (!a.recipe().equals(b.recipe())
                    || !Arrays.equals(a.before(), b.before())
                    || !Arrays.equals(a.after(), b.after())) break;
            common++;
        }
        return common;
    }

    private static boolean sameLedger(List<LedgerEntry> left, List<LedgerEntry> right) {
        return left.size() == right.size() && commonPrefix(left, right) == left.size();
    }

    private static boolean sameProfile(int[] left, int[] right) {
        return Arrays.equals(left, right);
    }

    private static int saturatedInt(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, value));
    }

    private static int[] applyChanges(int[] source, List<StatChange> changes) {
        int[] result = source.clone();
        for (StatChange change : changes) {
            int index = change.key().ordinal();
            result[index] = change.apply(result[index]);
        }
        return result;
    }

    private static boolean validProfile(int[] profile) {
        return profile[StatKey.MIN_DELAY.ordinal()] <= profile[StatKey.MAX_DELAY.ordinal()];
    }

    public boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    public static void serverTick(
            Level ignored, BlockPos pos, BlockState state, MythicSpawnerBlockEntity spawner) {
        // The spawner is a single block now.  The old 3x3x3 readiness check
        // would silently stop upgraded worlds because no controller parts are
        // created anymore.
        if (!(ignored.getBlockState(pos).getBlock() instanceof MythicSpawnerBlock)
                || ignored.getBlockEntity(pos) != spawner) return;
        if (spawner.level instanceof ServerLevel serverLevel) {
            // 制造板块独立于刷怪周期：暂停刷怪也会继续制造。
            spawner.tickFabricator(serverLevel);
            if ((!spawner.running || !spawner.simulationMode()) && spawner.autoReturn && spawner.networkAnchor != null
                    && serverLevel.getGameTime()%20==0 && (!spawner.simulationBuffer.isEmpty() || spawner.simulationExperienceBuffer>0)) {
                dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(serverLevel.getServer(),spawner.networkAnchor)
                        .ifPresent(network -> spawner.flushSimulationBuffer(network.grid()));
            }
            if (spawner.running) {
                dev.recursivecraft.runtime.PerformanceWorkScheduler.submit(spawner, () -> {
                    if (!(serverLevel.getBlockState(pos).getBlock() instanceof MythicSpawnerBlock)
                            || serverLevel.getBlockEntity(pos) != spawner) return;
                    spawner.tickServer(serverLevel);
                    spawner.updateVisualState(serverLevel);
                });
            } else {
                dev.recursivecraft.runtime.PerformanceWorkScheduler.cancel(spawner);
                spawner.updateVisualState(serverLevel);
            }
            // Dynamic ContainerData is normally diffed by the player's menu tick.
            // Broadcasting here as well keeps fast simulation-buffer and energy
            // changes visible even when they change between two normal menu polls.
            if (serverLevel.getGameTime() % 5 != 0) return;
            for (ServerPlayer player : serverLevel.players()) {
                if (player.containerMenu instanceof MythicSpawnerMenu menu
                        && menu.blockPosition().equals(spawner.worldPosition)) {
                    menu.broadcastChanges();
                }
            }
        }
    }

    public static void clientTick(
            Level level, BlockPos pos, BlockState state, MythicSpawnerBlockEntity spawner) {
        spawner.clientTicks++;
        spawner.animation.tick(spawner.visualMode, spawner.simulationMode());
    }

    private int desiredVisualMode() {
        if (!running) return SpawnerAnimation.STOPPED;
        return status == SpawnerStatus.RUNNING && filledTargets() > 0
                ? SpawnerAnimation.ACTIVE : SpawnerAnimation.WAITING;
    }

    private void updateVisualState(ServerLevel serverLevel) {
        int nextMode = desiredVisualMode();
        boolean lit = nextMode == SpawnerAnimation.ACTIVE;
        if (getBlockState().getValue(MythicSpawnerBlock.LIT) != lit) {
            // Lighting changes only at activity boundaries, never at animation-frame frequency.
            serverLevel.setBlock(worldPosition, getBlockState().setValue(MythicSpawnerBlock.LIT, lit),
                    Block.UPDATE_CLIENTS);
        }
        if (nextMode != visualMode) {
            visualMode = nextMode;
            serverLevel.blockEvent(worldPosition, getBlockState().getBlock(), VISUAL_MODE_EVENT, nextMode);
        }
        // Small block events, not full inventory NBT or chunk geometry rebuilds per animation frame.
        long tick = serverLevel.getGameTime();
        if (totalSpawned != lastVisualSpawnTotal && tick - lastVisualPulseTick >= 5) {
            lastVisualSpawnTotal = totalSpawned;
            lastVisualPulseTick = tick;
            if (visualMode == SpawnerAnimation.ACTIVE) {
                serverLevel.blockEvent(worldPosition, getBlockState().getBlock(), VISUAL_PULSE_EVENT, 0);
            }
        }
    }

    @Override
    public boolean triggerEvent(int id, int value) {
        if (id == VISUAL_MODE_EVENT) {
            if (level != null && level.isClientSide) {
                visualMode = Mth.clamp(value, SpawnerAnimation.STOPPED, SpawnerAnimation.ACTIVE);
            }
            return true;
        }
        if (id == VISUAL_PULSE_EVENT) {
            if (level != null && level.isClientSide) animation.flash();
            return true;
        }
        return super.triggerEvent(id, value);
    }

    @Nullable
    public Entity displayEntity() {
        if (level == null) return null;
        int filled = filledTargets();
        if (filled == 0) return null;
        if (!clientSelectedTypes.isEmpty()) {
            ResourceLocation id = clientSelectedTypes.get(Math.floorMod(clientTicks / 40, clientSelectedTypes.size()));
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(id);
            if (displayEntity == null || displayType != type) {
                displayEntity = type.create(level);
                displayType = type;
                if (displayEntity instanceof Mob mob && value(StatKey.YOUTHFUL) != 0) mob.setBaby(true);
            }
            return displayEntity;
        }
        int selected = Math.floorMod(clientTicks / 40, filled);
        ItemStack chosen = ItemStack.EMPTY;
        for (int slot = 0; slot < eggSlots(); slot++) {
            ItemStack candidate = eggs.getItem(slot);
            if (candidate.isEmpty()) continue;
            if (selected-- == 0) {
                chosen = candidate;
                break;
            }
        }
        if (!(chosen.getItem() instanceof SpawnEggItem egg)) return null;
        EntityType<?> type = egg.getType(chosen);
        if (type == null) return null;
        if (displayEntity == null || displayType != type) {
            displayEntity = type.create(level);
            displayType = type;
            if (displayEntity instanceof Mob mob && value(StatKey.YOUTHFUL) != 0) {
                mob.setBaby(true);
            }
        }
        return displayEntity;
    }

    public SpawnerAnimation animation() { return animation; }
    public int visualMode() { return visualMode; }

    private void tickServer(ServerLevel level) {
        if (!running) return;
        if (networkAnchor == null) {
            status = SpawnerStatus.UNBOUND;
            return;
        }
        if (filledTargets() == 0) {
            status = SpawnerStatus.NO_EGGS;
            return;
        }
        if (value(StatKey.REDSTONE_CONTROL) != 0 && !level.hasNeighborSignal(worldPosition)) {
            status = SpawnerStatus.WAITING_REDSTONE;
            return;
        }
        if (value(StatKey.IGNORE_PLAYERS) == 0 && !level.hasNearbyAlivePlayer(
                worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5, value(StatKey.PLAYER_RANGE))) {
            status = SpawnerStatus.WAITING_PLAYER;
            return;
        }

        IGrid simulationGrid = null;
        if (simulationMode()) {
            Optional<AeNetworkLink.ResolvedNetwork> resolved =
                    dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(level.getServer(), networkAnchor);
            if (resolved.isEmpty()) {
                lastAeStored = 0;
                lastAeCapacity = 0;
                status = SpawnerStatus.NETWORK_OFFLINE;
                setChanged();
                return;
            }
            simulationGrid = resolved.get().grid();
            updateAePowerSnapshot(simulationGrid);
            if (autoReturn && !flushSimulationBuffer(simulationGrid)) {
                status = SpawnerStatus.NETWORK_FULL;
                setChanged();
                return;
            }
        } else {
            lastAeStored = 0;
            lastAeCapacity = 0;
            lastFeUsed = 0;
            lastAeUsed = 0;
            lastEnergySource = EnergySource.NONE;
        }

        if (queuedAttempts() == 0) {
            if (delay > 0) {
                delay = Math.max(0, delay - speedMultiplier());
                status = SpawnerStatus.RUNNING;
                setChanged();
                return;
            }
            int count = value(StatKey.SPAWN_COUNT);
            for (int slot = 0; slot < eggSlots(); slot++) {
                if (targetType(level, slot) != null) pendingSpawns[slot] = count;
            }
            int minimum = value(StatKey.MIN_DELAY);
            int maximum = Math.max(minimum, value(StatKey.MAX_DELAY));
            delay = minimum + level.random.nextInt(maximum - minimum + 1);
            cycleDelay = delay;
        }

        int attempts = simulationGrid == null ? 1
                : dev.recursivecraft.config.RecursiveCraftConfig.SPAWNER_QUANTUM.get() * speedMultiplier();
        SpawnerStatus cycleStatus = SpawnerStatus.RUNNING;
        for (int slot = 0; slot < eggSlots() && attempts > 0; slot++) {
            while (pendingSpawns[slot] > 0 && attempts-- > 0) {
                EntityType<?> type = targetType(level, slot);
                if (type == null) {
                    pendingSpawns[slot] = 0;
                    break;
                }
                AttemptResult result = simulationGrid == null
                        ? (spawnOne(level, type)
                                ? AttemptResult.SUCCESS : AttemptResult.FAILED)
                        : simulateOne(level, simulationGrid, type,slot);
                if (result == AttemptResult.NO_POWER) {
                    status = SpawnerStatus.PAUSED_POWER;
                    setChanged();
                    return;
                }
                if (result == AttemptResult.TRAVERSAL_UNSUPPORTED) {
                    status = SpawnerStatus.TRAVERSAL_UNSUPPORTED;
                    setChanged();return;
                }
                if (result == AttemptResult.OUTPUT_FULL) {
                    status = SpawnerStatus.OUTPUT_FULL;setChanged();return;
                }
                if (result == AttemptResult.NETWORK_FULL) {
                    totalSpawned++;
                    recordSpawnEvent(slot, true);
                    pendingSpawns[slot]--;
                    status = SpawnerStatus.NETWORK_FULL;
                    setChanged();
                    return;
                }
                boolean success = result == AttemptResult.SUCCESS;
                if (success) totalSpawned++;
                else totalFailed++;
                recordSpawnEvent(slot, success);
                pendingSpawns[slot]--;
                if (result == AttemptResult.CONDITIONS_BLOCKED) {
                    cycleStatus = SpawnerStatus.WAITING_CONDITIONS;
                }
            }
        }
        // 产物与刷怪都正常，只是经验结不了账 → 给出准确的状态，而不是「网络无法接收返还材料」。
        status = experienceBlocked && cycleStatus == SpawnerStatus.RUNNING
                ? SpawnerStatus.EXPERIENCE_FULL : cycleStatus;
        setChanged();
    }

    private AttemptResult simulateOne(ServerLevel level, IGrid grid, EntityType<?> type,int slot) {
        // Settlement never adds the entity to the world, so normal spawner
        // blacklists, collision, light and placement rules do not apply. This
        // deliberately permits scanned boss-class entities in this mode.
        if (type == null) return AttemptResult.FAILED;
        BlockPos target = worldPosition.above();

        int copies = (1 + Math.max(0, value(StatKey.ECHOING))) * yieldMultiplier();
        int powerCost = (int) Math.min(Integer.MAX_VALUE,
                (long) simulationFePerRoll() * copies);
        if (!hasSimulationPower(grid, powerCost)) return AttemptResult.NO_POWER;

        Entity created = type.create(level);
        if (!(created instanceof LivingEntity entity)) return AttemptResult.FAILED;
        ScannedEntity scan = slot>=0&&slot<selectedScans.size()
                ? EntityScanSavedData.get(level.getServer()).find(selectedScans.get(slot)) : null;
        if(scan!=null)entity.load(dev.recursivecraft.integration.spawner.EntityLootSimulation.variantData(scan.variant()));
        entity.moveTo(Vec3.atCenterOf(target));
        entity.setSilent(value(StatKey.SILENT) != 0);
        if (value(StatKey.BURNING) != 0) entity.setRemainingFireTicks(20 * 60);
        if (entity instanceof Mob mob) {
            dev.recursivecraft.integration.spawner.NoAiGravity.configure(mob,value(StatKey.NO_AI) != 0);
            if (value(StatKey.YOUTHFUL) != 0) mob.setBaby(true);
            float fraction = value(StatKey.INITIAL_HEALTH) / 1_000F;
            mob.setHealth(Math.max(1F, mob.getMaxHealth() * fraction));
        }

        Player killer = owner==null?null:level.getServer().getPlayerList().getPlayer(owner);
        if(killer==null)killer=fakePlayer(level);
        if(killer instanceof FakePlayer)killer.moveTo(Vec3.atCenterOf(worldPosition));
        ResourceKey<LootTable> sourceTable=scan==null?entity.getLootTable()
                :ResourceKey.create(Registries.LOOT_TABLE,scan.lootTable());
        LootTable table = level.getServer().reloadableRegistries()
                .getLootTable(sourceTable);
        if (traversalEnabled()) {
            var guaranteed = dev.recursivecraft.integration.spawner.SpawnerLootTraversal.resolve(level, table);
            if (guaranteed.isEmpty()) return AttemptResult.TRAVERSAL_UNSUPPORTED;
            table = guaranteed.get();
        }
        List<ItemStack> drops = dev.recursivecraft.integration.spawner.EntityLootSimulation.roll(
                level,entity,killer,sourceTable.location(),table);
        if (!simulationBuffer.canFit(drops,copies)) return AttemptResult.OUTPUT_FULL;
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) continue;
            long multiplied = (long) drop.getCount() * copies;
            enqueueSimulationDrop(drop, multiplied);
        }
        int experience = entity.getExperienceReward(level, killer);
        if (experience > 0) {
            simulationExperienceBuffer = Math.min(MAX_SIMULATION_EXPERIENCE,
                    simulationExperienceBuffer + (long) experience * copies);
            setChanged();
        }
        consumeSimulationPower(grid, powerCost);
        return !autoReturn || flushSimulationBuffer(grid)
                ? AttemptResult.SUCCESS : AttemptResult.NETWORK_FULL;
    }

    private boolean passesConfiguredSpawnChecks(
            ServerLevel level, EntityType<?> type, BlockPos target) {
        boolean ignoreConditions = value(StatKey.IGNORE_CONDITIONS) != 0;
        boolean ignoreLight = value(StatKey.IGNORE_LIGHT) != 0;
        if (!ignoreConditions && !SpawnPlacements.isSpawnPositionOk(type, level, target)) {
            return false;
        }
        if (!ignoreConditions && !ignoreLight && !SpawnPlacements.checkSpawnRules(
                type, level, MobSpawnType.SPAWNER, target, level.random)) {
            return false;
        }
        return ignoreLight || type.getCategory() != MobCategory.MONSTER
                || Monster.isDarkEnoughToSpawn(level, target, level.random);
    }

    private FakePlayer fakePlayer(ServerLevel level) {
        UUID identity = owner == null ? UUID.nameUUIDFromBytes(
                ("recursivecraft:me_spawner:" + worldPosition.asLong())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)) : owner;
        return FakePlayerFactory.get(level, new GameProfile(identity, "MESpawner"));
    }

    private boolean hasSimulationPower(IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededFromAe = amount - fromFe;
        if (neededFromAe <= 0) return true;
        return grid.getEnergyService().extractAEPower(
                neededFromAe, Actionable.SIMULATE, PowerMultiplier.CONFIG) + 0.0001 >= neededFromAe;
    }

    private void consumeSimulationPower(IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededFromAe = amount - fromFe;
        lastFeUsed = fromFe;
        lastAeUsed = (int) Math.ceil(neededFromAe);
        lastEnergySource = fromFe > 0 && neededFromAe > 0 ? EnergySource.HYBRID
                : fromFe > 0 ? EnergySource.FE
                : neededFromAe > 0 ? EnergySource.AE : EnergySource.NONE;
        energy.consume(fromFe);
        dev.recursivecraft.runtime.AePowerTelemetry.feUsed(this, fromFe);
        if (neededFromAe > 0) {
            dev.recursivecraft.runtime.AePowerTelemetry.extract(this, grid.getEnergyService(),
                    neededFromAe, Actionable.MODULATE, PowerMultiplier.CONFIG);
        }
        updateAePowerSnapshot(grid);
    }

    private void updateAePowerSnapshot(IGrid grid) {
        lastAeStored = Math.max(0, grid.getEnergyService().getStoredPower());
        lastAeCapacity = Math.max(0, grid.getEnergyService().getMaxStoredPower());
    }

    private void enqueueSimulationDrop(ItemStack sample, long amount) {
        if (sample.isEmpty() || amount <= 0) return;
        long remaining = amount;
        for (ItemStack existing : simulationBuffer) {
            if (!ItemStack.isSameItemSameComponents(existing, sample)) continue;
            int moved = (int) Math.min(remaining,
                    existing.getMaxStackSize() - existing.getCount());
            if (moved > 0) {
                existing.grow(moved);
                remaining -= moved;
                if (remaining <= 0) return;
            }
        }
        while (remaining > 0) {
            int moved = (int) Math.min(remaining, sample.getMaxStackSize());
            simulationBuffer.add(sample.copyWithCount(moved));
            remaining -= moved;
        }
        setChanged();
    }

    private boolean flushSimulationBuffer(IGrid grid) {
        boolean changed = false;
        int visited = 0;
        for (int index = 0; index < simulationBuffer.size() && visited < 16; index++) {
            ItemStack stack = simulationBuffer.get(index);
            if(stack.isEmpty())continue;
            visited++;
            AEItemKey key = AEItemKey.of(stack);
            long inserted = AeStorageAccess.insertUnpowered(
                    grid, key, stack.getCount(), false, IActionSource.empty());
            if (inserted <= 0) {
                if (changed) setChanged();
                return false;
            }
            changed = true;
            if (inserted >= stack.getCount()) simulationBuffer.remove(index);
            else {
                stack.shrink((int) inserted);
                setChanged();
                return false;
            }
        }
        if (!simulationBuffer.isEmpty()) {
            if (changed) setChanged();
            return false;
        }
        // 经验与产物分开结账：AE 里没有经验流体、或网络根本没有流体存储时，绝不能让经验把
        // 产物回传整个卡死。原来两者共用一条 `return false`，于是「经验存不进去」会被当成
        // 「AE 网络无法接收返还材料」，产物堆在缓冲里出不去、刷怪也一并停摆。
        if (simulationExperienceBuffer > 0) {
            long inserted = ExperienceFluidCompat.insertPoints(
                    grid, simulationExperienceBuffer, false, IActionSource.empty());
            experienceBlocked = inserted <= 0;
            if (inserted > 0) {
                simulationExperienceBuffer -= Math.min(simulationExperienceBuffer, inserted);
                changed = true;
            }
        } else {
            experienceBlocked = false;
        }
        if (changed) setChanged();
        return true;
    }

    /** 经验是否正卡在「存不进网络」。产物与刷怪照常，只用于状态显示。 */
    public boolean experienceBlocked() { return experienceBlocked; }

    private long bufferedItemCount() {
        long total = 0;
        for (ItemStack stack : simulationBuffer) {
            total = Math.min(Long.MAX_VALUE, total + stack.getCount());
        }
        return total;
    }

    private boolean spawnOne(ServerLevel level, EntityType<?> type) {
        if (type == null || type.is(BLACKLIST)) return false;
        int range = value(StatKey.SPAWN_RANGE);
        AABB nearby = new AABB(worldPosition).inflate(range + 1);
        int nearbyCount = level.getEntitiesOfClass(
                Entity.class, nearby, entity -> entity.getType() == type).size();
        if (nearbyCount >= value(StatKey.MAX_NEARBY)) {
            status = SpawnerStatus.NEARBY_CAP;
            return false;
        }
        double targetX = worldPosition.getX()
                + (level.random.nextDouble() - level.random.nextDouble()) * range + 0.5;
        double targetY = worldPosition.getY() + level.random.nextInt(3) - 1;
        double targetZ = worldPosition.getZ()
                + (level.random.nextDouble() - level.random.nextDouble()) * range + 0.5;
        if (!level.noCollision(type.getSpawnAABB(targetX, targetY, targetZ))) return false;
        BlockPos target = BlockPos.containing(targetX, targetY, targetZ);
        if (!passesConfiguredSpawnChecks(level, type, target)) return false;
        Entity entity = type.create(level, spawned -> spawned.moveTo(
                        targetX, targetY, targetZ,
                        level.random.nextFloat() * 360.0F, 0.0F),
                target, MobSpawnType.SPAWNER, false, false);
        if (entity == null) return false;
        entity.setSilent(value(StatKey.SILENT) != 0);
        int echoing = value(StatKey.ECHOING);
        if (echoing > 0) entity.getPersistentData().putInt(SpawnerEchoingService.ECHOING_TAG, echoing);
        if (value(StatKey.BURNING) != 0) entity.setRemainingFireTicks(20 * 60);
        if (entity instanceof Mob mob) {
            dev.recursivecraft.integration.spawner.NoAiGravity.configure(mob,value(StatKey.NO_AI) != 0);
            if (value(StatKey.YOUTHFUL) != 0) mob.setBaby(true);
            float fraction = value(StatKey.INITIAL_HEALTH) / 1_000F;
            mob.setHealth(Math.max(1F, mob.getMaxHealth() * fraction));
        }
        if (!level.tryAddFreshEntityWithPassengers(entity)) return false;
        if (entity instanceof Mob mob) mob.spawnAnim();
        return true;
    }

    private void recordSpawnEvent(int slot, boolean success) {
        for (int index = recentSpawnEvents.length - 1; index > 0; index--) {
            recentSpawnEvents[index] = recentSpawnEvents[index - 1];
        }
        recentSpawnEvents[0] = success ? slot + 1 : -(slot + 1);
    }

    private int filledTargets() {
        if (!selectedScans.isEmpty()) return selectedScans.size();
        if (level != null && level.isClientSide && !clientSelectedTypes.isEmpty()) {
            return clientSelectedTypes.size();
        }
        int count = 0;
        for (int slot = 0; slot < eggs.getContainerSize(); slot++) {
            if (!eggs.getItem(slot).isEmpty()) count++;
        }
        return count;
    }

    @Nullable
    private EntityType<?> targetType(ServerLevel level, int slot) {
        if (!selectedScans.isEmpty()) {
            if (slot < 0 || slot >= selectedScans.size()) return null;
            ScannedEntity scan = EntityScanSavedData.get(level.getServer()).find(selectedScans.get(slot));
            return scan == null ? null : BuiltInRegistries.ENTITY_TYPE.get(scan.entityType());
        }
        ItemStack stack = eggs.getItem(slot);
        return stack.getItem() instanceof SpawnEggItem egg ? egg.getType(stack) : null;
    }

    private int queuedAttempts() {
        int total = 0;
        for (int value : pendingSpawns) total = Math.min(Integer.MAX_VALUE, total + value);
        return total;
    }

    private int flagBits() {
        int flags = 0;
        StatKey[] keys = {
                StatKey.IGNORE_PLAYERS, StatKey.IGNORE_CONDITIONS,
                StatKey.REDSTONE_CONTROL, StatKey.IGNORE_LIGHT,
                StatKey.NO_AI, StatKey.SILENT, StatKey.YOUTHFUL, StatKey.BURNING
        };
        for (int bit = 0; bit < keys.length; bit++) {
            if (value(keys[bit]) != 0) flags |= 1 << bit;
        }
        return flags;
    }

    private void refreshRules() {
        if (level == null) return;
        List<ModifierRule> rules = MythicSpawnerCompat.readRules(level);
        lastRuleCount = rules.size();

        // A slider describes the bounds of the recipes that are actually
        // loaded, not the wider corruption-safety bounds in StatKey.
        for (StatKey key : StatKey.values()) {
            int current = draftStats[key.ordinal()];
            sliderMinimums[key.ordinal()] = current;
            sliderMaximums[key.ordinal()] = current;
        }
        for (ModifierRule rule : rules) {
            for (StatChange change : rule.changes()) {
                StatKey key = change.key();
                if (key.booleanValue()) continue;
                int index = key.ordinal();
                if (change.minimum() != null) {
                    sliderMinimums[index] = Math.min(sliderMinimums[index], key.clamp(change.minimum()));
                } else if (!change.set() && change.value() < 0) {
                    sliderMinimums[index] = key.minimum();
                }
                if (change.maximum() != null) {
                    sliderMaximums[index] = Math.max(sliderMaximums[index], key.clamp(change.maximum()));
                } else if (!change.set() && change.value() > 0) {
                    sliderMaximums[index] = key.maximum();
                }
                if (change.set()) {
                    int value = key.clamp(change.value());
                    sliderMinimums[index] = Math.min(sliderMinimums[index], value);
                    sliderMaximums[index] = Math.max(sliderMaximums[index], value);
                }
            }
        }
    }

    public void dropContents(ServerLevel level) {
        for (int slot = 0; slot < eggs.getContainerSize(); slot++) {
            ItemStack stack = eggs.removeItemNoUpdate(slot);
            if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack);
        }
        ItemStack card = simulationCard.removeItemNoUpdate(0);
        if (!card.isEmpty()) Block.popResource(level, worldPosition, card);
        for (int slot=0; slot<upgradeCards.getContainerSize(); slot++) {
            ItemStack upgrade=upgradeCards.removeItemNoUpdate(slot);
            if (!upgrade.isEmpty()) Block.popResource(level, worldPosition, upgrade);
        }
        for (ItemStack stack : simulationBuffer) {
            if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack.copy());
        }
        simulationBuffer.clear();
        if (simulationExperienceBuffer > 0) {
            ExperienceOrb.award(level, Vec3.atCenterOf(worldPosition),
                    (int) Math.min(Integer.MAX_VALUE, simulationExperienceBuffer));
            simulationExperienceBuffer = 0;
        }
        for (LedgerEntry entry : ledger) {
            if (!entry.mainMaterial().isEmpty()) Block.popResource(
                    level, worldPosition, entry.mainMaterial().copy());
            if (!entry.offhandMaterial().isEmpty()) Block.popResource(
                    level, worldPosition, entry.offhandMaterial().copy());
        }
        ledger.clear();
        setChanged();
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.me_spawner");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        refreshRules();
        resetDraftInternal();
        return new MythicSpawnerMenu(containerId, inventory, this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.contains("network_dimension", Tag.TAG_STRING)
                && tag.contains("network_position", Tag.TAG_LONG)) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("network_dimension"));
            if (dimension != null) networkAnchor = GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(tag.getLong("network_position")));
        } else networkAnchor = null;
        running = tag.getBoolean("running");
        delay = Math.max(0, tag.getInt("delay"));
        cycleDelay = Math.max(1,tag.contains("cycle_delay")?tag.getInt("cycle_delay"):delay);
        autoReturn = !tag.contains("auto_return") || tag.getBoolean("auto_return");
        totalSpawned = tag.getLong("total_spawned");
        lastVisualSpawnTotal = totalSpawned;
        totalFailed = tag.getLong("total_failed");
        int[] loadedStats = tag.getIntArray("stats");
        if (loadedStats.length == stats.length) System.arraycopy(loadedStats, 0, stats, 0, stats.length);
        int[] pending = tag.getIntArray("pending_spawns");
        if (pending.length == pendingSpawns.length) {
            for (int index = 0; index < pending.length; index++) pendingSpawns[index] = Math.max(0, pending[index]);
        }
        int[] recent = tag.getIntArray("recent_spawn_events");
        if (recent.length == recentSpawnEvents.length) {
            System.arraycopy(recent, 0, recentSpawnEvents, 0, recentSpawnEvents.length);
        }
        loadContainer(tag, "eggs", eggs, registries);
        selectedScans.clear();
        ListTag selected = tag.getList("selected_scans", Tag.TAG_STRING);
        for (int index = 0; index < selected.size() && selectedScans.size() < eggSlots(); index++) {
            String key = selected.getString(index);
            if (!key.isBlank()) selectedScans.add(key);
        }
        clientSelectedTypes.clear();
        ListTag selectedTypes = tag.getList("selected_scan_types", Tag.TAG_STRING);
        for (int index = 0; index < selectedTypes.size(); index++) {
            ResourceLocation id = ResourceLocation.tryParse(selectedTypes.getString(index));
            if (id != null) clientSelectedTypes.add(id);
        }
        loadContainer(tag, "simulation_card", simulationCard, registries);
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"spawner_upgrades",upgradeCards,registries,true);
        else loadContainer(tag, "spawner_upgrades", upgradeCards, registries);
        loadContainer(tag, "fabricator_eggs", fabricatorEggs, registries);
        loadContainer(tag, "fabricator_output", fabricatorOutput, registries);
        fabricatorEnabled = tag.getBoolean("fabricator_enabled");
        if (tag.contains("fabricator_refill", Tag.TAG_BYTE)) {
            fabricatorRefill = tag.getBoolean("fabricator_refill");
        }
        fabricatorTargetKey = tag.getString("fabricator_target_key");
        fabricatorProgress = Math.clamp(tag.getInt("fabricator_progress"), 0, Math.max(0,fabricatorTicksPerEgg()-1));
        // Preserve the previously available fabrication feature in old worlds exactly once.
        if (!tag.contains("spawner_upgrades", Tag.TAG_LIST)
                && (tag.contains("fabricator_enabled",Tag.TAG_BYTE) || !fabricatorEggs.isEmpty() || !fabricatorOutput.isEmpty()
                || !fabricatorTargetKey.isEmpty())) {
            upgradeCards.setItem(3, MythicSpawnerContent.SPAWN_EGG_FABRICATION_CARD.get().getDefaultInstance());
        }
        energy.setEnergy(tag.getInt("simulation_energy"));
        lastAeStored = Math.max(0, tag.getDouble("last_ae_stored"));
        lastAeCapacity = Math.max(0, tag.getDouble("last_ae_capacity"));
        lastFeUsed = Math.max(0, tag.getInt("last_fe_used"));
        lastAeUsed = Math.max(0, tag.getInt("last_ae_used"));
        int loadedEnergySource = tag.getInt("last_energy_source");
        lastEnergySource = EnergySource.values()[Mth.clamp(
                loadedEnergySource, 0, EnergySource.values().length - 1)];
        simulationBuffer.clear();
        simulationExperienceBuffer = Math.max(0, tag.getLong("simulation_experience_buffer"));
        if (tag.contains("simulation_buffer", Tag.TAG_LIST)) {
            ListTag buffer = tag.getList("simulation_buffer", Tag.TAG_COMPOUND);
            for (int index = 0; index < buffer.size(); index++) {
                ItemStack.parse(registries, buffer.getCompound(index))
                        .ifPresent(stack -> {
                            if (!stack.isEmpty()) simulationBuffer.addLoaded(stack);
                        });
            }
        }
        ledger.clear();
        if (tag.contains("ledger", Tag.TAG_LIST)) {
            ListTag list = tag.getList("ledger", Tag.TAG_COMPOUND);
            for (int index = 0; index < list.size(); index++) {
                CompoundTag entry = list.getCompound(index);
                ResourceLocation recipe = ResourceLocation.tryParse(entry.getString("recipe"));
                int[] before = entry.getIntArray("before");
                int[] after = entry.getIntArray("after");
                if (recipe == null || before.length != stats.length || after.length != stats.length) continue;
                ItemStack main = ItemStack.parseOptional(registries, entry.getCompound("main"));
                ItemStack off = ItemStack.parseOptional(registries, entry.getCompound("offhand"));
                ledger.add(new LedgerEntry(recipe, before, after, main, off));
            }
        }
        status = networkAnchor == null ? SpawnerStatus.UNBOUND
                : running ? SpawnerStatus.RUNNING : SpawnerStatus.IDLE;
        visualMode = tag.contains("visual_mode", Tag.TAG_INT)
                ? Mth.clamp(tag.getInt("visual_mode"), SpawnerAnimation.STOPPED, SpawnerAnimation.ACTIVE)
                : desiredVisualMode();
        resetDraftInternal();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("owner", owner);
        if (networkAnchor != null) {
            tag.putString("network_dimension", networkAnchor.dimension().location().toString());
            tag.putLong("network_position", networkAnchor.pos().asLong());
        }
        tag.putBoolean("running", running);
        tag.putInt("delay", delay);
        tag.putInt("cycle_delay", cycleDelay);
        tag.putBoolean("auto_return", autoReturn);
        tag.putLong("total_spawned", totalSpawned);
        tag.putLong("total_failed", totalFailed);
        tag.putIntArray("stats", stats);
        tag.putIntArray("pending_spawns", pendingSpawns);
        tag.putIntArray("recent_spawn_events", recentSpawnEvents);
        saveContainer(tag, "eggs", eggs, registries);
        ListTag selected = new ListTag();
        selectedScans.forEach(key -> selected.add(StringTag.valueOf(key)));
        tag.put("selected_scans", selected);
        saveContainer(tag, "simulation_card", simulationCard, registries);
        saveContainer(tag, "spawner_upgrades", upgradeCards, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        saveContainer(tag, "fabricator_eggs", fabricatorEggs, registries);
        saveContainer(tag, "fabricator_output", fabricatorOutput, registries);
        tag.putBoolean("fabricator_enabled", fabricatorEnabled);
        tag.putBoolean("fabricator_refill", fabricatorRefill);
        tag.putString("fabricator_target_key", fabricatorTargetKey);
        tag.putInt("fabricator_progress", fabricatorProgress);
        tag.putInt("simulation_energy", energy.getEnergyStored());
        tag.putDouble("last_ae_stored", lastAeStored);
        tag.putDouble("last_ae_capacity", lastAeCapacity);
        tag.putInt("last_fe_used", lastFeUsed);
        tag.putInt("last_ae_used", lastAeUsed);
        tag.putInt("last_energy_source", lastEnergySource.ordinal());
        ListTag buffer = new ListTag();
        for (ItemStack stack : simulationBuffer) {
            if (!stack.isEmpty()) buffer.add(stack.save(registries));
        }
        tag.put("simulation_buffer", buffer);
        tag.putLong("simulation_experience_buffer", simulationExperienceBuffer);
        ListTag list = new ListTag();
        for (LedgerEntry value : ledger) {
            CompoundTag entry = new CompoundTag();
            entry.putString("recipe", value.recipe().toString());
            entry.putIntArray("before", value.before());
            entry.putIntArray("after", value.after());
            if (!value.mainMaterial().isEmpty()) entry.put("main", value.mainMaterial().save(registries));
            if (!value.offhandMaterial().isEmpty()) entry.put("offhand", value.offhandMaterial().save(registries));
            list.add(entry);
        }
        tag.put("ledger", list);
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
        // Configuration/status messages must not overwrite the last tick-authoritative animation mode.
        tag.putInt("visual_mode", running ? visualMode : SpawnerAnimation.STOPPED);
        tag.putBoolean("running", running);
        tag.putInt("delay", delay);
        tag.putIntArray("stats", stats);
        saveContainer(tag, "eggs", eggs, registries);
        saveContainer(tag, "simulation_card", simulationCard, registries);
        saveContainer(tag, "spawner_upgrades", upgradeCards, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        ListTag selectedTypes = new ListTag();
        if (level instanceof ServerLevel serverLevel) {
            EntityScanSavedData scans = EntityScanSavedData.get(serverLevel.getServer());
            for (String key : selectedScans) {
                ScannedEntity scan = scans.find(key);
                if (scan != null) selectedTypes.add(StringTag.valueOf(scan.entityType().toString()));
            }
        }
        tag.put("selected_scan_types", selectedTypes);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private static int[] defaults() {
        return Arrays.stream(StatKey.values()).mapToInt(StatKey::defaultValue).toArray();
    }

    private record Choice(AEItemKey key, long missing) { }

    private record MaterialPlan(
            List<LedgerEntry> finalLedger,
            Map<AEItemKey, Long> extract,
            Map<AEItemKey, Long> refund,
            Map<AEItemKey, Long> missing) { }

    private record LedgerEntry(
            ResourceLocation recipe,
            int[] before,
            int[] after,
            ItemStack mainMaterial,
            ItemStack offhandMaterial) {
        LedgerEntry {
            before = before.clone();
            after = after.clone();
            mainMaterial = mainMaterial.copyWithCount(mainMaterial.isEmpty() ? 0 : 1);
            offhandMaterial = offhandMaterial.copyWithCount(offhandMaterial.isEmpty() ? 0 : 1);
        }
    }

    private enum AttemptResult {
        SUCCESS, FAILED, CONDITIONS_BLOCKED, NO_POWER, NETWORK_FULL, TRAVERSAL_UNSUPPORTED, OUTPUT_FULL
    }

    public enum EnergySource {
        NONE, FE, AE, HYBRID
    }

    private final class SpawnerEnergyStorage implements IEnergyStorage {
        private int stored;

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(Math.max(0, maxReceive), simulationFeCapacity() - stored);
            if (!simulate && accepted > 0) stored += accepted;
            if (!simulate && accepted > 0) dev.recursivecraft.runtime.AePowerTelemetry.feInput(MythicSpawnerBlockEntity.this, accepted);
            return accepted;
        }

        @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return simulationFeCapacity(); }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return true; }

        private void consume(int amount) {
            stored = Math.max(0, stored - Math.max(0, amount));
        }

        private void setEnergy(int amount) {
            stored = Mth.clamp(amount, 0, simulationFeCapacity());
        }
    }

    public enum SpawnerStatus {
        UNBOUND, IDLE, RUNNING, NO_EGGS, WAITING_PLAYER, WAITING_REDSTONE,
        NEARBY_CAP, MODIFIERS_UNAVAILABLE, NO_MODIFIER_PATH, NETWORK_OFFLINE,
        PERMISSION_DENIED, MATERIAL_MISSING, NETWORK_FULL, DRAFT_PENDING, ADJUSTED, REFUNDED,
        PAUSED_POWER, WAITING_CONDITIONS,
        /** 产物照常回传、刷怪照常进行，只是经验存不进网络（没流体存储 / 没经验流体）。 */
        EXPERIENCE_FULL, TRAVERSAL_UNSUPPORTED, OUTPUT_FULL
    }

    /** 刷怪蛋制造板块的独立状态；与刷怪流程互不影响。 */
    public enum FabricatorStatus { OFF, NO_TARGET, NEED_EGGS, NO_SPAWN_EGG, OUTPUT_FULL, RUNNING }
}
