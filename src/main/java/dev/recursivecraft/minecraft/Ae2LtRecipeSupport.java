package dev.recursivecraft.minecraft;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.integration.ae2.AeLightningBridge;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.fluids.FluidStack;

/** AE2LT's vanilla ingredients deliberately omit counts. Decode its sized records. */
public final class Ae2LtRecipeSupport {
    private static final Set<String> TYPES = Set.of(
            "LightningSimulationRecipe", "LightningAssemblyRecipe", "OverloadProcessingRecipe", "FirmamentConversionRecipe");
    public static boolean supports(RecipeHolder<?> holder) {
        return holder != null && supportsRecipe(holder.value());
    }
    public static boolean supportsRecipe(Object recipe) {
        return recipe != null && recipe.getClass().getName().startsWith("com.moakiee.ae2lt.machine.")
                && TYPES.contains(recipe.getClass().getSimpleName());
    }
    public static boolean family(String family) {
        return Set.of("ae2lt:lightning_simulation", "ae2lt:lightning_assembly", "ae2lt:overload_processing", "ae2lt:firmament_conversion").contains(family);
    }
    private static Object call(Object value, String method) throws ReflectiveOperationException {
        return value.getClass().getMethod(method).invoke(value);
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        try {
            Object recipe = holder.value();
            boolean overload = recipe.getClass().getSimpleName().equals("OverloadProcessingRecipe");
            boolean firmament = recipe.getClass().getSimpleName().equals("FirmamentConversionRecipe");
            var inputs = new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
            for (Object sized : (List<?>) call(recipe, overload ? "itemInputs" : "inputs")) {
                Ingredient ingredient = (Ingredient) call(sized, "ingredient");
                long count = ((Number) call(sized, "count")).longValue();
                var choices = Arrays.stream(ingredient.getItems()).filter(s -> !s.isEmpty()).map(CraftResource::item).distinct().toList();
                if (count <= 0 || choices.isEmpty()) return List.of();
                inputs.add(new RecipeSpec.IngredientSpec<>(choices, count));
            }
            if (overload) {
                FluidStack fluid = (FluidStack) call(recipe, "fluidInput");
                if (!fluid.isEmpty()) inputs.add(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.fluid(fluid.getFluid())), fluid.getAmount()));
            }
            if (!firmament) {
                long cost = ((Number) call(recipe, "lightningCost")).longValue();
                String tier = ((Enum<?>) call(recipe, "lightningTier")).name();
                var lightning = new CraftResource(CraftResource.Kind.LIGHTNING,
                        tier.equals("HIGH_VOLTAGE") ? AeLightningBridge.HIGH : AeLightningBridge.EXTREME);
                if (cost > 0) inputs.add(new RecipeSpec.IngredientSpec<>(List.of(lightning), cost));
            }
            var outputs = new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
            List<?> items = overload ? (List<?>) call(recipe, "itemResults") : firmament
                    ? (List<?>) call(recipe, "getResultStacks") : List.of(holder.value().getResultItem(registries));
            for (Object value : items) {
                ItemStack stack = (ItemStack) value;
                if (!stack.isEmpty()) outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.item(stack), stack.getCount()));
            }
            if (overload) {
                FluidStack fluid = (FluidStack) call(recipe, "fluidResult");
                if (!fluid.isEmpty()) outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.fluid(fluid.getFluid()), fluid.getAmount()));
            }
            var specs = new ArrayList<RecipeSpec<CraftResource>>();
            for (int i = 0; i < outputs.size(); i++) {
                var byproducts = new ArrayList<>(outputs); var output = byproducts.remove(i);
                specs.add(new RecipeSpec<>(holder.id().toString(), output.resource(), output.amount(), inputs, byproducts));
            }
            return List.copyOf(specs);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            RecursiveCraftMod.LOGGER.warn("Cannot read complete AE2LT recipe {}", holder.id(), error);
            return List.of(); // Never silently fall back to one item per ingredient.
        }
    }
    private Ae2LtRecipeSupport() { }
}
