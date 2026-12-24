package dev.recursivecraft.content;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Optional integrations implement this without exposing their classes to the linker. */
public interface ConnectorBindable {
    default boolean unbindConnector(ServerPlayer player){return false;}
    boolean bindConnector(ServerPlayer player, ItemStack connector);
}
