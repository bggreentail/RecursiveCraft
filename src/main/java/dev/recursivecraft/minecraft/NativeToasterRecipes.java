package dev.recursivecraft.minecraft;

import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.fml.ModList;

/** Native fallback bread variants are defined by the mod's components and live configuration. */
public final class NativeToasterRecipes {
    public static final String FAMILY="cookingforblockheads:toaster";
    public static List<ModernIndustrializationProxyRecipes.Entry> entries(MinecraftServer s,Set<String> families){return ModList.get().isLoaded("cookingforblockheads")&&families.contains(FAMILY)?Native.entries(s):List.of();}
    public static RecipeHolder<?> resolve(MinecraftServer s,String family,ResourceLocation id){return entries(s,Set.of(family)).stream().map(ModernIndustrializationProxyRecipes.Entry::holder).filter(h->h.id().equals(id)).findFirst().orElse(null);}
    public static boolean fallbackMatches(RecipeHolder<?> holder,ItemStack input){return Native.matches(holder,input);}
    private static final class Native {
        static List<ModernIndustrializationProxyRecipes.Entry> entries(MinecraftServer s){
            var bread=net.minecraft.world.item.Items.BREAD.getDefaultInstance();var type=net.blay09.mods.cookingforblockheads.recipe.ModRecipes.toasterRecipeType;
            if(s.getRecipeManager().getRecipesFor(type,new SingleRecipeInput(bread),s.overworld()).stream().anyMatch(h->!h.value().assemble(new SingleRecipeInput(bread),s.registryAccess()).isEmpty()))return List.of();
            var toast=bread.copy();toast.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.translatable("tooltip.cookingforblockheads.toasted",bread.getHoverName()));toast.set(net.blay09.mods.cookingforblockheads.component.ModComponents.toasted.get(),net.minecraft.util.Unit.INSTANCE);
            var out=new ArrayList<ModernIndustrializationProxyRecipes.Entry>();out.add(entry("bread",bread,toast));
            if(net.blay09.mods.cookingforblockheads.CookingForBlockheadsConfig.getActive().allowVeryToastedBread){var charcoal=net.minecraft.world.item.Items.CHARCOAL.getDefaultInstance();charcoal.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.translatable("tooltip.cookingforblockheads.very_toasted"));out.add(entry("charcoal",toast,charcoal));}return out;
        }
        static ModernIndustrializationProxyRecipes.Entry entry(String name,ItemStack input,ItemStack output){return new ModernIndustrializationProxyRecipes.Entry(FAMILY,new RecipeHolder<>(ResourceLocation.parse("recursivecraft:native_toaster/"+name),new Fallback(input,output)));}
        static boolean matches(RecipeHolder<?> h,ItemStack input){return h.value() instanceof Fallback r&&ItemStack.isSameItemSameComponents(r.input,input);}
    }
    private static final class Fallback extends net.blay09.mods.cookingforblockheads.recipe.ToasterRecipe {
        final ItemStack input;
        Fallback(ItemStack input,ItemStack output){super(Ingredient.of(input),output);this.input=input.copy();}
    }
}
