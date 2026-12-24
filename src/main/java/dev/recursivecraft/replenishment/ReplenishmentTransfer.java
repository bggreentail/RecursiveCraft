package dev.recursivecraft.replenishment;

import java.util.List;
import java.util.UUID;
import net.minecraft.world.item.ItemStack;
import dev.recursivecraft.replenishment.ReplenishmentSavedData.Rule;

/** Real paid stacks and actual acknowledgements only; used by both the runtime and fault tests. */
public final class ReplenishmentTransfer {
    private ReplenishmentTransfer() {}
    public interface Stock {
        ItemStack extract(ItemStack sample,int maximum);
        int refund(ItemStack paid);
        boolean valid();
    }
    public static int move(Rule r,List<ItemStack> inventory,int maximum,Stock source) {
        if(!r.demand.enabled || !r.attached || r.retiring || !source.valid())return 0;
        int current=ReplenishmentInventory.count(inventory,r.sample);
        if(!r.demand.update(current,r.escrow.getCount()))return 0;
        maximum=Math.min(maximum,Math.min(r.demand.uncovered(current,0),ReplenishmentInventory.capacity(inventory,r.sample,r.destination)));
        if(maximum<=0)return 0;
        if(r.escrow.isEmpty()) {
            r.transfer=UUID.randomUUID();r.escrowRevision=r.demand.revision;
            r.escrow=source.extract(r.sample,maximum);
            if(!r.escrow.isEmpty() && (!ItemStack.isSameItemSameComponents(r.sample,r.escrow) || r.escrow.getCount()>maximum))
                throw new IllegalStateException("Provider returned an invalid paid stack; reconciliation required");
        }
        if(r.escrowRevision!=r.demand.revision || !r.demand.enabled || !r.attached || !source.valid())return 0;
        current=ReplenishmentInventory.count(inventory,r.sample);
        int accepted=ReplenishmentInventory.insert(inventory,r.escrow,Math.min(maximum,r.demand.uncovered(current,0)),r.destination);
        r.demand.accept(accepted);r.current=ReplenishmentInventory.count(inventory,r.sample);
        r.demand.update(r.current,r.escrow.getCount());r.uncovered=r.demand.uncovered(r.current,r.escrow.getCount());return accepted;
    }
    public static void refund(Rule r,Stock source) {
        if(r.escrow.isEmpty() || !source.valid())return;
        int accepted=source.refund(r.escrow.copy());
        if(accepted<0 || accepted>r.escrow.getCount())throw new IllegalStateException("Invalid refund acknowledgement");
        r.escrow.shrink(accepted);r.demand.state=r.escrow.isEmpty()?"paused":"returning";
    }
}
