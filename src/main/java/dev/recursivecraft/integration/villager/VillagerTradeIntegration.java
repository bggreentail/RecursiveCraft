package dev.recursivecraft.integration.villager;

import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.fml.ModList;

/** Optional boundary around Easy Villagers. Core trade-station classes never link its types. */
public interface VillagerTradeIntegration {
    VillagerTradeIntegration INSTANCE = load();

    boolean available();

    boolean isVillager(ItemStack stack);

    default VillagerProfile inspect(ItemStack stack, ServerLevel level) {
        return inspect(stack, level, null);
    }

    VillagerProfile inspect(ItemStack stack, ServerLevel level, @Nullable ServerPlayer player);

    default TradeExecution execute(ItemStack stack, ServerLevel level, int offerIndex) {
        return execute(stack, level, offerIndex, null);
    }

    TradeExecution execute(
            ItemStack stack, ServerLevel level, int offerIndex, @Nullable ServerPlayer player);

    /**
     * Inspects a villager using the trade station owner's discounts instead of the
     * player currently viewing the station. Used to encode AE patterns, which are
     * player-agnostic and therefore price against the station owner.
     */
    default VillagerProfile inspectForOwner(
            ItemStack stack, ServerLevel level, @Nullable UUID owner) {
        return inspect(stack, level, null);
    }

    default TradeExecution executeForOwner(
            ItemStack stack, ServerLevel level, int offerIndex, @Nullable UUID owner) {
        return execute(stack, level, offerIndex, null);
    }

    private static VillagerTradeIntegration load() {
        VillagerTradeIntegration optional = Missing.INSTANCE;
        if (ModList.get().isLoaded("easy_villagers")) {
            try {
                Class<?> type = Class.forName(
                        "dev.recursivecraft.integration.villager.EasyVillagersTradeIntegration");
                optional = (VillagerTradeIntegration) type.getConstructor().newInstance();
            } catch (ReflectiveOperationException | LinkageError ignored) {
                optional = Missing.INSTANCE;
            }
        }
        return new CombinedVillagerTradeIntegration(optional);
    }

    record VillagerProfile(
            String name, String profession, int level, List<MerchantOffer> offers,
            int reputation, int heroLevel) {
        public VillagerProfile(
                String name, String profession, int level, List<MerchantOffer> offers) {
            this(name, profession, level, offers, 0, 0);
        }

        public VillagerProfile {
            offers = offers.stream().map(MerchantOffer::copy).toList();
        }
    }

    record TradeExecution(boolean success, ItemStack output, String error) {
        public TradeExecution {
            output = output.copy();
            error = error == null ? "" : error;
        }

        public static TradeExecution success(ItemStack output) {
            return new TradeExecution(true, output, "");
        }

        public static TradeExecution failure(String error) {
            return new TradeExecution(false, ItemStack.EMPTY, error);
        }
    }

    enum Missing implements VillagerTradeIntegration {
        INSTANCE;

        @Override public boolean available() { return false; }
        @Override public boolean isVillager(ItemStack stack) { return false; }
        @Override public VillagerProfile inspect(
                ItemStack stack, ServerLevel level, @Nullable ServerPlayer player) {
            return new VillagerProfile("", "", 0, List.of());
        }
        @Override public TradeExecution execute(
                ItemStack stack, ServerLevel level, int offerIndex,
                @Nullable ServerPlayer player) {
            return TradeExecution.failure("missing_dependency");
        }
    }
}
