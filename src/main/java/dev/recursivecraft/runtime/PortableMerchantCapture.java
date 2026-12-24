package dev.recursivecraft.runtime;

import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.PortableMerchantItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Sneak-interaction capture matching Easy Villagers' portable-entity workflow. */
public final class PortableMerchantCapture {
    private PortableMerchantCapture() { }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isShiftKeyDown()) return;
        Entity target = event.getTarget();
        PortableMerchantItem item = target instanceof Piglin
                ? ModContent.PORTABLE_PIGLIN.get()
                : target instanceof WanderingTrader
                ? ModContent.PORTABLE_WANDERING_TRADER.get() : null;
        if (item == null || !target.isAlive()) return;
        ItemStack captured = PortableMerchantItem.capture(item, target);
        if (captured.isEmpty()) return;
        target.discard();
        if (player.getItemInHand(event.getHand()).isEmpty()) {
            player.setItemInHand(event.getHand(), captured);
        } else if (!player.getInventory().add(captured)) {
            player.drop(captured, false);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.merchant_captured", captured.getHoverName()), true);
    }
}
