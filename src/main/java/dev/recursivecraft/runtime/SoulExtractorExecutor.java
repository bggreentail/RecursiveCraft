package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import com.blakebr0.cucumber.inventory.BaseItemStackHandler;
import com.blakebr0.mysticalagriculture.api.crafting.ISoulExtractionRecipe;
import com.blakebr0.mysticalagriculture.tileentity.SoulExtractorTileEntity;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

/** Soul jars are both the machine's input and its in-place output (slot 2). */
final class SoulExtractorExecutor {
    private static final ResourceLocation BLOCK=ResourceLocation.parse("mysticalagriculture:soul_extractor");
    private SoulExtractorExecutor() {}

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder!=null && holder.value() instanceof ISoulExtractionRecipe;
    }
    static boolean isMachine(ServerLevel level,BlockPos pos) {
        return level!=null && level.isLoaded(pos)
                && level.getBlockEntity(pos) instanceof SoulExtractorTileEntity;
    }

    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred,long requested) {
        if(!isRecipe(holder)||spec==null||requested<1||spec.ingredients().size()!=2)
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var level=player.server.getLevel(binding.dimension());
        if(!isMachine(level,binding.position()) || !BLOCK.equals(binding.blockId())
                || !BLOCK.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        var machine=(SoulExtractorTileEntity)level.getBlockEntity(binding.position());
        BaseItemStackHandler inventory=machine.getInventory();
        if(!inventory.getStackInSlot(0).isEmpty()||!inventory.getStackInSlot(2).isEmpty())
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");

        var available=AeStorageAccess.snapshotItemKeys(grid);
        var chosen=new ArrayList<ItemStack>(2);
        for(int i=0;i<2;i++) {
            CraftResource selected=i<preferred.size()?preferred.get(i):null;
            ItemStack stack=choose(available,spec.ingredients().get(i),selected,i==0?holder:null);
            if(stack.isEmpty())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            chosen.add(stack);
        }
        AEItemKey fuel=null;
        long energyNeeded=(long)machine.getFuelUsage()*machine.getOperationTime();
        if(machine.getEnergy().getEnergyStored()<energyNeeded && machine.getFuelLeft()<=0
                && inventory.getStackInSlot(1).isEmpty()) {
            fuel=available.keySet().stream().filter(key->FurnaceBlockEntity.isFuel(key.getReadOnlyStack()))
                    .filter(key->available.getOrDefault(key,0L)>0)
                    .min(java.util.Comparator.comparingInt(key->fuelRank(key.getReadOnlyStack()))).orElse(null);
            if(fuel==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }

        var amounts=new LinkedHashMap<AEItemKey,Long>();
        chosen.forEach(stack->amounts.merge(AEItemKey.of(stack),(long)stack.getCount(),Long::sum));
        if(fuel!=null)amounts.merge(fuel,1L,Long::sum);
        for(var entry:amounts.entrySet())if(AeStorageAccess.extract(grid,entry.getKey(),entry.getValue(),true,player)<entry.getValue())
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        var taken=new LinkedHashMap<AEItemKey,Long>();
        for(var entry:amounts.entrySet()) {
            long n=AeStorageAccess.extract(grid,entry.getKey(),entry.getValue(),false,player);
            if(n>0)taken.put(entry.getKey(),n);
            if(n!=entry.getValue()) {
                refund(player,grid,binding,taken);
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
            }
        }
        inventory.setStackInSlot(0,chosen.get(0));
        inventory.setStackInSlot(2,chosen.get(1));
        if(fuel!=null)inventory.setStackInSlot(1,fuel.toStack());
        if(machine.getActiveRecipe()!=holder.value()) {
            inventory.setStackInSlot(0,ItemStack.EMPTY);
            inventory.setStackInSlot(2,ItemStack.EMPTY);
            if(fuel!=null)inventory.setStackInSlot(1,ItemStack.EMPTY);
            refund(player,grid,binding,taken);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
        }
        return MachineExecutor.FeedResult.succeeded(1,0,1);
    }

    private static ItemStack choose(Map<AEItemKey,Long> available,
            RecipeSpec.IngredientSpec<CraftResource> input,CraftResource preferred,RecipeHolder<?> holder) {
        for(var entry:available.entrySet()) {
            if(entry.getValue()<input.amount())continue;
            ItemStack stack=entry.getKey().getReadOnlyStack();
            CraftResource resource=CraftResource.item(stack);
            if(resource==null||!input.alternatives().contains(resource)
                    ||preferred!=null&&!preferred.equals(resource))continue;
            if(holder!=null && !holder.value().getIngredients().getFirst().test(stack))continue;
            return stack.copyWithCount((int)input.amount());
        }
        return ItemStack.EMPTY;
    }
    private static int fuelRank(ItemStack stack) {
        String id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return id.equals("minecraft:coal")?0:id.equals("minecraft:charcoal")?1:2;
    }
    private static void refund(ServerPlayer player,IGrid grid,MachineBinding binding,Map<AEItemKey,Long> taken) {
        taken.forEach((key,amount)->MachineRefunds.giveBack(player,grid,binding.networkAnchor(),key,amount));
    }

    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait) {
        var level=player.server.getLevel(wait.dimension());
        if(!isMachine(level,wait.position()))return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        var inventory=((SoulExtractorTileEntity)level.getBlockEntity(wait.position())).getInventory();
        if(!inventory.getStackInSlot(0).isEmpty())return MachineExecutor.CollectResult.waiting();
        ItemStack jar=inventory.getStackInSlot(2).copy();
        if(jar.isEmpty())return MachineExecutor.CollectResult.waiting();
        if(!wait.output().equals(CraftResource.item(jar)))
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");
        AEItemKey key=AEItemKey.of(jar);
        if(key==null||AeStorageAccess.insert(grid,key,1,true,player)<1)
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        // MA intentionally prevents extracting a partial jar through its sided
        // handler. Order ownership permits removing exactly this completed step.
        inventory.setStackInSlot(2,ItemStack.EMPTY);
        if(AeStorageAccess.insert(grid,key,1,false,player)!=1) {
            inventory.setStackInSlot(2,jar);
            return MachineExecutor.CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        return MachineExecutor.CollectResult.collected(1,true);
    }

    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos,boolean force) {
        var machine=(SoulExtractorTileEntity)level.getBlockEntity(pos);
        if(!force && machine.getProgress()>0)
            return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.clear_machine_output",0);
        var inventory=machine.getInventory();long returned=0;
        for(int slot=0;slot<3;slot++) {
            ItemStack stack=inventory.getStackInSlot(slot).copy();
            if(stack.isEmpty())continue;
            AEItemKey key=AEItemKey.of(stack);
            if(key==null)return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_changed",returned);
            if(AeStorageAccess.insert(grid,key,stack.getCount(),true,player)<stack.getCount())
                return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);
            inventory.setStackInSlot(slot,ItemStack.EMPTY);
            long inserted=AeStorageAccess.insert(grid,key,stack.getCount(),false,player);
            returned+=inserted;
            if(inserted<stack.getCount()) {
                inventory.setStackInSlot(slot,stack.copyWithCount((int)(stack.getCount()-inserted)));
                return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);
            }
        }
        return new MachineExecutor.ReclaimResult(true,"",returned);
    }
}
