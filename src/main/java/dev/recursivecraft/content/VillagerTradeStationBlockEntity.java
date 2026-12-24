package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.IStackWatcher;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AECableType;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeInventorySnapshotCache;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.villager.VillagerTradeIntegration;
import dev.recursivecraft.integration.villager.VillagerTradeIntegration.VillagerProfile;
import dev.recursivecraft.network.VillagerTradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.ExternalRecipeSnapshot;
import dev.recursivecraft.runtime.PlanningSessionService;
import dev.recursivecraft.runtime.OrderSandbox;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class VillagerTradeStationBlockEntity extends BlockEntity
        implements IInWorldGridNodeHost, MenuProvider {
    public static final int MAX_INDEXED_VILLAGERS = 256;
    private static final int PARSE_PER_TICK = 8;
    private static final int WIRELESS_INVENTORY_POLL_TICKS = 40;
    private static final String GRID_NODE_TAG = "grid_node";
    private static final String RECOVERY_TAG = "recovery";
    private static final String NETWORK_DIMENSION_TAG = "network_dimension";
    private static final String NETWORK_POSITION_TAG = "network_position";
    private static final String OWNER_TAG = "owner";
    private static final Map<IGrid, VillagerTradeStationBlockEntity> PROVIDER_LEADERS =
            new WeakHashMap<>();

    private static final IGridNodeListener<VillagerTradeStationBlockEntity> NODE_LISTENER =
            new IGridNodeListener<>() {
                @Override public void onSaveChanges(
                        VillagerTradeStationBlockEntity owner, IGridNode node) { owner.setChanged(); }
                @Override public void onGridChanged(
                        VillagerTradeStationBlockEntity owner, IGridNode node) { owner.markIndexDirty(); }
                @Override public void onStateChanged(
                        VillagerTradeStationBlockEntity owner, IGridNode node, State state) {
                    owner.markIndexDirty();
                }
            };

    private final VillagerTradeIntegration integration = VillagerTradeIntegration.INSTANCE;
    private final NonNullList<ItemStack> recovery = NonNullList.withSize(18, ItemStack.EMPTY);
    private final IStorageWatcherNode storageWatcher = new IStorageWatcherNode() {
        @Override public void updateWatcher(IStackWatcher watcher) { watcher.setWatchAll(true); }
        @Override public void onStackChange(appeng.api.stacks.AEKey key, long amount) {
            if (key instanceof AEItemKey itemKey && integration.isVillager(itemKey.toStack())) {
                markIndexDirty();
            }
        }
    };
    private final VillagerTradeCraftingProvider craftingProvider =
            new VillagerTradeCraftingProvider(this);
    private final IManagedGridNode mainNode = GridHelper.createManagedNode(this, NODE_LISTENER)
            .setInWorldNode(true)
            .setFlags(GridFlags.REQUIRE_CHANNEL)
            .setIdlePowerUsage(1.0)
            .addService(IStorageWatcherNode.class, storageWatcher)
            .addService(ICraftingProvider.class, craftingProvider)
            .setTagName(GRID_NODE_TAG);

    private List<PendingVillager> pending = List.of();
    private final List<TradeEntry> building = new ArrayList<>();
    /** Keeps already-issued AE patterns valid while villager XP mutates their exact AE key. */
    private final Map<String, AEItemKey> livePatternVillagers = new HashMap<>();
    private List<TradeEntry> entries = List.of();
    private int parseCursor;
    private int revision;
    private int indexedVillagers;
    private boolean truncated;
    private boolean indexDirty = true;
    private boolean indexing;
    private long rebuildAfter;
    private UUID owner;
    private ServerPlayer viewer;
    private GlobalPos networkAnchor;
    private IGrid globalProviderGrid;
    private IGrid inventoryGrid;
    private long nextWirelessPoll;
    private long nextInventoryPoll;
    private Map<AEItemKey, Long> observedWirelessVillagers = Map.of();
    private boolean legacyPartsChecked;

    public VillagerTradeStationBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.VILLAGER_TRADE_STATION_ENTITY.get(), pos, state);
        mainNode.setVisualRepresentation(ModContent.VILLAGER_TRADE_STATION_ITEM.get());
    }

    static VillagerTradeStationBlockEntity inventoryExecutor(IGrid grid, GlobalPos anchor,
            ServerLevel level, UUID owner) {
        var executor = new VillagerTradeStationBlockEntity(anchor.pos(),
                ModContent.VILLAGER_TRADE_STATION.get().defaultBlockState());
        executor.inventoryGrid = grid;
        executor.networkAnchor = anchor;
        executor.owner = owner;
        executor.setLevel(level);
        return executor;
    }

    void tickInventoryExecutor() {
        serverTick(level, worldPosition, getBlockState(), this);
    }

    long patternGameTime() {
        return level instanceof ServerLevel serverLevel ? serverLevel.getGameTime() : -1;
    }

    void closeInventoryExecutor() { unregisterGlobalProvider(); }

    @Override public void setChanged() {
        // This executor has no world block. Recovery is persisted in SavedData.
        if (inventoryGrid == null) super.setChanged();
    }

    public static void serverTick(
            net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
            VillagerTradeStationBlockEntity station) {
        if (station.inventoryGrid == null && !station.legacyPartsChecked
                && LargeMachineStructure.loaded(level, pos)) {
            // Remove only shells still pointing at this controller from older 3x3x3 saves.
            LargeMachineStructure.removeParts(level, pos);
            station.legacyPartsChecked = true;
        }
        if (!(level instanceof ServerLevel serverLevel)) return;
        if (serverLevel.getGameTime() >= station.nextWirelessPoll) {
            station.nextWirelessPoll = serverLevel.getGameTime() + 20;
            station.updateProviderRegistration(serverLevel);
        }
        station.flushRecovery();
        IGrid activeGrid = station.activeGrid(serverLevel);
        if (activeGrid == null || !station.integration.available()) return;
        station.claimProviderLeadership(activeGrid);
        // Grid-owned executors and wireless stations have no watcher on the target grid.
        // Compare villager keys at a bounded interval; only changed inventories rebuild offers.
        if (station.globalProviderGrid == activeGrid
                && serverLevel.getGameTime() >= station.nextInventoryPoll) {
            station.nextInventoryPoll = serverLevel.getGameTime() + WIRELESS_INVENTORY_POLL_TICKS;
            station.pollWirelessVillagers(activeGrid);
        }
        if (station.indexDirty && !station.indexing
                && serverLevel.getGameTime() >= station.rebuildAfter) {
            station.beginIndex();
        }
        if (station.indexing) station.continueIndex(serverLevel);
    }

    public void setOwner(Player player) {
        owner = player.getUUID();
        mainNode.setOwningPlayer(player);
        setChanged();
    }
    public boolean isNetworkOnline() { return activeGrid() != null; }
    public boolean dependencyAvailable() { return integration.available(); }
    public boolean indexing() { return indexing; }
    public int revision() { return revision; }
    public int indexedVillagers() { return indexedVillagers; }
    public boolean truncated() { return truncated; }
    public List<TradeEntry> tradeEntries() { return entries; }

    /** Reprices the indexed offers using the trade station owner's discounts. */
    public List<PricedTradeEntry> pricedTradeEntries(ServerPlayer player) {
        if (!(level instanceof ServerLevel serverLevel) || !integration.available()) return List.of();
        Map<String, VillagerProfile> profiles = new HashMap<>();
        List<PricedTradeEntry> priced = new ArrayList<>(entries.size());
        for (TradeEntry entry : entries) {
            try {
                VillagerProfile profile = profiles.computeIfAbsent(entry.villagerId(), ignored ->
                        integration.inspectForOwner(entry.villagerKey().toStack(), serverLevel, owner));
                if (entry.offerIndex() < 0 || entry.offerIndex() >= profile.offers().size()) continue;
                priced.add(new PricedTradeEntry(
                        entry, profile.offers().get(entry.offerIndex()).copy(),
                        profile.reputation(), profile.heroLevel()));
            } catch (RuntimeException ignored) {
                // A malformed asset is omitted from this viewer snapshot only.
            }
        }
        return List.copyOf(priced);
    }

    public Map<AEItemKey, Long> itemInventorySnapshot() {
        IGrid grid = activeGrid();
        return grid == null ? Map.of() : Map.copyOf(AeStorageAccess.snapshotItemKeys(grid));
    }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        owner = player.getUUID();
        networkAnchor = anchor;
        markIndexDirty();
        setChanged();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        unregisterGlobalProvider();
        networkAnchor = null;
        markIndexDirty();
        setChanged();
        return true;
    }

    /** Discards a partial snapshot and rebuilds both the visible offers and AE patterns. */
    public boolean forceRefresh(ServerPlayer player) {
        if (!canConfigure(player) || activeGrid() == null) return false;
        pending = List.of();
        building.clear();
        parseCursor = 0;
        indexing = false;
        indexDirty = true;
        rebuildAfter = level == null ? 0 : level.getGameTime();
        setChanged();
        return true;
    }

    private boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    private void markIndexDirty() {
        // Preserve the first deadline: continuously trading must not postpone refresh forever.
        if (!indexDirty && level != null) rebuildAfter = level.getGameTime() + 20;
        indexDirty = true;
    }

    private void pollWirelessVillagers(IGrid grid) {
        Map<AEItemKey, Long> villagers = new HashMap<>();
        for (var entry : AeInventorySnapshotCache.keys(grid).entrySet()) {
            if (entry.getKey() instanceof AEItemKey key && entry.getValue() > 0
                    && integration.isVillager(key.toStack())) {
                villagers.put(key, entry.getValue());
            }
        }
        if (!villagers.equals(observedWirelessVillagers)) {
            observedWirelessVillagers = Map.copyOf(villagers);
            markIndexDirty();
        }
    }

    private void beginIndex() {
        IGrid grid = activeGrid();
        if (grid == null) return;
        List<PendingVillager> next = new ArrayList<>();
        int remaining = MAX_INDEXED_VILLAGERS;
        int available = 0;
        List<Map.Entry<AEItemKey, Long>> keys = new ArrayList<>(
                AeStorageAccess.snapshotItemKeys(grid).entrySet());
        keys.sort(Comparator.comparing(entry -> entry.getKey().toString()));
        for (Map.Entry<AEItemKey, Long> entry : keys) {
            if (!integration.isVillager(entry.getKey().toStack())) continue;
            long count = Math.max(0L, entry.getValue());
            available = saturatedIntAdd(available, count);
            if (remaining <= 0) continue;
            int accepted = (int) Math.min(count, remaining);
            if (accepted > 0) {
                next.add(new PendingVillager(entry.getKey(), accepted));
                remaining -= accepted;
            }
        }
        pending = List.copyOf(next);
        indexedVillagers = Math.min(MAX_INDEXED_VILLAGERS, available);
        truncated = available > MAX_INDEXED_VILLAGERS;
        parseCursor = 0;
        building.clear();
        indexing = true;
        indexDirty = false;
        if (pending.isEmpty()) finishIndex();
    }

    private void continueIndex(ServerLevel serverLevel) {
        int limit = Math.min(pending.size(), parseCursor + PARSE_PER_TICK);
        for (; parseCursor < limit; parseCursor++) {
            PendingVillager value = pending.get(parseCursor);
            try {
                ItemStack stack = value.key().toStack();
                VillagerProfile profile = integration.inspectForOwner(stack, serverLevel, owner);
                String id = idFor(value.key(), serverLevel.registryAccess());
                for (int offerIndex = 0; offerIndex < profile.offers().size(); offerIndex++) {
                    MerchantOffer offer = profile.offers().get(offerIndex);
                    if (offer.getResult().isEmpty()) continue;
                    building.add(new TradeEntry(
                            id, value.key(), profile.name(), profile.profession(), profile.level(),
                            offerIndex, offer.copy(), value.suppliers()));
                }
            } catch (RuntimeException ignored) {
                // A malformed villager item is skipped without blocking the remaining index.
            }
        }
        if (parseCursor >= pending.size()) finishIndex();
    }

    private void finishIndex() {
        building.sort(Comparator
                .comparing((TradeEntry entry) -> entry.offer().getResult().getHoverName().getString())
                .thenComparing(TradeEntry::villagerName)
                .thenComparingInt(TradeEntry::offerIndex));
        entries = List.copyOf(building);
        for (TradeEntry entry : entries) {
            livePatternVillagers.put(entry.villagerId(), entry.villagerKey());
        }
        if (livePatternVillagers.size() > 2048) {
            // Old jobs normally finish within the next rebuild. Bound pathological churn.
            List<String> stale = livePatternVillagers.keySet().stream()
                    .filter(id -> entries.stream().noneMatch(entry -> entry.villagerId().equals(id)))
                    .limit(livePatternVillagers.size() - 2048L).toList();
            stale.forEach(livePatternVillagers::remove);
        }
        pending = List.of();
        indexing = false;
        revision++;
        craftingProvider.rebuild(entries, revision);
        if (globalProviderGrid != null) {
            globalProviderGrid.getCraftingService().refreshGlobalCraftingProvider(craftingProvider);
        } else {
            ICraftingProvider.requestUpdate(mainNode);
        }
        if (viewer != null) {
            VillagerTradePayloads.send(viewer, worldPosition.asLong());
        }
        // Trade offers and prices are live recipe data, not datapack recipes.
        // Any visible recursive tree must be rebuilt against this new revision.
        PlanningSessionService.invalidateAll();
    }

    /** Live trade offers exposed to RecursiveCraft's planner graph. */
    public static List<ExternalRecipeSnapshot> planningRecipes(
            ServerPlayer player, GlobalPos anchor) {
        return planningRecipes(player, anchor, new TradePlanningIndex());
    }

    public static List<ExternalRecipeSnapshot> planningRecipes(
            ServerPlayer player, GlobalPos anchor, TradePlanningIndex index) {
        VillagerTradeStationBlockEntity station = planningLeader(player, anchor);
        if (station == null) return List.of();
        IGrid grid = station.activeGrid();
        if (grid == null) return List.of();
        Map<ResourceLocation, ExternalRecipeSnapshot> result = new java.util.LinkedHashMap<>();
        long start = System.nanoTime();
        var offers = station.pricedTradeEntries(player); // always sample live owner discounts
        if (offers.isEmpty()) return List.of();
        long pricedAt = System.nanoTime();
        var requested = new java.util.HashSet<net.minecraft.world.item.Item>();
        for (var priced : offers) {
            requested.add(priced.offer().getItemCostA().item().value());
            priced.offer().getItemCostB().ifPresent(cost -> requested.add(cost.item().value()));
        }
        var stock = AeStorageAccess.snapshotItemKeys(grid);
        index.refresh(stock.keySet(), requested);
        long indexedAt = System.nanoTime();
        for (PricedTradeEntry priced : offers) {
            ExternalRecipeSnapshot snapshot = station.planningSnapshot(index, priced.offer());
            if (snapshot != null) result.putIfAbsent(snapshot.id(), snapshot);
        }
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug(
                "Trade catalog offers={} keys={} priceMs={} indexMs={} matchMs={} reusedCosts={}",
                offers.size(), stock.size(), (pricedAt-start)/1e6, (indexedAt-pricedAt)/1e6,
                (System.nanoTime()-indexedAt)/1e6, index.hits());
        return List.copyOf(result.values());
    }

    public static ExternalRecipeSnapshot planningRecipe(
            ServerPlayer player, GlobalPos anchor, ResourceLocation id) {
        return planningRecipe(player.server, anchor, id);
    }

    /** Resolve one live quote for reservation/claims without repricing the entire catalog. */
    public static ExternalRecipeSnapshot planningRecipe(
            net.minecraft.server.MinecraftServer server, GlobalPos anchor, ResourceLocation id) {
        VillagerTradeStationBlockEntity station = planningLeader(server, anchor);
        if (station == null || !(station.level instanceof ServerLevel serverLevel)) return null;
        IGrid grid = station.activeGrid();
        if (grid == null) return null;
        TradeEntry entry = station.entries.stream()
                .filter(value -> planningId(value.offer()).equals(id)).findFirst().orElse(null);
        if (entry == null) return null;
        AEItemKey key = station.livePatternVillagers.getOrDefault(entry.villagerId(), entry.villagerKey());
        VillagerProfile profile = station.integration.inspectForOwner(key.toStack(), serverLevel, station.owner);
        if (entry.offerIndex() < 0 || entry.offerIndex() >= profile.offers().size()) return null;
        MerchantOffer offer = profile.offers().get(entry.offerIndex());
        if (!planningId(offer).equals(id)) return null;
        var index = new TradePlanningIndex();
        var requested = new java.util.HashSet<net.minecraft.world.item.Item>();
        requested.add(offer.getItemCostA().item().value());
        offer.getItemCostB().ifPresent(cost -> requested.add(cost.item().value()));
        index.refresh(AeStorageAccess.snapshotItemKeys(grid).keySet(), requested);
        return station.planningSnapshot(index, offer);
    }

    private ExternalRecipeSnapshot planningSnapshot(TradePlanningIndex index, MerchantOffer offer) {
        CraftResource output = CraftResource.item(offer.getResult());
        if (output == null || offer.getResult().isEmpty()) return null;
        List<ExternalRecipeSnapshot.Ingredient> ingredients = new ArrayList<>(2);
        ExternalRecipeSnapshot.Ingredient first = index.ingredient(offer.getItemCostA(), offer.getCostA().getCount());
        if (first == null) return null;
        ingredients.add(first);
        if (offer.getItemCostB().isPresent()) {
            ExternalRecipeSnapshot.Ingredient second = index.ingredient(offer.getItemCostB().get(), offer.getCostB().getCount());
            if (second == null) return null;
            ingredients.add(second);
        }
        return index.quote(VillagerTradePattern.signatureFor(offer), output,
                offer.getResult().getCount(), ingredients);
    }

    public static PlanningTradeOutcome executePlanningRecipe(
            ServerPlayer player, GlobalPos anchor, ResourceLocation id, int requested) {
        VillagerTradeStationBlockEntity station = planningLeader(player, anchor);
        if (station == null) return PlanningTradeOutcome.failed("network_offline");
        // The planning id uses the base offer, independent of mutable villager XP.
        // Do not deserialize and reprice every villager before a single trade.
        TradeEntry selected = station.entries.stream()
                .filter(value -> planningId(value.offer()).equals(id))
                .findFirst().orElse(null);
        if (selected == null) return PlanningTradeOutcome.failed("offer_changed");
        TradeOutcome outcome = station.trade(
                player, station.revision(), selected.villagerId(),
                selected.offerIndex(), Math.max(1, Math.min(256, requested)));
        return new PlanningTradeOutcome(outcome.completed(), outcome.error());
    }

    private static ResourceLocation planningId(MerchantOffer offer) {
        return idForSignature(VillagerTradePattern.signatureFor(offer));
    }

    static ResourceLocation idForSignature(String signature) {
        String hash;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(signature.getBytes(StandardCharsets.UTF_8));
            hash = java.util.HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException impossible) {
            hash = Integer.toHexString(signature.hashCode());
        }
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", "trade/" + hash);
    }

    /** Virtual binding for the executor that already belongs to this AE network. */
    public static dev.recursivecraft.data.MachineBinding planningBinding(ServerPlayer player, GlobalPos anchor) {
        VillagerTradeStationBlockEntity station = planningLeader(player, anchor);
        if (station == null || station.level == null || station.inventoryGrid != null) return null;
        return new dev.recursivecraft.data.MachineBinding(
                java.util.UUID.nameUUIDFromBytes((station.level.dimension().location() + ":" + station.worldPosition)
                        .getBytes(StandardCharsets.UTF_8)), player.getUUID(), anchor,
                station.level.dimension(), station.worldPosition,
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(station.getBlockState().getBlock()),
                java.util.Set.of(), java.util.Set.of("recursivecraft:trade"), List.of(), 0);
    }

    private static VillagerTradeStationBlockEntity planningLeader(
            ServerPlayer player, GlobalPos anchor) {
        return planningLeader(player.server, anchor);
    }

    private static VillagerTradeStationBlockEntity planningLeader(
            net.minecraft.server.MinecraftServer server, GlobalPos anchor) {
        IGrid grid = AeNetworkLink.resolve(server, anchor)
                .map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
        if (grid == null) return null;
        synchronized (PROVIDER_LEADERS) {
            VillagerTradeStationBlockEntity station = PROVIDER_LEADERS.get(grid);
            return station == null || station.isRemoved() || station.activeGrid() != grid
                    ? null : station;
        }
    }

    private void claimProviderLeadership(IGrid grid) {
        synchronized (PROVIDER_LEADERS) {
            VillagerTradeStationBlockEntity leader = PROVIDER_LEADERS.get(grid);
            if (leader == null || leader.isRemoved() || leader.activeGrid() != grid) {
                PROVIDER_LEADERS.put(grid, this);
            }
        }
    }

    public TradeOutcome trade(
            ServerPlayer player, int expectedRevision, String villagerId,
            int offerIndex, int requested) {
        if (!integration.available()) return TradeOutcome.failure("missing_dependency");
        IGrid grid = activeGrid();
        if (grid == null) return TradeOutcome.failure("network_offline");
        if (expectedRevision != revision) return TradeOutcome.failure("index_changed");
        TradeEntry entry = entries.stream().filter(value ->
                value.villagerId().equals(villagerId) && value.offerIndex() == offerIndex)
                .findFirst().orElse(null);
        if (entry == null) return TradeOutcome.failure("offer_changed");

        int target = Math.max(1, Math.min(256, requested));
        IActionSource source = IActionSource.ofPlayer(player);
        AEItemKey currentKey = livePatternVillagers.getOrDefault(entry.villagerId(), entry.villagerKey());
        boolean locked = OrderSandbox.withNetworkAsset(grid, currentKey, () ->
                AeStorageAccess.extract(grid, currentKey, 1, true, source) == 1
                && AeStorageAccess.extract(grid, currentKey, 1, false, source) == 1);
        if (!locked) {
            markIndexDirty();
            return TradeOutcome.failure("villager_locked");
        }
        ItemStack lockedVillager = currentKey.toStack();
        int completed = 0;
        String error = "";
        ItemStack tradedOutput = ItemStack.EMPTY;
        long tradedOutputCount = 0;
        try {
            for (; completed < target; completed++) {
                VillagerProfile profile = integration.inspectForOwner(
                        lockedVillager, (ServerLevel) level, owner);
                if (offerIndex < 0 || offerIndex >= profile.offers().size()) {
                    error = "offer_changed";
                    break;
                }
                MerchantOffer offer = profile.offers().get(offerIndex);
                List<Withdrawal> withdrawals = planWithdrawals(grid, offer);
                if (withdrawals == null) { error = "missing_payment"; break; }
                ItemStack result = offer.assemble();
                AEItemKey outputKey = AEItemKey.of(result);
                if (outputKey == null || AeStorageAccess.insert(
                        grid, outputKey, result.getCount(), true, player) != result.getCount()) {
                    error = "network_full";
                    break;
                }
                if (!withdraw(grid, withdrawals, player)) { error = "inventory_changed"; break; }
                var execution = integration.executeForOwner(
                        lockedVillager, (ServerLevel) level, offerIndex, owner);
                if (!execution.success()) {
                    restore(grid, withdrawals, player);
                    error = execution.error();
                    break;
                }
                AEItemKey actualOutput = AEItemKey.of(execution.output());
                long inserted = actualOutput == null ? 0 : AeStorageAccess.insert(
                        grid, actualOutput, execution.output().getCount(), false, player);
                if (inserted != execution.output().getCount()) {
                    ItemStack remainder = execution.output().copyWithCount(
                            (int) (execution.output().getCount() - inserted));
                    storeRecovery(remainder);
                }
                if (tradedOutput.isEmpty()) tradedOutput = execution.output().copyWithCount(1);
                tradedOutputCount += execution.output().getCount();
            }
        } finally {
            AEItemKey updated = storeOrInsertVillager(grid, lockedVillager, IActionSource.ofPlayer(player));
            if (updated != null) livePatternVillagers.put(entry.villagerId(), updated);
            markIndexDirty();
        }
        return completed > 0 ? new TradeOutcome(
                true, completed, error, tradedOutput, tradedOutputCount)
                : TradeOutcome.failure(error.isBlank() ? "trade_failed" : error);
    }

    /** Called by AE's crafting provider after its CPU has already supplied the payment inputs. */
    boolean executePattern(VillagerTradePattern pattern) {
        IGrid grid = activeGrid();
        if (grid == null || !isProviderLeader()) return false;
        // Prefer the originally indexed asset, but allow an equivalent live quote
        // to take over after villager XP/NBT changed or another supplier is locked.
        TradeEntry entry = entries.stream().filter(value ->
                value.villagerId().equals(pattern.villagerId())
                        && value.offerIndex() == pattern.offerIndex()
                        && pattern.matches(value.offer()))
                .findFirst().orElseGet(() -> entries.stream()
                        .filter(value -> pattern.matches(value.offer()))
                        .findFirst().orElse(null));
        if (entry == null) return false;
        IActionSource source = IActionSource.empty();
        AEItemKey liveVillagerKey = livePatternVillagers.getOrDefault(
                entry.villagerId(), entry.villagerKey());
        if (AeStorageAccess.extract(grid, liveVillagerKey, 1, true, source) != 1) return false;
        VillagerProfile profile = integration.inspectForOwner(
                liveVillagerKey.toStack(), (ServerLevel) level, owner);
        if (entry.offerIndex() < 0 || entry.offerIndex() >= profile.offers().size()) return false;
        ItemStack expected = profile.offers().get(entry.offerIndex()).assemble();
        AEItemKey outputKey = AEItemKey.of(expected);
        if (outputKey == null || !canStoreRecovery(expected)
                || AeStorageAccess.insertUnpowered(
                        grid, outputKey, expected.getCount(), true, source) != expected.getCount()) return false;
        if (AeStorageAccess.extract(grid, liveVillagerKey, 1, false, source) != 1) return false;
        ItemStack locked = liveVillagerKey.toStack();
        var execution = integration.executeForOwner(
                locked, (ServerLevel) level, entry.offerIndex(), owner);
        if (!execution.success()) {
            AEItemKey restored = storeOrInsertVillager(grid, locked, source);
            if (restored != null) livePatternVillagers.put(entry.villagerId(), restored);
            return false;
        }
        // Stage the result until after pushPattern returns. AE records the expected
        // output only after a provider accepts the push; inserting synchronously here
        // races that registration and leaves the crafting CPU waiting forever.
        storeRecovery(execution.output());
        AEItemKey updated = storeOrInsertVillager(grid, locked, source);
        if (updated != null) livePatternVillagers.put(entry.villagerId(), updated);
        markIndexDirty();
        return true;
    }

    private List<Withdrawal> planWithdrawals(IGrid grid, MerchantOffer offer) {
        List<Withdrawal> result = new ArrayList<>();
        if (!appendWithdrawals(grid, offer.getItemCostA(), offer.getCostA().getCount(), result)) return null;
        if (offer.getItemCostB().isPresent()
                && !appendWithdrawals(grid, offer.getItemCostB().get(), offer.getCostB().getCount(), result)) {
            return null;
        }
        return result;
    }

    private boolean appendWithdrawals(
            IGrid grid, ItemCost cost, int required, List<Withdrawal> target) {
        int remaining = required;
        for (Map.Entry<AEItemKey, Long> available : AeStorageAccess.snapshotItemKeys(grid).entrySet()) {
            ItemStack stack = available.getKey().toStack();
            if (!cost.test(stack)) continue;
            long reserved = target.stream()
                    .filter(value -> value.key().equals(available.getKey()))
                    .mapToLong(Withdrawal::amount).sum();
            int take = (int) Math.min(remaining, Math.max(0L, available.getValue() - reserved));
            if (take > 0) target.add(new Withdrawal(available.getKey(), take));
            remaining -= take;
            if (remaining <= 0) return true;
        }
        return false;
    }

    private boolean withdraw(IGrid grid, List<Withdrawal> values, ServerPlayer player) {
        List<Withdrawal> done = new ArrayList<>();
        for (Withdrawal value : values) {
            long extracted = AeStorageAccess.extract(grid, value.key(), value.amount(), false, player);
            if (extracted != value.amount()) {
                if (extracted > 0) done.add(new Withdrawal(value.key(), (int) extracted));
                restore(grid, done, player);
                return false;
            }
            done.add(value);
        }
        return true;
    }

    private void restore(IGrid grid, List<Withdrawal> values, ServerPlayer player) {
        for (Withdrawal value : values) {
            long inserted = AeStorageAccess.insert(grid, value.key(), value.amount(), false, player);
            if (inserted < value.amount()) {
                storeRecovery(value.key().toStack(value.amount() - (int) inserted));
            }
        }
    }

    private void storeOrInsertVillager(IGrid grid, ItemStack stack, ServerPlayer player) {
        AEItemKey key = AEItemKey.of(stack);
        long inserted = key == null ? 0 : OrderSandbox.withNetworkAsset(grid, key,
                () -> AeStorageAccess.insert(grid, key, 1, false, player));
        if (inserted != 1) storeRecovery(stack);
    }

    private AEItemKey storeOrInsertVillager(IGrid grid, ItemStack stack, IActionSource source) {
        AEItemKey key = AEItemKey.of(stack);
        long inserted = key == null ? 0 : OrderSandbox.withNetworkAsset(grid, key,
                () -> AeStorageAccess.insertUnpowered(grid, key, 1, false, source));
        if (inserted != 1) storeRecovery(stack);
        return inserted == 1 ? key : null;
    }

    private void storeRecovery(ItemStack stack) {
        if (stack.isEmpty()) return;
        if (inventoryGrid != null && level instanceof ServerLevel serverLevel) {
            dev.recursivecraft.data.InventoryTradeRecoveryData.get(serverLevel.getServer()).add(networkAnchor, stack);
            return;
        }
        for (int slot = 0; slot < recovery.size(); slot++) {
            ItemStack present = recovery.get(slot);
            if (present.isEmpty()) {
                recovery.set(slot, stack.copy());
                setChanged();
                return;
            }
            if (ItemStack.isSameItemSameComponents(present, stack)
                    && present.getCount() + stack.getCount() <= present.getMaxStackSize()) {
                present.grow(stack.getCount());
                setChanged();
                return;
            }
        }
        if (level instanceof ServerLevel serverLevel) {
            Containers.dropItemStack(serverLevel, worldPosition.getX() + .5,
                    worldPosition.getY() + 1, worldPosition.getZ() + .5, stack);
        }
    }

    private boolean canStoreRecovery(ItemStack stack) {
        if (inventoryGrid != null || stack.isEmpty()) return true;
        for (ItemStack present : recovery) {
            if (present.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(present, stack)
                    && present.getCount() + stack.getCount() <= present.getMaxStackSize()) return true;
        }
        return false;
    }

    private void flushRecovery() {
        if (recovery.stream().allMatch(ItemStack::isEmpty)) return;
        IGrid grid = activeGrid();
        if (grid == null) return;
        IActionSource source = IActionSource.empty();
        for (int slot = 0; slot < recovery.size(); slot++) {
            ItemStack stack = recovery.get(slot);
            if (stack.isEmpty()) continue;
            AEItemKey key = AEItemKey.of(stack);
            long inserted = key == null ? 0 : AeStorageAccess.insertUnpowered(
                    grid, key, stack.getCount(), false, source);
            if (inserted > 0) {
                stack.shrink((int) inserted);
                if (stack.isEmpty()) recovery.set(slot, ItemStack.EMPTY);
                setChanged();
            }
        }
    }

    void dropRecovery(ServerLevel serverLevel) {
        for (ItemStack stack : recovery) {
            if (!stack.isEmpty()) Containers.dropItemStack(serverLevel,
                    worldPosition.getX() + .5, worldPosition.getY() + .5,
                    worldPosition.getZ() + .5, stack);
        }
        recovery.clear();
    }

    boolean isProviderLeader() {
        IGrid grid = activeGrid();
        if (grid == null) return false;
        synchronized (PROVIDER_LEADERS) {
            VillagerTradeStationBlockEntity leader = PROVIDER_LEADERS.get(grid);
            if (leader == null || leader.isRemoved() || leader.activeGrid() != grid) {
                PROVIDER_LEADERS.put(grid, this);
                return true;
            }
            return leader == this;
        }
    }

    @Override public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.villager_trade_station");
    }

    @Nullable
    @Override public AbstractContainerMenu createMenu(
            int containerId, Inventory inventory, Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            viewer = serverPlayer;
            // Always take one fresh snapshot on open, including wireless villagers whose
            // storage changes are not reported through this block's AE watcher.
            indexDirty = true;
            rebuildAfter = level == null ? 0 : level.getGameTime();
        }
        return new VillagerTradeStationMenu(containerId, inventory, this);
    }

    void clearViewer(ServerPlayer player) {
        if (viewer == player) viewer = null;
    }

    @Override public void clearRemoved() {
        super.clearRemoved();
        GridHelper.onFirstTick(this, blockEntity ->
                blockEntity.mainNode.create(blockEntity.getLevel(), blockEntity.getBlockPos()));
    }

    @Override public void setRemoved() {
        synchronized (PROVIDER_LEADERS) {
            PROVIDER_LEADERS.values().removeIf(value -> value == this);
        }
        unregisterGlobalProvider();
        mainNode.destroy();
        super.setRemoved();
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(GRID_NODE_TAG)) mainNode.loadFromNBT(tag.getCompound(GRID_NODE_TAG));
        ContainerHelper.loadAllItems(tag.getCompound(RECOVERY_TAG), recovery, registries);
        owner = tag.hasUUID(OWNER_TAG) ? tag.getUUID(OWNER_TAG) : null;
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString(NETWORK_DIMENSION_TAG));
        networkAnchor = dimension != null && tag.contains(NETWORK_POSITION_TAG)
                ? GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
                        BlockPos.of(tag.getLong(NETWORK_POSITION_TAG)))
                : null;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        CompoundTag node = new CompoundTag();
        mainNode.saveToNBT(node);
        tag.put(GRID_NODE_TAG, node);
        CompoundTag savedRecovery = new CompoundTag();
        ContainerHelper.saveAllItems(savedRecovery, recovery, registries);
        tag.put(RECOVERY_TAG, savedRecovery);
        if (owner != null) tag.putUUID(OWNER_TAG, owner);
        if (networkAnchor != null) {
            tag.putString(NETWORK_DIMENSION_TAG, networkAnchor.dimension().location().toString());
            tag.putLong(NETWORK_POSITION_TAG, networkAnchor.pos().asLong());
        }
    }

    @Nullable @Override public IGridNode getGridNode(Direction direction) { return mainNode.getNode(); }
    @Override public AECableType getCableConnectionType(Direction direction) { return AECableType.SMART; }

    private static String idFor(AEItemKey key, HolderLookup.Provider registries) {
        String serialized = key.toTag(registries).toString();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(serialized.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest, 0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            return Integer.toHexString(serialized.hashCode());
        }
    }

    private IGrid activeGrid() {
        return level instanceof ServerLevel serverLevel ? activeGrid(serverLevel) : null;
    }

    private IGrid activeGrid(ServerLevel serverLevel) {
        if (inventoryGrid != null) return inventoryGrid.isEmpty() || !inventoryGrid.getPivot().isActive()
                ? null : inventoryGrid;
        IGrid physical = mainNode.isOnline() ? mainNode.getGrid() : null;
        if (physical != null) return physical;
        if (networkAnchor == null) return null;
        return AeNetworkLink.resolve(serverLevel.getServer(), networkAnchor)
                .map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
    }

    private void updateProviderRegistration(ServerLevel serverLevel) {
        IGrid physical = mainNode.isOnline() ? mainNode.getGrid() : null;
        IGrid desiredGlobal = physical == null ? activeGrid(serverLevel) : null;
        if (globalProviderGrid == desiredGlobal) return;
        unregisterGlobalProvider();
        globalProviderGrid = desiredGlobal;
        if (globalProviderGrid != null) {
            globalProviderGrid.getCraftingService().addGlobalCraftingProvider(craftingProvider);
            observedWirelessVillagers = Map.of();
            nextInventoryPoll = serverLevel.getGameTime();
            markIndexDirty();
        }
    }

    private void unregisterGlobalProvider() {
        if (globalProviderGrid == null) return;
        globalProviderGrid.getCraftingService().removeGlobalCraftingProvider(craftingProvider);
        synchronized (PROVIDER_LEADERS) {
            PROVIDER_LEADERS.values().removeIf(value -> value == this);
        }
        globalProviderGrid = null;
        observedWirelessVillagers = Map.of();
    }

    private static int saturatedIntAdd(int left, long right) {
        return right >= Integer.MAX_VALUE - left ? Integer.MAX_VALUE : left + (int) right;
    }

    private record PendingVillager(AEItemKey key, int suppliers) { }
    private record Withdrawal(AEItemKey key, int amount) { }

    public record TradeEntry(
            String villagerId, AEItemKey villagerKey, String villagerName,
            String profession, int level, int offerIndex,
            MerchantOffer offer, int suppliers) { }

    public record PricedTradeEntry(
            TradeEntry entry, MerchantOffer offer, int reputation, int heroLevel) { }

    public record TradeOutcome(
            boolean success, int completed, String error,
            ItemStack output, long outputCount) {
        public TradeOutcome {
            error = error == null ? "" : error;
            output = output.copy();
        }
        public static TradeOutcome failure(String error) {
            return new TradeOutcome(false, 0, error, ItemStack.EMPTY, 0L);
        }
    }

    public record PlanningTradeOutcome(int completed, String error) {
        public PlanningTradeOutcome {
            completed = Math.max(0, completed);
            error = error == null ? "" : error;
        }
        static PlanningTradeOutcome failed(String error) {
            return new PlanningTradeOutcome(0, error);
        }
    }
}
