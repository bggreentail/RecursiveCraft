package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Local presentation only: never searches a catalog, allocates stock or creates executable steps. */
public final class ImmediatePlanningTree {
    private ImmediatePlanningTree() {}

    public static CraftlinePayloads.ExternalRecipeView view(dev.recursivecraft.runtime.ExternalRecipeSnapshot recipe) {
        return new CraftlinePayloads.ExternalRecipeView(recipe.id().toString(), recipe.family(),
                recipe.output().wire(), recipe.outputCount(), recipe.ingredients().stream().map(input ->
                    new CraftlinePayloads.ExternalIngredientView(input.alternatives().stream()
                            .map(dev.recursivecraft.runtime.CraftResource::wire).toList(), input.amount(), input.usesPerUnit(),
                            input.alternatives().stream().map(value -> input.alternativeUses()
                                    .getOrDefault(value, input.usesPerUnit())).toList())).toList(), List.of());
    }

    public static CraftlinePayloads.PlanPreview build(String target, long count,
            CraftlinePayloads.ExternalRecipeView recipe, boolean refill, boolean manual, boolean ignore) {
        count = Math.max(1, count);
        var nodes = new ArrayList<CraftlinePayloads.TreeNodeView>();
        boolean known = recipe != null && target.equals(recipe.output()) && recipe.outputCount() > 0;
        long operations = known ? ceil(count, recipe.outputCount()) : 0;
        nodes.add(node(0, -1, target, count, operations, known ? recipe.outputCount() : 0,
                known ? recipe.id() : "", known ? recipe.family() : "", List.of()));
        if (known && recipe.ingredients().size() <= 128) {
            try {
                var groups = new LinkedHashMap<List<String>, Group>();
                int alternatives = 0;
                for (var ingredient : recipe.ingredients()) {
                    alternatives = Math.addExact(alternatives, ingredient.alternatives().size());
                    if (alternatives > 4096 || ingredient.alternatives().isEmpty()
                            || ingredient.amount() < 1 || ingredient.usesPerUnit() < 1)
                        throw new IllegalArgumentException("Unbounded or invalid local recipe");
                    var key = ingredient.alternatives().stream().distinct().sorted().toList();
                    var group = groups.computeIfAbsent(key, ignoredKey -> new Group(ingredient.alternatives()));
                    group.amount = Math.addExact(group.amount, ingredient.amount());
                    int selected = ingredient.alternatives().indexOf(group.alternatives.getFirst());
                    long capacity = selected >= 0 && selected < ingredient.alternativeUses().size()
                            && ingredient.alternativeUses().get(selected) > 0
                            ? ingredient.alternativeUses().get(selected) : ingredient.usesPerUnit();
                    group.capacity = Math.min(group.capacity, capacity);
                }
                for (var group : groups.values()) {
                    long required = Math.multiplyExact(group.amount, ceil(operations, group.capacity));
                    nodes.add(node(nodes.size(), 0, group.alternatives.getFirst(), required,
                            0, 0, "", "", group.alternatives));
                }
            } catch (ArithmeticException | IllegalArgumentException invalid) {
                // Keep a visible root; a provisional truncated/overflowed tree must not look complete.
                nodes.subList(1, nodes.size()).clear();
            }
        }
        return new CraftlinePayloads.PlanPreview(target, count, false, false, nodes.size(), "",
                List.of(), List.of(), nodes, List.of(), refill, manual, true, "", ignore);
    }

    static boolean keepLocalTree(CraftlinePayloads.PlanPreview next) {
        return next.searching() && !next.complete() && next.nodes().isEmpty() && next.error().isEmpty();
    }

    private static CraftlinePayloads.TreeNodeView node(int id, int parent, String item, long required,
            long operations, long output, String recipe, String family, List<String> alternatives) {
        return new CraftlinePayloads.TreeNodeView(id, parent, parent < 0 ? 0 : 1, item, required,
                0, 0, 0, operations, output, recipe, family, "", alternatives, List.of(), false, false, true);
    }

    private static long ceil(long value, long divisor) { return 1 + (value - 1) / divisor; }

    private static final class Group {
        final List<String> alternatives;
        long amount;
        long capacity = Long.MAX_VALUE;
        Group(List<String> alternatives) { this.alternatives = List.copyOf(alternatives); }
    }
}
