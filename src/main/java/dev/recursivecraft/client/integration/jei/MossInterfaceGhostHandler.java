package dev.recursivecraft.client.integration.jei;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.client.MossInterfaceScreen;
import java.util.List;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

public final class MossInterfaceGhostHandler implements IGhostIngredientHandler<MossInterfaceScreen>{
    @Override public <I> List<Target<I>> getTargetsTyped(MossInterfaceScreen screen,ITypedIngredient<I> ingredient,boolean start){
        if(screen.previewMode()||!(ingredient.getIngredient() instanceof ItemStack stack))return List.of();
        var rule=JeiSearchBookmark.read(stack);var key=AEItemKey.of(stack);if(rule.isEmpty()&&key==null)return List.of();
        return List.of(new Target<I>(){public Rect2i getArea(){return screen.dropArea();}public void accept(I ignored){if(rule.isPresent())screen.importRule(true,rule.get().text(),rule.get().bindings());else screen.drop(key);}});
    }
    @Override public void onComplete(){}
}
