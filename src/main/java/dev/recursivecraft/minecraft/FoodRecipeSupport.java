package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import vectorwing.farmersdelight.common.crafting.*;

/** Native containers are consumed per serving; tools remain player-owned operating equipment. */
final class FoodRecipeSupport {
    static boolean farmers(RecipeHolder<?> h){return h.value() instanceof CookingPotRecipe||h.value() instanceof CuttingBoardRecipe;}
    static List<RecipeSpec<CraftResource>> farmersSpecs(RecipeHolder<?> h,HolderLookup.Provider registries){
        var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for(var i:h.value().getIngredients())if(!add(inputs,i,1))return List.of();
        if(h.value() instanceof CookingPotRecipe r){
            var out=r.getResultItem(registries);if(out.isEmpty())return List.of();
            if(!r.getOutputContainer().isEmpty())inputs.add(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(r.getOutputContainer())),out.getCount()));
            return List.of(new RecipeSpec<>(h.id().toString(),CraftResource.item(out),out.getCount(),inputs));
        }
        var r=(CuttingBoardRecipe)h.value();var fixed=r.getRollableResults().stream().filter(x->x.chance()>=1&&!x.stack().isEmpty()).toList();
        var out=new ArrayList<RecipeSpec<CraftResource>>();for(var primary:fixed){var secondary=new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();for(var x:r.getRollableResults())if(x!=primary&&x.chance()>0&&!x.stack().isEmpty())secondary.add(new RecipeSpec.OutputSpec<>(CraftResource.item(x.stack()),x.stack().getCount(),Math.min(1_000_000,Math.round(x.chance()*1_000_000))));out.add(new RecipeSpec<>(h.id().toString(),CraftResource.item(primary.stack()),primary.stack().getCount(),inputs,secondary));}return out;
    }
    static boolean toaster(RecipeHolder<?> h){return h.value() instanceof net.blay09.mods.cookingforblockheads.recipe.ToasterRecipe;}
    static List<RecipeSpec<CraftResource>> toasterSpecs(RecipeHolder<?> h,HolderLookup.Provider registries){
        var out=h.value().getResultItem(registries);var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        return out.isEmpty()||!add(inputs,((ToasterIngredientAccess)h.value()).recursivecraft$ingredient(),1)?List.of():List.of(new RecipeSpec<>(h.id().toString(),CraftResource.item(out),out.getCount(),inputs));
    }
    static boolean add(List<RecipeSpec.IngredientSpec<CraftResource>> list,Ingredient ingredient,long n){var keys=Arrays.stream(ingredient.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();if(keys.isEmpty())return false;list.add(new RecipeSpec.IngredientSpec<>(keys,n));return true;}
}
