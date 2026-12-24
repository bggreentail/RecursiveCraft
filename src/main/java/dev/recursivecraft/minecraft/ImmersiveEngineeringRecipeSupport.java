package dev.recursivecraft.minecraft;

import blusunrize.immersiveengineering.api.crafting.*;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;

/** Reads IE's sized native records rather than its vanilla display ingredient list. */
final class ImmersiveEngineeringRecipeSupport {
    static boolean supports(RecipeHolder<?> h){return h.value() instanceof IESerializableRecipe;}
    static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> h){
        try{return decode(h);}catch(IllegalArgumentException unresolvedTag){return List.of();}
    }
    private static List<RecipeSpec<CraftResource>> decode(RecipeHolder<?> h){
        var in=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();var out=new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
        var r=h.value();
        // Recycling yield depends on live input durability; the static base output is unsafe.
        if(r instanceof ArcRecyclingRecipe)return List.of();
        if(r instanceof AlloyRecipe a){item(in,a.input0);item(in,a.input1);output(out,a.output.get());}
        else if(r instanceof BlastFurnaceRecipe a){item(in,a.input);output(out,a.output.get());output(out,a.slag.get());}
        // Coke input count caps native batching; the machine consumes one unit per output.
        else if(r instanceof CokeOvenRecipe a){item(in,a.input.withSize(1));output(out,a.output.get());output(out,new FluidStack(blusunrize.immersiveengineering.common.register.IEFluids.CREOSOTE.getStill(),a.creosoteOutput));}
        else if(r instanceof MultiblockRecipe a){
            if(!(a instanceof RefineryRecipe))orEmpty(a.getItemInputs()).forEach(i->item(in,i));
            orEmpty(a.getFluidInputs()).forEach(i->in.add(new RecipeSpec.IngredientSpec<>(Arrays.stream(i.ingredient().getStacks()).filter(s->!s.isEmpty()).map(s->CraftResource.fluid(s.getFluid())).distinct().toList(),i.amount())));
            if(a instanceof RefineryRecipe refinery&&!refinery.catalyst.isEmpty()) {
                // Catalyst is required but remains installed in the native slot.
                in.add(new RecipeSpec.IngredientSpec<>(Arrays.stream(refinery.catalyst.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList(),1,Long.MAX_VALUE));
            }
            if(a instanceof ArcFurnaceRecipe arc) {arc.output.get().forEach(s->output(out,s));output(out,arc.slag.get());}
            else if(a instanceof CrusherRecipe crusher)output(out,crusher.output.get());
            else orEmpty(a.getItemOutputs()).forEach(s->output(out,s));
            orEmpty(a.getFluidOutputs()).forEach(s->output(out,s));
        } else return List.of();
        if(in.isEmpty()||out.isEmpty())return List.of();
        var chance=new ArrayList<RecipeSpec.OutputSpec<CraftResource>>();
        if(r instanceof CrusherRecipe c)c.secondaryOutputs.forEach(s->chance(chance,s));
        if(r instanceof ArcFurnaceRecipe a)a.secondaryOutputs.forEach(s->chance(chance,s));
        var result=new ArrayList<RecipeSpec<CraftResource>>();
        for(int i=0;i<out.size();i++){var primary=out.get(i);var rest=new ArrayList<>(out);rest.remove(i);rest.addAll(chance);result.add(new RecipeSpec<>(h.id().toString(),primary.resource(),primary.amount(),in,rest));}
        return executableVariants(h,result);
    }
    static List<RecipeSpec<CraftResource>> executableVariants(RecipeHolder<?> holder,List<RecipeSpec<CraftResource>> specs){
        var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if(server==null||(!(holder.value() instanceof AlloyRecipe)&&!(holder.value() instanceof CrusherRecipe)&&!(holder.value() instanceof MetalPressRecipe)))return List.copyOf(specs);
        var level=server.overworld();var result=new ArrayList<RecipeSpec<CraftResource>>();
        // Native machines choose the first matching recipe. A pack can replace that winner;
        // retain only concrete ingredient combinations which actually select this holder.
        for(var spec:specs){
            if(holder.value() instanceof AlloyRecipe alloy){
                var a=spec.ingredients().get(0);var b=spec.ingredients().get(1);
                for(var x:a.alternatives())for(var y:b.alternatives()){
                    if(AlloyRecipe.findRecipe(level,x.itemStack(level.registryAccess()).copyWithCount(alloy.input0.getCount()),y.itemStack(level.registryAccess()).copyWithCount(alloy.input1.getCount()),null)!=alloy)continue;
                    result.add(new RecipeSpec<>(spec.id(),spec.output(),spec.outputCount(),List.of(new RecipeSpec.IngredientSpec<>(List.of(x),a.amount()),new RecipeSpec.IngredientSpec<>(List.of(y),b.amount())),spec.byproducts()));
                }
            }else if(holder.value() instanceof MetalPressRecipe press){
                var a=spec.ingredients().getFirst();
                var valid=a.alternatives().stream().filter(x->{
                    var winner=MetalPressRecipe.findRecipe(press.mold.getDefaultInstance(),x.itemStack(level.registryAccess()).copyWithCount(press.input.getCount()),level);
                    return winner!=null&&winner.value()==press;
                }).toList();
                if(!valid.isEmpty())result.add(new RecipeSpec<>(spec.id(),spec.output(),spec.outputCount(),List.of(new RecipeSpec.IngredientSpec<>(valid,a.amount())),spec.byproducts()));
            }else {
                var a=spec.ingredients().getFirst();var valid=a.alternatives().stream().filter(x->{var winner=CrusherRecipe.findRecipe(level,x.itemStack(level.registryAccess()));return winner!=null&&winner.value()==holder.value();}).toList();
                if(!valid.isEmpty())result.add(new RecipeSpec<>(spec.id(),spec.output(),spec.outputCount(),List.of(new RecipeSpec.IngredientSpec<>(valid,a.amount())),spec.byproducts()));
            }
        }return List.copyOf(result);
    }
    private static void item(List<RecipeSpec.IngredientSpec<CraftResource>> list,IngredientWithSize i){list.add(new RecipeSpec.IngredientSpec<>(Arrays.stream(i.getBaseIngredient().getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList(),i.getCount()));}
    private static <T> List<T> orEmpty(List<T> list){return list==null?List.of():list;}
    private static void output(List<RecipeSpec.OutputSpec<CraftResource>> l,ItemStack s){if(!s.isEmpty())l.add(new RecipeSpec.OutputSpec<>(CraftResource.item(s),s.getCount()));}
    private static void output(List<RecipeSpec.OutputSpec<CraftResource>> l,FluidStack s){if(!s.isEmpty())l.add(new RecipeSpec.OutputSpec<>(CraftResource.fluid(s.getFluid()),s.getAmount()));}
    private static void chance(List<RecipeSpec.OutputSpec<CraftResource>> l,StackWithChance s){var stack=s.stack().get();if(!stack.isEmpty()&&s.chance()>0)l.add(new RecipeSpec.OutputSpec<>(CraftResource.item(stack),stack.getCount(),Math.min(1_000_000,Math.round(s.chance()*1_000_000))));}
}
