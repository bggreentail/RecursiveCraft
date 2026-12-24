package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Caches finished plans so a repeated request can be answered by replaying one instead of searching
 * again. The cached plan is accepted only when the catalog generation is the same and every resource
 * the plan took from stock is still available in the requested amounts.
 *
 * <p>Validity is an <b>exact-match check</b>: the plan records the stock level of every resource it
 * touches, and it is reused only while those levels are unchanged. Nothing relevant moved, so the same
 * plan is still the answer; if anything moved the request is solved again, because new stock may allow
 * a better plan. An earlier global balance account produced false alarms on live modpacks, which is why
 * this check never re-derives a global balance.
 *
 * <p>Only plain automatic solves are cacheable. Pinned, fixed, partial (preview) and manual requests
 * depend on interactive context and are always solved.
 */
public final class PlanCache {

    // Each entry holds one finished plan (tree plus steps). Shared subtrees are single objects, so a
    // few hundred entries stay small; the knob allows trading memory for hit rate per pack.
    private static final int LIMIT = Integer.getInteger("recursivecraft.planner.planCacheSize", 512);

    private record Key(long catalogEpoch, String target, long count, String signature) {}

    private record Entry(Map<CraftResource, Long> stockBaseline, RecipeTreePlanner.Result result) {}

    private static final Map<Key, Entry> CACHE = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Entry> eldest) {
            return size() > LIMIT;
        }
    };

    private PlanCache() {
    }

    /** {@code -Drecursivecraft.planner.planCache=0} disables the cache without a rebuild. */
    public static boolean enabled() {
        return !"0".equals(System.getProperty("recursivecraft.planner.planCache", "1"));
    }

    /** Answer a request from a previously solved plan, or {@code null} when there is no usable entry. */
    public static RecipeTreePlanner.Result lookup(long catalogEpoch, CraftResource target, long count,
            String signature, Map<CraftResource, Long> stock) {
        if (!enabled()) return null;
        Key key = new Key(catalogEpoch, target.wire(), count, signature);
        synchronized (CACHE) {
            Entry entry = CACHE.get(key);
            if (entry == null) return null;
            for (Map.Entry<CraftResource, Long> baseline : entry.stockBaseline().entrySet()) {
                if (stock.getOrDefault(baseline.getKey(), 0L) != baseline.getValue()) {
                    CACHE.remove(key);
                    return null;
                }
            }
            return entry.result();
        }
    }

    /** Remember a finished plan. Only closed, successful plans are worth replaying. */
    public static void store(long catalogEpoch, CraftResource target, long count, String signature,
            RecipeTreePlanner.Result result, Map<CraftResource, Long> stock) {
        if (!enabled() || result == null || !result.successful() || !result.complete()
                || result.root() == null || result.steps().isEmpty() || stock == null) {
            return;
        }
        Map<CraftResource, Long> baseline = new LinkedHashMap<>();
        Set<CraftResource> touched = new LinkedHashSet<>();
        collectTouched(result.root(), touched);
        for (CraftResource resource : touched) baseline.put(resource, stock.getOrDefault(resource, 0L));
        if (baseline.isEmpty()) return;
        Key key = new Key(catalogEpoch, target.wire(), count, signature);
        synchronized (CACHE) {
            CACHE.put(key, new Entry(Map.copyOf(baseline), result));
        }
    }

    /** Signature of everything besides catalog, target and count that can change a plan's shape. */
    public static String signature(Map<CraftResource, ResourceLocation> recipeOverrides,
            Map<String, CraftResource> ingredientOverrides,
            Map<String, ResourceLocation> occurrenceRecipeOverrides,
            Map<String, CraftResource> occurrenceIngredientOverrides,
            Set<CraftResource> prunedResources, boolean ignoreComponents, boolean reserveSeeds) {
        if ((recipeOverrides == null || recipeOverrides.isEmpty())
                && (ingredientOverrides == null || ingredientOverrides.isEmpty())
                && (occurrenceRecipeOverrides == null || occurrenceRecipeOverrides.isEmpty())
                && (occurrenceIngredientOverrides == null || occurrenceIngredientOverrides.isEmpty())
                && (prunedResources == null || prunedResources.isEmpty()) && !ignoreComponents
                && reserveSeeds) {
            return "";
        }
        StringBuilder text = new StringBuilder(64);
        if (recipeOverrides != null) {
            recipeOverrides.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(CraftResource::wire)))
                    .forEach(entry -> text.append('R').append(entry.getKey().wire()).append('=')
                            .append(entry.getValue()).append(';'));
        }
        if (ingredientOverrides != null) {
            ingredientOverrides.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> text.append('I').append(entry.getKey()).append('=')
                            .append(entry.getValue().wire()).append(';'));
        }
        if (occurrenceRecipeOverrides != null) {
            occurrenceRecipeOverrides.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> text.append('r').append(entry.getKey()).append('=')
                            .append(entry.getValue()).append(';'));
        }
        if (occurrenceIngredientOverrides != null) {
            occurrenceIngredientOverrides.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> text.append('i').append(entry.getKey()).append('=')
                            .append(entry.getValue().wire()).append(';'));
        }
        if (prunedResources != null) {
            prunedResources.stream().map(CraftResource::wire).sorted()
                    .forEach(wire -> text.append('P').append(wire).append(';'));
        }
        if (ignoreComponents) text.append("C;");
        if (!reserveSeeds) text.append("S;");
        return text.toString();
    }

    /** Every resource the plan touches; shared node objects are recorded once. */
    private static void collectTouched(RecipeTreePlanner.Node node, Set<CraftResource> out) {
        if (node == null || !out.add(node.item())) return;
        for (RecipeTreePlanner.Node child : node.children()) collectTouched(child, out);
    }

    /** Only for tests and the offline acceptance harness. */
    public static int size() {
        synchronized (CACHE) {
            return CACHE.size();
        }
    }

    public static void clear() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    private static long add(long left, long right) {
        long sum = left + right;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }
}
