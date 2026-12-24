package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.*;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import mekanism.api.recipes.ItemStackToChemicalRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Chemical fuel conversion is a slot operation, not a compressor's processing recipe. */
final class MekanismConversionExecutor {
    static boolean supports(RecipeHolder<?> holder){return holder!=null&&RecipeFamilies.of(holder.value()).equals("mekanism:chemical_conversion")&&holder.value() instanceof ItemStackToChemicalRecipe;}
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred,long requested){
        var level=player.server.getLevel(binding.dimension());
        if(level==null||!level.isLoaded(binding.position())||!level.mayInteract(player,binding.position())
                ||!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock()).equals(binding.blockId())
                ||!(level.getBlockEntity(binding.position()) instanceof mekanism.common.tile.base.TileEntityMekanism))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        if(spec==null||UnifiedRecipeIndex.specsFor(holder,player.registryAccess()).stream().noneMatch(spec::equals))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var key=AeStorageAccess.key(spec.output(),player.registryAccess());
        if(key==null)return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var stock=AeStorageAccess.snapshotResources(grid);long operations=Math.min(1024,Math.max(1,requested));
        for(int i=0;i<spec.ingredients().size();i++){
            var in=spec.ingredients().get(i);var chosen=i<preferred.size()?preferred.get(i):null;
            long available=in.alternatives().stream().filter(r->chosen==null||chosen.equals(r)).mapToLong(r->stock.getOrDefault(r,0L)).max().orElse(0);
            operations=Math.min(operations,available/in.amount());
        }
        if(operations<1)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        operations=Math.min(operations,AeStorageAccess.insert(grid,key,safeMultiply(spec.outputCount(),operations),true,player)/spec.outputCount());
        if(operations<1)return MachineExecutor.FeedResult.retryable("order.recursivecraft.network_full");
        long count=operations;
        var inputs=spec.ingredients().stream().map(i->new RecipeSpec.IngredientSpec<>(i.alternatives(),safeMultiply(i.amount(),count))).toList();
        var payment=new RecipeSpec<>(spec.id(),spec.output(),safeMultiply(spec.outputCount(),count),inputs);
        var job=VirtualRecipeTransactions.reserve(player,grid,binding,payment,preferred);
        if(job==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        VirtualRecipeTransactions.complete(player,job,key,payment.outputCount());
        return MachineExecutor.FeedResult.succeeded(payment.outputCount(),0,count);
    }
    static boolean recoverLegacy(ServerPlayer player,IGrid grid,net.minecraft.core.GlobalPos anchor,CraftOrder.MachineWait wait,RecipeHolder<?> holder,RecipeSpec<CraftResource> spec){
        if(!supports(holder)||spec==null||spec.ingredients().size()!=1)return false;
        var level=player.server.getLevel(wait.dimension());if(level==null||!level.isLoaded(wait.position())||!level.mayInteract(player,wait.position()))return false;
        if(!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(wait.position()).getBlock()).equals(wait.blockId()))return false;
        if(MekanismMachineAccess.countExtractable(level,wait.position(),wait.output())>0)return false;
        long operations=(wait.expectedAmount()+spec.outputCount()-1)/spec.outputCount();
        return MekanismMachineAccess.recoverConversionInput(player,grid,anchor,level,wait.position(),
                ((ItemStackToChemicalRecipe)holder.value()).getInput(),safeMultiply(operations,spec.ingredients().getFirst().amount()));
    }
    private static long safeMultiply(long a,long b){return a>0&&b>Long.MAX_VALUE/a?Long.MAX_VALUE:a*b;}
}
