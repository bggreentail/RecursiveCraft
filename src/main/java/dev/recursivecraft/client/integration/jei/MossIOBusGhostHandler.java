package dev.recursivecraft.client.integration.jei;

import appeng.api.stacks.*;
import dev.recursivecraft.client.MossIOBusScreen;
import java.util.List;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

public final class MossIOBusGhostHandler implements IGhostIngredientHandler<MossIOBusScreen> {
    @Override public <I> List<Target<I>> getTargetsTyped(MossIOBusScreen screen,ITypedIngredient<I> ingredient,boolean start){
        Object value=ingredient.getIngredient();
        if(value instanceof ItemStack bookmark&&JeiSearchBookmark.read(bookmark).isPresent()){
            var rule=JeiSearchBookmark.read(bookmark).orElseThrow();
            return screen.ruleDropAreas().stream().<Target<I>>map(area->new Target<I>(){
                public Rect2i getArea(){return area;}
                public void accept(I ignored){screen.ruleDropDirection(area.getX(),area.getY()).ifPresent(input->screen.importRule(input,rule.text(),rule.bindings()));}
            }).toList();
        }
        AEKey key=value instanceof ItemStack stack?AEItemKey.of(stack):value instanceof FluidStack fluid?AEFluidKey.of(fluid):value instanceof AEKey resource?resource:null;
        if(!(key instanceof AEItemKey||key instanceof AEFluidKey))return List.of();
        return List.of(true,false).stream().<Target<I>>map(input->new Target<I>(){
            public Rect2i getArea(){return screen.dropArea(input);}
            public void accept(I ignored){screen.drop(input,key);}
        }).toList();
    }
    @Override public void onComplete(){ }
}
