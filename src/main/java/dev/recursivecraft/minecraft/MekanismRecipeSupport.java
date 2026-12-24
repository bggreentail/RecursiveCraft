package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.recipes.ChemicalChemicalToChemicalRecipe;
import mekanism.api.recipes.ChemicalCrystallizerRecipe;
import mekanism.api.recipes.ChemicalDissolutionRecipe;
import mekanism.api.recipes.ChemicalToChemicalRecipe;
import mekanism.api.recipes.CombinerRecipe;
import mekanism.api.recipes.ElectrolysisRecipe;
import mekanism.api.recipes.FluidChemicalToChemicalRecipe;
import mekanism.api.recipes.FluidToFluidRecipe;
import mekanism.api.recipes.ItemStackChemicalToItemStackRecipe;
import mekanism.api.recipes.ItemStackToChemicalRecipe;
import mekanism.api.recipes.ItemStackToFluidRecipe;
import mekanism.api.recipes.ItemStackToItemStackRecipe;
import mekanism.api.recipes.PressurizedReactionRecipe;
import mekanism.api.recipes.RotaryRecipe;
import mekanism.api.recipes.ingredients.ChemicalStackIngredient;
import mekanism.api.recipes.ingredients.FluidStackIngredient;
import mekanism.api.recipes.ingredients.ItemStackIngredient;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;

