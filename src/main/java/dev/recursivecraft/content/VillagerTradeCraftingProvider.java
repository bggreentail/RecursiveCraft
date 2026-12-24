package dev.recursivecraft.content;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import java.util.List;

/** Publishes villager offers only to AE2's native crafting service. */
final class VillagerTradeCraftingProvider implements ICraftingProvider {
    private final VillagerTradeStationBlockEntity station;
    private final VillagerTradePushBudget pushBudget = new VillagerTradePushBudget();
    private volatile List<IPatternDetails> patterns = List.of();

    VillagerTradeCraftingProvider(VillagerTradeStationBlockEntity station) {
        this.station = station;
    }

    void rebuild(List<VillagerTradeStationBlockEntity.TradeEntry> entries, int revision) {
        patterns = entries.stream().map(entry -> (IPatternDetails) new VillagerTradePattern(
                entry.villagerId(), entry.offerIndex(), entry.villagerName(), entry.offer()))
                .distinct()
                .toList();
    }

    @Override public List<IPatternDetails> getAvailablePatterns() {
        return station.isProviderLeader() ? patterns : List.of();
    }

    /** Villager purchases are an explicit last resort behind every player pattern. */
    @Override public int getPatternPriority() { return -1_000_000; }

    @Override public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
        // AE can push several processing patterns in one CPU tick. Each trade
        // reconstructs and saves a villager, so bound attempts before doing any work.
        return details instanceof VillagerTradePattern pattern
                && pushBudget.tryAcquire(station.patternGameTime())
                && station.executePattern(pattern);
    }

    @Override public boolean isBusy() {
        return pushBudget.isBusy(station.patternGameTime());
    }
}
