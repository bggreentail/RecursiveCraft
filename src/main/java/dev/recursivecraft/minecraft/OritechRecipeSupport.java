package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.world.item.crafting.RecipeHolder;
import rearth.oritech.init.recipes.*;

/** Oritech has no vanilla result: use its native item and Architectury fluid lists. */
final class OritechRecipeSupport {
    static boolean supports(RecipeHolder<?> h){return h.value() instanceof OritechRecipe;}
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> h){
        var r=(OritechRecipe)h.value();
        if(!Set.of(RecipeContent.PULVERIZER,RecipeContent.GRINDER,RecipeContent.ASSEMBLER,RecipeContent.FOUNDRY,RecipeContent.CENTRIFUGE,RecipeContent.CENTRIFUGE_FLUID,RecipeContent.REFINERY,RecipeContent.ATOMIC_FORGE,RecipeContent.COOLER).contains(r.getOriType()))return List.of();
        var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for(var i:r.getInputs()){
            var alternatives=Arrays.stream(i.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();
            if(alternatives.isEmpty())return List.of();inputs.add(new RecipeSpec.IngredientSpec<>(alternatives,1));
        }
        // Native construction copies EMPTY with withAmount(0); isEmpty compares
        // identity, so amount is the native processing contract for no fluid.
        if(r.getFluidInput()!=null&&r.getFluidInput().amount()>0){
            var alternatives=r.getFluidInput().getFluidStacks().stream().filter(s->!s.isEmpty()).map(s->CraftResource.fluid(s.getFluid())).distinct().toList();
            if(alternatives.isEmpty())return List.of();inputs.add(new RecipeSpec.IngredientSpec<>(alternatives,r.getFluidInput().amount()));
        }
        var outputs=new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
        r.getResults().stream().filter(s->!s.isEmpty()).forEach(s->outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.item(s),s.getCount())));
        r.getFluidOutputs().stream().filter(s->!s.isEmpty()).forEach(s->outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.fluid(s.getFluid()),s.getAmount())));
        var result=new ArrayList<RecipeSpec<CraftResource>>();
        if(inputs.isEmpty())return List.of();
        for(int i=0;i<outputs.size();i++){var primary=outputs.get(i);var rest=new ArrayList<>(outputs);rest.remove(i);result.add(new RecipeSpec<>(h.id().toString(),primary.resource(),primary.amount(),inputs,rest));}
        return List.copyOf(result);
    }
}
