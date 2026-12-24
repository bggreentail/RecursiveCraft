package dev.recursivecraft.integration.villager;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Routes built-in portable merchants and optional Easy Villagers assets. */
final class CombinedVillagerTradeIntegration implements VillagerTradeIntegration {
    private final VillagerTradeIntegration optional;
    private final VillagerTradeIntegration portable = new PortableMerchantTradeIntegration();

    CombinedVillagerTradeIntegration(VillagerTradeIntegration optional) {
        this.optional = optional;
    }

    @Override public boolean available() { return true; }
    @Override public boolean isVillager(ItemStack stack) {
        return portable.isVillager(stack) || optional.isVillager(stack);
    }
    @Override public VillagerProfile inspect(
            ItemStack stack, ServerLevel level, @Nullable ServerPlayer player) {
        return portable.isVillager(stack) ? portable.inspect(stack, level, player)
                : optional.inspect(stack, level, player);
    }
    @Override public TradeExecution execute(
            ItemStack stack, ServerLevel level, int offerIndex, @Nullable ServerPlayer player) {
        return portable.isVillager(stack) ? portable.execute(stack, level, offerIndex, player)
                : optional.execute(stack, level, offerIndex, player);
    }
    @Override public VillagerProfile inspectForOwner(
            ItemStack stack, ServerLevel level, @Nullable UUID owner) {
        return portable.isVillager(stack) ? portable.inspectForOwner(stack, level, owner)
                : optional.inspectForOwner(stack, level, owner);
    }
    @Override public TradeExecution executeForOwner(
            ItemStack stack, ServerLevel level, int offerIndex, @Nullable UUID owner) {
        return portable.isVillager(stack) ? portable.executeForOwner(stack, level, offerIndex, owner)
                : optional.executeForOwner(stack, level, offerIndex, owner);
    }
}
