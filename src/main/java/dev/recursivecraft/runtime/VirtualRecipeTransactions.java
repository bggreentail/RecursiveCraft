package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.*;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;

/** One server transaction, backed by the existing persistent outbox on every return path. */
final class VirtualRecipeTransactions {
    private record RetryKey(UUID owner,GlobalPos machine,String recipe) {}
    private static final Map<net.minecraft.server.MinecraftServer,Map<RetryKey,VirtualRecipeTransfer.BatchWindow>>
            RETRIES=new WeakHashMap<>();
    static WorldInteractionBuffer.Job reserve(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeSpec<CraftResource> spec,List<CraftResource> preferred){
        return reserve(player,grid,binding,spec,preferred,1);
    }
    static WorldInteractionBuffer.Job reserve(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeSpec<CraftResource> spec,List<CraftResource> preferred,long requested){
        if(requested<1)return null;
        var pos=GlobalPos.of(binding.dimension(),binding.position());
        var retries=RETRIES.computeIfAbsent(player.server,ignored->new HashMap<>());
        if(retries.size()>=8192)retries.clear();
        var window=retries.computeIfAbsent(new RetryKey(player.getUUID(),pos,spec.id()),
                ignored->new VirtualRecipeTransfer.BatchWindow());
        var previous=WorldInteractionBuffer.get(player.server).jobs.get(pos);
        if(previous!=null&&!previous.triggered&&player.getUUID().equals(previous.owner)
                &&spec.id().equals(previous.recipe)&&Objects.equals(binding.networkAnchor(),previous.network))
            window.failed(previous.operations);
        return VirtualRecipeTransfer.reserve(requested,
                ()->clearAborted(player,grid,binding,spec),
                count->{
                    long attempted=window.request(count);
                    var job=reserveOnce(player,grid,binding,spec,preferred,attempted);
                    if(job==null)window.failed(attempted);else window.succeeded(job.operations);
                    return job;
                });
    }
    private static boolean clearAborted(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeSpec<CraftResource> spec){
        var pos=GlobalPos.of(binding.dimension(),binding.position());
        var job=WorldInteractionBuffer.get(player.server).jobs.get(pos);
        if(job==null)return true;
        // Never reclaim completed products, another player's/network's job or a live ritual.
        if(job.triggered||job.ritual||job.atomicLaser||job.catalyst!=null
                ||!player.getUUID().equals(job.owner)||!spec.id().equals(job.recipe)
                ||!Objects.equals(binding.networkAnchor(),job.network))return false;
        return WorldInteractionExecutor.reclaim(player,grid,pos).complete();
    }
    private static WorldInteractionBuffer.Job reserveOnce(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeSpec<CraftResource> spec,List<CraftResource> preferred,long requested){
        var store=WorldInteractionBuffer.get(player.server);var pos=GlobalPos.of(binding.dimension(),binding.position());
        if(store.jobs.containsKey(pos))return null;
        var available=AeStorageAccess.snapshotItemKeys(grid);
        var demands=new ArrayList<VirtualRecipeBatch.Demand<AEItemKey>>();
        long xp=0;
        for(int i=0;i<spec.ingredients().size();i++){
            var input=spec.ingredients().get(i);
            if(input.alternatives().contains(ExperienceBudget.RESOURCE)){
                try {xp=Math.addExact(xp,input.amount());}catch(ArithmeticException overflow){return null;}
                continue;
            }
            var selected=i<preferred.size()?preferred.get(i):null;
            var keys=available.keySet().stream()
                    .filter(key->accepts(input,selected,CraftResource.item(key.getReadOnlyStack()))).toList();
            demands.add(new VirtualRecipeBatch.Demand<>(keys,input.amount()));
        }
        long xpAvailable=xp==0?0:ExperienceBudget.stock(player,grid,Map.of()).get(ExperienceBudget.RESOURCE);
        var plan=VirtualRecipeBatch.plan(demands,available,xp,xpAvailable,
                Math.min(requested,Long.MAX_VALUE/spec.outputCount()));
        if(plan==null)return null;
        var job=new WorldInteractionBuffer.Job();job.owner=player.getUUID();job.recipe=spec.id();job.site=pos;job.network=binding.networkAnchor();job.output=spec.output();job.operations=plan.operations();job.created=player.level().getGameTime();
        store.jobs.put(pos,job);store.setDirty();
        boolean extracted=VirtualRecipeTransfer.extract(plan.inputs(),
                (key,amount)->AeStorageAccess.extract(grid,key,amount,false,player),
                (key,amount)->{job.inputs.merge(key,amount,Long::sum);store.setDirty();});
        if(!extracted){WorldInteractionExecutor.reclaim(player,grid,pos);return null;}
        if(!ExperienceBudget.consume(player,grid,plan.experience())){WorldInteractionExecutor.reclaim(player,grid,pos);return null;}
        return job;
    }
    static boolean accepts(RecipeSpec.IngredientSpec<CraftResource> input,
            CraftResource selected,CraftResource actual){
        if(input==null||actual==null)return false;
        boolean componentBound=!input.alternatives().isEmpty()&&input.alternatives().stream()
                .allMatch(value->value.kind()==CraftResource.Kind.ITEM&&!value.variant().isEmpty());
        boolean wildcard=!componentBound;
        return input.alternatives().stream().anyMatch(value->ItemComponentMode.matches(value,actual,wildcard))
                &&(selected==null||ItemComponentMode.matches(selected,actual,wildcard));
    }
    static void complete(ServerPlayer player,WorldInteractionBuffer.Job job,AEKey output,long count){
        job.inputs.clear();job.outputs.merge(output,count,Long::sum);job.triggered=true;job.done=job.operations;WorldInteractionBuffer.get(player.server).setDirty();
    }
    private VirtualRecipeTransactions(){}
}
