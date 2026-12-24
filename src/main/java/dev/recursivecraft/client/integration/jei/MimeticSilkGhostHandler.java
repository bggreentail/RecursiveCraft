package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.client.MimeticToolScreen;
import java.util.List;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/** JEI drops create a virtual silk-only block marker on the held mimetic tool. */
final class MimeticSilkGhostHandler implements IGhostIngredientHandler<MimeticToolScreen> {
    @Override public <I> List<Target<I>> getTargetsTyped(MimeticToolScreen screen,
            ITypedIngredient<I> ingredient, boolean start) {
        if (!(ingredient.getIngredient() instanceof ItemStack stack)
                || !(stack.getItem() instanceof BlockItem)) return List.of();
        Rect2i area=screen.silkDropArea();
        if(area==null)return List.of();
        return List.of(new Target<I>() {
            @Override public Rect2i getArea(){return area;}
            @Override public void accept(I item){if(item instanceof ItemStack dropped)screen.markSilk(dropped);}
        });
    }
    @Override public void onComplete(){ }
}
