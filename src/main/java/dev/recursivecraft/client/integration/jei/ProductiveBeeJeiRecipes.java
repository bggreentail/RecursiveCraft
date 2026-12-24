package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.minecraft.ProductiveBeeRecipes;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.List;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.crafting.RecipeHolder;

/** JEI bee ingredients are entities; the crafting target is a typed, filled cage predicate. */
final class ProductiveBeeJeiRecipes {
    static List<CraftlinePayloads.ExternalRecipeView> capture(IRecipeLayoutDrawable<?> layout){
        String family=dev.recursivecraft.minecraft.RecipeFamilies.ofJeiType(layout.getRecipeCategory().getRecipeType().getUid());
        if(!family.equals("productivebees:bee_conversion")&&!family.equals("productivebees:bee_breeding"))return null;
        if(!net.neoforged.fml.ModList.get().isLoaded("productivebees"))return List.of();
        var mc=Minecraft.getInstance();if(mc.level==null)return List.of();
        var value=layout.getRecipe();
        RecipeHolder<?> holder=value instanceof RecipeHolder<?> h?h:mc.level.getRecipeManager().getOrderedRecipes().stream()
                .filter(h->h.value()==value).findFirst().orElse(null);
        if(holder==null||!ProductiveBeeRecipes.supports(holder))return List.of();
        return ProductiveBeeRecipes.specs(holder).stream().map(spec->new CraftlinePayloads.ExternalRecipeView(
                spec.id(),family,spec.output().wire(),spec.outputCount(),spec.ingredients().stream().map(input->
                new CraftlinePayloads.ExternalIngredientView(input.alternatives().stream().map(CraftResource::wire).toList(),
                        input.amount(),input.usesPerUnit())).toList(),List.of())).toList();
    }
    private ProductiveBeeJeiRecipes(){}
}
