package dev.recursivecraft.minecraft;

import appeng.recipes.transform.TransformRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;

/** Only adapters with known world execution semantics become automated recipes. */
public final class WorldInteractionRecipes {
    private record FamilySnapshot(Object source,Set<String> families) {}
    private static final Map<RecipeManager,FamilySnapshot> FAMILIES = new WeakHashMap<>();
    public enum Condition { EXPLOSION, LIGHTNING, FLUID }
    public record Input(Ingredient ingredient,int amount){}
    public record Definition(Condition condition,List<Input> inputs,List<CraftResource> catalysts,long catalystAmount,int batchSize){
        public Definition{inputs=List.copyOf(inputs);catalysts=List.copyOf(catalysts);}
    }
    public static boolean supports(RecipeHolder<?> holder){
        return holder!=null&&(holder.value() instanceof TransformRecipe||holder.value().getClass().getName().equals("com.moakiee.ae2lt.lightning.LightningTransformRecipe"));
    }
    public static Definition definition(RecipeHolder<?> holder){
        if(!supports(holder))return null;
        if(holder.value() instanceof TransformRecipe recipe){
            var inputs=recipe.getIngredients().stream().map(i->new Input(i,1)).toList();
            var condition=recipe.getCircumstance();
            if(condition.isExplosion())return new Definition(Condition.EXPLOSION,inputs,List.of(CraftResource.item(Items.TNT)),1,1024);
            if(condition.isFluid())return new Definition(Condition.FLUID,inputs,List.of(),0,1024);
            return null;
        }
        try{
            var inputs=new ArrayList<Input>();
            for(var value:(List<?>)holder.value().getClass().getMethod("inputs").invoke(holder.value())){
                var ingredient=(Ingredient)value.getClass().getMethod("ingredient").invoke(value);
                int amount=((Number)value.getClass().getMethod("count").invoke(value)).intValue();
                if(amount<1)return null;inputs.add(new Input(ingredient,amount));
            }
            return new Definition(Condition.LIGHTNING,inputs,dev.recursivecraft.runtime.LightningConditions.alternatives(),1,32);
        }catch(ReflectiveOperationException|LinkageError ignored){return null;}
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder,HolderLookup.Provider registries){
        var definition=definition(holder);if(definition==null||definition.inputs().isEmpty())return List.of();
        var output=holder.value().getResultItem(registries);if(output.isEmpty())return List.of();
        var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for(var input:definition.inputs()){
            var choices=Arrays.stream(input.ingredient().getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();
            if(choices.isEmpty())return List.of();inputs.add(new RecipeSpec.IngredientSpec<>(choices,input.amount()));
        }
        if(definition.catalystAmount()>0)
            inputs.add(new RecipeSpec.IngredientSpec<>(definition.catalysts(),definition.catalystAmount(),definition.batchSize()));
        return List.of(new RecipeSpec<>(holder.id().toString(),CraftResource.item(output),output.getCount(),inputs));
    }
    public static synchronized Set<String> families(net.minecraft.server.MinecraftServer server){
        var manager=server.getRecipeManager();
        var source=manager.getOrderedRecipes();
        var cached=FAMILIES.get(manager);
        if(cached!=null&&cached.source()==source)return cached.families();
        var families=new HashSet<String>();
        for(var holder:source)if(supports(holder)&&definition(holder)!=null)families.add(RecipeFamilies.of(holder.value()));
        var snapshot=new FamilySnapshot(source,Set.copyOf(families));
        FAMILIES.put(manager,snapshot);
        return snapshot.families();
    }
}
