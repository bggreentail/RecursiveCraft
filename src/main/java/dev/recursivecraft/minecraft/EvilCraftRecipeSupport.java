package dev.recursivecraft.minecraft;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.crafting.*;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import org.cyclops.evilcraft.core.recipe.type.*;

/** Native blood requirements and weather components; dynamic biome extraction has no fixed result. */
final class EvilCraftRecipeSupport {
    static boolean supports(RecipeHolder<?> h){return h.value() instanceof RecipeBloodInfuser||h.value() instanceof RecipeEnvironmentalAccumulator;}
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> h,HolderLookup.Provider registry){
        var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();net.minecraft.world.item.ItemStack output;
        if(h.value() instanceof RecipeBloodInfuser r){
            if(r.getInputIngredient().isEmpty()||r.getInputFluid().isEmpty()||r.getInputFluid().get().isEmpty()||!add(inputs,r.getInputIngredient().get()))return List.of();
            var fluid=r.getInputFluid().get();inputs.add(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.fluid(fluid.getFluid())),fluid.getAmount()));output=r.getOutputItemFirst();
        }else{var r=(RecipeEnvironmentalAccumulator)h.value();if(r instanceof RecipeEnvironmentalAccumulatorBiomeExtract)return List.of();var groups=new LinkedHashMap<CraftResource,ArrayList<CraftResource>>();var counts=new HashMap<CraftResource,Long>();for(var input:r.getInputIngredient().getItems()){if(input.isEmpty())continue;var actual=r.assemble(new RecipeEnvironmentalAccumulator.InventoryDummy(input.copy()),registry);if(actual.isEmpty())continue;var key=CraftResource.item(actual);groups.computeIfAbsent(key,k->new ArrayList<>()).add(CraftResource.item(input));counts.put(key,(long)actual.getCount());}return groups.entrySet().stream().map(e->new RecipeSpec<>(h.id().toString(),e.getKey(),counts.get(e.getKey()),List.of(new RecipeSpec.IngredientSpec<>(e.getValue().stream().distinct().toList(),1)))).toList();}
        return output.isEmpty()?List.of():List.of(new RecipeSpec<>(h.id().toString(),CraftResource.item(output),output.getCount(),inputs));
    }
    static boolean add(List<RecipeSpec.IngredientSpec<CraftResource>> inputs,Ingredient i){var keys=Arrays.stream(i.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();if(keys.isEmpty())return false;inputs.add(new RecipeSpec.IngredientSpec<>(keys,1));return true;}
}
