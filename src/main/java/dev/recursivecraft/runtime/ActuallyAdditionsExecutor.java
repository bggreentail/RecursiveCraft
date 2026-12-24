package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import de.ellpeck.actuallyadditions.api.lens.LensConversion;
import de.ellpeck.actuallyadditions.mod.crafting.*;
import de.ellpeck.actuallyadditions.mod.tile.*;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.ActuallyAdditionsRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.RecipeHolder;

final class ActuallyAdditionsExecutor {
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred){
        var level=player.server.getLevel(binding.dimension());
        if(level==null||!level.isLoaded(binding.position()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        if(spec==null||ActuallyAdditionsRecipes.specs(holder,player.registryAccess()).stream().noneMatch(spec::equals))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var tile=level.getBlockEntity(binding.position());
        if(holder.value() instanceof LaserRecipe recipe){
            if(!(tile instanceof TileEntityAtomicReconstructor laser)||!(laser.getLens() instanceof LensConversion))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            long cost=(long)recipe.getEnergy()+TileEntityAtomicReconstructor.ENERGY_USE;
            if(cost>laser.getEnergy())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_machine_energy");
            if(!safeBeam(player,level,laser))return MachineExecutor.FeedResult.retryable("order.recursivecraft.reconstructor_space_required");
            var job=VirtualRecipeTransactions.reserve(player,grid,binding,spec,preferred);if(job==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            job.atomicLaser=true;job.created=player.server.overworld().getGameTime();
            WorldInteractionBuffer.get(player.server).setDirty();
            return MachineExecutor.FeedResult.succeeded(spec.outputCount(),0,1);
        }
        if(!(tile instanceof TileEntityEmpowerer empowerer))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        var stands=stands(level,binding.position());if(stands==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.empowerer_stands_required");
        if(!empowerer.inv.getStackInSlot(0).isEmpty()||Arrays.stream(stands).anyMatch(s->!s.inv.getStackInSlot(0).isEmpty()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        var job=VirtualRecipeTransactions.reserve(player,grid,binding,spec,preferred);if(job==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        var inputs=ActuallyAdditionsRecipes.inputs(holder);var assigned=new ArrayList<ItemStack>();
        for(var ingredient:inputs){
            var match=job.inputs.entrySet().stream().filter(e->e.getValue()>0&&e.getKey() instanceof AEItemKey key&&ingredient.test(key.getReadOnlyStack())).findFirst().orElseThrow();
            assigned.add(((AEItemKey)match.getKey()).toStack(1));match.setValue(match.getValue()-1);
        }
        // Fill the four catalysts before the center. The native machine owns time,
        // stand energy consumption and output; no instant virtual empowering.
        for(int i=0;i<4;i++){stands[i].inv.setStackInSlot(0,assigned.get(i+1));stands[i].setChanged();}
        empowerer.inv.setStackInSlot(0,assigned.getFirst());empowerer.setChanged();
        var store=WorldInteractionBuffer.get(player.server);store.jobs.remove(GlobalPos.of(binding.dimension(),binding.position()));store.setDirty();
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(),0,1);
    }
    static void tickLaser(ServerPlayer player,ServerLevel level,WorldInteractionBuffer.Job job){
        if(!(level.getBlockEntity(job.site.pos()) instanceof TileEntityAtomicReconstructor laser)||!(laser.getLens() instanceof LensConversion)){
            job.failure="order.recursivecraft.machine_changed";return;
        }
        var holder=player.server.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse(job.recipe)).orElse(null);
        if(holder==null||!(holder.value() instanceof LaserRecipe recipe)){job.failure="order.recursivecraft.recipe_unavailable";return;}
        if(laser.getEnergy()<(long)recipe.getEnergy()+TileEntityAtomicReconstructor.ENERGY_USE||!safeBeam(player,level,laser))return;
        for(var entry:job.inputs.entrySet()){
            if(!(entry.getKey() instanceof AEItemKey key)||!recipe.getInput().test(key.getReadOnlyStack())
                    ||LaserRecipe.getRecipeForStack(key.getReadOnlyStack()).filter(h->h.id().equals(holder.id())).isEmpty()){
                job.failure="order.recursivecraft.recipe_unavailable";return;
            }
        }
        var at=job.site.pos().relative(laser.getOrientation()).getCenter();
        WorldInteractionExecutor.nativeItems(level,job,at,()->de.ellpeck.actuallyadditions.api.ActuallyAdditionsAPI.methodHandler.invokeReconstructor(laser));
        laser.setChanged();
    }
    private static boolean safeBeam(ServerPlayer player,ServerLevel level,TileEntityAtomicReconstructor laser){
        var direction=laser.getOrientation();var origin=laser.getPosition();
        if(!level.getBlockState(origin.relative(direction)).isAir())return false;
        for(int distance=1;distance<=laser.getLens().getDistance();distance++){
            var center=origin.relative(direction,distance);
            for(int a=-1;a<=1;a++)for(int b=-1;b<=1;b++){
                var at=switch(direction.getAxis()){case X->center.offset(0,a,b);case Y->center.offset(a,0,b);case Z->center.offset(a,b,0);};
                if(!level.isLoaded(at)||!level.mayInteract(player,at))return false;
                var block=level.getBlockState(at);
                if(!block.isAir()&&LaserRecipe.getRecipeForStack(new ItemStack(block.getBlock())).isPresent())return false;
            }
            var beam=new net.minecraft.world.phys.AABB(origin.getCenter(),center.getCenter()).inflate(.6);
            if(!level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,beam).isEmpty())return false;
            if(!level.getBlockState(center).isAir())break;
        }
        return true;
    }
    private static TileEntityDisplayStand[] stands(ServerLevel level,BlockPos pos){
        var stands=new TileEntityDisplayStand[4];for(int i=0;i<4;i++){
            var at=pos.relative(Direction.from2DDataValue(i),3);if(!level.isLoaded(at)||!(level.getBlockEntity(at) instanceof TileEntityDisplayStand stand))return null;stands[i]=stand;
        }return stands;
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos){
        if(!(level.getBlockEntity(pos) instanceof TileEntityEmpowerer center))return new MachineExecutor.ReclaimResult(true,"",0);
        var containers=new ArrayList<TileEntityInventoryBase>();containers.add(center);
        for(int i=0;i<4;i++){var at=pos.relative(Direction.from2DDataValue(i),3);if(level.isLoaded(at)&&level.getBlockEntity(at) instanceof TileEntityDisplayStand stand)containers.add(stand);}
        long returned=0;boolean complete=true;
        for(var tile:containers){var stack=tile.inv.getStackInSlot(0);if(stack.isEmpty())continue;
            int n=(int)AeStorageAccess.insert(grid,AEItemKey.of(stack),stack.getCount(),false,player);returned+=n;
            if(n>0){tile.inv.setStackInSlot(0,stack.copyWithCount(stack.getCount()-n));tile.setChanged();}if(n<stack.getCount())complete=false;
        }
        return new MachineExecutor.ReclaimResult(complete,complete?"":"order.recursivecraft.network_full",returned);
    }
}
