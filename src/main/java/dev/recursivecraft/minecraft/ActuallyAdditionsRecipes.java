package dev.recursivecraft.minecraft;

import de.ellpeck.actuallyadditions.mod.crafting.*;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.crafting.*;

public final class ActuallyAdditionsRecipes {
    public static boolean supports(RecipeHolder<?> holder){return holder!=null&&(holder.value() instanceof LaserRecipe||holder.value() instanceof EmpowererRecipe);}
    public static List<Ingredient> inputs(RecipeHolder<?> holder){
        if(holder.value() instanceof LaserRecipe r)return List.of(r.getInput());
        if(holder.value() instanceof EmpowererRecipe r)return List.of(r.getInput(),r.getStandOne(),r.getStandTwo(),r.getStandThree(),r.getStandFour());
        return List.of();
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder,HolderLookup.Provider registries){
        if(!supports(holder))return List.of();
        var ingredients=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for(var input:inputs(holder)){
            var choices=Arrays.stream(input.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();
            if(choices.isEmpty())return List.of();ingredients.add(new RecipeSpec.IngredientSpec<>(choices,1));
        }
        var output=holder.value().getResultItem(registries);return output.isEmpty()?List.of():List.of(new RecipeSpec<>(holder.id().toString(),CraftResource.item(output),output.getCount(),ingredients));
    }
    private ActuallyAdditionsRecipes(){}
}
