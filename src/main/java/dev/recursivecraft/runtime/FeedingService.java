package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.FeedingStatePayload;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** One paid, interruptible food or potion use per player, independent of either physical hand. */
@EventBusSubscriber(modid = "recursivecraft")
public final class FeedingService {
    private static final String ESCROW = "recursivecraft_feeding_escrow";
    private static final Map<UUID, Session> ACTIVE = new HashMap<>();
    private static final Map<NetworkLinkerUpgradeData, Map<dev.recursivecraft.content.FeedingBuffRule, Retry>> RETRIES = new WeakHashMap<>();
    private static final class Retry { int failures; long next; }
    private static final TagKey<Item> PROTECTED = TagKey.create(Registries.ITEM, ResourceLocation.parse("recursivecraft:protected_foods"));
    private FeedingService() { }

    private static final class Session {
        final NetworkLinkerUpgradeData data;
        final IGrid grid;
        final ResourceLocation dimension;
        final ArrayDeque<AEItemKey> queue;
        ItemStack food = ItemStack.EMPTY;
        int remaining, duration, completed, skipped;
        boolean paid, completing, cancelRequested;
        dev.recursivecraft.content.FeedingBuffRule buff;
        Session(ServerPlayer player, NetworkLinkerUpgradeData data, IGrid grid, ArrayDeque<AEItemKey> queue) {
            this.data = data; this.grid = grid; this.queue = queue;
            dimension = player.level().dimension().location();
        }
        boolean batch() { return queue != null; }
    }

    public static void autoFeed(ServerPlayer player, IGrid grid, NetworkLinkerUpgradeData data) {
        if (ACTIVE.containsKey(player.getUUID()) || player.getPersistentData().contains(ESCROW)
                || !canStart(player)) return;
        if (autoBuff(player, grid, data)) return;
        if (!data.feedEnabled() || !shouldFeed(player, data)) return;
        Session session = new Session(player, data, grid, null);
        var candidates = AeStorageAccess.availableFoods(grid, player).stream()
                .filter(f -> allowed(player, data, f.key(), f.amount()))
                .filter(f -> Double.isFinite(score(player, data, f.food())))
                .sorted(Comparator.<AeStorageAccess.AvailableFood>comparingDouble(f -> score(player, data, f.food())).reversed()
                        .thenComparing(f -> f.key().getId().toString())).toList();
        for (var food : candidates) if (begin(player, session, food.key())) {
            ACTIVE.put(player.getUUID(), session); sync(player, data); return;
        }
    }

    private static Retry retry(NetworkLinkerUpgradeData data, dev.recursivecraft.content.FeedingBuffRule rule) {
        var entries = RETRIES.computeIfAbsent(data, ignored -> new HashMap<>());
        entries.keySet().retainAll(data.feedBuffRules());
        return entries.computeIfAbsent(rule, ignored -> new Retry());
    }
    public static void clearBuffRetries(NetworkLinkerUpgradeData data) { RETRIES.remove(data); }
    private static boolean autoBuff(ServerPlayer p, IGrid grid, NetworkLinkerUpgradeData data) {
        if (!data.feedBuffEnabled()) return false;
        for (var rule : data.feedBuffRules()) {
            if (!rule.enabled() || !FoodBuffs.missing(p, rule.effects())) continue;
            Retry retry = retry(data, rule);
            if (p.level().getGameTime() < retry.next) continue;
            var resource = CraftResource.parse(rule.food());
            if (resource == null) continue;
            var key = AEItemKey.of(resource.itemStack(p.registryAccess()));
            if (key == null || !validTargets(p, key.toStack(1), rule.effects())) continue;
            Session session = new Session(p, data, grid, null);
            session.buff = rule;
            if (begin(p, session, key)) {
                ACTIVE.put(p.getUUID(), session); sync(p, data); return true;
            }
            retry.next = p.level().getGameTime() + 100;
        }
        return false;
    }
    public static boolean validTargets(ServerPlayer p, ItemStack food, List<String> targets) {
        var available = FoodBuffs.maintainable(food, p).stream().map(FoodBuffs::id).toList();
        return !targets.isEmpty() && available.containsAll(targets);
    }
    public static String buffStatus(ServerPlayer p, NetworkLinkerUpgradeData data, dev.recursivecraft.content.FeedingBuffRule rule) {
        if (!data.feedBuffEnabled() || !rule.enabled()) return "off";
        if (!FoodBuffs.missing(p, rule.effects())) return "present";
        var s = ACTIVE.get(p.getUUID());
        if (s != null && rule.equals(s.buff)) return "eating";
        Retry retry = retry(data, rule);
        if (p.level().getGameTime() < retry.next) return retry.failures >= 3 ? "failed" : "waiting";
        var resource = CraftResource.parse(rule.food());
        var key = resource == null ? null : AEItemKey.of(resource.itemStack(p.registryAccess()));
        if (key == null || !validTargets(p, key.toStack(1), rule.effects())) return "unsupported";
        if (!allowed(p, data, key, Long.MAX_VALUE, true)) return "protected";
        for (var handle : NetworkLinkerAccess.all(p)) {
            if (NetworkLinkerUpgradeRuntime.get(p, handle.stack()) != data) continue;
            var network = dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(p.server, handle.stack()).orElse(null);
            if (network == null || !AeNetworkLink.canAccess(p, network.grid())) return "network";
            return network.grid().getStorageService().getCachedInventory().get(key) > data.feedReserve() ? "missing" : "stock";
        }
        return "network";
    }

