package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.client.RecipeEditorScreen;
import java.util.*;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

final class RecipeEditorGhostHandler implements IGhostIngredientHandler<RecipeEditorScreen> {
    public <I> List<Target<I>> getTargetsTyped(RecipeEditorScreen screen, ITypedIngredient<I> ingredient, boolean start) {
        if (!(ingredient.getIngredient() instanceof ItemStack)) return List.of();
        return screen.dropAreas().stream().<Target<I>>map(rect -> new Target<>() {
            public Rect2i getArea() { return rect; }
            public void accept(I value) { if (value instanceof ItemStack stack) screen.drop(stack, rect); }
        }).toList();
    }
    public void onComplete() { }
}
