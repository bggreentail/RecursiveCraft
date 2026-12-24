package dev.recursivecraft.integration.villager;

import dev.recursivecraft.content.PortableMerchantItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** Core trade implementation for captured piglins and wandering traders. */
final class PortableMerchantTradeIntegration implements VillagerTradeIntegration {
    private static final int PIGLIN_SAMPLES = 4_096;
    private static final Map<MinecraftServer, List<MerchantOffer>> PIGLIN_OFFERS =
            new WeakHashMap<>();

    @Override public boolean available() { return true; }

    @Override public boolean isVillager(ItemStack stack) {
        return stack.getItem() instanceof PortableMerchantItem;
    }

    @Override public VillagerProfile inspect(
            ItemStack stack, ServerLevel level, @Nullable ServerPlayer player) {
        if (!(stack.getItem() instanceof PortableMerchantItem item)) return empty();
        if (item.kind() == PortableMerchantItem.Kind.PIGLIN) {
            return new VillagerProfile(stack.getHoverName().getString(), "piglin_barter",
                    1, piglinOffers(level));
        }
        Entity entity = PortableMerchantItem.createEntity(stack, level);
        if (!(entity instanceof WanderingTrader trader)) return empty();
        try {
            return new VillagerProfile(trader.getDisplayName().getString(),
                    "wandering_trader", 1,
                    trader.getOffers().stream().map(MerchantOffer::copy).toList());
        } finally {
            trader.discard();
        }
    }

    @Override public TradeExecution execute(
            ItemStack stack, ServerLevel level, int offerIndex, @Nullable ServerPlayer player) {
        if (!(stack.getItem() instanceof PortableMerchantItem item)) {
            return TradeExecution.failure("invalid_villager");
        }
        if (item.kind() == PortableMerchantItem.Kind.PIGLIN) {
            List<MerchantOffer> offers = piglinOffers(level);
            return offerIndex < 0 || offerIndex >= offers.size()
                    ? TradeExecution.failure("offer_changed")
                    : TradeExecution.success(offers.get(offerIndex).assemble());
        }
        Entity entity = PortableMerchantItem.createEntity(stack, level);
        if (!(entity instanceof WanderingTrader trader)) {
            return TradeExecution.failure("invalid_villager");
        }
        try {
            if (offerIndex < 0 || offerIndex >= trader.getOffers().size()) {
                return TradeExecution.failure("offer_changed");
            }
            MerchantOffer offer = trader.getOffers().get(offerIndex);
            ItemStack output = offer.assemble();
            offer.resetUses();
            PortableMerchantItem.saveEntity(stack, trader);
            return TradeExecution.success(output);
        } finally {
            trader.discard();
        }
    }

    private static VillagerProfile empty() {
        return new VillagerProfile("", "", 0, List.of());
    }

    private static List<MerchantOffer> piglinOffers(ServerLevel level) {
        synchronized (PIGLIN_OFFERS) {
            return PIGLIN_OFFERS.computeIfAbsent(level.getServer(), ignored -> buildPiglinOffers(level));
        }
    }

    private static List<MerchantOffer> buildPiglinOffers(ServerLevel level) {
        Piglin piglin = EntityType.PIGLIN.create(level);
        if (piglin == null) return List.of();
        try {
            var table = level.getServer().reloadableRegistries()
                    .getLootTable(BuiltInLootTables.PIGLIN_BARTERING);
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, piglin)
                    .create(LootContextParamSets.PIGLIN_BARTER);
            List<AverageOutput> outputs = new ArrayList<>();
            for (long seed = 0; seed < PIGLIN_SAMPLES; seed++) {
                for (ItemStack generated : dev.recursivecraft.integration.spawner.LootRollContext.rollSeeded(
                        table,params,BuiltInLootTables.PIGLIN_BARTERING.location(),seed)) {
                    if (generated.isEmpty()) continue;
                    AverageOutput existing = outputs.stream().filter(value ->
                            ItemStack.isSameItemSameComponents(value.prototype, generated))
                            .findFirst().orElse(null);
                    if (existing == null) outputs.add(new AverageOutput(
                            generated.copyWithCount(1), generated.getCount(), 1));
                    else {
                        existing.total += generated.getCount();
                        existing.occurrences++;
                    }
                }
            }
            outputs.sort(Comparator.comparing(value ->
                    value.prototype.getHoverName().getString()));
            return outputs.stream().map(value -> {
                // A piglin barter always consumes exactly one ingot. Rarity decides
                // which result is selected, not how many ingots that individual
                // barter costs. Only merge the different stack sizes of the same
                // result into one representative output amount.
                int average = TradeMath.averageStackSize(
                        value.total, value.occurrences, value.prototype.getMaxStackSize());
                return new MerchantOffer(new ItemCost(Items.GOLD_INGOT, 1),
                        value.prototype.copyWithCount(average),
                        Integer.MAX_VALUE, 0, 0.0F);
            }).toList();
        } finally {
            piglin.discard();
        }
    }

    private static final class AverageOutput {
        private final ItemStack prototype;
        private long total;
        private long occurrences;
        private AverageOutput(ItemStack prototype, long total, long occurrences) {
            this.prototype = prototype;
            this.total = total;
            this.occurrences = occurrences;
        }
    }
}
