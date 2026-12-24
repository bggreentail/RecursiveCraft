package dev.recursivecraft.minecraft;

import com.blakebr0.mysticalagriculture.api.crafting.IAwakeningRecipe;
import com.blakebr0.mysticalagriculture.api.crafting.IInfusionRecipe;
import com.blakebr0.mysticalagriculture.api.crafting.ISoulExtractionRecipe;
import com.blakebr0.mysticalagriculture.api.util.MobSoulUtils;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Adds the altar center item and awakening essences omitted by getIngredients(). */
final class MysticalAgricultureRecipeSupport {
    static List<Ingredient> ingredients(RecipeHolder<?> holder){
        var result=new ArrayList<Ingredient>();
        if(holder.value() instanceof IInfusionRecipe recipe)result.add(recipe.getAltarIngredient());
        else if(holder.value() instanceof IAwakeningRecipe recipe)result.add(recipe.getAltarIngredient());
        else return List.of();
        holder.value().getIngredients().stream().filter(i->!i.isEmpty()).forEach(result::add);
        return result;
    }
    private MysticalAgricultureRecipeSupport() {
    }

    static List<RecipeSpec<CraftResource>> specsFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if(holder.value() instanceof ISoulExtractionRecipe extraction)
            return soulExtractionSpecs(holder,extraction,registries);
        Ingredient altarIngredient;
        if (holder.value() instanceof IInfusionRecipe infusion) {
            altarIngredient = infusion.getAltarIngredient();
        } else if (holder.value() instanceof IAwakeningRecipe awakening) {
            altarIngredient = awakening.getAltarIngredient();
        } else {
            return List.of();
        }
        ItemStack output = holder.value().getResultItem(registries);
        if (output.isEmpty()) return List.of();
        List<RecipeSpec.IngredientSpec<CraftResource>> inputs = new ArrayList<>();
        if (!addIngredient(inputs, altarIngredient, 1)) return List.of();
        for (Ingredient ingredient : holder.value().getIngredients()) {
            if (!ingredient.isEmpty() && !addIngredient(inputs, ingredient, 1)) return List.of();
        }
        if (holder.value() instanceof IAwakeningRecipe awakening) {
            for (ItemStack essence : awakening.getEssences()) {
                if (essence.isEmpty()) continue;
                CraftResource resource = CraftResource.item(essence);
                if (resource == null) return List.of();
                inputs.add(new RecipeSpec.IngredientSpec<>(
                        List.of(resource), Math.max(1, essence.getCount())));
            }
        }
        return List.of(new RecipeSpec<>(holder.id().toString(),
                CraftResource.item(output), output.getCount(), inputs));
    }

    /** The machine modifies its jar in place; its JEI result is only the first increment. */
    private static List<RecipeSpec<CraftResource>> soulExtractionSpecs(RecipeHolder<?> holder,
            ISoulExtractionRecipe extraction,HolderLookup.Provider registries) {
        if(extraction.getMobSoulType()==null || !Double.isFinite(extraction.getSouls())
                || extraction.getSouls()<=0 || extraction.getIngredients().isEmpty())return List.of();
        ItemStack sample=holder.value().getResultItem(registries);
        if(sample.isEmpty())return List.of();
        List<RecipeSpec.IngredientSpec<CraftResource>> material=new ArrayList<>();
        if(!addIngredient(material,extraction.getIngredients().getFirst(),1))return List.of();
        ItemStack previous=new ItemStack(sample.getItem());
        var specs=new ArrayList<RecipeSpec<CraftResource>>();
        // Repeatedly apply the original soul mutation, including its cap and
        // rounding. The output and next input use the exact resulting stack.
        for(int stage=1;stage<=1024;stage++) {
            ItemStack next=previous.copy();
            MobSoulUtils.addSoulsToJar(next,extraction.getMobSoulType(),extraction.getSouls());
            CraftResource before=CraftResource.item(previous),after=CraftResource.item(next);
            if(before==null||after==null||before.equals(after))break;
            specs.add(new RecipeSpec<>(holder.id()+"/recursivecraft_output_"+stage,after,1,
                    List.of(material.getFirst(),new RecipeSpec.IngredientSpec<>(List.of(before),1))));
            previous=next;
            if(MobSoulUtils.isJarFull(next))break;
        }
        return List.copyOf(specs);
    }

    private static boolean addIngredient(
            List<RecipeSpec.IngredientSpec<CraftResource>> target,
            Ingredient ingredient, long amount) {
        List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                .filter(stack -> !stack.isEmpty())
                .map(CraftResource::item)
                .filter(value -> value != null)
                .distinct().toList();
        if (alternatives.isEmpty()) return false;
        target.add(new RecipeSpec.IngredientSpec<>(alternatives, amount));
        return true;
    }
}
