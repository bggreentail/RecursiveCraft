package dev.recursivecraft.minecraft;

import com.blakebr0.mysticalagriculture.api.crafting.IEnchanterRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;

/** Native, level-specific GUI recipes. MA charges materials, not player experience. */
final class MysticalEnchanterRecipes {
    static boolean supports(RecipeHolder<?> holder){return holder.value() instanceof IEnchanterRecipe;}
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder,HolderLookup.Provider registries){
        if(!(holder.value() instanceof IEnchanterRecipe recipe))return List.of();
        var source=recipe.getIngredients();
        if(source.size()!=2)return List.of();
        var result=new ArrayList<RecipeSpec<CraftResource>>();
        for(int level=1;level<=recipe.getEnchantment().value().getMaxLevel();level++){
            var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
            for(int i=0;i<2;i++){
                int count=Math.multiplyExact(recipe.getCount(i),level);
                if(count<=0)return List.of();
                var alternatives=Arrays.stream(source.get(i).getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();
                if(alternatives.isEmpty())return List.of();
                inputs.add(new RecipeSpec.IngredientSpec<>(alternatives,count));
            }
            var output=output(recipe,registries,level);
            if(output.isEmpty())continue;
            inputs.add(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(Items.BOOK)),1));
            result.add(new RecipeSpec<>(holder.id()+"/recursivecraft_output_"+level,CraftResource.item(output),output.getCount(),inputs));
        }
        return List.copyOf(result);
    }

    static ItemStack output(IEnchanterRecipe recipe,HolderLookup.Provider registries,int level){
        if(level<1||level>recipe.getEnchantment().value().getMaxLevel())return ItemStack.EMPTY;
        var source=recipe.getIngredients();
        if(source.size()!=2)return ItemStack.EMPTY;
        var stacks=new ArrayList<ItemStack>();
        for(int i=0;i<2;i++){
            int count=Math.multiplyExact(recipe.getCount(i),level);
            var sample=Arrays.stream(source.get(i).getItems()).filter(s->!s.isEmpty())
                    .findFirst().orElse(ItemStack.EMPTY);
            if(count<=0||sample.isEmpty())return ItemStack.EMPTY;
            stacks.add(sample.copyWithCount(count));
        }
        stacks.add(Items.BOOK.getDefaultInstance());
        var input=CraftingInput.of(3,1,stacks);
        // Counted inputs must really select this native level, including custom recipes.
        if(recipe.getMaxResultEnchantmentLevel(input)!=level)return ItemStack.EMPTY;
        return recipe.assemble(input,registries,level);
    }
}
