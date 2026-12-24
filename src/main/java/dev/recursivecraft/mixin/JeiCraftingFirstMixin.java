package dev.recursivecraft.mixin;

import java.util.Comparator;
import java.util.stream.Stream;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.recipe.category.IRecipeCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep workbench recipes first without changing the order of other categories. */
@Pseudo
@Mixin(targets = "mezz.jei.library.recipes.RecipeCategoriesLookup", remap = false)
public abstract class JeiCraftingFirstMixin {
    @Inject(method = "get", at = @At("RETURN"), cancellable = true)
    private void recursivecraft$craftingFirst(CallbackInfoReturnable<Stream<IRecipeCategory<?>>> callback) {
        callback.setReturnValue(callback.getReturnValue().sorted(Comparator.comparingInt(
                category -> category.getRecipeType().equals(RecipeTypes.CRAFTING) ? 0 : 1)));
    }
}
