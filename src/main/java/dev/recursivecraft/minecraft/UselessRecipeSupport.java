package dev.recursivecraft.minecraft;

import appeng.api.stacks.GenericStack;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;

/** Counted native alloy inputs, without requiring USELESS to be installed. */
public final class UselessRecipeSupport {
    private static final String TYPE = "com.sorrowmist.useless.content.recipe.AdvancedAlloyFurnaceRecipe";
    public static boolean supports(RecipeHolder<?> holder) {
        if (holder == null || !holder.value().getClass().getName().equals(TYPE)) return false;
        // Persistent catalysts and molds require a separate equipment contract.
        try {
            return ((Ingredient) invoke(holder.value(),"catalyst")).isEmpty()
                    && ((List<?>) invoke(holder.value(),"molds")).isEmpty();
        } catch (RuntimeException failure) { return false; }
    }
    public static List<RecipeSpec<CraftResource>> specsFor(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (!supports(holder)) return List.of();
        try {
            Object recipe=holder.value();
            var inputs=new ArrayList<>(countedInputs((List<?>)invoke(recipe,"inputs"), value ->
                    Arrays.stream(((Ingredient)value).getItems()).filter(stack -> !stack.isEmpty())
                            .map(CraftResource::item).distinct().toList()));
            for (Object input : (List<?>)invoke(recipe,"inputFluids")) {
                long amount=((Number)invoke(input,"amount")).longValue();
                var choices=Arrays.stream((FluidStack[])invoke(input,"getFluids"))
                        .filter(stack -> !stack.isEmpty()).map(stack -> CraftResource.fluid(stack.getFluid())).distinct().toList();
                if(amount<=0||choices.isEmpty())return List.of();
                inputs.add(new RecipeSpec.IngredientSpec<>(choices,amount));
            }
            for (Object input : (List<?>)invoke(recipe,"keyInputs")) {
                var stack=(GenericStack)input;
                var resource=AeStorageAccess.resource(stack.what());
                if(resource==null||stack.amount()<=0)return List.of();
                inputs.add(new RecipeSpec.IngredientSpec<>(List.of(resource),stack.amount()));
            }
            var outputs=new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
            for(Object output : (List<?>)invoke(recipe,"outputs")) {
                var stack=(ItemStack)output;
                if(!stack.isEmpty())outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.item(stack),stack.getCount()));
            }
            for(Object output : (List<?>)invoke(recipe,"outputFluids")) {
                var stack=(FluidStack)output;
                if(!stack.isEmpty())outputs.add(new RecipeSpec.OutputSpec<>(CraftResource.fluid(stack.getFluid()),stack.getAmount()));
            }
            for(Object output : (List<?>)invoke(recipe,"keyOutputs")) {
                var stack=(GenericStack)output;
                var resource=AeStorageAccess.resource(stack.what());
                if(resource==null||stack.amount()<=0)return List.of();
                outputs.add(new RecipeSpec.OutputSpec<>(resource,stack.amount()));
            }
            var specs=new ArrayList<RecipeSpec<CraftResource>>();
            for(int i=0;i<outputs.size();i++) {
                var primary=outputs.get(i);
                var byproducts=new ArrayList<>(outputs);byproducts.remove(i);
                String id=holder.id()+ (i==0 ? "" : "/recursivecraft_output_"+i);
                specs.add(new RecipeSpec<>(id,primary.resource(),primary.amount(),inputs,byproducts));
            }
            return List.copyOf(specs);
        } catch(RuntimeException|LinkageError failure) {
            RecursiveCraftMod.LOGGER.warn("Unable to read counted USELESS recipe {}",holder.id(),failure);
            return List.of();
        }
    }
    /** Also used by offline tests with the installed mod's native JSON amounts. */
    public static <K> List<RecipeSpec.IngredientSpec<K>> countedInputs(List<?> entries, Function<Object,List<K>> alternatives) {
        var result=new ArrayList<RecipeSpec.IngredientSpec<K>>();
        for(Object entry:entries) {
            long count=((Number)invoke(entry,"count")).longValue();
            var choices=alternatives.apply(invoke(entry,"ingredient"));
            if(count<=0||choices.isEmpty())throw new IllegalArgumentException("Invalid counted ingredient");
            result.add(new RecipeSpec.IngredientSpec<>(choices,count));
        }
        return List.copyOf(result);
    }
    private static Object invoke(Object target,String method) {
        try {return target.getClass().getMethod(method).invoke(target);}
        catch(ReflectiveOperationException failure) {throw new IllegalStateException("Unsupported USELESS recipe API: "+method,failure);}
    }
    private UselessRecipeSupport() {}
}
