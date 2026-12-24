package dev.recursivecraft.minecraft;

import cy.jdkdigital.productivebees.common.recipe.*;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredient;
import cy.jdkdigital.productivebees.common.entity.bee.ConfigurableBee;
import cy.jdkdigital.productivebees.setup.BeeReloadListener;
import cy.jdkdigital.productivebees.init.ModTags;
import dev.recursivecraft.runtime.*;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.*;

/** Reads the pack's native bee definitions, including per-parent food counts. */
public final class ProductiveBeeRecipes {
    public static final String CONVERSION="productivebees:bee_conversion", BREEDING="productivebees:bee_breeding";
    public static boolean supports(RecipeHolder<?> holder){return holder!=null&&(holder.value() instanceof BeeConversionRecipe||holder.value() instanceof BeeBreedingRecipe);}
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder){
        if(holder.value() instanceof BeeConversionRecipe r){
            if(r.source.get()==null||r.result.get()==null||!(r.chance>0))return List.of();
            var item=ingredient(r.item,1);if(item==null)return List.of();
            return List.of(new RecipeSpec<>(holder.id().toString(),bee(r.result.get(),false),1,
                    List.of(new RecipeSpec.IngredientSpec<>(List.of(bee(r.source.get(),false)),1),item)));
        }
        if(holder.value() instanceof BeeBreedingRecipe r){
            var p1=r.parent1.get();var p2=r.parent2.get();var out=r.offspring.get();
            if(p1==null||p2==null||out==null)return List.of();
            var f1=food(p1);var f2=food(p2);if(f1==null||f2==null)return List.of();
            long reuse=r.parentDeathChance>0?1:Long.MAX_VALUE;
            var cages=BuiltInRegistries.ITEM.stream().filter(item->dev.recursivecraft.runtime.BeeResources.cage(CraftResource.item(item)))
                    .map(CraftResource::item).toList();if(cages.isEmpty())return List.of();
            return List.of(new RecipeSpec<>(holder.id().toString(),bee(out,false),1,List.of(
                    new RecipeSpec.IngredientSpec<>(cages,1),
                    new RecipeSpec.IngredientSpec<>(List.of(bee(p1,true)),1,reuse),
                    new RecipeSpec.IngredientSpec<>(List.of(bee(p2,true)),1,reuse),f1,f2)));
        }return List.of();
    }
    public static CraftResource bee(BeeIngredient bee,boolean adult){return BeeResources.of(bee.getBeeType(),adult);}
    private static RecipeSpec.IngredientSpec<CraftResource> food(BeeIngredient bee){
        var data=BeeReloadListener.INSTANCE.getData(bee.getBeeType().toString());
        return data==null?ingredient(Ingredient.of(ModTags.DEFAULT_BREEDING),1):
                ingredient(ConfigurableBee.getBreedingIngredientFromString(data.getString("breedingItem")),data.getInt("breedingItemCount"));
    }
    private static RecipeSpec.IngredientSpec<CraftResource> ingredient(Ingredient ingredient,long count){
        if(count<1)return null;
        var choices=Arrays.stream(ingredient.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();
        return choices.isEmpty()?null:new RecipeSpec.IngredientSpec<>(choices,count);
    }
    private ProductiveBeeRecipes(){}
}
