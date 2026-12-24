package dev.recursivecraft.content;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** The object itself is irrevocable; a cached reference never comes back to life after disconnection. */
public final class MossInterfaceItemHandler implements IItemHandler {
    private final MossInterfaceBlockEntity host;
    private final IGrid grid;
    private final long epoch;
    private final MossInterfaceView<AEItemKey> view;
    private boolean revoked;
    MossInterfaceItemHandler(MossInterfaceBlockEntity host,IGrid grid,long epoch,MossInterfaceView<AEItemKey> view){this.host=host;this.grid=grid;this.epoch=epoch;this.view=view;}
    public void revoke(){revoked=true;}
    private boolean valid(){return !revoked&&host.eligible(grid,epoch)&&view.state()==MossInterfaceView.State.READY;}
    @Override public int getSlots(){return MossInterfaceView.SIZE;}
    @Override public ItemStack getStackInSlot(int slot){
        if(!valid())return ItemStack.EMPTY;
        if(MossInterfaceAccessGuard.contains(grid)){host.nestedAccess();return ItemStack.EMPTY;}
        AEItemKey key=view.key(slot);if(key==null||!host.matches(key))return ItemStack.EMPTY;
        long amount=Math.min(MossInterfaceNumbers.exposed(view.amount(slot),host.reserve(key),host.maintain(key),key.getMaxStackSize()),host.quota());
        return amount<=0?ItemStack.EMPTY:key.toStack((int)Math.min(key.getMaxStackSize(),amount));
    }
    @Override public ItemStack extractItem(int slot,int amount,boolean simulate){
        if(!valid()||amount<=0)return ItemStack.EMPTY;
        var key=view.key(slot);if(key==null||!host.matches(key))return ItemStack.EMPTY;
        return host.extract(grid,epoch,key,amount,simulate);
    }
    @Override public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){return stack.copy();}
    @Override public int getSlotLimit(int slot){var key=view.key(slot);return key==null?64:key.getMaxStackSize();}
    @Override public boolean isItemValid(int slot,ItemStack stack){return false;}
}
