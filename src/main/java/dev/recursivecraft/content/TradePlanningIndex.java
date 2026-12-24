package dev.recursivecraft.content;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.ExternalRecipeSnapshot;
import java.util.*;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.trading.ItemCost;

/** Confined to one server-side planning request. Never stores prices, availability or counts. */
public final class TradePlanningIndex {
    private record Match(net.minecraft.core.Holder<Item> holder, DataComponentPredicate predicate, CraftResource representative) {}
    private static final class Bucket {
        final List<AEItemKey> keys = new ArrayList<>();
        final Map<Match,List<CraftResource>> matches = new HashMap<>();
    }
    private Map<Item,Bucket> buckets = Map.of();
    private int hits;
    private final Map<String,ExternalRecipeSnapshot> quotes = new HashMap<>();

    ExternalRecipeSnapshot quote(String signature, CraftResource output, int count,
            List<ExternalRecipeSnapshot.Ingredient> ingredients) {
        var old = quotes.get(signature);
        if (old != null && old.outputCount() == count && old.output().equals(output)
                && old.ingredients().equals(ingredients)) return old;
        var id = old == null ? VillagerTradeStationBlockEntity.idForSignature(signature) : old.id();
        var next = new ExternalRecipeSnapshot(id, "recursivecraft:trade", output, count, ingredients);
        if (old != null || quotes.size() < 2048) quotes.put(signature, next);
        return next;
    }

    // Take an ordered snapshot even on refresh. An inventory revision alone cannot
    // distinguish an isolated order or a change in the first 64 matching variants.
    void refresh(Iterable<AEItemKey> keys, Set<Item> requested) {
        Map<Item,Bucket> next = new IdentityHashMap<>();
        for (AEItemKey key : keys) {
            if (!requested.contains(key.getItem())) continue;
            next.computeIfAbsent(key.getItem(), ignored -> new Bucket()).keys.add(key);
        }
        next.replaceAll((item, bucket) -> {
            Bucket prior = buckets.get(item);
            return prior != null && prior.keys.equals(bucket.keys) ? prior : bucket;
        });
        buckets = next;
        hits = 0;
    }

    int hits() { return hits; }

    ExternalRecipeSnapshot.Ingredient ingredient(ItemCost cost, int amount) {
        CraftResource representative = CraftResource.item(cost.itemStack());
        Bucket bucket = buckets.get(cost.item().value());
        if (bucket == null)
            return representative == null ? null : new ExternalRecipeSnapshot.Ingredient(
                    List.of(representative), Math.max(1, amount), 1);
        Match key = new Match(cost.item(), cost.components(), representative);
        var alternatives = bucket.matches.get(key);
        if (alternatives == null) {
            var ordered = new LinkedHashSet<CraftResource>();
            if (representative != null) ordered.add(representative);
            int matched = 0;
            for (var candidate : bucket.keys) {
                var stack = candidate.toStack();
                if (!cost.test(stack)) continue;
                var value = CraftResource.item(stack);
                if (value == null) continue;
                ordered.add(value);
                // The previous stream applied limit before distinct.
                if (++matched == 64) break;
            }
            alternatives = List.copyOf(ordered);
            if (bucket.matches.size() < 128) bucket.matches.put(key, alternatives);
        } else hits++;
        return alternatives.isEmpty() ? null : new ExternalRecipeSnapshot.Ingredient(
                alternatives, Math.max(1, amount), 1);
    }
}
