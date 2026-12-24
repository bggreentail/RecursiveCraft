package dev.recursivecraft.integration.ftb;

import appeng.api.stacks.AEItemKey;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.ItemTask;
import dev.ftb.mods.ftbquests.quest.task.Task;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.runtime.QuestProgressHooks;
import dev.recursivecraft.runtime.TerminalService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Optional FTB Quests item-progress bridge backed by a player's linked AE grid. */
public final class FtbAeQuestIntegration implements QuestProgressHooks.Listener {
    private static final int SCAN_INTERVAL = 10;
    private static final long TRACKER_EXPIRY = 1_200;
    private static final long SUPPRESSION_LIFETIME = 40;
    private static final Map<TrackerKey, Tracker> TRACKERS = new HashMap<>();
    private static final FtbAeQuestIntegration INSTANCE = new FtbAeQuestIntegration();
    private static boolean initialized;
    private static ServerQuestFile cachedFile;
    private static long taskCacheExpires;
    private static List<ItemTask> itemTasks = List.of();
    private static final Map<AEItemKey, List<ItemTask>> TASK_MATCHES = new LinkedHashMap<>(128, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<AEItemKey, List<ItemTask>> eldest) {
            return size() > 4096;
        }
    };
    private static final Map<PollCreditKey, PollCredit> POLL_CREDITS = new LinkedHashMap<>();
    private static long submissionTick = Long.MIN_VALUE;
    private static final Map<appeng.api.networking.IGrid, Map<AEItemKey, Long>> SUBMISSION_STOCK =
            new java.util.IdentityHashMap<>();

    private FtbAeQuestIntegration() {
    }

    public static synchronized void bootstrap() {
        if (initialized) return;
        initialized = true;
        QuestProgressHooks.install(INSTANCE);
        NeoForge.EVENT_BUS.addListener(FtbAeQuestIntegration::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(FtbAeQuestIntegration::onServerTick);
        NeoForge.EVENT_BUS.addListener(FtbAeQuestIntegration::onServerStopped);
        NeoForge.EVENT_BUS.addListener(FtbAeQuestIntegration::onPlayerLogout);
        // FTB's normal-priority lifecycle callback saves and clears ServerQuestFile.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
                FtbAeQuestIntegration::onServerStopping);
        RecursiveCraftMod.LOGGER.info("Enabled FTB Quests/Teams AE inventory integration");
    }

    private static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Establish the baseline as soon as the player's linker and team data are
        // available. Otherwise an insertion during the first polling interval
        // after joining would become part of the baseline and never be credited.
        player.server.execute(() -> initializeBaseline(player));
    }

    private static TeamData teamFor(ServerPlayer player) {
        var file=ServerQuestFile.INSTANCE;
        return file==null?null:file.getTeamData(player).orElse(null);
    }

    private static void initializeBaseline(ServerPlayer player) {
        if (ServerQuestFile.INSTANCE == null) return;
        GlobalPos anchor = TerminalService.linkedAnchor(player).orElse(null);
        if (anchor == null) return;
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
        TeamData team = teamFor(player);
        if (team == null) return;
        long gameTime = player.server.overworld().getGameTime();
        Tracker tracker = TRACKERS.computeIfAbsent(
                new TrackerKey(team.getTeamId(), anchor), ignored -> new Tracker());
        tracker.lastSeen = gameTime;
        if (tracker.stock == null) tracker.stock = visibleItems(player, team, anchor,
                AeStorageAccess.snapshotItemKeys(network.grid()));
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().overworld().getGameTime();
        if (ServerQuestFile.INSTANCE == null) return;
        refreshTaskCache(gameTime);
        drainPollCredits(event.getServer());
        if (gameTime % SCAN_INTERVAL != 0) return;
        Set<TrackerKey> visited = new HashSet<>();
        Map<appeng.api.networking.IGrid, Map<AEItemKey, Long>> snapshots = new java.util.IdentityHashMap<>();
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            GlobalPos anchor = TerminalService.linkedAnchor(player).orElse(null);
            if (anchor == null) continue;
            AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
            if (network == null || !AeNetworkLink.canAccess(player, network.grid())) continue;
            TeamData team = teamFor(player);
            if (team == null) continue;
            TrackerKey key = new TrackerKey(team.getTeamId(), anchor);
            if (!visited.add(key)) continue;
            Tracker tracker = TRACKERS.computeIfAbsent(key, ignored -> new Tracker());
            tracker.lastSeen = gameTime;
            Map<AEItemKey, Long> current = visibleItems(player, team, anchor,
                    snapshots.computeIfAbsent(network.grid(), AeStorageAccess::snapshotItemKeys));
            if (tracker.stock == null) {
                tracker.stock = current;
                tracker.expireSuppressions(gameTime);
                continue;
            }
            for (Map.Entry<AEItemKey, Long> entry : current.entrySet()) {
                long previous = tracker.stock.getOrDefault(entry.getKey(), 0L);
                long added = Math.max(0, entry.getValue() - previous);
                if (added <= 0) continue;
                long external = tracker.consumeSuppression(entry.getKey(), added, gameTime);
                if (external > 0) {
                    PollCreditKey creditKey = new PollCreditKey(team.getTeamId(), player.getUUID(), entry.getKey());
                    PollCredit pending = POLL_CREDITS.computeIfAbsent(creditKey, ignored -> new PollCredit());
                    pending.amount = saturatedAdd(pending.amount, external);
                }
            }
            tracker.stock = current;
            tracker.expireSuppressions(gameTime);
        }
        TRACKERS.entrySet().removeIf(entry -> gameTime - entry.getValue().lastSeen > TRACKER_EXPIRY);
    }

    /** Detection tasks see an order's private intermediate products as linked inventory.
     * This is a read-only view: consumptive task submission still extracts only
     * from real AE stock and cannot steal another step's reserved materials. */
    private static Map<AEItemKey, Long> visibleItems(ServerPlayer player, TeamData team,
            GlobalPos anchor, Map<AEItemKey, Long> physical) {
        Map<AEItemKey, Long> visible = new HashMap<>(physical);
        for (var order : CraftlineSavedData.get(player.server).activeOrders()) {
            if (!order.isolated() || !order.networkAnchor().equals(anchor)) continue;
            ServerPlayer owner = player.server.getPlayerList().getPlayer(order.owner());
            if (owner == null) continue;
            TeamData ownerTeam = teamFor(owner);
            if (ownerTeam == null || !ownerTeam.getTeamId().equals(team.getTeamId())) continue;
            order.sandbox().forEach((key, amount) -> {
                if (key instanceof AEItemKey item && amount > 0)
                    visible.merge(item, amount, FtbAeQuestIntegration::saturatedAdd);
            });
        }
        return visible;
    }

    @Override
    public void recursiveInsertion(
            ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) {
        TeamData team = teamFor(player);
        if (team == null) return;
        credit(team, player, stack, amount, true);
        suppress(team, player, anchor, stack, amount);
    }

    @Override
    public void suppressInsertion(
            ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) {
        TeamData team = teamFor(player);
        if (team != null) suppress(team, player, anchor, stack, amount);
    }

    private static void suppress(
            TeamData team, ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) {
        AEItemKey itemKey = AEItemKey.of(stack);
        if (itemKey == null) return;
        Tracker tracker = TRACKERS.get(new TrackerKey(team.getTeamId(), anchor));
        if (tracker == null || tracker.stock == null) return;
        long expires = player.server.overworld().getGameTime() + SUPPRESSION_LIFETIME;
        tracker.suppressed.merge(itemKey, new Suppression(amount, expires), Suppression::merge);
    }

    private static void credit(
            TeamData team, ServerPlayer player, ItemStack stack, long amount, boolean crafted) {
        if (amount <= 0 || stack.isEmpty() || ServerQuestFile.INSTANCE == null) return;
        refreshTaskCache(player.server.overworld().getGameTime());
        AEItemKey key = AEItemKey.of(stack);
        List<ItemTask> matching = TASK_MATCHES.computeIfAbsent(key, ignored ->
                itemTasks.stream().filter(task -> task.test(stack)).toList());
        for (ItemTask task : matching) {
            if (team.isCompleted(task)
                    || !eligible(team, task)
                    || !crafted && task.isOnlyFromCrafting()) continue;
            long remaining = Math.max(0, task.getMaxProgress() - team.getProgress(task));
            if (remaining > 0) team.addProgress(task, Math.min(remaining, amount));
        }
    }

    private static void refreshTaskCache(long gameTime) {
        if (cachedFile == ServerQuestFile.INSTANCE && gameTime < taskCacheExpires) return;
        cachedFile = ServerQuestFile.INSTANCE;
        taskCacheExpires = gameTime + 200;
        itemTasks = cachedFile == null ? List.of() : cachedFile.getAllTasks().stream()
                .filter(ItemTask.class::isInstance).map(ItemTask.class::cast)
                .filter(task -> !task.consumesResources() && !task.isTaskScreenOnly()).toList();
        TASK_MATCHES.clear();
        POLL_CREDITS.values().forEach(pending -> { pending.cursor = 0; pending.matches.clear(); });
    }

    /** Spread cold item/task matching across ticks instead of N added stacks times every quest in one tick. */
    private static void drainPollCredits(net.minecraft.server.MinecraftServer server) {
        long deadline = System.nanoTime() + 1_500_000L;
        int checks = 0;
        var iterator = POLL_CREDITS.entrySet().iterator();
        while (iterator.hasNext() && checks < 256 && System.nanoTime() < deadline) {
            var entry = iterator.next();
            PollCreditKey key = entry.getKey();
            PollCredit pending = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(key.player());
            if (player == null) continue;
            TeamData team = teamFor(player);
            if (team == null || !team.getTeamId().equals(key.team())) { iterator.remove(); continue; }
            List<ItemTask> matching = TASK_MATCHES.get(key.item());
            if (matching == null) {
                ItemStack stack = key.item().getReadOnlyStack();
                while (pending.cursor < itemTasks.size() && checks < 256 && System.nanoTime() < deadline) {
                    ItemTask task = itemTasks.get(pending.cursor++);
                    checks++;
                    if (task.test(stack)) pending.matches.add(task);
                }
                if (pending.cursor < itemTasks.size()) break;
                TASK_MATCHES.put(key.item(), List.copyOf(pending.matches));
            }
            credit(team, player, key.item().toStack(), pending.amount, false);
            iterator.remove();
            checks++;
        }
    }

    private static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        TRACKERS.clear();
        POLL_CREDITS.clear();
        TASK_MATCHES.clear();
        itemTasks = List.of();
        SUBMISSION_STOCK.clear();
        submissionTick = Long.MIN_VALUE;
        cachedFile = null;
        taskCacheExpires = 0;
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) flushPollCredits(player);
    }

    private static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        event.getServer().getPlayerList().getPlayers().forEach(FtbAeQuestIntegration::flushPollCredits);
    }

    private static void flushPollCredits(ServerPlayer player) {
        TeamData team = teamFor(player);
        var iterator = POLL_CREDITS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!entry.getKey().player().equals(player.getUUID())) continue;
            if (team != null && team.getTeamId().equals(entry.getKey().team())) {
                credit(team, player, entry.getKey().item().toStack(), entry.getValue().amount, false);
            }
            iterator.remove();
        }
    }

    private record PollCreditKey(UUID team, UUID player, AEItemKey item) {}
    private static final class PollCredit {
        private long amount;
        private int cursor;
        private final List<ItemTask> matches = new ArrayList<>();
    }

    private static boolean eligible(TeamData team, ItemTask task) {
        if (!team.canStartTasks(task.getQuest())) return false;
        if (!task.getQuest().getRequireSequentialTasks()) return true;
        for (Task candidate : task.getQuest().getTasksAsList()) {
            if (candidate == task) return true;
            if (!candidate.isOptionalForProgression(team) && !team.isCompleted(candidate)) return false;
        }
        return false;
    }

    /** Called by the optional mixin immediately before FTB consumes player inventory. */
    public static void submitFromAe(TeamData team, ServerPlayer player, ItemTask task) {
        if (!initialized || team == null || player == null || task == null
                || !task.consumesResources() || task.isTaskScreenOnly()
                || team.isCompleted(task) || !eligible(team, task)) return;
        long remaining = Math.max(0, task.getMaxProgress() - team.getProgress(task));
        long playerItems = matchingPlayerItems(player, task, remaining);
        long wantedFromAe = Math.max(0, remaining - playerItems);
        GlobalPos anchor = TerminalService.linkedAnchor(player).orElse(null);
        if (wantedFromAe > 0 && anchor != null) {
            AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
            if (network != null && AeNetworkLink.canAccess(player, network.grid())) {
                long tick = player.server.overworld().getGameTime();
                if (submissionTick != tick) {
                    SUBMISSION_STOCK.clear();
                    submissionTick = tick;
                }
                // This snapshot only selects candidates; each extraction still checks live stock and permissions.
                var stock = SUBMISSION_STOCK.computeIfAbsent(network.grid(), AeStorageAccess::snapshotItemKeys);
                for (Map.Entry<AEItemKey, Long> entry : stock.entrySet()) {
                    if (wantedFromAe <= 0) break;
                    if (!task.test(entry.getKey().getReadOnlyStack())) continue;
                    long requested = Math.min(wantedFromAe, entry.getValue());
                    long available = AeStorageAccess.extract(
                            network.grid(), entry.getKey(), requested, true, player);
                    if (available <= 0) continue;
                    long extracted = AeStorageAccess.extract(
                            network.grid(), entry.getKey(), Math.min(requested, available), false, player);
                    if (extracted <= 0) continue;
                    team.addProgress(task, extracted);
                    wantedFromAe -= extracted;
                }
            }
        }
        long missing = Math.max(0,
                task.getMaxProgress() - team.getProgress(task) - matchingPlayerItems(player, task, Long.MAX_VALUE));
        if (missing > 0) sendMissingBookmarks(player, task, missing);
    }

    private static long matchingPlayerItems(ServerPlayer player, ItemTask task, long limit) {
        long result = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty() && task.test(stack)) {
                result = saturatedAdd(result, stack.getCount());
                if (result >= limit) return limit;
            }
        }
        return result;
    }

    private static void sendMissingBookmarks(ServerPlayer player, ItemTask task, long missing) {
        List<ItemStack> choices = new ArrayList<>();
        for (ItemStack stack : task.getValidDisplayItems()) {
            if (!stack.isEmpty() && choices.size() < 16) choices.add(stack.copyWithCount(1));
        }
        if (choices.isEmpty() && !task.getItemStack().isEmpty()) {
            choices.add(task.getItemStack().copyWithCount(1));
        }
        if (!choices.isEmpty()) {
            PacketDistributor.sendToPlayer(player,
                    new CraftlinePayloads.FtbQuestMissing(choices, missing),
                    new net.minecraft.network.protocol.common.custom.CustomPacketPayload[0]);
        }
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private record TrackerKey(UUID team, GlobalPos anchor) {
    }

    private static final class Tracker {
        private Map<AEItemKey, Long> stock;
        private final Map<AEItemKey, Suppression> suppressed = new LinkedHashMap<>();
        private long lastSeen;

        private long consumeSuppression(AEItemKey key, long added, long gameTime) {
            Suppression value = suppressed.get(key);
            if (value == null || value.expiresAt < gameTime) {
                suppressed.remove(key);
                return added;
            }
            long consumed = Math.min(added, value.amount);
            if (consumed >= value.amount) suppressed.remove(key);
            else suppressed.put(key, new Suppression(value.amount - consumed, value.expiresAt));
            return added - consumed;
        }

        private void expireSuppressions(long gameTime) {
            suppressed.entrySet().removeIf(entry -> entry.getValue().expiresAt < gameTime);
        }
    }

    private record Suppression(long amount, long expiresAt) {
        private Suppression merge(Suppression other) {
            return new Suppression(saturatedAdd(amount, other.amount), Math.max(expiresAt, other.expiresAt));
        }
    }
}
