package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.*;

/** Display exemplars are not an exhaustive list of a custom ingredient's valid components. */
public final class ComponentIngredientSupport {
    private static final Map<RecipeHolder<?>,List<Ingredient>> NATIVE_INPUTS=Collections.synchronizedMap(new WeakHashMap<>());

    private static List<Ingredient> nativeInputs(RecipeHolder<?> holder){
        return NATIVE_INPUTS.computeIfAbsent(holder,key->{
            // MI's display getter mutates locked stacks; its dedicated adapter owns that format.
            if(net.neoforged.fml.ModList.get().isLoaded("modern_industrialization")&&ModernIndustrializationRecipeSupport.isRecipe(key))return List.of();
            try{
                List<Ingredient> source=net.neoforged.fml.ModList.get().isLoaded("mysticalagriculture")
                        ?MysticalAgricultureRecipeSupport.ingredients(key):List.of();
                if(source.isEmpty())source=key.value().getIngredients().stream().filter(i->!i.isEmpty()).toList();
                return source.stream().anyMatch(i->!i.isSimple())?List.copyOf(source):List.of();
            }catch(RuntimeException e){return List.of();}
        });
    }
    public static List<RecipeSpec<CraftResource>> expand(List<RecipeSpec<CraftResource>> recipes,
            RecipeManager manager,HolderLookup.Provider registries,Collection<CraftResource> stock){
        var byItem=new HashMap<ResourceLocation,List<CraftResource>>();
        for(var resource:stock)if(resource!=null&&resource.kind()==CraftResource.Kind.ITEM)
            byItem.computeIfAbsent(resource.id(),k->new ArrayList<>()).add(resource);
        return recipes.stream().map(spec->{
            var id=UnifiedRecipeIndex.originalRecipeId(ResourceLocation.tryParse(spec.id()));
            var holder=id==null?null:manager.byKey(id).orElse(null);
            return expand(spec,holder,registries,byItem);
        }).toList();
    }
    public static RecipeSpec<CraftResource> expand(RecipeSpec<CraftResource> spec,RecipeHolder<?> holder,
            HolderLookup.Provider registries,Collection<CraftResource> candidates){
        var byItem=new HashMap<ResourceLocation,List<CraftResource>>();
        for(var resource:candidates)if(resource!=null&&resource.kind()==CraftResource.Kind.ITEM)
            byItem.computeIfAbsent(resource.id(),k->new ArrayList<>()).add(resource);
        return expand(spec,holder,registries,byItem);
    }
    private static RecipeSpec<CraftResource> expand(RecipeSpec<CraftResource> spec,RecipeHolder<?> holder,
            HolderLookup.Provider registries,Map<ResourceLocation,List<CraftResource>> candidates){
        if(holder==null||UnifiedRecipeIndex.isFluidContainerRecipe(ResourceLocation.parse(spec.id())))return spec;
        // A different wood/component input changes the inherited output, even if the native ingredient accepts it.
        if(SophisticatedStorageRecipeSupport.supports(holder))return spec;
        List<Ingredient> source=nativeInputs(holder);
        // Never guess the slot correspondence for adapters with extra fluids, catalysts or XP.
        if(source.size()!=spec.ingredients().size())return spec;
        var inputs=new ArrayList<>(spec.ingredients());boolean changed=false;
        for(int i=0;i<source.size();i++){
            var nativeInput=source.get(i);var input=inputs.get(i);
            if(nativeInput.isSimple()||input.reusable())continue;
            var alternatives=new LinkedHashSet<>(input.alternatives());
            var ids=new HashSet<ResourceLocation>();input.alternatives().forEach(r->ids.add(r.id()));
            for(var id:ids)for(var candidate:candidates.getOrDefault(id,List.of())){
                if(alternatives.contains(candidate))continue;
                var stack=candidate.itemStack(registries);if(stack.isEmpty())continue;
                stack.setCount((int)Math.min(Integer.MAX_VALUE,input.amount()));
                if(nativeInput.test(stack))alternatives.add(candidate);
            }
            if(alternatives.size()!=input.alternatives().size()){
                inputs.set(i,new RecipeSpec.IngredientSpec<>(List.copyOf(alternatives),input.amount(),input.usesPerUnit(),input.alternativeUses()));changed=true;
            }
        }
        return changed?new RecipeSpec<>(spec.id(),spec.output(),spec.outputCount(),inputs,spec.byproducts()):spec;
    }
    private ComponentIngredientSupport(){}
}
