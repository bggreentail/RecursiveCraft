package dev.recursivecraft.replenishment;

import java.util.List;
import net.minecraft.world.item.ItemStack;

/** Counts and fills only the chosen main-inventory slot, retaining every paid remainder. */
public final class SupplyTransfer {
    private SupplyTransfer() {}
    public static boolean destination(int slot){return slot>=0&&slot<36;}
    public static int current(SupplyRule r,List<ItemStack> inventory){
        if(!destination(r.destination)||r.destination>=inventory.size())return 0;
        var stack=inventory.get(r.destination);return ItemStack.isSameItemSameComponents(stack,r.sample)?stack.getCount():0;
    }
    public static int move(SupplyRule r,List<ItemStack> inventory,ReplenishmentTransfer.Stock source){
        if(!source.valid()){r.state="network_unavailable";return 0;}
        if(r.retiring||!r.enabled||!r.escrow.isEmpty()&&r.escrowRevision!=r.revision){refund(r,source);r.state=r.escrow.isEmpty()?"paused":"returning";return 0;}
        if(!destination(r.destination)||r.destination>=inventory.size()){r.state="waiting_destination";return 0;}
        int missing=Math.max(0,Math.min(r.target,r.sample.getMaxStackSize())-current(r,inventory));
        int room=ReplenishmentInventory.capacity(inventory,r.sample,r.destination);
        if(missing==0){if(!r.escrow.isEmpty())refund(r,source);r.state=r.escrow.isEmpty()?"monitoring":"returning";return 0;}
        if(room==0){r.state="destination_blocked";return 0;}
        if(r.escrow.isEmpty()){
            r.escrowRevision=r.revision;r.escrow=source.extract(r.sample,Math.min(missing,room));
            if(!r.escrow.isEmpty()&&(!ItemStack.isSameItemSameComponents(r.sample,r.escrow)||r.escrow.getCount()>Math.min(missing,room)))throw new IllegalStateException("Invalid paid supply stack");
        }
        if(!source.valid()||!r.enabled||r.retiring||r.escrowRevision!=r.revision)return 0;
        missing=Math.max(0,Math.min(r.target,r.sample.getMaxStackSize())-current(r,inventory));
        room=ReplenishmentInventory.capacity(inventory,r.sample,r.destination);
        int accepted=ReplenishmentInventory.insert(inventory,r.escrow,Math.min(missing,room),r.destination);
        r.state=current(r,inventory)>=Math.min(r.target,r.sample.getMaxStackSize())?"monitoring":r.escrow.isEmpty()?"waiting_stock":"supplying";
        return accepted;
    }
    public static void refund(SupplyRule r,ReplenishmentTransfer.Stock source){
        if(r.escrow.isEmpty()||!source.valid())return;
        int accepted=source.refund(r.escrow.copy());
        if(accepted<0||accepted>r.escrow.getCount())throw new IllegalStateException("Invalid supply refund acknowledgement");
        r.escrow.shrink(accepted);
    }
}