    private static boolean canStart(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !p.isCreative() && !p.isSleeping() && !p.isUsingItem();
    }
    private static boolean shouldFeed(ServerPlayer p, NetworkLinkerUpgradeData data) {
        return FeedingPolicy.shouldFeed(data.feedStrategy().ordinal(), p.getFoodData().getFoodLevel(),
                p.getFoodData().getSaturationLevel(), p.getHealth() < p.getMaxHealth(),
                p.level().getGameRules().getBoolean(GameRules.RULE_NATURAL_REGENERATION));
    }
    private static double score(ServerPlayer p, NetworkLinkerUpgradeData data, FoodProperties food) {
        return FeedingPolicy.score(data.feedStrategy().ordinal(), p.getFoodData().getFoodLevel(),
                p.getFoodData().getSaturationLevel(), food.nutrition(), food.saturation());
    }
    private static boolean allowed(ServerPlayer p, NetworkLinkerUpgradeData data, AEItemKey key, long count) {
        return allowed(p, data, key, count, false);
    }
    private static boolean allowed(ServerPlayer p, NetworkLinkerUpgradeData data, AEItemKey key, long count, boolean explicitBuff) {
        ItemStack stack = key.toStack(1);
        return FoodBuffs.permitsUse(stack, p, explicitBuff, data.feedAvoidHarmful()) && count > data.feedReserve()
                && (explicitBuff || data.acceptsFood(CraftResource.item(stack).wire())
                    && (!data.feedProtectRare() || stack.getRarity() == Rarity.COMMON && !stack.is(PROTECTED)));
    }

    public static void toggleBatch(ServerPlayer p, IGrid grid, NetworkLinkerUpgradeData data) {
        if (ACTIVE.containsKey(p.getUUID())) { cancel(p, true); return; }
        recover(p, grid);
        if (!canStart(p) || p.getPersistentData().contains(ESCROW)) { notice(p, "busy"); return; }
        var keys = new ArrayDeque<AEItemKey>();
        AeStorageAccess.availableFoods(grid, p).stream()
                .filter(f -> allowed(p, data, f.key(), f.amount()) && uneaten(p, f.key()))
                .sorted(Comparator.comparing(f -> f.key().getId().toString())).forEach(f -> keys.add(f.key()));
        if (keys.isEmpty()) { notice(p, "none"); sync(p, data); return; }
        Session session = new Session(p, data, grid, keys);
        ACTIVE.put(p.getUUID(), session);
        advanceQueue(p, session);
        sync(p, data);
    }

    private static boolean uneaten(ServerPlayer p, AEItemKey key) {
        return !FeedingHistory.hasEaten(p, key.toStack(1));
    }

