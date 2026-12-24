package dev.recursivecraft.minecraft;

import aztech.modern_industrialization.machines.recipe.ProxyableMachineRecipeType;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

/** Native addon recipe lists may contain generated holders absent from RecipeManager. */
public final class ModernIndustrializationProxyRecipes {
    private ModernIndustrializationProxyRecipes() { }
    private static final Map<MinecraftServer,SnapshotCache> SNAPSHOTS=new WeakHashMap<>();
    private static final class SnapshotCache {
        final Object source;
        final Map<Set<String>,List<dev.recursivecraft.runtime.ExternalRecipeSnapshot>> values=new HashMap<>();
        SnapshotCache(Object source){this.source=source;}
    }
    public record Entry(String family,RecipeHolder<?> holder) { }
    public static List<Entry> entries(MinecraftServer server,Set<String> families) {
        if(!ModList.get().isLoaded("modern_industrialization"))return List.of();
        return Native.entries(server,families);
    }
    public static RecipeHolder<?> resolve(MinecraftServer server,String family,ResourceLocation id) {
        if(id==null||!ModList.get().isLoaded("modern_industrialization"))return null;
        return Native.resolve(server,family,id);
    }
    private static final class Native {
    static List<Entry> entries(MinecraftServer server,Set<String> families) {
        var result=new ArrayList<Entry>();
        for(String family:families) {
            var id=ResourceLocation.tryParse(family);if(id==null)continue;
            var type=BuiltInRegistries.RECIPE_TYPE.get(id);
            if(type instanceof ProxyableMachineRecipeType proxy)
                for(var holder:proxy.getRecipesWithCache(server.overworld()))result.add(new Entry(family,holder));
        }
        return List.copyOf(result);
    }
    static RecipeHolder<?> resolve(MinecraftServer server,String family,ResourceLocation id) {
        var type=BuiltInRegistries.RECIPE_TYPE.get(ResourceLocation.parse(family));
        return type instanceof ProxyableMachineRecipeType proxy?proxy.getRecipe(server.overworld(),id):null;
    }
    static Set<String> families() {
        var result=new LinkedHashSet<String>();
        for(var type:BuiltInRegistries.RECIPE_TYPE)if(type instanceof ProxyableMachineRecipeType)
            result.add(BuiltInRegistries.RECIPE_TYPE.getKey(type).toString());
        return Set.copyOf(result);
    }
    }
    public static List<RecipeSpec<CraftResource>> specs(MinecraftServer server,Set<String> families) {
        return entries(server,families).stream().flatMap(e->UnifiedRecipeIndex.specsFor(e.holder(),server.registryAccess()).stream()).toList();
    }
    public static synchronized List<dev.recursivecraft.runtime.ExternalRecipeSnapshot> snapshots(MinecraftServer server,Set<String> families) {
        if(!ModList.get().isLoaded("modern_industrialization"))return List.of();
        var source=server.getRecipeManager().getOrderedRecipes();
        var cache=SNAPSHOTS.get(server);
        if(cache==null||cache.source!=source){cache=new SnapshotCache(source);SNAPSHOTS.put(server,cache);}
        return cache.values.computeIfAbsent(Set.copyOf(families),key->{
            var result=new ArrayList<dev.recursivecraft.runtime.ExternalRecipeSnapshot>();
            for(var entry:entries(server,key)) {
                int index=0;
                for(var spec:UnifiedRecipeIndex.specsFor(entry.holder(),server.registryAccess())) {
                    var id=ResourceLocation.parse(spec.id());
                    if(index>0)id=id.withPath(id.getPath()+"/recursivecraft_output_"+index);
                    index++;
                    result.add(new dev.recursivecraft.runtime.ExternalRecipeSnapshot(id,entry.family(),spec.output(),spec.outputCount(),
                            spec.ingredients().stream().map(i->new dev.recursivecraft.runtime.ExternalRecipeSnapshot.Ingredient(i.alternatives(),i.amount(),i.usesPerUnit(),i.alternativeUses())).toList(),
                            spec.byproducts().stream().map(o->new dev.recursivecraft.runtime.ExternalRecipeSnapshot.Output(o.resource(),o.amount(),o.probabilityPpm())).toList()));
                }
            }
            return List.copyOf(result);
        });
    }
    public static Set<String> families() {
        if(!ModList.get().isLoaded("modern_industrialization"))return Set.of();
        return Native.families();
    }
}
