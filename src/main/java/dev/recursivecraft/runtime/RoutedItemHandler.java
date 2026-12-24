package dev.recursivecraft.runtime;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** Composite public automation view without exposing a bypassing setStackInSlot API. */
final class RoutedItemHandler implements IItemHandler {
    private final List<IItemHandler> handlers;
    private final int slots;
    RoutedItemHandler(List<IItemHandler> handlers){this.handlers=List.copyOf(handlers);slots=handlers.stream().mapToInt(IItemHandler::getSlots).sum();}
    private record Slot(IItemHandler handler,int index) { }
    private Slot slot(int index){
        if(index<0||index>=slots)throw new IndexOutOfBoundsException(index);
        for(var h:handlers){if(index<h.getSlots())return new Slot(h,index);index-=h.getSlots();}
        throw new IndexOutOfBoundsException(index);
    }
    public int getSlots(){return slots;}
    public ItemStack getStackInSlot(int s){var v=slot(s);return v.handler.getStackInSlot(v.index);}
    public ItemStack insertItem(int s,ItemStack stack,boolean sim){var v=slot(s);return v.handler.insertItem(v.index,stack,sim);}
    public ItemStack extractItem(int s,int amount,boolean sim){var v=slot(s);return v.handler.extractItem(v.index,amount,sim);}
    public int getSlotLimit(int s){var v=slot(s);return v.handler.getSlotLimit(v.index);}
    public boolean isItemValid(int s,ItemStack stack){var v=slot(s);return v.handler.isItemValid(v.index,stack);}
}
