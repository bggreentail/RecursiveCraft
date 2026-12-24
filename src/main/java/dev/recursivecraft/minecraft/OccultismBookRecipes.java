package dev.recursivecraft.minecraft;

import com.klikli_dev.occultism.crafting.recipe.BoundBookOfBindingRecipe;
import com.klikli_dev.occultism.registry.OccultismItems;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Dynamic binding books have no vanilla ingredient/result lists; names come from assemble. */
public final class OccultismBookRecipes {
    private OccultismBookRecipes() {}
    public static boolean supports(Object recipe) { return recipe instanceof BoundBookOfBindingRecipe; }

    private static List<ItemStack> books() {
        return List.of(OccultismItems.BOOK_OF_BINDING_FOLIOT.toStack(),
                OccultismItems.BOOK_OF_BINDING_DJINNI.toStack(),
                OccultismItems.BOOK_OF_BINDING_AFRIT.toStack(),
                OccultismItems.BOOK_OF_BINDING_MARID.toStack());
    }
    public static List<RecipeSpec<CraftResource>> specs(RecipeHolder<?> holder) {
        var result = new ArrayList<RecipeSpec<CraftResource>>();
        for (var book : books()) {
            ItemStack output = BoundBookOfBindingRecipe.getBoundBookFromBook(book);
            CraftResource item = CraftResource.item(output);
            result.add(new RecipeSpec<>(holder.id()+"/recursivecraft_output_"+item.id().getPath(), item, 1,
                    List.of(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(
                                    OccultismItems.DICTIONARY_OF_SPIRITS.toStack())), 1, Long.MAX_VALUE),
                            new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(book)), 1))));
        }
        return List.copyOf(result);
    }
    public static List<Ingredient> ingredients(List<CraftResource> preferred) {
        var choices = books().stream().filter(book -> preferred.size() < 2
                || CraftResource.item(book).equals(preferred.get(1))).toArray(ItemStack[]::new);
        return List.of(Ingredient.of(OccultismItems.DICTIONARY_OF_SPIRITS.get()), Ingredient.of(choices));
    }
}
