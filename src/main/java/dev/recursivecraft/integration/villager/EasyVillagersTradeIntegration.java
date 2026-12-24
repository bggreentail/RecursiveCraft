package dev.recursivecraft.integration.villager;

import de.maxhenkel.easyvillagers.datacomponents.VillagerData;
import de.maxhenkel.easyvillagers.entity.EasyVillagerEntity;
import de.maxhenkel.easyvillagers.items.ModItems;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;

/** Direct implementation kept behind {@link VillagerTradeIntegration}'s optional loader. */
public final class EasyVillagersTradeIntegration implements VillagerTradeIntegration {
    public EasyVillagersTradeIntegration() { }

    @Override public boolean available() { return true; }

    @Override
    public boolean isVillager(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ModItems.VILLAGER.get());
    }

    @Override
    public VillagerProfile inspect(
            ItemStack stack, ServerLevel level, @Nullable ServerPlayer player) {
        if (!isVillager(stack)) return new VillagerProfile("", "", 0, List.of());
        TradeVillagerEntity villager = createTradeVillager(stack, level);
        Pricing pricing = applyPricing(villager, player);
        var data = villager.getVillagerData();
        String profession = BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession()).toString();
        return new VillagerProfile(
                villager.getAdvancedName().getString(), profession, data.getLevel(),
                villager.getOffers().stream().map(MerchantOffer::copy).toList(),
                pricing.reputation(), pricing.heroLevel());
    }

    @Override
    public VillagerProfile inspectForOwner(
            ItemStack stack, ServerLevel level, @Nullable UUID owner) {
        if (!isVillager(stack)) return new VillagerProfile("", "", 0, List.of());
        TradeVillagerEntity villager = createTradeVillager(stack, level);
        Pricing pricing = applyOwnerPricing(villager, level, owner);
        var data = villager.getVillagerData();
        String profession = BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession()).toString();
        return new VillagerProfile(
                villager.getAdvancedName().getString(), profession, data.getLevel(),
                villager.getOffers().stream().map(MerchantOffer::copy).toList(),
                pricing.reputation(), pricing.heroLevel());
    }

    @Override
    public TradeExecution execute(
            ItemStack stack, ServerLevel level, int offerIndex,
            @Nullable ServerPlayer player) {
        if (!isVillager(stack)) return TradeExecution.failure("invalid_villager");
        TradeVillagerEntity villager = createTradeVillager(stack, level);
        applyPricing(villager, player);
        if (offerIndex < 0 || offerIndex >= villager.getOffers().size()) {
            return TradeExecution.failure("offer_changed");
        }
        MerchantOffer offer = villager.getOffers().get(offerIndex);
        ItemStack output = offer.assemble();

        // Villagers in ME never run out or wait for a restock. Their XP and normal
        // profession levels still advance and newly unlocked offers are generated.
        offer.resetUses();
        villager.setVillagerXp(villager.getVillagerXp() + Math.max(0, offer.getXp()));
        while (net.minecraft.world.entity.npc.VillagerData.canLevelUp(
                villager.getVillagerData().getLevel())
                && villager.getVillagerXp() >= net.minecraft.world.entity.npc.VillagerData
                        .getMaxXpPerLevel(villager.getVillagerData().getLevel())) {
            villager.setVillagerData(villager.getVillagerData().setLevel(
                    villager.getVillagerData().getLevel() + 1));
            villager.unlockCurrentLevelOffers();
        }
        VillagerData.applyToItem(stack, villager);
        return TradeExecution.success(output);
    }

    @Override
    public TradeExecution executeForOwner(
            ItemStack stack, ServerLevel level, int offerIndex, @Nullable UUID owner) {
        if (!isVillager(stack)) return TradeExecution.failure("invalid_villager");
        TradeVillagerEntity villager = createTradeVillager(stack, level);
        applyOwnerPricing(villager, level, owner);
        if (offerIndex < 0 || offerIndex >= villager.getOffers().size()) {
            return TradeExecution.failure("offer_changed");
        }
        MerchantOffer offer = villager.getOffers().get(offerIndex);
        ItemStack output = offer.assemble();

        offer.resetUses();
        villager.setVillagerXp(villager.getVillagerXp() + Math.max(0, offer.getXp()));
        while (net.minecraft.world.entity.npc.VillagerData.canLevelUp(
                villager.getVillagerData().getLevel())
                && villager.getVillagerXp() >= net.minecraft.world.entity.npc.VillagerData
                        .getMaxXpPerLevel(villager.getVillagerData().getLevel())) {
            villager.setVillagerData(villager.getVillagerData().setLevel(
                    villager.getVillagerData().getLevel() + 1));
            villager.unlockCurrentLevelOffers();
        }
        VillagerData.applyToItem(stack, villager);
        return TradeExecution.success(output);
    }

    /**
     * Mirrors vanilla Villager#updateSpecialPrices. A null player deliberately uses
     * Easy Villagers' configured network-wide reputation so AE patterns remain stable.
     */
    private static Pricing applyPricing(
            TradeVillagerEntity villager, @Nullable ServerPlayer player) {
        villager.getOffers().forEach(MerchantOffer::resetSpecialPriceDiff);
        if (player == null) {
            villager.recalculateOffers();
            return new Pricing(EasyVillagerEntity.getReputation(villager), 0);
        }

        int reputation = villager.getPlayerReputation(player);
        if (reputation != 0) {
            for (MerchantOffer offer : villager.getOffers()) {
                offer.addToSpecialPriceDiff(-Mth.floor(
                        reputation * offer.getPriceMultiplier()));
            }
        }
        int heroLevel = 0;
        var hero = player.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        if (hero != null) {
            heroLevel = hero.getAmplifier() + 1;
            double multiplier = 0.3D + 0.0625D * hero.getAmplifier();
            for (MerchantOffer offer : villager.getOffers()) {
                int discount = (int) Math.floor(
                        multiplier * offer.getBaseCostA().getCount());
                offer.addToSpecialPriceDiff(-Math.max(discount, 1));
            }
        }
        return new Pricing(reputation, heroLevel);
    }

    /**
     * Applies the trade station owner's discounts. Reputation is read from the
     * villager's gossip data (keyed by the owner UUID) and, when the owner is online,
     * their Hero of the Village effect is applied on top.
     */
    private static Pricing applyOwnerPricing(
            TradeVillagerEntity villager, ServerLevel level, @Nullable UUID owner) {
        villager.getOffers().forEach(MerchantOffer::resetSpecialPriceDiff);
        if (owner == null) {
            villager.recalculateOffers();
            return new Pricing(EasyVillagerEntity.getReputation(villager), 0);
        }

        int reputation = de.maxhenkel.easyvillagers.Main.SERVER_CONFIG.universalReputation.get()
                ? EasyVillagerEntity.getUniversalReputation(villager)
                : villager.getGossips().getReputation(owner, gossipType -> true);
        if (reputation != 0) {
            for (MerchantOffer offer : villager.getOffers()) {
                offer.addToSpecialPriceDiff(-Mth.floor(
                        reputation * offer.getPriceMultiplier()));
            }
        }

        int heroLevel = 0;
        ServerPlayer ownerPlayer = level.getServer().getPlayerList().getPlayer(owner);
        if (ownerPlayer != null) {
            var hero = ownerPlayer.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
            if (hero != null) {
                heroLevel = hero.getAmplifier() + 1;
                double multiplier = 0.3D + 0.0625D * hero.getAmplifier();
                for (MerchantOffer offer : villager.getOffers()) {
                    int discount = (int) Math.floor(
                            multiplier * offer.getBaseCostA().getCount());
                    offer.addToSpecialPriceDiff(-Math.max(discount, 1));
                }
            }
        }
        return new Pricing(reputation, heroLevel);
    }

    private static TradeVillagerEntity createTradeVillager(ItemStack stack, ServerLevel level) {
        EasyVillagerEntity original = VillagerData.createEasyVillager(stack, level);
        CompoundTag data = new CompoundTag();
        original.addAdditionalSaveData(data);
        TradeVillagerEntity result = new TradeVillagerEntity(level);
        result.readAdditionalSaveData(data);
        if (original.hasCustomName()) result.setCustomName(original.getCustomName());
        return result;
    }

    private static final class TradeVillagerEntity extends EasyVillagerEntity {
        private TradeVillagerEntity(ServerLevel level) {
            super(EntityType.VILLAGER, level);
        }

        private void unlockCurrentLevelOffers() { super.updateTrades(); }
    }

    private record Pricing(int reputation, int heroLevel) { }
}
