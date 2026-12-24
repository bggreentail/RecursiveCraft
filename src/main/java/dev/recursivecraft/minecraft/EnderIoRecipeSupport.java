package dev.recursivecraft.minecraft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import com.enderio.enderio.content.machines.sag_mill.SagMillingRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Display output counts are per successful roll, never guaranteed side-product credits. */
final class EnderIoRecipeSupport {
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder) {
        if(!(holder.value() instanceof SagMillingRecipe recipe))return List.of();
        var inputs=Arrays.stream(recipe.input().getItems()).filter(stack->!stack.isEmpty()).map(CraftResource::item).distinct().toList();
        if(inputs.isEmpty())return List.of();
        var result=new ArrayList<RecipeSpec<CraftResource>>();
        for(int i=0;i<recipe.outputs().size();i++) {
            var output=recipe.outputs().get(i);
            if(!output.isPresent()||output.chance()<=0)continue;
            var stack=output.getItemStack();if(stack.isEmpty())continue;
            String id=holder.id().toString()+(i==0?"":"/recursivecraft_output_"+i);
            result.add(new RecipeSpec<>(id,CraftResource.item(stack),stack.getCount(),
                    List.of(new RecipeSpec.IngredientSpec<>(inputs,1))));
        }
        return result;
    }
}
