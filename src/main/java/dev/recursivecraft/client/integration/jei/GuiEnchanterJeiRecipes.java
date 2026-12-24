package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.minecraft.GuiOnlyRecipes;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.recipe.RecipeIngredientRole;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Cycling JEI slots are alternative levels, never simultaneous output byproducts. */
final class GuiEnchanterJeiRecipes {
    private static Object source;
    private static final Map<Object, RecipeHolder<?>> HOLDERS = new IdentityHashMap<>();

    /** Null means another recipe category; empty means an unsupported native enchanter recipe. */
    static List<CraftlinePayloads.ExternalRecipeView> capture(IRecipeLayoutDrawable<?> layout) {
        String family = dev.recursivecraft.minecraft.RecipeFamilies.ofJeiType(
                layout.getRecipeCategory().getRecipeType().getUid());
        if (!GuiOnlyRecipes.family(family)) return null;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        var manager = mc.level.getRecipeManager();
        var recipes = manager.getOrderedRecipes();
        if (source != recipes) {
            source = recipes;
            HOLDERS.clear();
            for (var holder : recipes) HOLDERS.put(holder.value(), holder);
        }
        RecipeHolder<?> holder = HOLDERS.get(layout.getRecipe());
        int selectedLevel = 0;
        if (family.equals("enderio:enchanting") && net.neoforged.fml.ModList.get().isLoaded("enderio")
                && layout.getRecipe() instanceof com.enderio.enderio.compat.jei_machines_to_merge.util.WrappedEnchanterRecipe wrapped) {
            selectedLevel = wrapped.getLevel();
            String id = wrapped.id().toString(), suffix = "_" + selectedLevel;
            if (!id.endsWith(suffix)) return List.of();
            holder = manager.byKey(ResourceLocation.parse(id.substring(0, id.length() - suffix.length()))).orElse(null);
        }
        if (holder == null || !GuiOnlyRecipes.supports(holder)) return List.of();
        int level = selectedLevel;
        return GuiOnlyRecipes.specs(holder, mc.level.registryAccess()).stream()
                .filter(spec -> level == 0 || spec.id().endsWith("/recursivecraft_output_" + level))
                .map(spec -> new CraftlinePayloads.ExternalRecipeView(spec.id(), family,
                        spec.output().wire(), spec.outputCount(), spec.ingredients().stream()
                        .map(input -> new CraftlinePayloads.ExternalIngredientView(
                                input.alternatives().stream().map(CraftResource::wire).toList(), input.amount(), input.usesPerUnit()))
                        .toList(), List.of()))
                .toList();
    }

    static CraftlinePayloads.ExternalRecipeView displayed(IRecipeLayoutDrawable<?> layout,
            List<CraftlinePayloads.ExternalRecipeView> snapshots) {
        if (snapshots.isEmpty()) return null;
        for (var slot : layout.getRecipeSlotsView().getSlotViews(RecipeIngredientRole.OUTPUT)) {
            var stack = slot.getDisplayedItemStack().orElse(null);
            if (stack == null || stack.isEmpty()) continue;
            String output = CraftResource.item(stack).wire();
            for (var snapshot : snapshots) if (snapshot.output().equals(output)) return snapshot;
        }
        return null;
    }
    private GuiEnchanterJeiRecipes() {}
}
