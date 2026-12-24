package dev.recursivecraft.minecraft;

import de.ellpeck.naturesaura.Helper;
import de.ellpeck.naturesaura.blocks.multi.Multiblocks;
import de.ellpeck.naturesaura.recipes.*;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** Native ingredients are fields; ModRecipe's vanilla ingredient list is empty. */
final class NaturesAuraRecipeSupport {
    static boolean supports(RecipeHolder<?> h){return h.value() instanceof ModRecipe;}
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> h){
        var in=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();ItemStack out;
        if(h.value() instanceof AltarRecipe r){if(!add(in,r.input,Helper.getIngredientAmount(r.input)))return List.of();out=r.output;}
        else if(h.value() instanceof OfferingRecipe r){if(!add(in,r.input,Helper.getIngredientAmount(r.input))||!add(in,r.startItem,1))return List.of();out=r.output;}
        else if(h.value() instanceof TreeRitualRecipe r){
            if(!add(in,r.saplingType,1))return List.of();for(var i:r.ingredients)if(!add(in,i,1))return List.of();
            var powder=new LinkedHashMap<CraftResource,Long>();Multiblocks.TREE_RITUAL.forEach(BlockPos.ZERO,'G',(p,m)->{powder.merge(CraftResource.item(m.defaultState().getBlock().asItem()),1L,Long::sum);return true;});powder.forEach((k,n)->in.add(new RecipeSpec.IngredientSpec<>(List.of(k),n)));out=r.output;
        }else return List.of(); // Living entities are not fixed item products.
        return out.isEmpty()?List.of():List.of(new RecipeSpec<>(h.id().toString(),CraftResource.item(out),out.getCount(),in));
    }
    static boolean add(List<RecipeSpec.IngredientSpec<CraftResource>> list,Ingredient ingredient,long n){var a=Arrays.stream(ingredient.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();if(a.isEmpty()||n<1)return false;list.add(new RecipeSpec.IngredientSpec<>(a,n));return true;}
}
