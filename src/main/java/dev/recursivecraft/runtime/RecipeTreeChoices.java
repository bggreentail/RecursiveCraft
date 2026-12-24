package dev.recursivecraft.runtime;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/** Stable selected paths shared by client search and fixed-chain validation. */
public final class RecipeTreeChoices {
    private RecipeTreeChoices() { }
    private static boolean isBatch(RecipeTreePlanner.Node node) {
        String key=node.ingredientKey();
        return JointBatchPlan.TREE.equals(key) || JointBatchPlan.FORWARD_TREE.equals(key)
                || JointBatchPlan.FLOW_TREE.equals(key);
    }
    public static boolean isConversionProgram(RecipeTreePlanner.Node node) {
        return ConversionPlan.TREE.equals(node.ingredientKey()) || isBatch(node);
    }
    public static void collectChoices(
            RecipeTreePlanner.Node node,
            List<String> ancestry,
            Map<String, ResourceLocation> recipes,
            Map<String, CraftResource> ingredients) {
        if(isBatch(node)) {JointBatchPlan.collect(node,recipes,ingredients);return;}
        if(isConversionProgram(node)) {ConversionPlan.collect(node,recipes,ingredients);return;}
        if(node.ingredientKey().startsWith("bootstrap:") && !node.recipeId().isBlank()) {
            long index=recipes.keySet().stream().filter(k->k.startsWith(RecipeTreePlanner.BOOTSTRAP_PREFIX)).count();
            recipes.put(RecipeTreePlanner.BOOTSTRAP_PREFIX+index+"|"+node.item().wire(),
                    ResourceLocation.fromNamespaceAndPath("recursivecraft","bootstrap/"+node.required()));
        }
        // Minecraft accepts the empty string as "minecraft:". A leaf has no
        // recipe: serializing that empty-path id overwrites its cycle marker and
        // fixed validation repeatedly asks to expand a nonexistent recipe.
        ResourceLocation recipe = node.recipeId().isBlank() ? null : ResourceLocation.tryParse(node.recipeId());
        if (node.cycle() && recipe == null) recipes.put(
                RecipeTreePlanner.recipeOccurrenceKey(ancestry, node.item(), node.ingredientKey()),
                RecipeTreePlanner.CYCLE_SEED_RECIPE);
        if (recipe != null) recipes.put(
                RecipeTreePlanner.recipeOccurrenceKey(
                        ancestry, node.item(), node.ingredientKey()), recipe);
        if (!node.ingredientKey().isEmpty()) ingredients.put(
                RecipeTreePlanner.ingredientOccurrenceKey(ancestry, node.ingredientKey()), node.item());
        List<String> childAncestry = ancestry;
        if (recipe != null) {
            childAncestry = new java.util.ArrayList<>(ancestry);
            childAncestry.add(RecipeTreePlanner.occurrenceFrame(node.item(), node.recipeId()));
        }
        for (RecipeTreePlanner.Node child : node.children()) {
            collectChoices(child, childAncestry, recipes, ingredients);
        }
    }
}