/** Mekanism recipe decoder, isolated so the main planner can load without Mekanism. */
final class MekanismRecipeSupport {
    private MekanismRecipeSupport() {
    }

    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder) {
        String id = holder.id().toString();
        Object recipe = holder.value();
        List<RecipeSpec<CraftResource>> result = new ArrayList<>();
        if (recipe instanceof ItemStackToItemStackRecipe value) {
            var input = itemIngredient(value.getInput());
            for (ItemStack output : value.getOutputDefinition())
                if (!output.isEmpty()) add(result, id, CraftResource.item(output), output.getCount(), List.of(input));
        } else if (recipe instanceof CombinerRecipe value) {
            var main = itemIngredient(value.getMainInput());
            var extra = itemIngredient(value.getExtraInput());
            for (ItemStack output : value.getOutputDefinition())
                if (!output.isEmpty()) add(result, id, CraftResource.item(output), output.getCount(), List.of(main, extra));
        } else if (recipe instanceof ItemStackToChemicalRecipe value) {
            var input = itemIngredient(value.getInput());
            for (ChemicalStack output : value.getOutputDefinition())
                add(result, id, chemical(output), output.getAmount(), List.of(input));
        } else if (recipe instanceof ItemStackToFluidRecipe value) {
            var input = itemIngredient(value.getInput());
            for (FluidStack output : value.getOutputDefinition())
                add(result, id, fluid(output), output.getAmount(), List.of(input));
        } else if (recipe instanceof RotaryRecipe value) {
            if (value.hasFluidToChemical()) {
                var input = fluidIngredient(value.getFluidInput());
                for (ChemicalStack output : value.getChemicalOutputDefinition())
                    add(result, id, chemical(output), output.getAmount(), List.of(input));
            }
            if (value.hasChemicalToFluid()) {
                var input = chemicalIngredient(value.getChemicalInput());
                for (FluidStack output : value.getFluidOutputDefinition())
                    add(result, id, fluid(output), output.getAmount(), List.of(input));
            }
        } else if (recipe instanceof ChemicalToChemicalRecipe value) {
            var input = chemicalIngredient(value.getInput());
            for (ChemicalStack output : value.getOutputDefinition())
                add(result, id, chemical(output), output.getAmount(), List.of(input));
        } else if (recipe instanceof ChemicalChemicalToChemicalRecipe value) {
            var left = chemicalIngredient(value.getLeftInput());
            var right = chemicalIngredient(value.getRightInput());
            for (ChemicalStack output : value.getOutputDefinition())
                add(result, id, chemical(output), output.getAmount(), List.of(left, right));
        } else if (recipe instanceof FluidChemicalToChemicalRecipe value) {
            var fluid = fluidIngredient(value.getFluidInput());
            var chemical = chemicalIngredient(value.getChemicalInput());
            for (ChemicalStack output : value.getOutputDefinition())
                add(result, id, chemical(output), output.getAmount(), List.of(fluid, chemical));
        } else if (recipe instanceof FluidToFluidRecipe value) {
            var input = fluidIngredient(value.getInput());
            for (FluidStack output : value.getOutputDefinition())
                add(result, id, fluid(output), output.getAmount(), List.of(input));
        } else if (recipe instanceof ElectrolysisRecipe value) {
            var input = fluidIngredient(value.getInput());
            for (var output : value.getOutputDefinition()) {
                add(result, id, chemical(output.left()), output.left().getAmount(), List.of(input),
                        List.of(new RecipeSpec.OutputSpec<>(chemical(output.right()), output.right().getAmount())));
                add(result, id, chemical(output.right()), output.right().getAmount(), List.of(input),
                        List.of(new RecipeSpec.OutputSpec<>(chemical(output.left()), output.left().getAmount())));
            }
        } else if (recipe instanceof PressurizedReactionRecipe value) {
            var item = itemIngredient(value.getInputSolid());
            var fluid = fluidIngredient(value.getInputFluid());
            var chemicalInput = chemicalIngredient(value.getInputChemical());
            var inputs = List.of(item, fluid, chemicalInput);
            for (var output : value.getOutputDefinition()) {
                if (!output.item().isEmpty()) {
                    var byproducts = output.chemical().isEmpty() ? List.<RecipeSpec.OutputSpec<CraftResource>>of()
                            : List.of(new RecipeSpec.OutputSpec<>(chemical(output.chemical()), output.chemical().getAmount()));
                    add(result, id, CraftResource.item(output.item()), output.item().getCount(), inputs, byproducts);
                }
                if (!output.chemical().isEmpty()) {
                    var byproducts = output.item().isEmpty() ? List.<RecipeSpec.OutputSpec<CraftResource>>of()
                            : List.of(new RecipeSpec.OutputSpec<>(CraftResource.item(output.item()), output.item().getCount()));
                    add(result, id, chemical(output.chemical()), output.chemical().getAmount(), inputs, byproducts);
                }
            }
        } else if (recipe instanceof ChemicalCrystallizerRecipe value) {
            var input = chemicalIngredient(value.getInput());
            for (ItemStack output : value.getOutputDefinition())
                if (!output.isEmpty()) add(result, id, CraftResource.item(output), output.getCount(), List.of(input));
        } else if (recipe instanceof ItemStackChemicalToItemStackRecipe value) {
            var item = itemIngredient(value.getItemInput());
            var chemical = chemicalIngredient(value.getChemicalInput(), value.perTickUsage() ? 200 : 1);
            for (ItemStack output : value.getOutputDefinition())
                if (!output.isEmpty()) add(result, id, CraftResource.item(output), output.getCount(), List.of(item, chemical));
        } else if (recipe instanceof ChemicalDissolutionRecipe value) {
            var item = itemIngredient(value.getItemInput());
            var chemical = chemicalIngredient(value.getChemicalInput(), value.perTickUsage() ? 100 : 1);
            for (ChemicalStack output : value.getOutputDefinition())
                add(result, id, chemical(output), output.getAmount(), List.of(item, chemical));
        }
        return result.stream().filter(spec -> spec.ingredients().stream().allMatch(value -> value != null)).toList();
    }

    private static void add(List<RecipeSpec<CraftResource>> result, String id, CraftResource output,
            long count, List<RecipeSpec.IngredientSpec<CraftResource>> inputs) {
        add(result, id, output, count, inputs, List.of());
    }

    private static void add(List<RecipeSpec<CraftResource>> result, String id, CraftResource output,
            long count, List<RecipeSpec.IngredientSpec<CraftResource>> inputs,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts) {
        if (output != null && count > 0 && inputs.stream().allMatch(value -> value != null)
                && byproducts.stream().allMatch(value -> value != null && value.resource() != null)) {
            result.add(new RecipeSpec<>(id, output, count, inputs, byproducts));
        }
    }

    private static RecipeSpec.IngredientSpec<CraftResource> itemIngredient(ItemStackIngredient input) {
        List<ItemStack> representations = input.getRepresentations();
        if (representations.isEmpty()) return null;
        return new RecipeSpec.IngredientSpec<>(representations.stream()
                .map(CraftResource::item).distinct().toList(), input.getNeededAmount(representations.getFirst()));
    }

    private static RecipeSpec.IngredientSpec<CraftResource> fluidIngredient(FluidStackIngredient input) {
        List<FluidStack> representations = input.getRepresentations();
        if (representations.isEmpty()) return null;
        return new RecipeSpec.IngredientSpec<>(representations.stream()
                .map(MekanismRecipeSupport::fluid).distinct().toList(), input.getNeededAmount(representations.getFirst()));
    }

    private static RecipeSpec.IngredientSpec<CraftResource> chemicalIngredient(ChemicalStackIngredient input) {
        return chemicalIngredient(input, 1);
    }

    /** Match Mekanism's native JEI/EMI baseline, not its per-tick JSON unit.
     * Advanced machines/factories use 200 ticks; dissolution uses 100.
     * Non-per-tick recipes (notably metallurgic infusion) must never be multiplied.
     * This decoded total is shared by planning, bound JEI normalization and dispatch.
     */
    private static RecipeSpec.IngredientSpec<CraftResource> chemicalIngredient(ChemicalStackIngredient input, int ticks) {
        List<ChemicalStack> representations = input.getRepresentations();
        if (representations.isEmpty()) return null;
        return new RecipeSpec.IngredientSpec<>(representations.stream()
                .map(MekanismRecipeSupport::chemical).distinct().toList(), Math.multiplyExact(input.amount(), ticks));
    }

    private static CraftResource fluid(FluidStack stack) {
        return stack.isEmpty() ? null : CraftResource.fluid(stack.getFluid());
    }

    private static CraftResource chemical(ChemicalStack stack) {
        return stack.isEmpty() ? null : CraftResource.chemical(stack.getTypeRegistryName());
    }
}
