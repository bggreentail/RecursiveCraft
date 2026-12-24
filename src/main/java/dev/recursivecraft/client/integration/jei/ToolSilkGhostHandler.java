package dev.recursivecraft.client.integration.jei;

import java.util.List;
import appeng.client.gui.me.common.MEStorageScreen;
import dev.recursivecraft.client.ToolUpgradeClient;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;

/** JEI drops create a server-validated type marker, never actual items. */
final class ToolSilkGhostHandler implements IGhostIngredientHandler<MEStorageScreen<?>> {
    @Override public <I> List<Target<I>> getTargetsTyped(MEStorageScreen<?> screen,ITypedIngredient<I> ingredient,boolean start){
        var area=ToolUpgradeClient.silkDropArea(screen);
        if(area==null||!(ingredient.getIngredient() instanceof ItemStack stack)||!(stack.getItem() instanceof BlockItem))return List.of();
        return List.of(new Target<I>(){
            public Rect2i getArea(){return area;}
            public void accept(I item){if(item instanceof ItemStack dropped)ToolUpgradeClient.markSilk(dropped);}
        });
    }
    @Override public void onComplete(){}
}
