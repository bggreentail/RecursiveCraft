package dev.recursivecraft.minecraft;

import com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.Ritual;
import com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.result.CreateItemResult;
import com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.result.TransmuteInputResult;
import com.stal111.forbidden_arcanus.core.registry.FARegistries;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/** Item-producing rituals discovered from the server's actual datapack registry. */
public final class ForbiddenArcanusRecipes {
    public static final String FAMILY="forbidden_arcanus:hephaestus_forge";
    public static List<ModernIndustrializationProxyRecipes.Entry> entries(MinecraftServer server,Set<String> families){
        return ModList.get().isLoaded("forbidden_arcanus")&&families.contains(FAMILY)?Native.entries(server):List.of();
    }
    public static RecipeHolder<?> resolve(MinecraftServer server,String family,ResourceLocation id){
        if(!family.equals(FAMILY))return null;
        return entries(server,Set.of(FAMILY)).stream().map(ModernIndustrializationProxyRecipes.Entry::holder).filter(h->h.id().equals(id)).findFirst().orElse(null);
    }
    public static boolean supports(RecipeHolder<?> h){return h!=null&&h.value() instanceof RitualRecipe;}
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> h){
        if(!supports(h))return List.of();var r=(RitualRecipe)h.value();var inputs=new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>();
        for(var i:r.getIngredients()){var alts=Arrays.stream(i.getItems()).filter(s->!s.isEmpty()).map(CraftResource::item).distinct().toList();if(alts.isEmpty())return List.of();inputs.add(new RecipeSpec.IngredientSpec<>(alts,1));}
        return List.of(new RecipeSpec<>(h.id().toString(),CraftResource.item(r.output),r.output.getCount(),inputs));
    }
    private static final class Native {
        static List<ModernIndustrializationProxyRecipes.Entry> entries(MinecraftServer server){
            var result=new ArrayList<ModernIndustrializationProxyRecipes.Entry>();
            server.registryAccess().lookupOrThrow(FARegistries.RITUAL).listElements().forEach(holder->{
                if(holder.value().result() instanceof CreateItemResult item&&!item.result().isEmpty())result.add(new ModernIndustrializationProxyRecipes.Entry(FAMILY,new RecipeHolder<>(holder.key().location(),new RitualRecipe(holder,item.result().copy()))));
                else if(holder.value().result() instanceof TransmuteInputResult transmute){var samples=holder.value().mainIngredient().getItems();if(samples.length>0){var output=transmute.getResultItem(samples[0].copyWithCount(1));if(!output.isEmpty())result.add(new ModernIndustrializationProxyRecipes.Entry(FAMILY,new RecipeHolder<>(holder.key().location(),new RitualRecipe(holder,output))));}}
            });return List.copyOf(result);
        }
    }
    public static final class RitualRecipe implements Recipe<RecipeInput> {
        public final Holder<Ritual> nativeRitual;final ItemStack output;
        private static final RecipeType<RitualRecipe> TYPE=new RecipeType<>(){public String toString(){return FAMILY;}};
        public RitualRecipe(Holder<Ritual> ritual,ItemStack output){this.nativeRitual=ritual;this.output=output;}
        public NonNullList<Ingredient> getIngredients(){var list=NonNullList.<Ingredient>create();list.add(nativeRitual.value().mainIngredient());for(var i:nativeRitual.value().inputs())for(int n=0;n<i.amount();n++)list.add(i.ingredient());return list;}
        public boolean matches(RecipeInput input,Level l){return false;}
        public ItemStack assemble(RecipeInput input,HolderLookup.Provider p){return output.copy();}
        public boolean canCraftInDimensions(int w,int h){return true;}
        public ItemStack getResultItem(HolderLookup.Provider p){return output.copy();}
        public RecipeSerializer<?> getSerializer(){return RecipeSerializer.SMELTING_RECIPE;}
        public RecipeType<?> getType(){return TYPE;}
    }
}