    /** Called every server tick, even if the linker/network has disappeared. */
    public static void tick(ServerPlayer p) {
        AutoTotemService.recover(p);
        try { tickChecked(p); }
        catch (RuntimeException failure) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Automatic feeding callback failed for {}", p.getUUID(), failure);
            Session s = ACTIVE.get(p.getUUID());
            if (s != null) { s.completing = false; s.data.setFeeding(false, s.data.feedStrategy().ordinal()); s.data.setFeedBuffEnabled(false); }
            cancel(p, false);
            notice(p, "failed");
        }
    }

    private static void tickChecked(ServerPlayer p) {
        Session s = ACTIVE.get(p.getUUID());
        if (s == null) {
            if (p.tickCount % 20 == 0 && p.isAlive()) recover(p, null);
            return;
        }
        boolean owns = NetworkLinkerAccess.all(p).stream().anyMatch(h -> NetworkLinkerUpgradeRuntime.get(p, h.stack()) == s.data
                && dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(p.server, h.stack())
                    .map(n -> n.grid() == s.grid && AeNetworkLink.canAccess(p, n.grid())).orElse(false));
        if (!canStart(p) || !owns || !p.level().dimension().location().equals(s.dimension)
                || s.buff != null && (!s.data.feedBuffEnabled() || !s.data.feedBuffRules().contains(s.buff)
                    || !s.buff.enabled() || !FoodBuffs.missing(p, s.buff.effects()))
                || s.buff == null && !s.batch() && (!s.data.feedEnabled() || !shouldFeed(p, s.data))) { cancel(p, false); return; }
        if (s.food.isEmpty()) { advanceQueue(p, s); return; }
        AEItemKey paidKey = AEItemKey.of(s.food);
        // A settings edit takes effect before the next bite, including an in-progress bite.
        if (paidKey == null || !allowed(p, s.data, paidKey, Long.MAX_VALUE, s.buff != null)) { cancel(p, false); return; }
        int next = context(p, s, () -> EventHooks.onItemUseTick(p, s.food, s.remaining));
        if (next < 0 || s.cancelRequested) { cancel(p, false); return; }
        s.remaining = next;
        if (s.remaining > 0) context(p, s, () -> { s.food.onUseTick(p.level(), p, s.remaining); return null; });
        persist(p, s.food);
        if (s.food.isEmpty() || s.cancelRequested) { cancel(p, false); return; }
        if (s.duration - s.remaining > (int)(s.duration * 0.21875F) && s.remaining % 4 == 0) effects(p, s.food, 5);
        if (--s.remaining <= 0) {
            effects(p, s.food, 16);
            ItemStack before = s.food.copy();
            ItemStack result;
            s.completing = true;
            try {
                result = context(p, s, () -> EventHooks.onItemUseFinish(p, before, 0, s.food.finishUsingItem(p.level(), p)));
            } finally { s.completing = false; persist(p, s.food); }
            // Replace the persisted paid item with the callback's actual result before returning it.
            s.paid = false;
            s.food = ItemStack.EMPTY;
            persist(p, result);
            recover(p, s.grid);
            s.completed++;
            if (s.buff != null) {
                Retry retry = retry(s.data, s.buff);
                if (FoodBuffs.missing(p, s.buff.effects())) {
                    retry.failures++;
                    retry.next = p.level().getGameTime() + (retry.failures >= 3 ? 1200 : 100);
                    if (retry.failures >= 3) notice(p, "buff_failed");
                } else { retry.failures = 0; retry.next = 0; }
            }
            if (s.cancelRequested || !canStart(p)) { cancel(p, false); }
            else if (!s.batch()) { ACTIVE.remove(p.getUUID()); sync(p, s.data); }
            else if (p.getPersistentData().contains(ESCROW)) { cancel(p, true); }
            else advanceQueue(p, s);
        } else if (p.tickCount % 4 == 0) sync(p, s.data);
    }

    private static void advanceQueue(ServerPlayer p, Session s) {
        if (!s.batch()) return;
        if (!canStart(p)) { cancel(p, false); return; }
        // Bound failed starts per tick; an unavailable item never stalls later candidates.
        for (int attempt = 0; attempt < 8 && !s.queue.isEmpty(); attempt++) {
            AEItemKey key = s.queue.removeFirst();
            if (uneaten(p, key) && begin(p, s, key)) { sync(p, s.data); return; }
            if (s.cancelRequested) { cancel(p, false); return; }
            s.skipped++;
        }
        if (s.queue.isEmpty()) {
            ACTIVE.remove(p.getUUID());
            p.displayClientMessage(Component.translatable("gui.recursivecraft.feeding.finished", s.completed, s.skipped), true);
            sync(p, s.data);
        }
    }

    private static boolean begin(ServerPlayer p, Session s, AEItemKey key) {
        if (p.getPersistentData().contains(ESCROW)) return false;
        long count = s.grid.getStorageService().getCachedInventory().get(key);
        if (!allowed(p, s.data, key, count, s.buff != null)) return false;
        // Cached AE counts can lag another player's extraction in this same tick.
        if (AeStorageAccess.extractUnpowered(s.grid, key, s.data.feedReserve() + 1L, true,
                IActionSource.ofPlayer(p)) <= s.data.feedReserve()) return false;
        s.food = key.toStack(1);
        int duration;
        try {
            if (s.food.useOnRelease()) { s.food = ItemStack.EMPTY; return false; }
            s.duration = s.food.getUseDuration(p);
            s.remaining = s.duration;
            duration = context(p, s, () -> EventHooks.onItemUseStart(p, s.food, InteractionHand.OFF_HAND, s.duration));
        } catch (RuntimeException failure) {
            s.food = ItemStack.EMPTY;
            dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Food start callback failed for {}", key.getId(), failure);
            return false;
        }
        if (duration < 0 || s.food.isEmpty() || s.cancelRequested
                || AeStorageAccess.extractUnpowered(s.grid, key, 1, false, IActionSource.ofPlayer(p)) != 1) {
            s.food = ItemStack.EMPTY; return false;
        }
        s.paid = true;
        s.duration = s.remaining = Math.max(1, duration);
        persist(p, s.food);
        p.gameEvent(GameEvent.ITEM_INTERACT_START);
        return true;
    }

    private static <T> T context(ServerPlayer p, Session s, Supplier<T> action) {
        boolean nested = s.completing;
        s.completing = true;
        try { return ((FeedingUseContext)p).recursivecraft$withFood(s.food, s.remaining, action); }
        finally { s.completing = nested; }
    }

    private static void effects(ServerPlayer p, ItemStack stack, int count) {
        if (stack.isEmpty()) return;
        boolean drink = stack.getUseAnimation() == UseAnim.DRINK;
        if (!drink && stack.getUseAnimation() != UseAnim.EAT) return;
        float volume = drink ? 0.5F : 0.5F + 0.5F * p.getRandom().nextInt(2);
        float pitch = drink ? p.getRandom().nextFloat() * 0.1F + 0.9F
                : (p.getRandom().nextFloat() - p.getRandom().nextFloat()) * 0.2F + 1;
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), drink ? stack.getDrinkingSound() : stack.getEatingSound(),
                SoundSource.PLAYERS, volume, pitch);
        if (!drink) p.serverLevel().sendParticles(new ItemParticleOption(ParticleTypes.ITEM, stack),
                p.getX(), p.getEyeY() - 0.2, p.getZ(), count, 0.12, 0.08, 0.12, 0.02);
    }

    public static void cancel(ServerPlayer p, boolean notify) {
        Session s = ACTIVE.get(p.getUUID());
        if (s == null) return;
        if (s.completing) { s.cancelRequested = true; return; }
        ACTIVE.remove(p.getUUID());
        if (s.paid) {
            try { if (!s.food.isEmpty()) context(p, s, () -> { EventHooks.onUseItemStop(p, s.food, s.remaining); return null; }); }
            catch (RuntimeException failure) { dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Feeding stop callback failed", failure); }
            finally { persist(p, s.food); s.paid = false; }
        }
        recover(p, s.grid);
        if (notify) p.displayClientMessage(Component.translatable("gui.recursivecraft.feeding.stopped", s.completed), true);
        sync(p, s.data);
    }

    private static void persist(ServerPlayer p, ItemStack food) {
        if (food.isEmpty()) p.getPersistentData().remove(ESCROW);
        else p.getPersistentData().put(ESCROW, food.save(p.registryAccess()));
    }
    private static void recover(ServerPlayer p, IGrid grid) {
        if (!p.getPersistentData().contains(ESCROW)) return;
        ItemStack stack = ItemStack.parseOptional(p.registryAccess(), p.getPersistentData().getCompound(ESCROW));
        if (grid != null && AeNetworkLink.canAccess(p, grid)) {
            AEItemKey key = AEItemKey.of(stack);
            if (key != null) stack.shrink((int)AeStorageAccess.insertUnpowered(grid, key, stack.getCount(), false, IActionSource.ofPlayer(p)));
        }
        if (!stack.isEmpty() && p.isAlive()) p.getInventory().add(stack);
        // Full backpack and unavailable AE: retain the real remainder across save/relog, never drop or discard it.
        persist(p, stack);
    }
    public static void sync(ServerPlayer p, NetworkLinkerUpgradeData data) {
        Session s = ACTIVE.get(p.getUUID());
        PacketDistributor.sendToPlayer(p, new FeedingStatePayload(data.feedAvoidHarmful(), data.feedProtectRare(), data.feedReserve(),
                s != null && s.batch(), s == null ? ItemStack.EMPTY : s.food.copy(), s == null ? 0 : s.remaining,
                s == null ? 0 : s.duration, s == null ? 0 : s.completed, s == null || !s.batch() ? 0 : s.queue.size(),
                data.feedBuffEnabled(), data.feedTotemEnabled(), data.feedBuffRules(),
                data.feedBuffRules().stream().map(r -> buffStatus(p, data, r)).toList()));
    }
    public static void notice(ServerPlayer p, String key) { p.displayClientMessage(Component.translatable("gui.recursivecraft.feeding." + key), true); }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) cancel(p, false);
    }
    @SubscribeEvent public static void death(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) cancel(p, false);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone e) {
        if (e.getOriginal().getPersistentData().contains(ESCROW))
            e.getEntity().getPersistentData().put(ESCROW, e.getOriginal().getPersistentData().getCompound(ESCROW).copy());
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent e) {
        for (ServerPlayer p : e.getServer().getPlayerList().getPlayers()) cancel(p, false);
        ACTIVE.clear();
        RETRIES.clear();
    }
}
