package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;

/** Same-recipe top-up: never adopts existing input and never runs pre-feed cleanup. */
final class MachineReplenishment {
    static long outputRoom(ServerPlayer player, MachineBinding binding, RecipeSpec<CraftResource> spec, long inFlight) {
        var level=player.server.getLevel(binding.dimension());
        if(level==null)return 0;
        if(!net.neoforged.fml.ModList.get().isLoaded("enderio"))return Integer.MAX_VALUE;
        var be=level.getBlockEntity(binding.position());
        if(!(be instanceof com.enderio.enderio.foundation.block.entity.MachineInventoryHolder holder))return Integer.MAX_VALUE;
        var handler=MachineAccess.displayHandler(level,binding.position());
        if(handler==null)return 0;
        long space=0;
        for(int slot=0;slot<handler.getSlots();slot++) {
            if(!EnderIoMachineAccess.materialSlot(level,binding.position(),slot)
                    ||EnderIoMachineAccess.recipeInputSlot(level,binding.position(),slot))continue;
            var stack=handler.getStackInSlot(slot);
            if(!stack.isEmpty()&&!CraftResource.item(stack).equals(spec.output()))continue;
            space+=Math.max(0L,(long)handler.getSlotLimit(slot)-stack.getCount());
        }
        // Reserve room for primary and all declared secondary output, conservatively sharing empty slots.
        long per=spec.outputCount();for(var out:spec.byproducts())per=Math.addExact(per,out.amount());
        return Math.max(0,space/per-inFlight);
    }
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeSpec<CraftResource> spec,List<CraftResource> selected,long maximum,long inFlight) {
        if (spec.id().startsWith(dev.recursivecraft.content.ManualPatternItem.PREFIX)) return null;
        if(BeeResources.predicate(spec.output()))return null;
        // Native dissolution inputs lock as soon as the recipe becomes runnable.
        if (MachineBatchPolicy.dissolution(binding.blockId())) return null;
        if (binding.blockId().getNamespace().equals("pneumaticcraft")) return null;
        if (binding.blockId().getNamespace().equals("immersiveengineering")) return null;
        if (binding.blockId().getNamespace().equals("evilcraft")) return null;
        if (binding.blockId().getNamespace().equals("oritech")) return null;
        if (binding.blockId().getNamespace().equals("farmersdelight")||binding.blockId().getNamespace().equals("cookingforblockheads")) return null;
        if (binding.blockId().getNamespace().equals("naturesaura")) return null;
        if (binding.blockId().getNamespace().equals("forbidden_arcanus")) return null;
        var level=player.server.getLevel(binding.dimension());
        if (ModernIndustrializationMachineAccess.supports(level,binding.position())) return null;
        if(level==null||!level.isLoaded(binding.position())
                ||!MachineIdentity.primary(level,binding.position()).equals(binding.position())
                ||!OptionalPacketCraftingSupport.isCapabilityMachine(level,binding.position()))return null;
        if(spec.ingredients().stream().anyMatch(i->i.reusable()))return null;
        long operations=Math.min(maximum,outputRoom(player,binding,spec,inFlight));
        if(operations<1)return null;
        Map<CraftResource,Long> amounts=new LinkedHashMap<>();
        for(int i=0;i<spec.ingredients().size();i++) {
            var ingredient=spec.ingredients().get(i);
            CraftResource key=i<selected.size()?selected.get(i):ingredient.alternatives().getFirst();
            if(!ingredient.alternatives().contains(key)||key.equals(spec.output())
                    ||key.kind()!=CraftResource.Kind.ITEM&&key.kind()!=CraftResource.Kind.FLUID)return null;
            amounts.merge(key,ingredient.amount(),Math::addExact);
        }
        // Another recipe/old input must not be mixed with an occupied lane.
        if(MachineMaterialAccess.inputs(level,binding.position()).keySet().stream().anyMatch(k->!amounts.containsKey(k)))return null;
        for(var e:amounts.entrySet()) {
            operations=Math.min(operations,Long.MAX_VALUE/e.getValue());
            operations=Math.min(operations,MachineInputResources.available(grid,e.getKey(),e.getValue()*operations,player)/e.getValue());
        }
        if(operations<1)return null;
        var plan=new CapabilityInputBatch(level,binding.position(),amounts,operations);
        if(plan.operations()<1||!plan.valid())return null;
        return MachineSupplyBatch.acquire(player,grid,binding,spec.id(),plan.transfers(),Map.of(),
                Math.multiplyExact(spec.outputCount(),plan.operations()),0,plan.operations());
    }
}
