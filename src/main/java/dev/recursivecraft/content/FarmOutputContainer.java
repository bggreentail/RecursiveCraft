package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Native output window over the real buffer. Views never reserve, duplicate or own items. */
public final class FarmOutputContainer implements Container {
    private final List<ItemStack> buffer;
    private final ToIntFunction<ItemStack> available;
    private final Runnable changed;
    private final ItemStack[] sources=new ItemStack[FarmOutputLayout.CELLS];
    private final ItemStack[] views=new ItemStack[FarmOutputLayout.CELLS];
    private final int[] counts=new int[FarmOutputLayout.CELLS];
    private int total,scroll;
    public FarmOutputContainer(List<ItemStack> buffer,ToIntFunction<ItemStack> available,Runnable changed){
        this.buffer=buffer;this.available=available;this.changed=changed;
        java.util.Arrays.fill(views,ItemStack.EMPTY);
    }
    public void refresh(int requestedRow){
        setChanged();
        buffer.removeIf(ItemStack::isEmpty);
        var eligible=new ArrayList<ItemStack>();
        for(var stack:buffer)if(!stack.isEmpty()&&available.applyAsInt(stack)>0)eligible.add(stack);
        total=eligible.size();scroll=Math.clamp(requestedRow,0,FarmOutputLayout.maxScroll(total));
        for(int cell=0;cell<views.length;cell++){
            int index=scroll*FarmOutputLayout.COLS+cell;
            var source=index<total?eligible.get(index):ItemStack.EMPTY;
            int count=source.isEmpty()?0:Math.min(source.getCount(),Math.max(0,available.applyAsInt(source)));
            sources[cell]=source;views[cell]=source.copyWithCount(count);counts[cell]=count;
        }
    }
    public int total(){return total;}
    public int scroll(){return scroll;}
    @Override public int getContainerSize(){return views.length;}
    @Override public boolean isEmpty(){for(var s:views)if(!s.isEmpty())return false;return true;}
    @Override public ItemStack getItem(int slot){
        if(!valid(slot))return ItemStack.EMPTY;
        // ME can drain the real stack after the last screen sync. Reconcile a
        // clean view before a native click; never replace an in-flight remainder.
        if(counts[slot]==views[slot].getCount()){
            var source=sources[slot];
            int current=source==null||source.isEmpty()||!buffer.contains(source)?0:
                    Math.min(source.getCount(),Math.max(0,available.applyAsInt(source)));
            if(current!=counts[slot]){views[slot]=source==null?ItemStack.EMPTY:source.copyWithCount(current);counts[slot]=current;}
        }
        return views[slot];
    }
    @Override public ItemStack removeItem(int slot,int amount){
        if(!valid(slot)||amount<=0)return ItemStack.EMPTY;
        var taken=getItem(slot).split(amount);commit(slot);return taken;
    }
    @Override public ItemStack removeItemNoUpdate(int slot){return removeItem(slot,Integer.MAX_VALUE);}
    @Override public void setItem(int slot,ItemStack stack){
        if(!valid(slot))return;
        // The output-only Slot may only return a reduced remainder of its own item.
        if(!stack.isEmpty()&&(!ItemStack.isSameItemSameComponents(stack,sources[slot])||stack.getCount()>counts[slot]))return;
        views[slot]=stack;commit(slot);
    }
    private void commit(int slot){
        int removed=Math.max(0,counts[slot]-views[slot].getCount());
        if(removed>0){sources[slot].shrink(removed);counts[slot]-=removed;changed.run();}
    }
    @Override public void setChanged(){for(int i=0;i<views.length;i++)commit(i);}
    @Override public boolean stillValid(Player player){return true;}
    @Override public boolean canPlaceItem(int slot,ItemStack stack){return false;}
    @Override public void clearContent(){/* Closing a view must never clear the machine buffer. */}
    private boolean valid(int slot){return slot>=0&&slot<views.length;}
}
