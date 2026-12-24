package dev.recursivecraft.runtime;

import dev.recursivecraft.network.SearchPayloads;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keeps the AE virtual food query backed by authoritative server statistics. */
public final class UneatenFoodSyncService {
    private UneatenFoodSyncService() {
    }

    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        List<String> eaten = BuiltInRegistries.ITEM.stream()
                .filter(item -> item.getDefaultInstance().getFoodProperties(player) != null)
                .filter(item -> FeedingHistory.hasEaten(player, item.getDefaultInstance()))
                .map(item -> BuiltInRegistries.ITEM.getKey(item).toString())
                .toList();
        PacketDistributor.sendToPlayer(player, new SearchPayloads.EatenFoods(true, eaten));
    }

    public static void onUseFinished(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItem();
        if (stack.getFoodProperties(player) == null) return;
        PacketDistributor.sendToPlayer(player, new SearchPayloads.EatenFoods(false,
                List.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())));
    }
}
