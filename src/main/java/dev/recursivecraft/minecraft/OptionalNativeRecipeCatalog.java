package dev.recursivecraft.minecraft;

import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import dev.recursivecraft.runtime.*;

/** Server-only native recipes that are absent from the vanilla recipe manager. */
public final class OptionalNativeRecipeCatalog {
    public static Set<String> families(){var out=new LinkedHashSet<>(ModernIndustrializationProxyRecipes.families());if(ModList.get().isLoaded("forbidden_arcanus"))out.add(ForbiddenArcanusRecipes.FAMILY);if(ModList.get().isLoaded("cookingforblockheads"))out.add(NativeToasterRecipes.FAMILY);return Set.copyOf(out);}
    public static List<ModernIndustrializationProxyRecipes.Entry> entries(MinecraftServer s,Set<String> families){var out=new ArrayList<>(ModernIndustrializationProxyRecipes.entries(s,families));out.addAll(ForbiddenArcanusRecipes.entries(s,families));out.addAll(NativeToasterRecipes.entries(s,families));return List.copyOf(out);}
    public static RecipeHolder<?> resolve(MinecraftServer s,String family,ResourceLocation id){var h=ModernIndustrializationProxyRecipes.resolve(s,family,id);if(h!=null)return h;h=ForbiddenArcanusRecipes.resolve(s,family,id);return h!=null?h:NativeToasterRecipes.resolve(s,family,id);}
    public static List<dev.recursivecraft.planner.RecipeSpec<CraftResource>> specs(MinecraftServer s,Set<String> families){return entries(s,families).stream().flatMap(e->UnifiedRecipeIndex.specsFor(e.holder(),s.registryAccess()).stream()).toList();}
    private static List<ModernIndustrializationProxyRecipes.Entry> additionalEntries(MinecraftServer s,Set<String> f){var out=new ArrayList<>(ForbiddenArcanusRecipes.entries(s,f));out.addAll(NativeToasterRecipes.entries(s,f));return out;}
    public static List<ExternalRecipeSnapshot> snapshots(MinecraftServer s,Set<String> families){
        var out=new ArrayList<>(ModernIndustrializationProxyRecipes.snapshots(s,families));
        for(var e:additionalEntries(s,families))for(var spec:UnifiedRecipeIndex.specsFor(e.holder(),s.registryAccess()))out.add(new ExternalRecipeSnapshot(e.holder().id(),e.family(),spec.output(),spec.outputCount(),spec.ingredients().stream().map(i->new ExternalRecipeSnapshot.Ingredient(i.alternatives(),i.amount(),i.usesPerUnit(),i.alternativeUses())).toList(),spec.byproducts().stream().map(o->new ExternalRecipeSnapshot.Output(o.resource(),o.amount(),o.probabilityPpm())).toList()));
        return List.copyOf(out);
    }
}
