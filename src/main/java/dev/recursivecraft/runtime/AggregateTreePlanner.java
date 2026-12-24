package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Trial aggregate planner: merges demand per resource, settles one producer per resource in
 * descending derivation-level order (consumers before producers — the same shape as the offline
 * reference solver that reaches the reference tool's coverage), and then <b>materialises the same
 * {@code Node} tree</b> the UI already renders. The tree view, the recipe chooser and the
 * material/alternative chooser therefore keep working unchanged.
 *
 * <p>The <b>level cut</b> is what lets this terminate without cycles: only routes whose every chosen
 * alternative sits at a strictly smaller derivation level than the recipe's output are used, so the
 * consumed subgraph is acyclic by construction and grounded in stock/raw materials. A resource that
 * can only be reached through a cycle is reported as a missing material (and left undecided) instead
 * of being looped on — that is the "hand the decision back to the player" case.
 *
 * <p>Player pins are honoured as constraints: {@code recipeOverrides} (resource → recipe),
 * {@code ingredientOverrides} (ingredient key → material) and {@code prunedResources}.
 */
final class AggregateTreePlanner {

    private static final long MAX_UNITS = Long.MAX_VALUE / 4;
    /** Bounded display tree: identical subtrees are shared and expansion stops past this budget. */
    private static final long NODE_BUDGET = 20_000L;

    private AggregateTreePlanner() {
    }

    static RecipeTreePlanner.Result plan(RecipeTreePlanner host, CraftResource target, long amount) {
        Map<CraftResource, List<RecipeSpec<CraftResource>>> catalog = host.catalog();
        if (!host.derivable(target)) return null;
        Map<CraftResource, ResourceLocation> recipePins = host.recipeChoices();
        Map<String, CraftResource> ingredientPins = host.ingredientChoices();

        // ---- reachable slice: only level-decreasing (grounded) routes are followed ----
        List<CraftResource> order = new ArrayList<>();
        Set<CraftResource> seen = new HashSet<>();
        ArrayDeque<CraftResource> pending = new ArrayDeque<>();
        seen.add(target);
        pending.add(target);
        while (!pending.isEmpty()) {
            CraftResource resource = pending.poll();
            order.add(resource);
            int resourceRank = host.rankOf(resource);
            for (RecipeSpec<CraftResource> recipe : catalog.getOrDefault(resource, List.of())) {
                if (!grounded(host, recipe, resourceRank, ingredientPins)) continue;
                for (RecipeSpec.IngredientSpec<CraftResource> ingredient : recipe.ingredients()) {
                    for (CraftResource alternative : ingredient.alternatives()) {
                        if (host.rankOf(alternative) >= resourceRank) continue;
                        if (seen.add(alternative)) pending.add(alternative);
                    }
                }
            }
        }
        // A saved preference the level cut cannot honour (for example a route that closes a cycle) is a
        // job for the search engine. Only preferences on resources this request actually reaches matter;
        // unrelated saved entries must not disable the aggregate for every other request.
        for (Map.Entry<CraftResource, ResourceLocation> entry : recipePins.entrySet()) {
            if (!seen.contains(entry.getKey())) continue;
            RecipeSpec<CraftResource> pinned = null;
            for (RecipeSpec<CraftResource> recipe : catalog.getOrDefault(entry.getKey(), List.of()))
                if (recipe.id().equals(entry.getValue().toString())) { pinned = recipe; break; }
            if (pinned == null || !grounded(host, pinned, host.rankOf(entry.getKey()), ingredientPins))
                return null;
        }
        order.sort(Comparator.comparingInt(host::rankOf).reversed());

        // ---- unit-cost dual, computed once over the slice in ascending level order ----
        // Inputs always sit at a strictly smaller level, so their cost is already known when a
        // resource is priced. Raw/stocked resources cost nothing; a slot prices its cheapest usable
        // alternative. Crafting one batch adds 1, mirroring the search's cost semantics.
        Map<CraftResource, Long> unitCost = new HashMap<>();
        List<CraftResource> ascending = new ArrayList<>(order);
        ascending.sort(Comparator.comparingInt(host::rankOf));
        for (CraftResource resource : ascending) {
            int resourceRank = host.rankOf(resource);
            if (resourceRank <= 0) {
                unitCost.put(resource, 0L);
                continue;
            }
            long best = Long.MAX_VALUE;
            for (RecipeSpec<CraftResource> recipe : catalog.getOrDefault(resource, List.of())) {
                if (!grounded(host, recipe, resourceRank, ingredientPins)) continue;
                long batch = 1L;
                boolean usable = true;
                for (RecipeSpec.IngredientSpec<CraftResource> ingredient : recipe.ingredients()) {
                    long cheapest = slotCost(host, ingredient, resourceRank, unitCost, ingredientPins);
                    if (cheapest == Long.MAX_VALUE) {
                        usable = false;
                        break;
                    }
                    batch = add(batch, cheapest);
                }
                if (!usable) continue;
                long per = Math.max(1L, recipe.outputCount());
                best = Math.min(best, ceilDiv(batch, per));
            }
            if (best != Long.MAX_VALUE) unitCost.put(resource, best);
        }

        // ---- sweep in descending level order: every resource is settled once ----
        Map<CraftResource, Long> need = new HashMap<>();
        Map<CraftResource, Long> stockPool = new HashMap<>(host.baseStock());
        Set<CraftResource> excluded = host.excludedResources();
        Map<RecipeSpec<CraftResource>, long[]> runs = new LinkedHashMap<>();
        Map<CraftResource, RecipeSpec<CraftResource>> chosen = new HashMap<>();
        Map<RecipeSpec<CraftResource>, List<CraftResource>> pickedPerRecipe = new LinkedHashMap<>();
        Set<CraftResource> undecided = new LinkedHashSet<>();
        Map<CraftResource, Long> missing = new LinkedHashMap<>();

        need.put(target, amount);
        for (CraftResource resource : order) {
            long remaining = need.getOrDefault(resource, 0L);
            if (remaining <= 0) continue;
            if (!resource.equals(target)) {
                long available = Math.max(0L, stockPool.getOrDefault(resource, 0L));
                long taken = Math.min(available, remaining);
                if (taken > 0) {
                    stockPool.put(resource, available - taken);
                    remaining -= taken;
                }
            }
            if (remaining <= 0) {
                need.put(resource, 0L);
                continue;
            }
            int resourceRank = host.rankOf(resource);
            RecipeSpec<CraftResource> producer = excluded.contains(resource) ? null
                    : picked(host, catalog.getOrDefault(resource, List.of()), recipePins.get(resource),
                             resourceRank, unitCost, ingredientPins);
            if (producer == null) {
                // Cycle-only or excluded: stock is the only source, so report it and move on.
                undecided.add(resource);
                missing.merge(resource, remaining, AggregateTreePlanner::add);
                need.put(resource, 0L);
                continue;
            }
            List<CraftResource> picked = new ArrayList<>(producer.ingredients().size());
            for (RecipeSpec.IngredientSpec<CraftResource> ingredient : producer.ingredients()) {
                CraftResource pinned = pinnedMaterial(ingredientPins, ingredient);
                CraftResource choice;
                if (pinned != null) {
                    // The player asked for this material; if the level cut forbids it the search engine
                    // must handle the request rather than this planner swapping in something else.
                    if (host.rankOf(pinned) >= resourceRank) return null;
                    choice = pinned;
                } else {
                    choice = lowestRank(host, ingredient, resourceRank, unitCost);
                }
                picked.add(choice);
            }
            long perRun = Math.max(1L, producer.outputCount());
            long count = ceilDiv(remaining, perRun);
            runs.computeIfAbsent(producer, ignored -> new long[1])[0] =
                    add(runs.get(producer)[0], count);
            chosen.put(resource, producer);
            pickedPerRecipe.put(producer, picked);
            need.put(resource, 0L);
            for (int index = 0; index < producer.ingredients().size(); index++) {
                RecipeSpec.IngredientSpec<CraftResource> ingredient = producer.ingredients().get(index);
                CraftResource choice = picked.get(index);
                if (choice == null) continue;
                long uses = Math.max(1L, ingredient.usesFor(choice));
                long units = ceilDiv(multiply(count, ingredient.amount()), uses);
                need.merge(choice, units, AggregateTreePlanner::add);
            }
        }

        // ---- materialise the tree and the step list ----
        Map<CraftResource, Long> initialStock = host.baseStock();
        RecipeTreePlanner.Node root = materialize(host, target, amount, "", List.of(), initialStock,
                chosen, pickedPerRecipe, undecided, ingredientPins, new HashSet<>(),
                new HashMap<>(), new long[] {NODE_BUDGET}, 0);
        List<RecipeTreePlanner.SelectedStep> steps = new ArrayList<>(runs.size());
        for (Map.Entry<RecipeSpec<CraftResource>, long[]> entry : runs.entrySet()) {
            RecipeSpec<CraftResource> recipe = entry.getKey();
            long count = entry.getValue()[0];
            steps.add(new RecipeTreePlanner.SelectedStep(recipe.id(), recipe.output(), count,
                    multiply(count, recipe.outputCount()),
                    pickedPerRecipe.getOrDefault(recipe, List.of())));
        }
        boolean closed = missing.isEmpty();
        String stopReason = closed ? "" : "aggregate_missing";
        return new RecipeTreePlanner.Result(closed, closed, Map.copyOf(missing), List.copyOf(steps),
                root, stopReason);
    }

    // ---- level cut helpers ----------------------------------------------------

    /** A recipe is usable only when every slot can be filled below its output's level. */
    private static boolean grounded(RecipeTreePlanner host, RecipeSpec<CraftResource> recipe,
            int outputRank, Map<String, CraftResource> pins) {
        for (RecipeSpec.IngredientSpec<CraftResource> ingredient : recipe.ingredients()) {
            CraftResource pin = pinnedMaterial(pins, ingredient);
            if (pin != null) {
                if (host.rankOf(pin) >= outputRank) return false;
                continue;
            }
            boolean ok = false;
            for (CraftResource alternative : ingredient.alternatives()) {
                if (host.rankOf(alternative) < outputRank) {
                    ok = true;
                    break;
                }
            }
            if (!ok) return false;
        }
        return true;
    }

    /** Cost of a slot: the pinned material when the player pinned one, else the cheapest usable one. */
    private static long slotCost(RecipeTreePlanner host,
            RecipeSpec.IngredientSpec<CraftResource> ingredient, int outputRank,
            Map<CraftResource, Long> unitCost, Map<String, CraftResource> pins) {
        CraftResource pin = pinnedMaterial(pins, ingredient);
        if (pin != null) {
            if (host.rankOf(pin) >= outputRank) return Long.MAX_VALUE;
            Long cost = unitCost.get(pin);
            if (cost == null) return Long.MAX_VALUE;
            return multiply(ceilDiv(ingredient.amount(), Math.max(1L, ingredient.usesFor(pin))), cost);
        }
        long cheapest = Long.MAX_VALUE;
        for (CraftResource alternative : ingredient.alternatives()) {
            if (host.rankOf(alternative) >= outputRank) continue;
            Long cost = unitCost.get(alternative);
            if (cost == null) continue;
            long uses = Math.max(1L, ingredient.usesFor(alternative));
            cheapest = Math.min(cheapest, multiply(ceilDiv(ingredient.amount(), uses), cost));
        }
        return cheapest;
    }

    private static RecipeSpec<CraftResource> picked(RecipeTreePlanner host,
            List<RecipeSpec<CraftResource>> producers, ResourceLocation pin, int resourceRank,
            Map<CraftResource, Long> unitCost, Map<String, CraftResource> ingredientPins) {
        if (pin != null) {
            for (RecipeSpec<CraftResource> recipe : producers)
                if (recipe.id().equals(pin.toString())) return recipe;
        }
        RecipeSpec<CraftResource> best = null;
        long bestCost = Long.MAX_VALUE;
        for (RecipeSpec<CraftResource> recipe : producers) {
            if (!grounded(host, recipe, resourceRank, ingredientPins)) continue;
            long cost = batchCost(host, recipe, resourceRank, unitCost, ingredientPins);
            if (cost < bestCost || (cost == bestCost
                    && (best == null || recipe.id().compareTo(best.id()) < 0))) {
                best = recipe;
                bestCost = cost;
            }
        }
        return best;
    }

    /** Estimated cost of one batch: 1 plus the cheapest usable alternative of every slot. */
    private static long batchCost(RecipeTreePlanner host, RecipeSpec<CraftResource> recipe,
            int outputRank, Map<CraftResource, Long> unitCost, Map<String, CraftResource> pins) {
        long batch = 1L;
        for (RecipeSpec.IngredientSpec<CraftResource> ingredient : recipe.ingredients()) {
            long cheapest = slotCost(host, ingredient, outputRank, unitCost, pins);
            if (cheapest == Long.MAX_VALUE) return Long.MAX_VALUE;
            batch = add(batch, cheapest);
        }
        return batch;
    }

    private static CraftResource pinnedMaterial(Map<String, CraftResource> pins,
            RecipeSpec.IngredientSpec<CraftResource> ingredient) {
        CraftResource pick = pins.get(RecipeTreePlanner.ingredientKey(ingredient.alternatives()));
        return pick != null && ingredient.alternatives().contains(pick) ? pick : null;
    }

    /** Lowest-level alternative below the cut; null when the slot cannot be filled that way. */
    private static CraftResource lowestRank(RecipeTreePlanner host,
            RecipeSpec.IngredientSpec<CraftResource> ingredient, int outputRank,
            Map<CraftResource, Long> unitCost) {
        CraftResource best = null;
        long bestCost = Long.MAX_VALUE;
        int bestRank = Integer.MAX_VALUE;
        for (CraftResource alternative : ingredient.alternatives()) {
            int rank = host.rankOf(alternative);
            if (rank >= outputRank) continue;
            long cost = unitCost.getOrDefault(alternative, Long.MAX_VALUE);
            if (cost < bestCost || (cost == bestCost && rank < bestRank)
                    || (cost == bestCost && rank == bestRank
                        && (best == null || alternative.wire().compareTo(best.wire()) < 0))) {
                best = alternative;
                bestCost = cost;
                bestRank = rank;
            }
        }
        return best;
    }

    // ---- tree materialisation -------------------------------------------------

    private static RecipeTreePlanner.Node materialize(RecipeTreePlanner host, CraftResource resource,
            long required, String incomingKey, List<CraftResource> incomingAlternatives,
            Map<CraftResource, Long> stock,
            Map<CraftResource, RecipeSpec<CraftResource>> chosen,
            Map<RecipeSpec<CraftResource>, List<CraftResource>> pickedPerRecipe,
            Set<CraftResource> undecided, Map<String, CraftResource> ingredientPins,
            Set<CraftResource> visiting, Map<String, RecipeTreePlanner.Node> memo, long[] budget,
            int depth) {
        String memoKey = resource.wire() + '\u0000' + required + '\u0000' + incomingKey;
        RecipeTreePlanner.Node cached = memo.get(memoKey);
        if (cached != null) return cached;
        long fromStock = Math.min(required, Math.max(0L, stock.getOrDefault(resource, 0L)));
        long remaining = required - fromStock;
        List<String> options = host.recipeOptions(resource);
        RecipeSpec<CraftResource> producer = chosen.get(resource);
        boolean expand = remaining > 0 && producer != null && depth <= 256 && budget[0] > 0
                && visiting.add(resource);
        RecipeTreePlanner.Node node;
        if (!expand) {
            long operations = 0;
            long perRun = 0;
            String recipeId = "";
            if (remaining > 0 && producer != null) {
                perRun = Math.max(1L, producer.outputCount());
                operations = ceilDiv(remaining, perRun);
                recipeId = producer.id();
            }
            node = new RecipeTreePlanner.Node(resource, required, fromStock, fromStock,
                    remaining > 0 ? remaining : 0L, operations, perRun, recipeId, incomingKey,
                    incomingAlternatives, options, List.of(), false, false,
                    undecided.contains(resource) || (remaining > 0 && producer != null));
        } else {
            budget[0]--;
            long perRun = Math.max(1L, producer.outputCount());
            long operations = ceilDiv(remaining, perRun);
            List<CraftResource> picked = pickedPerRecipe.getOrDefault(producer, List.of());
            List<RecipeTreePlanner.Node> children = new ArrayList<>(producer.ingredients().size());
            for (int index = 0; index < producer.ingredients().size(); index++) {
                RecipeSpec.IngredientSpec<CraftResource> ingredient = producer.ingredients().get(index);
                CraftResource choice = index < picked.size() ? picked.get(index) : null;
                if (choice == null) continue;
                long uses = Math.max(1L, ingredient.usesFor(choice));
                long childRequired = ceilDiv(multiply(operations, ingredient.amount()), uses);
                String childKey = RecipeTreePlanner.ingredientKey(ingredient.alternatives());
                children.add(materialize(host, choice, childRequired, childKey,
                        ingredient.alternatives(), stock, chosen, pickedPerRecipe, undecided,
                        ingredientPins, visiting, memo, budget, depth + 1));
            }
            visiting.remove(resource);
            node = new RecipeTreePlanner.Node(resource, required, fromStock, fromStock, 0, operations,
                    perRun, producer.id(), incomingKey, incomingAlternatives, options,
                    List.copyOf(children), false, false, false);
        }
        memo.put(memoKey, node);
        return node;
    }

    // ---- arithmetic -----------------------------------------------------------

    private static long add(long left, long right) {
        long sum = left + right;
        if (sum < 0 || sum > MAX_UNITS) return MAX_UNITS;
        return sum;
    }

    private static long multiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        if (left > MAX_UNITS / right) return MAX_UNITS;
        return left * right;
    }

    private static long ceilDiv(long value, long divisor) {
        if (value <= 0) return 0;
        if (divisor <= 1) return value;
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }
}
