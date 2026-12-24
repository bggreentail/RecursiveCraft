package dev.recursivecraft.minecraft;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;

/** Optional integration: read the actual sized ingredients, never JEI display samples. */
final class AdvancedAeRecipeSupport {
    private AdvancedAeRecipeSupport() { }

    static boolean supports(RecipeHolder<?> holder) {
        for (Class<?> type = holder.value().getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals("net.pedroksl.advanced_ae.recipes.ReactionChamberRecipe")) return true;
        }
        return false;
    }

    static List<RecipeSpec<CraftResource>> specsFor(RecipeHolder<?> holder) {
        try {
            Object recipe = holder.value();
            GenericStack output = (GenericStack) recipe.getClass().getField("output").get(recipe);
            CraftResource resource = output.what() instanceof AEItemKey item
                    ? CraftResource.item(item.toStack())
                    : output.what() instanceof AEFluidKey fluid ? CraftResource.fluid(fluid.getFluid()) : null;
            if (resource == null || output.amount() <= 0) return List.of();
            List<RecipeSpec.IngredientSpec<CraftResource>> inputs = new ArrayList<>();
            for (Object input : (List<?>) call(recipe, "getInputs")) add(inputs, input);
            add(inputs, call(recipe, "getFluid"));
            return inputs.isEmpty() ? List.of() : List.of(new RecipeSpec<>(
                    holder.id().toString(), resource, output.amount(), inputs));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            RecursiveCraftMod.LOGGER.warn("Cannot read complete reaction recipe {}", holder.id(), exception);
            // Never fall through to vanilla's incomplete item-only representation.
            return List.of();
        }
    }

    private static Object call(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    static void add(List<RecipeSpec.IngredientSpec<CraftResource>> inputs, Object sized)
            throws ReflectiveOperationException {
        if (sized == null || Boolean.TRUE.equals(call(sized, "isEmpty"))) return;
        long amount = ((Number) call(sized, "getAmount")).longValue();
        Object ingredient = call(sized, "getIngredient");
        List<CraftResource> alternatives;
        if (ingredient instanceof Ingredient item) {
            alternatives = Arrays.stream(item.getItems()).filter(stack -> !stack.isEmpty())
                    .map(CraftResource::item).distinct().toList();
        } else if (ingredient instanceof FluidIngredient fluid) {
            alternatives = Arrays.stream(fluid.getStacks()).filter(stack -> !stack.isEmpty())
                    .map(stack -> CraftResource.fluid(stack.getFluid())).distinct().toList();
        } else throw new IllegalArgumentException("Unsupported reaction ingredient");
        if (amount <= 0 || alternatives.isEmpty()) throw new IllegalArgumentException("Incomplete reaction ingredient");
        inputs.add(new RecipeSpec.IngredientSpec<>(alternatives, amount));
    }
}
