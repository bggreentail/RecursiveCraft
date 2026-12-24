package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;

/** AE2LT's server recipe, including every structure ingredient, not JEI's center-only display. */
public final class LightningRitualRecipes {
    public static final String FAMILY="ae2lt:lightning_strike";
    public record Part(BlockPos offset,Block block,boolean consume){}
    public record Definition(Block input,Block output,boolean natural,List<Part> parts){}
    public static Definition definition(RecipeHolder<?> holder){
        if(holder==null||!holder.value().getClass().getName().equals("com.moakiee.ae2lt.lightning.strike.LightningStrikeRecipe"))return null;
        try{
            var recipe=holder.value();var type=recipe.getClass();var parts=new ArrayList<Part>();
            for(var req:(List<?>)type.getMethod("requirements").invoke(recipe)){
                parts.add(new Part((BlockPos)req.getClass().getMethod("offset").invoke(req),(Block)req.getClass().getMethod("block").invoke(req),(boolean)req.getClass().getMethod("consume").invoke(req)));
            }
            return new Definition((Block)type.getMethod("centerInput").invoke(recipe),(Block)type.getMethod("centerOutput").invoke(recipe),(boolean)type.getMethod("requiresNaturalLightning").invoke(recipe),List.copyOf(parts));
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Unable to read AE2LT ritual "+holder.id(),e);}
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder){
        var def=definition(holder);if(def==null)return List.of();
        var ingredients=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        ingredients.add(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(def.input().asItem())),1));
        var ring=new LinkedHashMap<CraftResource,Long>();
        for(var part:def.parts())ring.merge(CraftResource.item(part.block().asItem()),1L,Long::sum);
        ring.forEach((resource,count)->ingredients.add(new RecipeSpec.IngredientSpec<>(List.of(resource),count,Long.MAX_VALUE)));
        return List.of(new RecipeSpec<>(holder.id().toString(),CraftResource.item(def.output().asItem()),1,ingredients));
    }
    private LightningRitualRecipes(){}
}
