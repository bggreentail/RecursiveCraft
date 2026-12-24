package dev.recursivecraft.runtime;

import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.*;
import java.util.*;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.*;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Last death-event fallback, after native hands and other cancellable resurrection handlers. */
@EventBusSubscriber(modid = "recursivecraft")
public final class AutoTotemService {
    private static final String ESCROW = "recursivecraft_totem_refund";
    private static final Set<UUID> GUARD = new HashSet<>();
    private AutoTotemService() { }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || p.isSpectator() || p.isCreative()
                || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY) || p.getPersistentData().contains(ESCROW)
                || !GUARD.add(p.getUUID())) return;
        try {
            for (var handle : NetworkLinkerAccess.all(p)) {
                var data = NetworkLinkerUpgradeRuntime.get(p, handle.stack());
                if (!data.has(NetworkLinkerUpgradeData.Upgrade.FEEDING) || !data.feedTotemEnabled()) continue;
                var network = MachineNetworkCache.resolve(p.server, handle.stack()).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(p, network.grid())) continue;
                var key = AEItemKey.of(Items.TOTEM_OF_UNDYING);
                if (AeStorageAccess.extractUnpowered(network.grid(), key, 1, false, IActionSource.ofPlayer(p)) != 1) continue;
                var totem = key.toStack(1);
                p.getPersistentData().put(ESCROW, totem.save(p.registryAccess()));
                if (!CommonHooks.onLivingUseTotem(p, event.getSource(), totem, InteractionHand.OFF_HAND)) {
                    refund(p, network.grid()); return;
                }
                // Mirror the 1.21.1 native outcome; do not invoke the native check a second time,
                // which would reroll or reconsume other mods' HEAD death-protection hooks.
                p.setHealth(1F);
                p.getPersistentData().remove(ESCROW);
                event.setCanceled(true);
                p.removeEffectsCuredBy(EffectCures.PROTECTED_BY_TOTEM);
                p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 900, 1));
                p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, 1));
                p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 800, 0));
                p.awardStat(Stats.ITEM_USED.get(Items.TOTEM_OF_UNDYING), 1);
                CriteriaTriggers.USED_TOTEM.trigger(p, totem);
                p.gameEvent(GameEvent.ITEM_INTERACT_FINISH);
                p.level().broadcastEntityEvent(p, (byte)35);
                return;
            }
        } catch (RuntimeException failure) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Remote totem callback failed for {}", p.getUUID(), failure);
            if (p.getPersistentData().contains(ESCROW)) refund(p, null);
        } finally { GUARD.remove(p.getUUID()); }
    }
    private static void refund(ServerPlayer p, appeng.api.networking.IGrid grid) {
        var stack = ItemStack.parseOptional(p.registryAccess(), p.getPersistentData().getCompound(ESCROW));
        if (grid != null && AeNetworkLink.canAccess(p, grid))
            stack.shrink((int)AeStorageAccess.insertUnpowered(grid, AEItemKey.of(stack), stack.getCount(), false, IActionSource.ofPlayer(p)));
        if (!stack.isEmpty()) p.getInventory().add(stack);
        if (stack.isEmpty()) p.getPersistentData().remove(ESCROW);
        else p.getPersistentData().put(ESCROW, stack.save(p.registryAccess()));
    }
    public static void recover(ServerPlayer p) {
        if (p.isAlive() && p.getPersistentData().contains(ESCROW) && !GUARD.contains(p.getUUID())) refund(p, null);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal().getPersistentData().contains(ESCROW))
            event.getEntity().getPersistentData().put(ESCROW, event.getOriginal().getPersistentData().getCompound(ESCROW).copy());
    }
}
