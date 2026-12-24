package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import me.desht.pneumaticcraft.api.crafting.recipe.*;

/** Native quantities and outputs, including recipes whose vanilla ingredient list is empty. */
final class PneumaticCraftRecipeSupport {
    static boolean supports(RecipeHolder<?> holder) { return holder.value() instanceof PneumaticCraftRecipe; }
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder) {
        try { return decode(holder); } catch (IllegalArgumentException missingTag) { return List.of(); }
    }
    private static List<RecipeSpec<CraftResource>> decode(RecipeHolder<?> holder) {
        var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        var outputs=new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
        var recipe=holder.value();
        if(recipe instanceof me.desht.pneumaticcraft.common.recipes.machine.PressureChamberRecipeImpl r) {
            r.getInputs().forEach(i->item(inputs,i.ingredient(),i.count()));
            r.getOutputs().forEach(s->output(outputs,s));
        } else if(recipe instanceof ThermoPlantRecipe r) {
            r.getInputItem().filter(i->!i.isEmpty()).ifPresent(i->item(inputs,i,1));r.getInputFluid().ifPresent(i->fluid(inputs,i));
            output(outputs,r.getOutputItem());output(outputs,r.getOutputFluid());
        } else if(recipe instanceof AssemblyRecipe r) {
            item(inputs,r.getInput().ingredient(),r.getInputAmount());output(outputs,r.getOutput());
        } else if(recipe instanceof RefineryRecipe r) {
            fluid(inputs,r.getInput());r.getOutputs().forEach(s->output(outputs,s));
        } else if(recipe instanceof FluidMixerRecipe r) {
            fluid(inputs,r.getInput1());fluid(inputs,r.getInput2());output(outputs,r.getOutputFluid());output(outputs,r.getOutputItem());
        } else return List.of(); // Dynamic enchanting/UV recipes have no fixed guaranteed result.
        if(inputs.isEmpty()||inputs.stream().anyMatch(i->i.alternatives().isEmpty()))return List.of();
        var result=new ArrayList<RecipeSpec<CraftResource>>();
        for(int i=0;i<outputs.size();i++) {
            var out=outputs.get(i);var rest=new ArrayList<>(outputs);rest.remove(i);
            result.add(new RecipeSpec<>(holder.id().toString(),out.resource(),out.amount(),inputs,rest));
        }
        return List.copyOf(result);
    }
    private static void item(List<RecipeSpec.IngredientSpec<CraftResource>> list,Ingredient i,long count) {
        list.add(new RecipeSpec.IngredientSpec<>(Arrays.stream(i.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList(),count));
    }
    private static void fluid(List<RecipeSpec.IngredientSpec<CraftResource>> list,SizedFluidIngredient i) {
        list.add(new RecipeSpec.IngredientSpec<>(Arrays.stream(i.ingredient().getStacks()).filter(s->!s.isEmpty()).map(s->CraftResource.fluid(s.getFluid())).distinct().toList(),i.amount()));
    }
    private static void output(List<RecipeSpec.OutputSpec<CraftResource>> list,ItemStack s) { if(!s.isEmpty())list.add(new RecipeSpec.OutputSpec<>(CraftResource.item(s),s.getCount())); }
    private static void output(List<RecipeSpec.OutputSpec<CraftResource>> list,FluidStack s) { if(!s.isEmpty())list.add(new RecipeSpec.OutputSpec<>(CraftResource.fluid(s.getFluid()),s.getAmount())); }
}
