package dev.recursivecraft.data;

import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.runtime.CraftOrder;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.ExternalRecipeSnapshot;
import dev.recursivecraft.runtime.OrderStep;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

public final class CraftlineSavedData extends SavedData {
    private static final String NAME = "recursivecraft_craftlines";
    private final Map<BindingKey, MachineBinding> bindings = new LinkedHashMap<>();
    private final Map<UUID, BindingKey> bindingIds = new LinkedHashMap<>();
    private final Map<GlobalPos, Set<UUID>> networkMembers = new LinkedHashMap<>();
    /** 「自动补充凝胶」是全局开关：一份设置管所有已绑凝胶，且随存档持久化。 */
    private boolean gooAutoRefillGlobal;
    private final Map<UUID, CraftOrder> orders = new LinkedHashMap<>();
    /** Failed records are never regenerated from a partially decoded order. */
    private final List<CompoundTag> frozenOrders = new ArrayList<>();
    private final Set<UUID> frozenPlaceholderIds = new LinkedHashSet<>();
    private Tag unreadableOrderList;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private final Map<UUID, Map<CraftResource, ResourceLocation>> recipeDefaults = new LinkedHashMap<>();
    private final Map<UUID, Map<String, CraftResource>> ingredientDefaults = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Long>> recipeAmountOverrides = new LinkedHashMap<>();
    private final Map<UUID, Set<CraftResource>> prunedResources = new LinkedHashMap<>();
    private final Map<UUID, Map<CraftResource, Set<CraftResource>>> expandedResources = new LinkedHashMap<>();
    /**
     * 玩家级加速倍率：{@code 0} = 不加速。
     *
     * <p>加速是**玩家级**的——一条倍率同时套到该玩家**所有在跑订单的全部工作机器**上
     * （见 {@code OrderAccelerationService}），不再是「一个订单只加速一台」。
     * 旧存档里倍率记在 {@link CraftOrder#acceleration()} 上，读取时统一迁移到这里。
     */
    private final Map<UUID, Integer> playerAcceleration = new LinkedHashMap<>();
    private final Set<UUID> manualPlanningPlayers = new LinkedHashSet<>();
    private final Set<UUID> ignoreItemComponentsPlayers = new LinkedHashSet<>();
    private final Map<UUID, LastPlan> lastPlans = new LinkedHashMap<>();
    private final Map<UUID, SavedPlan> savedPlans = new LinkedHashMap<>();

