package dev.recursivecraft.minecraft;

import com.enderio.enderio.content.enchanter.EnchanterRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.*;
import java.util.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** Explicit adapters for GUI-only recipes; JEI display data is never execution authority. */
public final class GuiOnlyRecipes {
    public static boolean family(String family){
        return family.equals("enderio:enchanting")||family.equals("enderio:enchanter")||family.equals("mysticalagriculture:enchanter");
    }
    public static boolean supports(RecipeHolder<?> holder){return !machine(holder).isEmpty();}
    public static String machine(RecipeHolder<?> holder){
        if(holder==null)return "";
        if(net.neoforged.fml.ModList.get().isLoaded("enderio")&&holder.value() instanceof EnchanterRecipe)return "enderio:enchanter";
        if(net.neoforged.fml.ModList.get().isLoaded("mysticalagriculture")&&MysticalEnchanterRecipes.supports(holder))return "mysticalagriculture:enchanter";
        return "";
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder,net.minecraft.core.HolderLookup.Provider registries){
        if(machine(holder).equals("mysticalagriculture:enchanter"))return MysticalEnchanterRecipes.specs(holder,registries);
        return specs(holder);
    }
    /** Return the original mod's result stack, preserving components the planner need not decode. */
    public static ItemStack nativeOutput(RecipeHolder<?> holder,net.minecraft.core.HolderLookup.Provider registries,String specId){
        if(holder==null||specId==null)return ItemStack.EMPTY;
        String prefix=holder.id()+"/recursivecraft_output_";
        if(!specId.startsWith(prefix))return ItemStack.EMPTY;
        int level;
        try{level=Integer.parseInt(specId.substring(prefix.length()));}
        catch(NumberFormatException invalid){return ItemStack.EMPTY;}
        if(net.neoforged.fml.ModList.get().isLoaded("enderio")&&holder.value() instanceof EnchanterRecipe recipe){
            if(level<1||level>recipe.enchantment().value().getMaxLevel())return ItemStack.EMPTY;
            return recipe.getBookForLevel(level);
        }
        if(holder.value() instanceof com.blakebr0.mysticalagriculture.api.crafting.IEnchanterRecipe recipe)
            return MysticalEnchanterRecipes.output(recipe,registries,level);
        return ItemStack.EMPTY;
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder){
        if(!net.neoforged.fml.ModList.get().isLoaded("enderio")||!(holder.value() instanceof EnchanterRecipe recipe))return List.of();
        var result=new ArrayList<RecipeSpec<CraftResource>>();
        var choices=Arrays.stream(recipe.input().getItems()).map(CraftResource::item).distinct().toList();
        var lapis=Arrays.stream(Ingredient.of(net.neoforged.neoforge.common.Tags.Items.GEMS_LAPIS).getItems()).map(CraftResource::item).distinct().toList();
        if(choices.isEmpty()||lapis.isEmpty())return List.of();
        for(int level=1;level<=recipe.enchantment().value().getMaxLevel();level++){
            long xp=ExperienceMath.pointsForLevel(recipe.getXPCostForLevel(level));
            result.add(new RecipeSpec<>(holder.id()+"/recursivecraft_output_"+level,CraftResource.item(recipe.getBookForLevel(level)),1,List.of(
                    new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(Items.WRITABLE_BOOK)),1),
                    new RecipeSpec.IngredientSpec<>(choices,(long)recipe.input().count()*level),
                    new RecipeSpec.IngredientSpec<>(lapis,recipe.getLapisForLevel(level)),
                    new RecipeSpec.IngredientSpec<>(List.of(ExperienceBudget.RESOURCE),xp))));
        }
        return List.copyOf(result);
    }
    private GuiOnlyRecipes(){}
}
