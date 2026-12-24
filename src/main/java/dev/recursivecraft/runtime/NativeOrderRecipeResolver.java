package dev.recursivecraft.runtime;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.minecraft.RecipeFamilies;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Restores native recipe identities for persisted orders; no order scheduling or inventory mutation. */
final class NativeOrderRecipeResolver {
    private static final Map<net.minecraft.world.item.crafting.RecipeManager,
            Map<RecipeKey, java.util.Optional<NativeOrderRecipe>>> NATIVE_RECIPES = new java.util.WeakHashMap<>();
    /**
     * Resolves old JEI/synthetic ids as well as current native ids. The fallback
     * is deliberately constrained to the same recipe family and output, then
     * ranked by filename and the ingredients selected by the submitted plan.
     */
    static NativeOrderRecipe resolve(
            MinecraftServer server, ServerPlayer player, OrderStep step) {
        return resolve(server, player, step, false);
    }
    static NativeOrderRecipe resolve(
            MinecraftServer server, ServerPlayer player, OrderStep step, boolean ignoreComponents) {
        Map<RecipeKey, java.util.Optional<NativeOrderRecipe>> cache = NATIVE_RECIPES.computeIfAbsent(
                server.getRecipeManager(), ignored -> new LinkedHashMap<>());
        RecipeKey key = RecipeKey.of(step, ignoreComponents);
        java.util.Optional<NativeOrderRecipe> cached = cache.get(key);
        if (cached != null) return cached.orElse(null);
        NativeOrderRecipe resolved = findNativeRecipe(server, player, step, ignoreComponents);
        if (cache.size() >= 4096) cache.clear();
        cache.put(key, java.util.Optional.ofNullable(resolved));
        return resolved;
    }

    private static NativeOrderRecipe findNativeRecipe(
            MinecraftServer server, ServerPlayer player, OrderStep step, boolean ignoreComponents) {
        ResourceLocation physical = UnifiedRecipeIndex.originalRecipeId(step.recipeId());
        RecipeHolder<?> exact = physical == null ? null
                : server.getRecipeManager().byKey(physical).orElse(null);
        if (exact == null) exact = dev.recursivecraft.minecraft.OptionalNativeRecipeCatalog.resolve(server,step.family(),physical);
        NativeOrderRecipe direct = nativeCandidate(player, step, exact, ignoreComponents);
        if (direct != null) return direct;

        NativeOrderRecipe best = null;
        int bestScore = Integer.MIN_VALUE;
        for (RecipeHolder<?> candidate : server.getRecipeManager().getOrderedRecipes()) {
            if (!RecipeFamilies.of(candidate.value()).equals(canonicalOrderFamily(step.family()))) continue;
            NativeOrderRecipe resolved = nativeCandidate(player, step, candidate, ignoreComponents);
            if (resolved == null) continue;
            int score = ingredientScore(resolved.spec(), step.preferredIngredients());
            if (sameRecipeFile(candidate.id(), step.recipeId())) score += 1_000;
            if (score > bestScore) {
                best = resolved;
                bestScore = score;
            }
        }
        if (best != null) {
            RecursiveCraftMod.LOGGER.debug(
                    "Recovered order recipe {} as native {} ({})",
                    step.recipeId(), best.holder().id(), step.family());
        }
        return best;
    }

    private static NativeOrderRecipe nativeCandidate(
            ServerPlayer player, OrderStep step, RecipeHolder<?> holder, boolean ignoreComponents) {
        if (holder == null) return null;
        if (!RecipeFamilies.of(holder.value()).equals(canonicalOrderFamily(step.family()))
                && dev.recursivecraft.minecraft.OptionalNativeRecipeCatalog.resolve(player.server,step.family(),holder.id()) == null) return null;
        RecipeSpec<CraftResource> spec = UnifiedRecipeIndex.specFor(
                holder, player.registryAccess(), step.output(), step.recipeId());
        if (spec == null && !UnifiedRecipeIndex.isFluidContainerRecipe(step.recipeId())) {
            spec = UnifiedRecipeIndex.specFor(holder, player.registryAccess(), step.output());
        }
        if (spec == null && ignoreComponents) {
            spec = UnifiedRecipeIndex.specsFor(holder, player.registryAccess()).stream()
                    .filter(candidate -> ItemComponentMode.matches(step.output(), candidate.output(), true))
                    .findFirst().orElse(null);
        }
        return spec == null ? null : new NativeOrderRecipe(holder,
                dev.recursivecraft.minecraft.ComponentIngredientSupport.expand(spec,holder,player.registryAccess(),step.preferredIngredients()));
    }

    private static int ingredientScore(
            RecipeSpec<CraftResource> spec, List<CraftResource> preferred) {
        int score = 0;
        for (int index = 0; index < preferred.size() && index < spec.ingredients().size(); index++) {
            CraftResource selected = preferred.get(index);
            if (selected != null && spec.ingredients().get(index).alternatives().contains(selected)) score += 10;
        }
        score -= Math.abs(spec.ingredients().size() - preferred.size());
        return score;
    }

    private static boolean sameRecipeFile(ResourceLocation left, ResourceLocation right) {
        if (left == null || right == null || !left.getNamespace().equals(right.getNamespace())) return false;
        String leftPath = left.getPath();
        String rightPath = right.getPath();
        return leftPath.substring(leftPath.lastIndexOf('/') + 1)
                .equals(rightPath.substring(rightPath.lastIndexOf('/') + 1));
    }

    private static String canonicalOrderFamily(String family) {
        return family.equals("enderio:enchanter") ? "enderio:enchanting" : family;
    }
    record NativeOrderRecipe(
            RecipeHolder<?> holder, RecipeSpec<CraftResource> spec) {
    }

    record RecipeKey(ResourceLocation id, String family, CraftResource output, List<CraftResource> inputs,
            boolean ignoreComponents) {
        static RecipeKey of(OrderStep step, boolean ignoreComponents) {
            return new RecipeKey(step.recipeId(), step.family(), step.output(), step.preferredIngredients(),ignoreComponents);
        }
    }
    private NativeOrderRecipeResolver() {}
}
