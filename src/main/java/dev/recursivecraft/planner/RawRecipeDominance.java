package dev.recursivecraft.planner;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Inventory-independent certificates for strict, equal-batch raw-input dominance.
 * Uses gross consumption, never net balance: catalysts and startup cycles cannot
 * disappear from the proof. The caller retains the catalog and explicit choices.
 */
public final class RawRecipeDominance {
    private RawRecipeDominance() {}

    /** Extends the gross-input proof to unique, deterministic acyclic supply chains.
     * Does not flatten quantities: all integer batches and existing stock remain in
     * the planner. A smaller demand on this restricted DAG cannot require more supply.
     */
    public static <K> Map<String, Set<String>> analyzeGraph(List<RecipeSpec<K>> recipes,
            Map<K, List<RecipeSpec<K>>> byOutput, BooleanSupplier expired) {
        var proof = new SupplyProof<K>(byOutput, expired);
        var result = analyze(recipes, resource -> !proof.safe(resource, 0), expired);
        return proof.exhausted || expired.getAsBoolean() ? Map.of() : result;
    }

    private static final class SupplyProof<K> {
        private final Map<K, List<RecipeSpec<K>>> byOutput;
        private final BooleanSupplier expired;
        private final Map<K, Boolean> checked = new HashMap<>();
        private final Set<K> visiting = new HashSet<>();
        private int visits;
        private boolean exhausted;

        private SupplyProof(Map<K, List<RecipeSpec<K>>> byOutput, BooleanSupplier expired) {
            this.byOutput = byOutput;
            this.expired = expired;
        }

        private boolean safe(K resource, int depth) {
            if (exhausted || expired.getAsBoolean()) { exhausted = true; return false; }
            if (depth > 32 || ++visits > 512) { exhausted = true; return false; }
            var known = checked.get(resource);
            if (known != null) return known;
            if (!visiting.add(resource)) return false;
            var producers = byOutput.getOrDefault(resource, List.of());
            boolean safe = producers.isEmpty();
            if (producers.size() == 1) {
                var recipe = producers.getFirst();
                safe = resource.equals(recipe.output())
                        && rawInputs(recipe, input -> !safe(input, depth + 1)) != null;
            }
            visiting.remove(resource);
            checked.put(resource, safe);
            return safe;
        }
    }

    public static <K> Map<String, Set<String>> analyze(List<RecipeSpec<K>> recipes,
            Predicate<K> hasProducer, BooleanSupplier expired) {
        if (recipes.size() < 2 || recipes.size() > 256) return Map.of();
        var inputs = new HashMap<String, Map<K, Long>>();
        var ids = new HashSet<String>();
        for (var recipe : recipes) {
            if (expired.getAsBoolean()) return Map.of();
            // An ID with multiple representations cannot identify a certificate.
            if (!ids.add(recipe.id())) return Map.of();
            var raw = rawInputs(recipe, hasProducer);
            if (raw != null) inputs.put(recipe.id(), raw);
        }
        var result = new LinkedHashMap<String, Set<String>>();
        for (var worse : recipes) {
            if (expired.getAsBoolean()) return Map.of();
            var consumed = inputs.get(worse.id());
            if (consumed == null) continue;
            var replacements = new HashSet<String>();
            for (var better : recipes) {
                if (expired.getAsBoolean()) return Map.of();
                var needed = inputs.get(better.id());
                if (needed == null || !worse.output().equals(better.output())
                        || worse.outputCount() != better.outputCount() || needed.equals(consumed)) continue;
                // Strict componentwise improvement gives an acyclic relation.
                if (needed.entrySet().stream().allMatch(e -> e.getValue() <= consumed.getOrDefault(e.getKey(), 0L)))
                    replacements.add(better.id());
            }
            if (!replacements.isEmpty()) result.put(worse.id(), Set.copyOf(replacements));
        }
        return Map.copyOf(result);
    }

    private static <K> Map<K, Long> rawInputs(RecipeSpec<K> recipe, Predicate<K> hasProducer) {
        if (!recipe.byproducts().isEmpty() || recipe.ingredients().isEmpty()
                || recipe.ingredients().size() > 32) return null;
        var inputs = new HashMap<K, Long>();
        for (var input : recipe.ingredients()) {
            if (input.alternatives().size() != 1 || input.usesPerUnit() != 1
                    || !input.alternativeUses().isEmpty()) return null;
            K resource = input.alternatives().getFirst();
            if (resource.equals(recipe.output()) || hasProducer.test(resource)) return null;
            try { inputs.merge(resource, input.amount(), Math::addExact); }
            catch (ArithmeticException overflow) { return null; }
        }
        return Map.copyOf(inputs);
    }
}
