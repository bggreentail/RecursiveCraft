package dev.recursivecraft.content;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

/** Real local reserves, never exposed as ME stock. Keys are ghost configuration, not owned items. */
public final class SeedRetentionInventory {
    public static final int SIZE = 16;
    public final SimpleContainer keys = new SimpleContainer(SIZE);
    public final SimpleContainer reserves = new SimpleContainer(SIZE);
    private final int[] minima = new int[SIZE];
    private final Runnable changed;
    public SeedRetentionInventory(Runnable changed) {
        this.changed = changed;
        keys.addListener(ignored -> changed.run());
        reserves.addListener(ignored -> changed.run());
    }
    public int find(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        for (int i=0;i<SIZE;i++) if (ItemStack.isSameItemSameComponents(keys.getItem(i),stack)) return i;
        return -1;
    }
    public void observeTemplates(Container templates) {
        for (int i=0;i<templates.getContainerSize();i++) {
            ItemStack source=templates.getItem(i);
            if (source.isEmpty() || find(source)>=0) continue;
            for (int j=0;j<SIZE;j++) if (keys.getItem(j).isEmpty()) { setKey(j,source,templates);break; }
        }
    }
    public boolean setKey(int index, ItemStack key, Container templates) {
        if (index<0 || index>=SIZE || !reserves.getItem(index).isEmpty()) return false;
        if (templateCount(index,templates)>0) return false;
        int existing=find(key);
        if (existing>=0 && existing!=index) return false;
        keys.setItem(index,key.isEmpty()?ItemStack.EMPTY:key.copyWithCount(1));
        minima[index]=key.isEmpty()?0:1;
        changed.run();return true;
    }
    public int minimum(int index) { return minima[index]; }
    public boolean setMinimum(int index,int amount) {
        if (index<0 || index>=SIZE || keys.getItem(index).isEmpty()
                || amount<0 || amount>keys.getItem(index).getMaxStackSize()) return false;
        minima[index]=amount;changed.run();return true;
    }
    public int templateCount(int index,Container templates) {
        int count=0;ItemStack key=keys.getItem(index);
        if (key.isEmpty()) return 0;
        for(int j=0;j<templates.getContainerSize();j++)
            if(ItemStack.isSameItemSameComponents(key,templates.getItem(j)))count+=templates.getItem(j).getCount();
        return count;
    }
    public int held(int index,Container templates) {
        return templateCount(index,templates)+reserves.getItem(index).getCount();
    }
    public long exportable(ItemStack stack,Container templates,boolean enabled) {
        int index=find(stack);
        if (!enabled || index<0) return stack.getCount();
        return SeedRetentionPolicy.allocate(stack.getCount(),held(index,templates),minima[index],0).exportable();
    }
    /** Mutates only after computing a complete allocation; the remainder stays in its caller's real buffer. */
    public int retain(ItemStack stack,Container templates) {
        int index=find(stack);if(index<0)return 0;
        ItemStack existing=reserves.getItem(index);
        int room=existing.isEmpty()?stack.getMaxStackSize()
                :ItemStack.isSameItemSameComponents(existing,stack)?existing.getMaxStackSize()-existing.getCount():0;
        int retained=(int)SeedRetentionPolicy.allocate(stack.getCount(),held(index,templates),minima[index],room).retained();
        if(retained>0) {
            reserves.setItem(index,stack.copyWithCount(existing.getCount()+retained));
            stack.shrink(retained);
        }
        return retained;
    }
    public boolean accepts(int index,ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(keys.getItem(index),stack);
    }
    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag=new CompoundTag();ListTag entries=new ListTag();
        for(int i=0;i<SIZE;i++) if(!keys.getItem(i).isEmpty()) {
            CompoundTag entry=new CompoundTag();entry.putInt("slot",i);entry.putInt("minimum",minima[i]);
            entry.put("key",keys.getItem(i).save(registries));
            if(!reserves.getItem(i).isEmpty())entry.put("reserve",reserves.getItem(i).save(registries));
            entries.add(entry);
        }
        tag.putInt("version",1);tag.put("entries",entries);return tag;
    }
    public void load(CompoundTag tag,HolderLookup.Provider registries) {
        keys.clearContent();reserves.clearContent();java.util.Arrays.fill(minima,0);
        for(Tag value:tag.getList("entries",Tag.TAG_COMPOUND)) {
            CompoundTag entry=(CompoundTag)value;int i=entry.getInt("slot");
            if(i<0||i>=SIZE)continue;
            ItemStack.parse(registries,entry.getCompound("key")).ifPresent(key->{
                if(key.isEmpty()||find(key)>=0)return;
                keys.setItem(i,key.copyWithCount(1));
                minima[i]=Math.clamp(entry.getInt("minimum"),0,key.getMaxStackSize());
                ItemStack.parse(registries,entry.getCompound("reserve")).ifPresent(reserve->{
                    if(!reserve.isEmpty())reserves.setItem(i,reserve);
                });
            });
        }
    }
}
