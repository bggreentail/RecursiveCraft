package dev.recursivecraft.schematic;

import appeng.api.networking.IGrid;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/** Drain the live inventory before replacing its block. A blocked slot keeps the block intact. */
public final class ProjectionInventoryRecovery {
    private ProjectionInventoryRecovery() { }

    public static boolean recover(ServerLevel level, BlockPos pos, ServerPlayer player, IGrid grid) {
        return recover(level,pos,player,grid,true);
    }
    public static boolean recoverForCut(ServerLevel level, BlockPos pos, ServerPlayer player) {
        return recover(level,pos,player,null,true);
    }
    private static boolean recover(ServerLevel level, BlockPos pos, ServerPlayer player, IGrid grid, boolean cut) {
        // A chest BE is its own half, unlike the combined sided capability. Never
        // drain the neighbouring half when only this block belongs to the undo.
        if (level.getBlockEntity(pos) instanceof Container container) {
            return drain(new InvWrapper(container), player, grid,cut);
        }
        Set<IItemHandler> handlers=Collections.newSetFromMap(new IdentityHashMap<>());
        IItemHandler unsided=level.getCapability(Capabilities.ItemHandler.BLOCK,pos,null);
        if(unsided!=null)handlers.add(unsided);
        for(Direction side:Direction.values()) {
            IItemHandler handler=level.getCapability(Capabilities.ItemHandler.BLOCK,pos,side);
            if(handler!=null)handlers.add(handler);
        }
        // Faces can expose overlapping inventories; always extract from the live
        // handler, and check all views only after attempting the permitted faces.
        for(IItemHandler handler:handlers)drain(handler,player,grid,cut);
        for(IItemHandler handler:handlers)for(int slot=0;slot<handler.getSlots();slot++)
            if(!handler.getStackInSlot(slot).isEmpty())return false;
        return true;
    }

    private static boolean drain(IItemHandler handler,ServerPlayer player,IGrid grid,boolean cut) {
        int transactions=0;
        for(int slot=0;slot<handler.getSlots();slot++) {
            while(!handler.getStackInSlot(slot).isEmpty()) {
                if(player==null||++transactions>256)return false;
                ItemStack present=handler.getStackInSlot(slot);
                ItemStack simulated=handler.extractItem(slot,Math.min(64,present.getCount()),true);
                if(simulated.isEmpty())return false;
                ItemStack taken=handler.extractItem(slot,simulated.getCount(),false);
                if(taken.isEmpty())return false;
                if(cut) {
                    dev.recursivecraft.runtime.MachineRefunds.projectionReturn(player,taken);
                    continue;
                }
                long inserted=0;
                try {
                    if(grid!=null && !appeng.api.storage.StorageCells.isCellHandled(taken))
                        inserted=AeStorageAccess.insert(grid,taken,taken.getCount(),false,player);
                } catch(RuntimeException ignored) { }
                if(inserted<taken.getCount())
                    player.getInventory().placeItemBackInInventory(taken.copyWithCount(taken.getCount()-(int)inserted));
            }
        }
        return true;
    }

    private static void preserve(IItemHandler handler,int slot,ItemStack stack,ServerPlayer player) {
        ItemStack remainder=handler.insertItem(slot,stack,false);
        if(!remainder.isEmpty())player.getInventory().placeItemBackInInventory(remainder);
    }
}
