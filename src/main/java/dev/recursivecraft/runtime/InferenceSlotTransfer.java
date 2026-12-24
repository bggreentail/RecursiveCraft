package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.List;
import appeng.menu.slot.AppEngSlot;
import appeng.menu.slot.FakeSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.SlotItemHandler;

/** Plan/commit against live native slots, honoring filters, components and shared upgrade limits. */
final class InferenceSlotTransfer {
    private InferenceSlotTransfer() { }

    static int capacity(Slot slot,ItemStack stack) {
        if(slot.container instanceof Inventory || slot instanceof FakeSlot || !slot.isActive()
                || stack.isEmpty() || !slot.mayPlace(stack))return 0;
        var existing=slot.getItem();
        if(!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing,stack))return 0;
        return Math.max(0,Math.min(slot.getMaxStackSize(stack),stack.getMaxStackSize())-existing.getCount());
    }

    static List<Slot> targets(AbstractContainerMenu menu,int focus,ItemStack stack) {
        if(focus<0 || focus>=menu.slots.size())return List.of();
        Slot selected=menu.slots.get(focus);
        if(selected.container instanceof Inventory || selected instanceof FakeSlot
                || !selected.isActive() || !selected.mayPlace(stack))return List.of();
        List<Slot> result=new ArrayList<>();
        if(capacity(selected,stack)>0)result.add(selected);
        for(Slot slot:menu.slots) if(slot!=selected && sameGroup(selected,slot) && capacity(slot,stack)>0)result.add(slot);
        return result;
    }

    static boolean sameGroup(Slot a,Slot b) {
        if(a.getClass()!=b.getClass())return false;
        if(ModList.get().isLoaded("mekanism") && MekanismInferenceSlots.isMekanism(a))
            return MekanismInferenceSlots.sameGroup(a,b);
        if(a instanceof AppEngSlot left && b instanceof AppEngSlot right)
            return left.getInventory()==right.getInventory();
        if(a instanceof SlotItemHandler left && b instanceof SlotItemHandler right)
            return left.getItemHandler()==right.getItemHandler();
        return a.container==b.container;
    }

    static int room(List<Slot> slots,ItemStack stack,int maximum) {
        int remaining=maximum;
        for(Slot slot:slots)remaining-=Math.min(remaining,capacity(slot,stack));
        return maximum-remaining;
    }

    static ItemStack insert(List<Slot> slots,ItemStack incoming) {
        if(incoming.isEmpty())return ItemStack.EMPTY;
        int[] counts=new int[slots.size()],capacities=new int[slots.size()];
        for(int i=0;i<slots.size();i++) {counts[i]=slots.get(i).getItem().getCount();capacities[i]=capacity(slots.get(i),incoming);}
        int[] allocation=EvenSlotDistribution.plan(counts,capacities,incoming.getCount());
        ItemStack remaining=incoming.copy();
        for(int i=0;i<slots.size() && !remaining.isEmpty();i++) {
            Slot slot=slots.get(i);
            // A previous insertion may change the shared limit of an upgrade inventory.
            int count=Math.min(allocation[i],Math.min(remaining.getCount(),capacity(slot,remaining)));
            if(count<=0)continue;
            ItemStack rejected=slot.safeInsert(remaining.copyWithCount(count));
            remaining.shrink(count-rejected.getCount());
            slot.setChanged();
        }
        return remaining.isEmpty()?ItemStack.EMPTY:remaining;
    }
}
