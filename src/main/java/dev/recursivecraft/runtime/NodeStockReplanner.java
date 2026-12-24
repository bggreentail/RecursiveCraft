package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** An explicit, one-shot relaxation of a single occurrence, never of player defaults. */
public final class NodeStockReplanner {
    private NodeStockReplanner() { }

    public record Outcome(RecipeTreePlanner.Result result, boolean replaced) { }
    private record Address(List<String> path, String slot) { }
    private record Entry(RecipeTreePlanner.Node node, Address address, boolean inside) { }

    public static String token(String target, long count, String item, String recipe,
                               String ingredient, long required) {
        try {
            String value = target + "\n" + count + "\n" + item + "\n" + recipe + "\n" + ingredient + "\n" + required;
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static Outcome attempt(List<RecipeSpec<CraftResource>> recipes, Map<CraftResource,Long> stock,
            RecipeTreePlanner.Node original, int selected, Set<CraftResource> pruned,
            boolean ignoreComponents, boolean reserveSeeds) {
        List<Entry> entries = entries(original, null);
        if (selected < 0 || selected >= entries.size()) throw new IllegalArgumentException("Unknown node");
        Address focus = entries.get(selected).address();
        var cyclic = RecipeGraphScc.cyclicResources(recipes);
        var fixed = RecipeTreePlanner.Options.fixedValidation(cyclic)
                .withIgnoreComponents(ignoreComponents).withSeedReservation(reserveSeeds);
        var allRecipes = new LinkedHashMap<String,ResourceLocation>();
        var allIngredients = new LinkedHashMap<String,CraftResource>();
        RecipeTreeChoices.collectChoices(original,List.of(),allRecipes,allIngredients);
        var baseline = new RecipeTreePlanner(recipes,stock,Map.of(),Map.of(),allRecipes,allIngredients,
                pruned,fixed).plan(original.item(),original.required());
        if (!baseline.complete() || !baseline.successful()) return new Outcome(baseline,false);
        List<Entry> before = entries(baseline.root(),focus);
        if (before.stream().noneMatch(Entry::inside)) return new Outcome(baseline,false);

        var lockedRecipes = new LinkedHashMap<String,ResourceLocation>();
        var lockedIngredients = new LinkedHashMap<String,CraftResource>();
        for (Entry entry : before) {
            if (entry.inside()) continue;
            var node = entry.node();
            String recipeKey = RecipeTreePlanner.recipeOccurrenceKey(entry.address().path(),node.item(),node.ingredientKey());
            if (!node.recipeId().isBlank()) lockedRecipes.put(recipeKey,ResourceLocation.parse(node.recipeId()));
            else if (node.cycle()) lockedRecipes.put(recipeKey,RecipeTreePlanner.CYCLE_SEED_RECIPE);
            if (!node.ingredientKey().isEmpty()) lockedIngredients.put(
                    RecipeTreePlanner.ingredientOccurrenceKey(entry.address().path(),node.ingredientKey()),node.item());
        }
        var options = RecipeTreePlanner.Options.client(cyclic).withIgnoreComponents(ignoreComponents)
                .withSeedReservation(reserveSeeds);
        var focused = before.stream().filter(Entry::inside).findFirst().orElseThrow();
        var wires = focused.node().alternatives().stream().map(CraftResource::wire).toList();
        var amounts = PlanningAlternativeStock.amounts(stock,wires,ignoreComponents);
        // Try direct inventory replacements first, checking the whole order for each one.
        // A large stock may already belong to a sibling; try the next species in that case.
        for (String wire : PlanningAlternativeStock.sorted(wires,amounts).stream()
                .filter(w -> !w.equals(focused.node().item().wire()) && amounts.getOrDefault(w,0L) >= focused.node().required())
                .limit(32).toList()) {
            if (focused.node().ingredientKey().isEmpty()) break;
            var choices = new LinkedHashMap<>(lockedIngredients);
            choices.put(RecipeTreePlanner.ingredientOccurrenceKey(focused.address().path(),focused.node().ingredientKey()),CraftResource.parse(wire));
            var direct = new RecipeTreePlanner(recipes,stock,Map.of(),Map.of(),lockedRecipes,choices,pruned,options)
                    .withCombinedOptimizations(true).plan(original.item(),original.required());
            if (noWorseMissing(baseline,direct) && acceptable(before,entries(direct.root(),focus),direct)) return new Outcome(direct,true);
        }
        var candidate = new RecipeTreePlanner(recipes,stock,Map.of(),Map.of(),lockedRecipes,lockedIngredients,
                pruned,options).withCombinedOptimizations(true)
                .plan(original.item(),original.required());
        return noWorseMissing(baseline,candidate) && acceptable(before,entries(candidate.root(),focus),candidate)
                ? new Outcome(candidate,true) : new Outcome(baseline,false);
    }

    private static boolean noWorseMissing(RecipeTreePlanner.Result before,RecipeTreePlanner.Result after) {
        return after.missing().entrySet().stream().allMatch(e -> e.getValue() <= before.missing().getOrDefault(e.getKey(),0L));
    }

    static boolean stockStillSupports(RecipeTreePlanner.Result result,Map<CraftResource,Long> before,
                                     Map<CraftResource,Long> after,boolean ignore) {
        var resources = new LinkedHashSet<String>();
        entries(result.root(),null).forEach(e -> resources.add(e.node().item().wire()));
        result.seedReserves().keySet().forEach(r -> resources.add(r.wire()));
        var oldAmounts = PlanningAlternativeStock.amounts(before,List.copyOf(resources),ignore);
        var newAmounts = PlanningAlternativeStock.amounts(after,List.copyOf(resources),ignore);
        // Unrelated imports and exports never invalidate this explicit local search.
        return resources.stream().allMatch(r -> newAmounts.get(r) >= oldAmounts.get(r));
    }

    private static boolean acceptable(List<Entry> before,List<Entry> after,RecipeTreePlanner.Result result) {
        if (!result.successful() || !result.complete()) return false;
        var previous = new HashMap<Address,RecipeTreePlanner.Node>();
        before.stream().filter(e -> !e.inside()).forEach(e -> previous.put(e.address(),e.node()));
        boolean found = false;
        for (Entry entry : after) {
            var node = entry.node();
            if (entry.inside()) {
                found = true;
                if (node.missing() > 0 || node.deferred()) return false;
            } else {
                var old = previous.get(entry.address());
                // Do not pay for this replacement by changing or starving a sibling.
                if (old == null || !old.item().equals(node.item()) || node.missing() > old.missing()) return false;
                if (!node.recipeId().equals(old.recipeId()) && !(node.recipeId().isEmpty()
                        && node.stockUsed() >= node.required())) return false;
            }
        }
        return found && !before.stream().filter(Entry::inside).map(Entry::node).toList()
                .equals(after.stream().filter(Entry::inside).map(Entry::node).toList());
    }

    private static List<Entry> entries(RecipeTreePlanner.Node root,Address focus) {
        List<Entry> result = new ArrayList<>();
        visit(root,List.of(),focus,false,result);
        return result;
    }
    private static void visit(RecipeTreePlanner.Node node,List<String> path,Address focus,
                              boolean inside,List<Entry> result) {
        Address address = new Address(path,node.ingredientKey().isEmpty()
                ? "output:" + node.item().wire() : "input:" + node.ingredientKey());
        inside |= address.equals(focus);
        result.add(new Entry(node,address,inside));
        List<String> children = path;
        if (!node.recipeId().isEmpty()) {
            children = new ArrayList<>(path);
            children.add(RecipeTreePlanner.occurrenceFrame(node.item(),node.recipeId()));
            children = List.copyOf(children);
        }
        for (var child : node.children()) visit(child,children,focus,inside,result);
    }
}