    public static CraftlineSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(CraftlineSavedData::new, CraftlineSavedData::load), NAME);
    }

    public static CraftlineSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        CraftlineSavedData data = new CraftlineSavedData();
        ListTag bindings = tag.getList("bindings", Tag.TAG_COMPOUND);
        for (int index = 0; index < bindings.size(); index++) {
            try {
                MachineBinding binding = readBinding(bindings.getCompound(index));
                data.putBinding(binding);
            } catch (RuntimeException ignored) {
            }
        }
        for (Tag value : tag.getList("network_members", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) value;
            try {
                if (row.hasUUID("player")) data.addNetworkMember(readGlobalPos(row, "network"), row.getUUID("player"));
            } catch (RuntimeException invalid) {
                LOGGER.warn("Ignoring invalid shared network permission entry; no access granted", invalid);
            }
        }
        data.gooAutoRefillGlobal = tag.getBoolean("goo_auto_refill_global")
                // 兼容旧存档：以前是「每个凝胶各记一条」，只要有一条就等于开。
                || !tag.getList("goo_auto_refill", Tag.TAG_COMPOUND).isEmpty();
        Tag rawOrders = tag.get("orders");
        if (rawOrders != null && (!(rawOrders instanceof ListTag list)
                || !list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)) {
            data.unreadableOrderList = rawOrders.copy();
            LOGGER.error("Recursive Craft: unreadable orders field preserved verbatim; order submission frozen");
        }
        ListTag orders = tag.getList("orders", Tag.TAG_COMPOUND);
        Set<UUID> seen = new LinkedHashSet<>(), duplicates = new LinkedHashSet<>();
        for (Tag value : orders) {
            CompoundTag encoded = (CompoundTag) value;
            if (encoded.hasUUID("id") && !seen.add(encoded.getUUID("id"))) duplicates.add(encoded.getUUID("id"));
        }
        for (int index = 0; index < orders.size(); index++) {
            CompoundTag encoded = orders.getCompound(index);
            try {
                if (encoded.hasUUID("id") && duplicates.contains(encoded.getUUID("id")))
                    throw new IllegalArgumentException("Duplicate order ID");
                CraftOrder order = readOrder(encoded, registries);
                data.orders.put(order.id(), order);
            } catch (RuntimeException failure) {
                data.frozenOrders.add(encoded.copy());
                LOGGER.error("Recursive Craft: order record {} frozen; original NBT preserved (id={}, owner={})",
                        index, encoded.get("id"), encoded.get("owner"), failure);
                // Display a locked record if its routing envelope is readable. Never invent routing.
                try {
                    CraftResource target = CraftResource.parse(encoded.getString("target"));
                    if (target == null) target = new CraftResource(CraftResource.Kind.ITEM,
                            ResourceLocation.parse("minecraft:barrier"));
                    CraftOrder frozen = new CraftOrder(encoded.getUUID("id"), encoded.getUUID("owner"),
                            readGlobalPos(encoded, "network"), target, Math.max(1, encoded.getLong("requested")),
                            List.of(), encoded.getLong("created"));
                    if (encoded.hasUUID("replenishment_rule")) frozen.replenishmentRule(encoded.getUUID("replenishment_rule"));
                    frozen.freezeRecovery();
                    data.orders.putIfAbsent(frozen.id(), frozen);
                    data.frozenPlaceholderIds.add(frozen.id());
                } catch (RuntimeException invalidEnvelope) {
                    LOGGER.error("Recursive Craft: frozen order {} has an unreadable routing envelope; see saved NBT", index);
                }
            }
        }
        ListTag accelerationList = tag.getList("player_acceleration", Tag.TAG_COMPOUND);
        for (int index = 0; index < accelerationList.size(); index++) {
            try {
                CompoundTag encoded = accelerationList.getCompound(index);
                int factor = encoded.getInt("factor");
                if (factor >= 2) data.playerAcceleration.put(encoded.getUUID("owner"), factor);
            } catch (RuntimeException ignored) {
            }
        }
        // Migrate the former player-wide speed to orders that have no own setting.
        // Persisted per-order values take precedence, so changing one order never changes another.
        for (CraftOrder order : data.orders.values()) {
            if (!order.terminal() && order.acceleration() < 2)
                order.setAcceleration(data.playerAcceleration.getOrDefault(order.owner(), 0));
        }
        // Consume the old global field once. Keeping it would turn an explicitly disabled
        // order back on after the next save/load cycle.
        data.playerAcceleration.clear();
        ListTag defaults = tag.getList("recipe_defaults", Tag.TAG_COMPOUND);
        for (int index = 0; index < defaults.size(); index++) {
            try {
                CompoundTag encoded = defaults.getCompound(index);
                UUID owner = encoded.getUUID("owner");
                CraftResource resource = CraftResource.parse(encoded.getString("resource"));
                ResourceLocation recipe = ResourceLocation.tryParse(encoded.getString("recipe"));
                if (resource != null && recipe != null) {
                    data.recipeDefaults.computeIfAbsent(owner, ignored -> new LinkedHashMap<>())
                            .put(resource, recipe);
                }
            } catch (RuntimeException ignored) {
            }
        }
        ListTag pruned = tag.getList("pruned_resources", Tag.TAG_COMPOUND);
        for (int index = 0; index < pruned.size(); index++) {
            try {
                CompoundTag encoded = pruned.getCompound(index);
                CraftResource resource = CraftResource.parse(encoded.getString("resource"));
                if (resource != null) {
                    data.prunedResources.computeIfAbsent(encoded.getUUID("owner"), ignored -> new LinkedHashSet<>())
                            .add(resource);
                }
            } catch (RuntimeException ignored) {
            }
        }
        ListTag ingredientDefaults = tag.getList("ingredient_defaults", Tag.TAG_COMPOUND);
        for (int index = 0; index < ingredientDefaults.size(); index++) {
            try {
                CompoundTag encoded = ingredientDefaults.getCompound(index);
                String key = encoded.getString("key");
                CraftResource resource = CraftResource.parse(encoded.getString("resource"));
                if (!key.isBlank() && resource != null) {
                    data.ingredientDefaults
                            .computeIfAbsent(encoded.getUUID("owner"), ignored -> new LinkedHashMap<>())
                            .put(key, resource);
                }
            } catch (RuntimeException ignored) {
            }
        }
        ListTag amountOverrides = tag.getList("recipe_amount_overrides", Tag.TAG_COMPOUND);
        for (int index = 0; index < amountOverrides.size(); index++) {
            try {
                CompoundTag encoded = amountOverrides.getCompound(index);
                String key = encoded.getString("key");
                long amount = encoded.getLong("amount");
                if (!key.isBlank() && amount > 0) {
                    data.recipeAmountOverrides
                            .computeIfAbsent(encoded.getUUID("owner"), ignored -> new LinkedHashMap<>())
                            .put(key, amount);
                }
            } catch (RuntimeException ignored) {
            }
        }
        ListTag expanded = tag.getList("expanded_resources", Tag.TAG_COMPOUND);
        for (int index = 0; index < expanded.size(); index++) {
            try {
                CompoundTag encoded = expanded.getCompound(index);
                CraftResource target = CraftResource.parse(encoded.getString("target"));
                CraftResource resource = CraftResource.parse(encoded.getString("resource"));
                if (target != null && resource != null) {
                    data.expandedResources
                            .computeIfAbsent(encoded.getUUID("owner"), ignored -> new LinkedHashMap<>())
                            .computeIfAbsent(target, ignored -> new LinkedHashSet<>())
                            .add(resource);
                }
            } catch (RuntimeException ignored) {
            }
        }
        ListTag modes = tag.getList("manual_planning_players", Tag.TAG_COMPOUND);
        for (int i=0;i<modes.size();i++) {
            if (modes.getCompound(i).hasUUID("owner")) data.manualPlanningPlayers.add(modes.getCompound(i).getUUID("owner"));
        }
        ListTag componentModes = tag.getList("ignore_item_components_players", Tag.TAG_COMPOUND);
        for (int i=0;i<componentModes.size();i++) {
            if (componentModes.getCompound(i).hasUUID("owner"))
                data.ignoreItemComponentsPlayers.add(componentModes.getCompound(i).getUUID("owner"));
        }
        ListTag plans = tag.getList("last_plans", Tag.TAG_COMPOUND);
        for (int index = 0; index < plans.size(); index++) {
            try {
                CompoundTag encoded = plans.getCompound(index);
                CraftResource target = CraftResource.parse(encoded.getString("target"));
                long count = encoded.getLong("count");
                if (target != null && count > 0) {
                    data.lastPlans.put(encoded.getUUID("owner"), new LastPlan(target, count));
                }
            } catch (RuntimeException ignored) {
            }
        }
        ListTag savedPlans = tag.getList("saved_plans", Tag.TAG_COMPOUND);
        for (int index = 0; index < savedPlans.size(); index++) {
            try {
                CompoundTag encoded = savedPlans.getCompound(index);
                CraftResource target = CraftResource.parse(encoded.getString("target"));
                if (target != null && encoded.getLong("count") > 0) {
                    SavedPlan plan = new SavedPlan(
                            encoded.getUUID("id"), encoded.getUUID("owner"),
                            readGlobalPos(encoded, "network"), target, encoded.getLong("count"),
                            encoded.getBoolean("notified"));
                    data.savedPlans.put(plan.id(), plan);
                }
            } catch (RuntimeException ignored) {
            }
        }
        return data;
    }

    public void putBinding(MachineBinding binding) {
        BindingKey key = new BindingKey(binding.networkAnchor(), binding.dimension(), binding.position());
        BindingKey previousKey = bindingIds.put(binding.id(), key);
        if (previousKey != null && !previousKey.equals(key)) bindings.remove(previousKey);
        MachineBinding previous = bindings.put(key, binding);
        if (previous != null && !previous.id().equals(binding.id())) bindingIds.remove(previous.id());
        setDirty();
    }

    /** Only for callers without a network context: ambiguity must never pick another system. */
    public MachineBinding bindingAt(ResourceKey<Level> dimension, BlockPos position) {
        var matches = bindingsAt(dimension, position);
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    public List<MachineBinding> bindingsAt(ResourceKey<Level> dimension, BlockPos position) {
        return bindings.values().stream().filter(b -> b.dimension().equals(dimension) && b.position().equals(position)).toList();
    }

    public MachineBinding bindingAt(GlobalPos anchor, ResourceKey<Level> dimension, BlockPos position) {
        return bindings.get(new BindingKey(anchor, dimension, position));
    }

    public MachineBinding binding(UUID id) {
        return bindings.get(bindingIds.get(id));
    }

    public boolean removeBinding(UUID id) {
        BindingKey key = bindingIds.remove(id);
        if (key == null) return false;
        bindings.remove(key); setDirty(); return true;
    }

    /** Physical destruction removes every system's registration. User unlinking uses the binding ID. */
    public boolean removeBinding(ResourceKey<Level> dimension, BlockPos position) {
        var removed = bindingsAt(dimension, position);
        removed.forEach(b -> removeBinding(b.id()));
        return !removed.isEmpty();
    }

    public void addNetworkMember(GlobalPos anchor, UUID player) {
        if (networkMembers.computeIfAbsent(anchor, ignored -> new LinkedHashSet<>()).add(player)) setDirty();
    }

    public boolean isNetworkMember(GlobalPos anchor, UUID player) {
        return networkMembers.getOrDefault(anchor, Set.of()).contains(player);
    }

    public void removeNetworkMembers(GlobalPos anchor) {
        if (networkMembers.remove(anchor) != null) setDirty();
    }

    public List<MachineBinding> bindingsFor(GlobalPos anchor) {
        return bindings.values().stream()
                .filter(binding -> AeNetworkLink.same(binding.networkAnchor(), anchor))
                .sorted(Comparator.comparing(binding -> binding.dimension().location().toString()
                        + ":" + binding.position().asLong()))
                .toList();
    }

    /** Every binding across all networks, used by the goo exhaustion scan. */
    public List<MachineBinding> allBindings() {
        return List.copyOf(bindings.values());
    }

    /** 全局「自动补充凝胶」开关：凝胶力竭时开=自动喂复活物并保留配方，关=解绑并提醒。 */
    public boolean gooAutoRefillGlobal() {
        return gooAutoRefillGlobal;
    }

    public void setGooAutoRefillGlobal(boolean value) {
        if (gooAutoRefillGlobal == value) return;
        gooAutoRefillGlobal = value;
        setDirty();
    }

    /** 玩家级加速倍率；{@code 0}（或从没设置过）表示不加速。 */
    public int playerAcceleration(UUID owner) {
        return owner == null ? 0 : Math.min(1024, playerAcceleration.getOrDefault(owner, 0));
    }

    /** 写玩家级加速倍率；{@code <=0} 直接抹掉条目，避免存档里堆一堆 0。 */
    public void setPlayerAcceleration(UUID owner, int factor) {
        if (owner == null) return;
        int next = factor <= 0 ? 0 : Math.clamp(factor, 2, 1024);
        int previous = playerAcceleration.getOrDefault(owner, 0);
        if (previous == next) return;
        if (next == 0) playerAcceleration.remove(owner);
        else playerAcceleration.put(owner, next);
        setDirty();
    }

    public void putOrder(CraftOrder order) {
        if (unreadableOrderList != null) throw new IllegalStateException("Unreadable orders field is frozen");
        if (orders.containsKey(order.id()) && orders.get(order.id()) != order && orders.get(order.id()).recoveryLocked())
            throw new IllegalStateException("Cannot overwrite a frozen order");
        orders.put(order.id(), order);
        setDirty();
    }

    public CraftOrder order(UUID id) {
        return orders.get(id);
    }

    public int frozenOrderCount() {
        return frozenOrders.size() + (unreadableOrderList == null ? 0 : 1)
                + (int) orders.values().stream().filter(order -> order.recoveryLocked()
                        && !frozenPlaceholderIds.contains(order.id())).count();
    }

    public static void onLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)) return;
        int count = get(player.server).frozenOrderCount();
        if (count > 0) player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.saved_orders_frozen", count), false);
    }

    /** Protect machine receipts too: an unreadable envelope may refer to any network. */
    public boolean recoveryBlocked(GlobalPos anchor) {
        if (unreadableOrderList != null) return true;
        if (orders.values().stream().anyMatch(order -> order.recoveryLocked()
                && AeNetworkLink.same(order.networkAnchor(), anchor))) return true;
        for (CompoundTag raw : frozenOrders) {
            try {
                if (AeNetworkLink.same(readGlobalPos(raw, "network"), anchor)) return true;
            } catch (RuntimeException unknownNetwork) { return true; }
        }
        return false;
    }

    public boolean recoveryBlocked(MinecraftServer server, GlobalPos anchor) {
        if (recoveryBlocked(anchor)) return true;
        if (frozenOrderCount() == 0) return false;
        var network = AeNetworkLink.resolve(server, anchor).orElse(null);
        if (network == null) return false;
        for (CompoundTag raw : frozenOrders) {
            var frozenNetwork = AeNetworkLink.resolve(server, readGlobalPos(raw, "network")).orElse(null);
            if (frozenNetwork != null && frozenNetwork.grid() == network.grid()) return true;
        }
        for (CraftOrder order : orders.values()) if (order.recoveryLocked()) {
            var frozenNetwork = AeNetworkLink.resolve(server, order.networkAnchor()).orElse(null);
            if (frozenNetwork != null && frozenNetwork.grid() == network.grid()) return true;
        }
        return false;
    }

    public List<CraftOrder> replenishmentOrders(UUID rule) {
        return orders.values().stream().filter(order -> rule.equals(order.replenishmentRule()))
                .filter(order -> !order.terminal() || order.isolated() || !order.machineWaits().isEmpty()
                        || order.nativeGeneration() != null).toList();
    }

    public List<CraftOrder> activeOrders() {
        return orders.values().stream().filter(order -> !order.terminal()).toList();
    }

    public List<CraftOrder> ordersToTick() {
        return orders.values().stream()
                .filter(order -> !order.terminal() || !order.machineWaits().isEmpty() || order.isolated() || order.nativeGeneration() != null)
                .toList();
    }

    public List<CraftOrder> ordersFor(UUID owner, GlobalPos anchor) {
        return orders.values().stream()
                .filter(order -> order.owner().equals(owner) && AeNetworkLink.same(order.networkAnchor(), anchor))
                .sorted((left, right) -> {
                    if (left.terminal() != right.terminal()) return left.terminal() ? 1 : -1;
                    long leftTime = left.terminal() ? left.finishedAt() : left.createdAt();
                    long rightTime = right.terminal() ? right.finishedAt() : right.createdAt();
                    return Long.compare(rightTime, leftTime);
                })
                .limit(64)
                .toList();
    }

    /** Keeps all live work and only the ten newest terminal order records. */
    public void pruneTerminalOrders(UUID owner, GlobalPos anchor, int maximum) {
        List<CraftOrder> terminal = orders.values().stream()
                .filter(order -> order.owner().equals(owner)
                        && AeNetworkLink.same(order.networkAnchor(), anchor) && order.terminal()
                        && !order.recoveryLocked() && !order.isolated() && order.machineWaits().isEmpty() && order.nativeGeneration() == null)
                .sorted(Comparator.comparingLong(CraftOrder::finishedAt).reversed())
                .toList();
        boolean changed = false;
        for (int index = Math.max(0, maximum); index < terminal.size(); index++) {
            changed |= orders.remove(terminal.get(index).id()) != null;
        }
        if (changed) setDirty();
    }

    public void changed() {
        setDirty();
    }

    public Map<CraftResource, ResourceLocation> recipeDefaults(UUID owner) {
        return Map.copyOf(recipeDefaults.getOrDefault(owner, Map.of()));
    }

    public void setRecipeDefault(UUID owner, CraftResource resource, ResourceLocation recipe) {
        recipeDefaults.computeIfAbsent(owner, ignored -> new LinkedHashMap<>()).put(resource, recipe);
        setDirty();
    }

    public void clearRecipeDefault(UUID owner, CraftResource resource, ResourceLocation expected) {
        Map<CraftResource, ResourceLocation> defaults = recipeDefaults.get(owner);
        if (defaults != null && expected.equals(defaults.get(resource))) {
            defaults.remove(resource);
            if (defaults.isEmpty()) recipeDefaults.remove(owner);
            setDirty();
        }
    }

    public Map<String, CraftResource> ingredientDefaults(UUID owner) {
        return Map.copyOf(ingredientDefaults.getOrDefault(owner, Map.of()));
    }

    public void setIngredientDefault(UUID owner, String key, CraftResource resource) {
        if (key == null || key.isBlank() || resource == null) return;
        ingredientDefaults.computeIfAbsent(owner, ignored -> new LinkedHashMap<>()).put(key, resource);
        setDirty();
    }

    public Map<String, Long> recipeAmountOverrides(UUID owner) {
        return Map.copyOf(recipeAmountOverrides.getOrDefault(owner, Map.of()));
    }

    public void setRecipeAmountOverride(UUID owner, String key, long amount) {
        if (key == null || key.isBlank() || amount <= 0) return;
        recipeAmountOverrides.computeIfAbsent(owner, ignored -> new LinkedHashMap<>()).put(key, amount);
        setDirty();
    }

    public Set<CraftResource> prunedResources(UUID owner) {
        return Set.copyOf(prunedResources.getOrDefault(owner, Set.of()));
    }

    public void setPruned(UUID owner, CraftResource resource, boolean pruned) {
        Set<CraftResource> values = prunedResources.computeIfAbsent(owner, ignored -> new LinkedHashSet<>());
        if (pruned) values.add(resource);
        else values.remove(resource);
        if (values.isEmpty()) prunedResources.remove(owner);
        setDirty();
    }

    public Set<CraftResource> expandedResources(UUID owner, CraftResource target) {
        return Set.copyOf(expandedResources.getOrDefault(owner, Map.of()).getOrDefault(target, Set.of()));
    }

    public void setExpanded(UUID owner, CraftResource target, CraftResource resource, boolean expanded) {
        if (owner == null || target == null || resource == null) return;
        Map<CraftResource, Set<CraftResource>> targets = expandedResources.computeIfAbsent(
                owner, ignored -> new LinkedHashMap<>());
        Set<CraftResource> values = targets.computeIfAbsent(target, ignored -> new LinkedHashSet<>());
        if (expanded) {
            if (values.size() >= 512 && !values.contains(resource)) {
                values.remove(values.iterator().next());
            }
            values.add(resource);
        } else {
            values.remove(resource);
        }
        if (values.isEmpty()) targets.remove(target);
        while (targets.size() > 64) targets.remove(targets.keySet().iterator().next());
        if (targets.isEmpty()) expandedResources.remove(owner);
        setDirty();
    }

    public boolean manualPlanning(UUID owner) { return manualPlanningPlayers.contains(owner); }
    public void setManualPlanning(UUID owner, boolean manual) {
        if (manual) manualPlanningPlayers.add(owner); else manualPlanningPlayers.remove(owner);
        setDirty();
    }
    public boolean ignoreItemComponents(UUID owner) { return ignoreItemComponentsPlayers.contains(owner); }
    public void setIgnoreItemComponents(UUID owner, boolean ignore) {
        if (ignore) ignoreItemComponentsPlayers.add(owner); else ignoreItemComponentsPlayers.remove(owner);
        setDirty();
    }

    public void putLastPlan(UUID owner, CraftResource target, long count) {
        lastPlans.put(owner, new LastPlan(target, count));
        setDirty();
    }

    public LastPlan lastPlan(UUID owner) {
        return lastPlans.get(owner);
    }

    public void clearLastPlan(UUID owner) {
        if (lastPlans.remove(owner) != null) setDirty();
    }

    public SavedPlan addSavedPlan(UUID owner, GlobalPos anchor, CraftResource target, long count) {
        SavedPlan plan = new SavedPlan(UUID.randomUUID(), owner, anchor, target, count, false);
        savedPlans.put(plan.id(), plan);
        setDirty();
        return plan;
    }

    public boolean removeSavedPlan(UUID owner, UUID id) {
        SavedPlan plan = savedPlans.get(id);
        if (plan == null || !plan.owner().equals(owner)) return false;
        savedPlans.remove(id);
        setDirty();
        return true;
    }

    public List<SavedPlan> savedPlansFor(UUID owner, GlobalPos anchor) {
        return savedPlans.values().stream()
                .filter(plan -> plan.owner().equals(owner)
                        && AeNetworkLink.same(plan.networkAnchor(), anchor))
                .sorted(Comparator.comparing(plan -> plan.id().toString()))
                .limit(128).toList();
    }

    public void markSavedPlanNotified(UUID id) {
        SavedPlan plan = savedPlans.get(id);
        if (plan != null && !plan.readyNotified()) {
            savedPlans.put(id, plan.notified());
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var members = new ListTag();
        networkMembers.forEach((anchor, players) -> players.forEach(player -> {
            var row = new CompoundTag(); writeGlobalPos(row, "network", anchor); row.putUUID("player", player); members.add(row);
        }));
        tag.put("network_members", members);
        ListTag bindingList = new ListTag();
        bindings.values().forEach(binding -> bindingList.add(writeBinding(binding)));
        tag.put("bindings", bindingList);
        tag.putBoolean("goo_auto_refill_global", gooAutoRefillGlobal);
        ListTag accelerationList = new ListTag();
        playerAcceleration.forEach((owner, factor) -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("owner", owner);
            encoded.putInt("factor", factor);
            accelerationList.add(encoded);
        });
        tag.put("player_acceleration", accelerationList);
        ListTag orderList = new ListTag();
        orders.values().stream().filter(order -> !frozenPlaceholderIds.contains(order.id()))
                .forEach(order -> orderList.add(writeOrder(order, registries)));
        frozenOrders.forEach(raw -> orderList.add(raw.copy()));
        tag.put("orders", unreadableOrderList == null ? orderList : unreadableOrderList.copy());
        ListTag defaultList = new ListTag();
        recipeDefaults.forEach((owner, values) -> values.forEach((resource, recipe) -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("owner", owner);
            encoded.putString("resource", resource.wire());
            encoded.putString("recipe", recipe.toString());
            defaultList.add(encoded);
        }));
        tag.put("recipe_defaults", defaultList);
        ListTag ingredientDefaultList = new ListTag();
        ingredientDefaults.forEach((owner, values) -> values.forEach((key, resource) -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("owner", owner);
            encoded.putString("key", key);
            encoded.putString("resource", resource.wire());
            ingredientDefaultList.add(encoded);
        }));
        tag.put("ingredient_defaults", ingredientDefaultList);
        ListTag amountOverrideList = new ListTag();
        recipeAmountOverrides.forEach((owner, values) -> values.forEach((key, amount) -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("owner", owner);
            encoded.putString("key", key);
            encoded.putLong("amount", amount);
            amountOverrideList.add(encoded);
        }));
        tag.put("recipe_amount_overrides", amountOverrideList);
        ListTag prunedList = new ListTag();
        prunedResources.forEach((owner, values) -> values.stream().sorted().forEach(resource -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("owner", owner);
            encoded.putString("resource", resource.wire());
            prunedList.add(encoded);
        }));
        tag.put("pruned_resources", prunedList);
        ListTag expandedList = new ListTag();
        expandedResources.forEach((owner, targets) -> targets.forEach((target, values) ->
                values.stream().sorted().forEach(resource -> {
                    CompoundTag encoded = new CompoundTag();
                    encoded.putUUID("owner", owner);
                    encoded.putString("target", target.wire());
                    encoded.putString("resource", resource.wire());
                    expandedList.add(encoded);
                })));
        tag.put("expanded_resources", expandedList);
        ListTag planList = new ListTag();
        lastPlans.forEach((owner, plan) -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("owner", owner);
            encoded.putString("target", plan.target().wire());
            encoded.putLong("count", plan.count());
            planList.add(encoded);
        });
        tag.put("last_plans", planList);
        ListTag modes = new ListTag();
        manualPlanningPlayers.forEach(owner -> { var entry=new CompoundTag(); entry.putUUID("owner",owner); modes.add(entry); });
        tag.put("manual_planning_players",modes);
        ListTag componentModes = new ListTag();
        ignoreItemComponentsPlayers.forEach(owner -> { var entry=new CompoundTag(); entry.putUUID("owner",owner); componentModes.add(entry); });
        tag.put("ignore_item_components_players",componentModes);
        ListTag savedPlanList = new ListTag();
        savedPlans.values().forEach(plan -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("id", plan.id());
            encoded.putUUID("owner", plan.owner());
            writeGlobalPos(encoded, "network", plan.networkAnchor());
            encoded.putString("target", plan.target().wire());
            encoded.putLong("count", plan.count());
            encoded.putBoolean("notified", plan.readyNotified());
            savedPlanList.add(encoded);
        });
        tag.put("saved_plans", savedPlanList);
        return tag;
    }

    private static CompoundTag writeBinding(MachineBinding binding) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", binding.id());
        tag.putUUID("owner", binding.owner());
        writeGlobalPos(tag, "network", binding.networkAnchor());
        tag.putString("dimension", binding.dimension().location().toString());
        tag.putLong("position", binding.position().asLong());
        tag.putString("block", binding.blockId().toString());
        tag.putLong("bound_at", binding.boundAt());
        ListTag types = new ListTag();
        binding.jeiTypes().stream().map(ResourceLocation::toString).sorted()
                .forEach(value -> types.add(StringTag.valueOf(value)));
        tag.put("jei_types", types);
        ListTag families = new ListTag();
        binding.recipeFamilies().stream().sorted()
                .forEach(value -> families.add(StringTag.valueOf(value)));
        tag.put("families", families);
        ListTag externalRecipes = new ListTag();
        for (ExternalRecipeSnapshot recipe : binding.externalRecipes()) {
            CompoundTag encoded = new CompoundTag();
            encoded.putString("id", recipe.id().toString());
            encoded.putString("family", recipe.family());
            encoded.putString("output", recipe.output().wire());
            encoded.putLong("output_count", recipe.outputCount());
            ListTag ingredients = new ListTag();
            for (ExternalRecipeSnapshot.Ingredient ingredient : recipe.ingredients()) {
                CompoundTag input = new CompoundTag();
                input.putLong("amount", ingredient.amount());
                input.putLong("uses_per_unit", ingredient.usesPerUnit());
                CompoundTag capacities = new CompoundTag();
                ingredient.alternativeUses().forEach((resource, uses) -> capacities.putLong(resource.wire(), uses));
                input.put("alternative_uses", capacities);
                ListTag alternatives = new ListTag();
                ingredient.alternatives().stream().map(CraftResource::wire)
                        .forEach(value -> alternatives.add(StringTag.valueOf(value)));
                input.put("alternatives", alternatives);
                ingredients.add(input);
            }
            encoded.put("ingredients", ingredients);
            ListTag byproducts = new ListTag();
            for (ExternalRecipeSnapshot.Output output : recipe.byproducts()) {
                CompoundTag value = new CompoundTag();
                value.putString("resource", output.resource().wire());
                value.putLong("amount", output.amount());
                value.putInt("probability_ppm", output.probabilityPpm());
                byproducts.add(value);
            }
            encoded.put("byproducts", byproducts);
            externalRecipes.add(encoded);
        }
        tag.put("external_recipes", externalRecipes);
        return tag;
    }

    private static MachineBinding readBinding(CompoundTag tag) {
        return new MachineBinding(
                tag.getUUID("id"),
                tag.getUUID("owner"),
                readGlobalPos(tag, "network"),
                dimension(tag.getString("dimension")),
                BlockPos.of(tag.getLong("position")),
                ResourceLocation.parse(tag.getString("block")),
                readLocations(tag.getList("jei_types", Tag.TAG_STRING)),
                readStrings(tag.getList("families", Tag.TAG_STRING)),
                readExternalRecipes(tag.getList("external_recipes", Tag.TAG_COMPOUND)),
                tag.getLong("bound_at"));
    }

    private static List<ExternalRecipeSnapshot> readExternalRecipes(ListTag list) {
        List<ExternalRecipeSnapshot> recipes = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            try {
                CompoundTag encoded = list.getCompound(index);
                List<ExternalRecipeSnapshot.Ingredient> ingredients = new ArrayList<>();
                ListTag encodedIngredients = encoded.getList("ingredients", Tag.TAG_COMPOUND);
                for (int inputIndex = 0; inputIndex < encodedIngredients.size(); inputIndex++) {
                    CompoundTag input = encodedIngredients.getCompound(inputIndex);
                    long uses = input.contains("uses_per_unit", Tag.TAG_LONG)
                            ? input.getLong("uses_per_unit") : 1;
                    Map<CraftResource,Long> capacities = new java.util.HashMap<>();
                    CompoundTag storedCapacities=input.getCompound("alternative_uses");
                    for(String resourceId:storedCapacities.getAllKeys()) {
                        CraftResource resource=CraftResource.parse(resourceId);
                        long capacity=storedCapacities.getLong(resourceId);
                        if(resource!=null&&capacity>0)capacities.put(resource,capacity);
                    }
                    ingredients.add(new ExternalRecipeSnapshot.Ingredient(
                            readResourceList(input.getList("alternatives", Tag.TAG_STRING)),
                            input.getLong("amount"), uses, capacities));
                }
                List<ExternalRecipeSnapshot.Output> byproducts = new ArrayList<>();
                ListTag encodedByproducts = encoded.getList("byproducts", Tag.TAG_COMPOUND);
                for (int outputIndex = 0; outputIndex < encodedByproducts.size(); outputIndex++) {
                    CompoundTag output = encodedByproducts.getCompound(outputIndex);
                    byproducts.add(new ExternalRecipeSnapshot.Output(
                            CraftResource.parse(output.getString("resource")),
                            output.getLong("amount"), output.getInt("probability_ppm")));
                }
                recipes.add(new ExternalRecipeSnapshot(
                        ResourceLocation.parse(encoded.getString("id")),
                        encoded.getString("family"),
                        CraftResource.parse(encoded.getString("output")),
                        encoded.getLong("output_count"),
                        ingredients, byproducts));
            } catch (RuntimeException ignored) {
            }
        }
        return List.copyOf(recipes);
    }

    private static CompoundTag writeOrder(CraftOrder order, HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", order.id());
        tag.putUUID("owner", order.owner());
        writeGlobalPos(tag, "network", order.networkAnchor());
        if (order.containerPlannerId()!=null) tag.putUUID("container_planner_id",order.containerPlannerId());
        tag.putString("target", order.target().wire());
        tag.putLong("requested", order.requested());
        tag.putLong("created", order.createdAt());
        tag.putString("status", order.status().name());
        tag.putString("message", order.message());
        tag.putInt("current_step", order.currentStep());
        tag.putLong("completed_operations", order.completedOperations());
        tag.putLongArray("step_progress", order.progressSnapshot());
        tag.putLong("next_action", order.nextActionTick());
        tag.putLong("finished", order.finishedAt());
        tag.putInt("acceleration", order.acceleration());
        tag.putLong("telemetry_observed", order.observedTicks());
        tag.putLong("telemetry_inputs", order.inputWaitTicks());
        tag.putLong("telemetry_machine", order.machineWaitTicks());
        tag.putLong("telemetry_network", order.networkWaitTicks());
        tag.putLong("telemetry_running", order.runningTicks());
        tag.putLong("telemetry_power_samples", order.powerSamples());
        tag.putDouble("telemetry_power_sum", order.powerRateSum());
        tag.putDouble("telemetry_power_peak", order.peakPower());
        // G2：订单自带的用量覆盖快照，读档后仍然按提交时的那套用量执行。
        ListTag amountOverrides = new ListTag();
        order.amountOverrides().forEach((key, amount) -> {
            CompoundTag encoded = new CompoundTag();
            encoded.putString("key", key);
            encoded.putLong("amount", amount);
            amountOverrides.add(encoded);
        });
        tag.put("amount_overrides", amountOverrides);
        tag.putBoolean("ignore_item_components", order.ignoreItemComponents());
        tag.putLong("ae_storage_bytes", order.storageBytes());
        if (order.replenishmentRule() != null) tag.putUUID("replenishment_rule", order.replenishmentRule());
        if (order.nativeGeneration() != null) {
            tag.putUUID("native_cpu_generation", order.nativeGeneration());
            tag.putInt("native_cpu_baseline", order.nativeBaseline());
            tag.putInt("native_cpu_total", order.nativeTotal());
            tag.putString("native_cpu_name", order.nativeCpuName());
            tag.putString("native_cpu_id", order.nativeCpuId());
            tag.putBoolean("native_cpu_observed", order.nativeObserved());
        }
        tag.putBoolean("isolated", order.isolated());
        tag.putBoolean("reservation_rollback", order.reservationRollback());
        if (!order.reservationAttempt().isEmpty()) tag.put("reservation_attempt", order.reservationAttempt());
        ListTag sandbox = new ListTag();
        order.sandbox().forEach((key, amount) -> {
            CompoundTag entry = new CompoundTag();
            entry.put("key", key.toTagGeneric(registries));
            entry.putLong("amount", amount);
            sandbox.add(entry);
        });
        tag.put("sandbox", sandbox);
        ListTag steps = new ListTag();
        for (OrderStep step : order.steps()) {
            CompoundTag encoded = new CompoundTag();
            encoded.putString("recipe", step.recipeId().toString());
            encoded.putString("family", step.family());
            encoded.putString("output", step.output().wire());
            encoded.putLong("operations", step.operations());
            encoded.putLong("per", step.outputPerCraft());
            ListTag preferred = new ListTag();
            step.preferredIngredients().stream().map(CraftResource::wire)
                    .forEach(value -> preferred.add(StringTag.valueOf(value)));
            encoded.put("preferred_ingredients", preferred);
            steps.add(encoded);
        }
        tag.put("steps", steps);
        ListTag waits = new ListTag();
        for (CraftOrder.MachineWait wait : order.machineWaits()) {
            CompoundTag encoded = new CompoundTag();
            encoded.putString("dimension", wait.dimension().location().toString());
            encoded.putLong("position", wait.position().asLong());
            encoded.putString("block", wait.blockId().toString());
            encoded.putString("output", wait.output().wire());
            encoded.putLong("expected", wait.expectedAmount());
            encoded.putLong("baseline", wait.baseline());
            encoded.putLong("operations", wait.operations());
            encoded.putInt("step_index", wait.stepIndex());
            if (wait.supply() != null) encoded.put("supply", wait.supply().save());
            waits.add(encoded);
        }
        tag.put("machine_waits", waits);
        return tag;
    }

    private static CraftOrder readOrder(CompoundTag tag, HolderLookup.Provider registries) {
        requireCompoundList(tag, "steps");
        requireCompoundList(tag, "machine_waits");
        requireCompoundList(tag, "sandbox");
        List<OrderStep> steps = new ArrayList<>();
        ListTag encodedSteps = tag.getList("steps", Tag.TAG_COMPOUND);
        for (int index = 0; index < encodedSteps.size(); index++) {
            CompoundTag step = encodedSteps.getCompound(index);
            if (step.getLong("operations") <= 0 || step.getLong("per") <= 0
                    || step.getString("family").isBlank() || CraftResource.parse(step.getString("output")) == null)
                throw new IllegalArgumentException("Invalid order step " + index);
            for (Tag preferred : step.getList("preferred_ingredients", Tag.TAG_STRING))
                if (CraftResource.parse(preferred.getAsString()) == null)
                    throw new IllegalArgumentException("Invalid preferred ingredient");
            steps.add(new OrderStep(
                    ResourceLocation.parse(step.getString("recipe")),
                    step.getString("family"),
                    CraftResource.parse(step.getString("output")),
                    step.getLong("operations"),
                    step.getLong("per"),
                    readResourceList(step.getList("preferred_ingredients", Tag.TAG_STRING))));
        }
        List<CraftOrder.MachineWait> waits = new ArrayList<>();
        ListTag encodedWaits = tag.getList("machine_waits", Tag.TAG_COMPOUND);
        for (int index = 0; index < encodedWaits.size(); index++) {
            CompoundTag encoded = encodedWaits.getCompound(index);
            waits.add(new CraftOrder.MachineWait(
                    dimension(encoded.getString("dimension")),
                    BlockPos.of(encoded.getLong("position")),
                    ResourceLocation.parse(encoded.getString("block")),
                    CraftResource.parse(encoded.getString("output")),
                    encoded.getLong("expected"),
                    encoded.getLong("baseline"),
                    encoded.contains("operations", Tag.TAG_LONG) ? encoded.getLong("operations") : 1,
                    encoded.contains("step_index", Tag.TAG_INT) ? encoded.getInt("step_index") : tag.getInt("current_step"),
                    encoded.contains("supply", Tag.TAG_COMPOUND)
                            ? dev.recursivecraft.runtime.MachineSupplyBatch.load(encoded.getCompound("supply")) : null));
        }
        if (waits.isEmpty() && tag.contains("machine_wait", Tag.TAG_COMPOUND)) {
            CompoundTag encoded = tag.getCompound("machine_wait");
            waits.add(new CraftOrder.MachineWait(
                    dimension(encoded.getString("dimension")),
                    BlockPos.of(encoded.getLong("position")),
                    ResourceLocation.parse(encoded.getString("block")),
                    CraftResource.parse(encoded.getString("output")),
                    encoded.getLong("expected"), encoded.getLong("baseline"),
                    encoded.contains("operations", Tag.TAG_LONG) ? encoded.getLong("operations") : 1,
                    tag.getInt("current_step")));
        }
        CraftOrder order = new CraftOrder(
                tag.getUUID("id"),
                tag.getUUID("owner"),
                readGlobalPos(tag, "network"),
                CraftResource.parse(tag.getString("target")),
                tag.getLong("requested"),
                steps,
                tag.getLong("created"),
                CraftOrder.Status.valueOf(tag.getString("status")),
                tag.getString("message"),
                tag.getInt("current_step"),
                tag.getLong("completed_operations"),
                tag.getLong("next_action"),
                waits,
                tag.getLong("finished"));
        if (order.target() == null || order.requested() <= 0)
            throw new IllegalArgumentException("Invalid order target or quantity");
        for (var wait : waits) if (wait.output() == null || wait.stepIndex() < 0
                || wait.stepIndex() >= steps.size() || wait.operations() <= 0)
            throw new IllegalArgumentException("Invalid saved machine receipt");
        if (tag.contains("step_progress", Tag.TAG_LONG_ARRAY)) {
            long[] progress = tag.getLongArray("step_progress");
            if (progress.length != steps.size()) throw new IllegalArgumentException("Invalid step progress length");
            order.restoreProgress(progress);
        }
        order.setAcceleration(tag.getInt("acceleration"));
        if (tag.hasUUID("replenishment_rule")) order.replenishmentRule(tag.getUUID("replenishment_rule"));
        order.isolated(tag.getBoolean("isolated"));
        order.reservationRollback(tag.getBoolean("reservation_rollback"));
        for (Tag value : tag.getList("sandbox", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            CompoundTag encodedKey = entry.getCompound("key");
            var typeId = ResourceLocation.tryParse(encodedKey.getString("#t"));
            if (typeId == null || !appeng.api.stacks.AEKeyTypesInternal.getRegistry().containsKey(typeId))
                throw new IllegalArgumentException("Unknown saved AEKey type: " + encodedKey);
            var key = appeng.api.stacks.AEKey.fromTagGeneric(registries, encodedKey);
            if (key == null || !entry.contains("amount", Tag.TAG_LONG) || entry.getLong("amount") <= 0)
                throw new IllegalArgumentException("Unreadable sandbox asset: " + entry);
            if (key.get(appeng.api.ids.AEComponents.MISSING_CONTENT_AEKEY_DATA) != null)
                throw new IllegalArgumentException("AE returned missing-content sentinel: " + encodedKey);
            order.sandboxPut(key, entry.getLong("amount"));
        }
        order.restoreTelemetry(tag.getLong("telemetry_observed"), tag.getLong("telemetry_inputs"),
                tag.getLong("telemetry_machine"), tag.getLong("telemetry_network"),
                tag.getLong("telemetry_running"), tag.getLong("telemetry_power_samples"),
                tag.getDouble("telemetry_power_sum"), tag.getDouble("telemetry_power_peak"));
        ListTag encodedOverrides = tag.getList("amount_overrides", Tag.TAG_COMPOUND);
        if (!encodedOverrides.isEmpty()) {
            Map<String, Long> overrides = new LinkedHashMap<>();
            for (int index = 0; index < encodedOverrides.size(); index++) {
                CompoundTag encoded = encodedOverrides.getCompound(index);
                String key = encoded.getString("key");
                long amount = encoded.getLong("amount");
                if (!key.isBlank() && amount > 0) overrides.put(key, amount);
            }
            order.setAmountOverrides(overrides);
        }
        order.ignoreItemComponents(tag.getBoolean("ignore_item_components"));
        order.storageBytes(tag.getLong("ae_storage_bytes"));
        if (tag.contains("container_planner_id")) {
            if (!tag.hasUUID("container_planner_id")) throw new IllegalArgumentException("Invalid container planner identity");
            order.containerPlannerId(tag.getUUID("container_planner_id"));
        }
        if (tag.hasUUID("native_cpu_generation")) {
            order.nativeJob(tag.getUUID("native_cpu_generation"),
                    tag.getInt("native_cpu_baseline"), tag.getInt("native_cpu_total"), tag.getString("native_cpu_name"));
            order.nativeCpu(tag.getString("native_cpu_id"), tag.getBoolean("native_cpu_observed"));
        }
        if (tag.contains("reservation_attempt")) {
            if (!tag.contains("reservation_attempt", Tag.TAG_COMPOUND)
                    || tag.getCompound("reservation_attempt").isEmpty())
                throw new IllegalArgumentException("Invalid reservation attempt record");
            order.reservationAttempt(tag.getCompound("reservation_attempt"));
            order.freezeUncertainReservation();
        }
        return order;
    }

    private static void requireCompoundList(CompoundTag tag, String field) {
        Tag value = tag.get(field);
        if (value != null && (!(value instanceof ListTag list)
                || !list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("Invalid order list: " + field);
    }

    private static void writeGlobalPos(CompoundTag owner, String key, GlobalPos position) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", position.dimension().location().toString());
        tag.putLong("position", position.pos().asLong());
        owner.put(key, tag);
    }

    private static GlobalPos readGlobalPos(CompoundTag owner, String key) {
        CompoundTag tag = owner.getCompound(key);
        return GlobalPos.of(dimension(tag.getString("dimension")), BlockPos.of(tag.getLong("position")));
    }

    private static ResourceKey<Level> dimension(String id) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
    }

    private static Set<ResourceLocation> readLocations(ListTag list) {
        Set<ResourceLocation> values = new LinkedHashSet<>();
        for (int index = 0; index < list.size(); index++) {
            ResourceLocation value = ResourceLocation.tryParse(list.getString(index));
            if (value != null) {
                values.add(value);
            }
        }
        return Set.copyOf(values);
    }

    private static List<ResourceLocation> readLocationList(ListTag list) {
        List<ResourceLocation> values = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            ResourceLocation value = ResourceLocation.tryParse(list.getString(index));
            if (value != null) values.add(value);
        }
        return List.copyOf(values);
    }

    private static List<CraftResource> readResourceList(ListTag list) {
        List<CraftResource> values = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            CraftResource value = CraftResource.parse(list.getString(index));
            if (value != null) values.add(value);
        }
        return List.copyOf(values);
    }

    private static Set<String> readStrings(ListTag list) {
        Set<String> values = new LinkedHashSet<>();
        for (int index = 0; index < list.size(); index++) {
            values.add(list.getString(index));
        }
        return Set.copyOf(values);
    }

    private record BindingKey(GlobalPos anchor, ResourceKey<Level> dimension, BlockPos position) {
    }

    public record LastPlan(CraftResource target, long count) {
    }
}
