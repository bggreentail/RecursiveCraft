package dev.recursivecraft.content;

import appeng.api.stacks.AEItemKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Stable native slot indexes; old overflow is preserved until returned to ME. */
public final class SpawnerDropInventory implements Container, Iterable<ItemStack> {
    public static final int CAPACITY = 128;
    private final List<ItemStack> items = new ArrayList<>();
    private final Runnable changed;

    public SpawnerDropInventory(Runnable changed) { this.changed = changed; }
    public int size() { return items.size(); }
    public ItemStack get(int index) { return index >= 0 && index < items.size() ? items.get(index) : ItemStack.EMPTY; }
    public void remove(int index) { items.set(index, ItemStack.EMPTY); setChanged(); }
    public void addLoaded(ItemStack stack) { items.add(stack); }
    public void clear() { items.clear(); }
    public void add(ItemStack stack) {
        for (int index=0;index<Math.min(CAPACITY,items.size());index++) if(items.get(index).isEmpty()) {
            items.set(index,stack);setChanged();return;
        }
        if(items.size()>=CAPACITY) throw new IllegalStateException("Spawner output is full");
        items.add(stack);setChanged();
    }

    public boolean canFit(List<ItemStack> drops, int copies) {
        var remaining = new HashMap<AEItemKey, Long>();
        var maximum = new HashMap<AEItemKey, Integer>();
        int free=CAPACITY;
        for(int index=0;index<items.size();index++) {
            var stack=items.get(index);if(stack.isEmpty())continue;
            if(index>=CAPACITY)return false;
            free--;
            remaining.merge(AEItemKey.of(stack),(long)stack.getMaxStackSize()-stack.getCount(),Long::sum);
        }
        var demand=new HashMap<AEItemKey,Long>();
        for(var stack:drops)if(!stack.isEmpty()) {
            var key=AEItemKey.of(stack);
            demand.merge(key,(long)stack.getCount()*copies,Math::addExact);
            maximum.put(key,stack.getMaxStackSize());
        }
        for(var entry:demand.entrySet()) {
            long need=Math.max(0,entry.getValue()-remaining.getOrDefault(entry.getKey(),0L));
            long slots=(need+maximum.get(entry.getKey())-1)/maximum.get(entry.getKey());
            if(slots>free)return false;
            free-=(int)slots;
        }
        return true;
    }

    @Override public Iterator<ItemStack> iterator() { return items.iterator(); }
    @Override public int getContainerSize() { return CAPACITY; }
    @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
    @Override public ItemStack getItem(int index) { return get(index); }
    @Override public ItemStack removeItem(int index,int count) {
        var stack=get(index);if(stack.isEmpty()||count<=0)return ItemStack.EMPTY;
        var removed=stack.split(count);setChanged();return removed;
    }
    @Override public ItemStack removeItemNoUpdate(int index) {
        var stack=get(index);if(!stack.isEmpty())items.set(index,ItemStack.EMPTY);return stack;
    }
    @Override public void setItem(int index,ItemStack stack) {
        if(index<0||index>=CAPACITY)return;
        while(items.size()<=index)items.add(ItemStack.EMPTY);
        items.set(index,stack);setChanged();
    }
    @Override public void setChanged() { changed.run(); }
    @Override public boolean stillValid(Player player) { return true; }
    @Override public void clearContent() { clear();setChanged(); }
}
