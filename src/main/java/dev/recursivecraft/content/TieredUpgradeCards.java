package dev.recursivecraft.content;

import java.util.ArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/** Shared native slot, automation and legacy-container rules for every machine card group. */
public final class TieredUpgradeCards {
    private TieredUpgradeCards() { }
    private static String id(ItemStack stack) { return stack.isEmpty()?"":BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }
    public static int level(ItemStack stack,TieredUpgradePolicy.Kind kind) { return kind.level(id(stack)); }
    public static boolean isSpeed(ItemStack stack) { return level(stack,TieredUpgradePolicy.Kind.SPEED)>0; }
    public static boolean isFortune(ItemStack stack) { return level(stack,TieredUpgradePolicy.Kind.FORTUNE)>0; }
    public static int installedLevel(Container container,TieredUpgradePolicy.Kind kind) {
        int level=0;for(int i=0;i<container.getContainerSize();i++)level=Math.max(level,level(container.getItem(i),kind));return level;
    }
    public static boolean canPlace(Container container,int slot,ItemStack stack) {
        for(var kind:TieredUpgradePolicy.Kind.values())if(level(stack,kind)>0)
            for(int i=0;i<container.getContainerSize();i++)if(i!=slot&&level(container.getItem(i),kind)>0)return false;
        if (isSeedRetention(stack))
            for(int i=0;i<container.getContainerSize();i++)
                if(i!=slot&&isSeedRetention(container.getItem(i)))return false;
        return true;
    }
    public static boolean isSeedRetention(ItemStack stack) { return "recursivecraft:seed_retention_card".equals(id(stack)); }
    public static boolean canInsert(Container container,ItemStack stack) { return canPlace(container,-1,stack); }
    public static int slotLimit(ItemStack stack,int otherLimit) { return isSpeed(stack)||isFortune(stack)||isSeedRetention(stack)?1:otherLimit; }
    public static ItemStack card(TieredUpgradePolicy.Kind kind,int level,ItemStack source) {
        var item=BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(kind.id(level)));
        ItemStack result=new ItemStack(item);result.applyComponents(source.getComponentsPatch());return result;
    }
    /** Convert saved counts before SimpleContainer.setItem clamps the new one-card item limit. */
    public static void loadLegacy(CompoundTag tag,String key,SimpleContainer target,HolderLookup.Provider registries,boolean indexed) {
        var raw=new SimpleContainer(target.getContainerSize()) {
            @Override public int getMaxStackSize(ItemStack stack) { return 64; }
        };
        var list=tag.getList(key,Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++) {
            var entry=list.getCompound(i);int slot=indexed?entry.getInt("slot"):i;
            if(slot<0||slot>=raw.getContainerSize())continue;
            ItemStack.parse(registries,indexed?entry.getCompound("stack"):entry).ifPresent(stack->raw.setItem(slot,stack));
        }
        migrateLegacy(raw);target.clearContent();
        for(int i=0;i<target.getContainerSize();i++)target.setItem(i,raw.getItem(i));
    }
    /** Only invoked for a container without the saved migration marker; never changes other cards. */
    public static void migrateLegacy(Container container) {
        for(var kind:TieredUpgradePolicy.Kind.values()) {
            var slots=new ArrayList<Integer>();int total=0;
            for(int i=0;i<container.getContainerSize();i++) {
                ItemStack stack=container.getItem(i);String id=id(stack);
                boolean legacy=kind.id(1).equals(id)||kind==TieredUpgradePolicy.Kind.SPEED&&"ae2:speed_card".equals(id);
                if(legacy){slots.add(i);total+=stack.getCount();}
            }
            if(slots.isEmpty())continue;
            // Original machines cap the total at four. Keep any excess as additional removable cards.
            var source=container.getItem(slots.getFirst()).copy();
            for(int slot:slots) {
                int level=Math.min(4,total);container.setItem(slot,level==0?ItemStack.EMPTY:card(kind,level,source));total-=level;
            }
            if(total>0)throw new IllegalStateException("Legacy card count exceeds original slot capacity");
        }
        container.setChanged();
    }
}
