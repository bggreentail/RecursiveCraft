package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import aztech.modern_industrialization.machines.blockentities.AbstractCraftingMachineBlockEntity;
import aztech.modern_industrialization.machines.blockentities.multiblocks.AbstractCraftingMultiblockBlockEntity;
import aztech.modern_industrialization.machines.components.CrafterComponent;
import aztech.modern_industrialization.inventory.*;
import aztech.modern_industrialization.thirdparty.fabrictransfer.api.transaction.Transaction;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** MI's native crafter inventory includes the real matched multiblock hatch inventories. */
final class ModernIndustrializationMachineAccess {
    private ModernIndustrializationMachineAccess() { }
    static boolean supports(ServerLevel level,BlockPos pos) {
        return level!=null&&level.isLoaded(pos)&&ModList.get().isLoaded("modern_industrialization")
                && Native.inventory(level,pos)!=null;
    }
    static IItemHandler items(ServerLevel level,BlockPos pos) { return Native.items(level,pos); }
    static IFluidHandler fluids(ServerLevel level,BlockPos pos) { return Native.fluids(level,pos); }
    static Map<CraftResource,Long> inputs(ServerLevel level,BlockPos pos) { return Native.inputs(level,pos); }
    static boolean busy(ServerLevel level,BlockPos pos) {return Native.busy(level,pos);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos) {
        return Native.reclaim(player,grid,level,pos);
    }
    /** Do not verify optional transaction classes until MI is known to be loaded. */
    private static final class Native {
    static boolean busy(ServerLevel level,BlockPos pos) {
        var tile=level.getBlockEntity(pos);
        if(!(tile instanceof aztech.modern_industrialization.api.machine.holder.CrafterComponentHolder holder))return true;
        var crafter=holder.getCrafterComponent();var progress=crafter.getProgress();
        // MI keeps activeRecipe as an efficiency cache after a completed operation.
        // Positive native progress protects the consumed-input operation, including stalled power.
        return crafter.hasActiveRecipe()&&(!Float.isFinite(progress)||progress>0);
    }
    private static CrafterComponent.Inventory inventory(ServerLevel level,BlockPos pos) {
        var tile=level.getBlockEntity(pos);
        if(tile instanceof AbstractCraftingMachineBlockEntity single) return single.getCrafterComponent().getInventory();
        if(tile instanceof aztech.modern_industrialization.api.machine.holder.MultiblockInventoryComponentHolder multi
                && multi.getMultiblockInventoryComponent() instanceof CrafterComponent.Inventory inventory) return inventory;
        return null;
    }
    static IItemHandler items(ServerLevel level,BlockPos pos) {
        var inv=inventory(level,pos);if(inv==null)return null;
        var slots=new ArrayList<>(inv.getItemInputs());slots.addAll(inv.getItemOutputs());
        return new MIItemStorage(slots).itemHandler;
    }
    static IFluidHandler fluids(ServerLevel level,BlockPos pos) {
        var inv=inventory(level,pos);if(inv==null)return null;
        var slots=new ArrayList<>(inv.getFluidInputs());slots.addAll(inv.getFluidOutputs());
        return new MIFluidStorage(slots).fluidHandler;
    }
    static Map<CraftResource,Long> inputs(ServerLevel level,BlockPos pos) {
        var inv=inventory(level,pos);var result=new LinkedHashMap<CraftResource,Long>();
        for(var slot:inv.getItemInputs()) if(!slot.isEmpty()) result.merge(CraftResource.item(slot.getVariant().toStack()),slot.getAmount(),Math::addExact);
        for(var slot:inv.getFluidInputs()) if(!slot.isEmpty()) result.merge(CraftResource.fluid(slot.getVariant().getFluid()),slot.getAmount(),Math::addExact);
        return result;
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos) {
        if(busy(level,pos))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
        var inv=inventory(level,pos);long returned=0;boolean complete=true;
        var items=new ArrayList<>(inv.getItemInputs());items.addAll(inv.getItemOutputs());
        for(var slot:items) {
            if(slot.isEmpty())continue;
            var variant=slot.getVariant();var key=AEItemKey.of(variant.toStack());
            long accepted=AeStorageAccess.insert(grid,key,slot.getAmount(),true,player);
            if(!slot.canPlayerExtract()||accepted<slot.getAmount()){complete=false;continue;}
            long taken;
            try(var transaction=Transaction.openRoot()) {
                taken=slot.extractDirect(variant,accepted,transaction);transaction.commit();
            }
            long inserted=AeStorageAccess.insert(grid,key,taken,false,player);returned+=inserted;
            if(inserted<taken){
                long remaining=taken-inserted;
                while(remaining>0){int count=(int)Math.min(remaining,variant.getMaxStackSize());player.getInventory().placeItemBackInInventory(variant.toStack(count));remaining-=count;}
                complete=false;
            }
            if(!slot.isEmpty())complete=false;
        }
        var fluids=new ArrayList<>(inv.getFluidInputs());fluids.addAll(inv.getFluidOutputs());
        for(var slot:fluids) {
            if(slot.isEmpty())continue;
            var variant=slot.getVariant();var key=AEFluidKey.of(variant.getFluid());
            long accepted=AeStorageAccess.insert(grid,key,slot.getAmount(),true,player);
            if(!slot.canPlayerExtract()||accepted<slot.getAmount()){complete=false;continue;}
            // The native transaction defers machine listeners until commit. Commit only after
            // AE accepted the exact fluid, otherwise closing restores the original native slot.
            try(var transaction=Transaction.openRoot()) {
                long taken=slot.extractDirect(variant,accepted,transaction);
                long inserted=AeStorageAccess.insert(grid,key,taken,false,player);
                if(inserted!=taken) {
                    // Return AE's partial insertion before aborting the native transaction.
                    if(AeStorageAccess.extract(grid,key,inserted,false,player)!=inserted)
                        throw new IllegalStateException("MI recovery changed during transaction");
                    complete=false;
                } else { transaction.commit();returned+=inserted; }
            }
            if(!slot.isEmpty())complete=false;
        }
        return new MachineExecutor.ReclaimResult(complete,complete?"":"order.recursivecraft.machine_materials_blocked",returned);
    }
    }
}
