package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.*;
import com.mojang.authlib.GameProfile;
import cy.jdkdigital.productivebees.common.block.entity.BreedingChamberBlockEntity;
import cy.jdkdigital.productivebees.common.item.BeeCage;
import cy.jdkdigital.productivebees.common.recipe.*;
import cy.jdkdigital.productivebees.util.BeeHelper;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.ProductiveBeeRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** One paid native operation at a time, with exact cages and a durable ownership receipt. */
final class ProductiveBeeExecutor {
    private static final String OWNER="recursivecraft_bee_job";
    static boolean owns(ServerPlayer player,ResourceKey<Level> dimension,BlockPos pos){
        var job=WorldInteractionBuffer.get(player.server).jobs.get(GlobalPos.of(dimension,pos));
        return job!=null&&!job.beeState.isEmpty()&&player.getUUID().equals(job.owner);
    }
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,
            RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred){
        if(spec==null||!ProductiveBeeRecipes.specs(holder).contains(spec))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var store=WorldInteractionBuffer.get(player.server);var pos=GlobalPos.of(binding.dimension(),binding.position());
        if(store.jobs.containsKey(pos))return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        boolean breeding=holder.value() instanceof BeeBreedingRecipe;
        var level=player.server.getLevel(binding.dimension());
        BreedingChamberBlockEntity chamber=null;BlockPos site;
        if(breeding){
            if(level==null||!level.isLoaded(binding.position())||!(level.getBlockEntity(binding.position()) instanceof BreedingChamberBlockEntity machine))
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            chamber=machine;site=binding.position();
            if(chamber.isRunning||chamber.recipeProgress!=0||!chamber.getPersistentData().getString(OWNER).isEmpty())
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            for(int i=0;i<6;i++)if(!chamber.inventoryHandler.getStackInSlot(i).isEmpty())
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }else{
            level=player.serverLevel();site=site(player);
            if(site==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.world_space_required");
        }
        var available=new LinkedHashMap<AEItemKey,Long>(AeStorageAccess.snapshotItemKeys(grid));
        var slots=new ArrayList<AEItemKey>();var amounts=new ArrayList<Integer>();
        var take=new LinkedHashMap<AEKey,Long>();
        for(int i=0;i<spec.ingredients().size();i++){
            var input=spec.ingredients().get(i);var wanted=i<preferred.size()?preferred.get(i):null;
            var key=available.entrySet().stream().filter(e->e.getValue()>=input.amount())
                    .filter(e->VirtualRecipeTransactions.accepts(input,wanted,CraftResource.item(e.getKey().getReadOnlyStack())))
                    .map(Map.Entry::getKey).sorted(Comparator.comparing(k->CraftResource.item(k.getReadOnlyStack()).wire())).findFirst().orElse(null);
            if(key==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            if(input.amount()>64)return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            // Empty cages are exact empty items, never filled parents with ignored components.
            if(breeding&&i==0&&BeeCage.isFilled(key.getReadOnlyStack()))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            slots.add(key);amounts.add((int)input.amount());take.merge(key,input.amount(),Math::addExact);
            available.compute(key,(k,n)->n-input.amount());
        }
        if(!breeding){
            var r=(BeeConversionRecipe)holder.value();
            long matches=player.server.getRecipeManager().getOrderedRecipes().stream().filter(h->h.value() instanceof BeeConversionRecipe other
                    &&other.source.get()!=null&&other.source.get().getBeeType().equals(r.source.get().getBeeType())&&other.item.test(slots.get(1).getReadOnlyStack())).count();
            if(matches!=1)return MachineExecutor.FeedResult.fatal("order.recursivecraft.bee_conversion_ambiguous");
        }
        if(chamber!=null)for(int i=0;i<slots.size();i++)
            if(!chamber.inventoryHandler.insertItem(i,slots.get(i).toStack(amounts.get(i)),true).isEmpty())
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        var job=new WorldInteractionBuffer.Job();job.owner=player.getUUID();job.recipe=holder.id().toString();job.output=spec.output();
        job.site=GlobalPos.of(level.dimension(),site);job.network=binding.networkAnchor();job.operations=1;job.created=level.getGameTime();
        // Use the outbox's guarded insert path. The world-fluid tick never handles beeState jobs.
        job.fluid=true;job.beeState.putString("mode",breeding?"breeding":"conversion");job.beeState.putString("claim",UUID.randomUUID().toString());
        job.beeState.putBoolean("recovered",true);
        store.jobs.put(pos,job);store.setDirty();
        for(var entry:take.entrySet()){
            intent(player,job,entry.getKey(),entry.getValue(),"withdraw");
            try{
                long n=AeStorageAccess.extract(grid,entry.getKey(),entry.getValue(),false,player);
                if(n<0||n>entry.getValue())throw new IllegalStateException("Invalid bee withdrawal");
                if(n>0)job.inputs.merge(entry.getKey(),n,Math::addExact);clear(player,job);
                if(n!=entry.getValue()){job.failure="order.recursivecraft.inputs_changed";return receipt(job);}
            }catch(RuntimeException unknown){job.failure="order.recursivecraft.reservation_uncertain";store.setDirty();return receipt(job);}
        }
        if(breeding){
            job.beeState.putBoolean("recovered",false);
            chamber.getPersistentData().putString(OWNER,job.beeState.getString("claim"));chamber.setChanged();
            for(int i=0;i<slots.size();i++){
                var key=slots.get(i);int count=amounts.get(i);intent(player,job,key,count,"chamber_slot_"+i);
                try{
                    var rest=chamber.inventoryHandler.insertItem(i,key.toStack(count),false);
                    int sent=count-rest.getCount();subtract(job.inputs,key,sent);clear(player,job);
                    if(sent!=count){job.failure="order.recursivecraft.machine_materials_blocked";return receipt(job);}
                }catch(RuntimeException unknown){job.failure="order.recursivecraft.reservation_uncertain";store.setDirty();return receipt(job);}
            }
            @SuppressWarnings("unchecked") var selected=(RecipeHolder<BeeBreedingRecipe>)holder;
            chamber.chosenRecipe=selected;chamber.recipeLookupCooldown=0;chamber.setChanged();job.triggered=true;store.setDirty();
        }else convert(player,job,slots.get(0),slots.get(1));
        return receipt(job);
    }
    private static MachineExecutor.FeedResult receipt(WorldInteractionBuffer.Job job){return new MachineExecutor.FeedResult(true,false,"",1,0,1);}
    private static void convert(ServerPlayer player,WorldInteractionBuffer.Job job,AEItemKey cageKey,AEItemKey materialKey){
        var level=player.serverLevel();var cage=cageKey.toStack(1);var material=materialKey.toStack(1);
        Bee bee;
        try{bee=BeeCage.getEntityFromStack(cage,level,true);}
        catch(RuntimeException malformed){job.failure="order.recursivecraft.bee_cage_invalid";WorldInteractionBuffer.get(player.server).setDirty();return;}
        if(bee==null){job.failure="order.recursivecraft.bee_cage_invalid";return;}
        var site=job.site.pos();bee.moveTo(site.getX()+.5,site.getY(),site.getZ()+.5);
        if(level.getEntity(bee.getUUID())!=null){job.failure="order.recursivecraft.bee_cage_invalid";return;}
        intent(player,job,cageKey,1,"native_conversion");job.beeState.putUUID("entity",bee.getUUID());
        try{
            if(!level.addFreshEntity(bee)){clear(player,job);job.failure="order.recursivecraft.world_condition_refused";return;}
            var actor=FakePlayerFactory.get(level,new GameProfile(UUID.nameUUIDFromBytes(("recursivecraft:bee:"+player.getUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),"[RC Bees]"));
            actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.moveTo(player.getX(),player.getY(),player.getZ());
            var result=BeeHelper.itemInteract(bee,material,level,actor);
            Bee actual=result instanceof Bee converted?converted:bee;
            if(actual!=bee){bee.discard();job.beeState.putUUID("entity",actual.getUUID());level.addFreshEntity(actual);}
            // Invoke native capture; it serializes genes, type and age into the original cage kind.
            var captured=cage.copyWithCount(1);BeeCage.captureEntity(actual,captured);
            actual.discard();
            subtract(job.inputs,cageKey,1);subtract(job.inputs,materialKey,1-material.getCount());
            var product=AEItemKey.of(captured);job.outputs.merge(product,1L,Math::addExact);
            job.beeState.put("product",product.toTagGeneric(player.registryAccess()));job.beeState.putLong("credit",1);
            job.triggered=true;job.done=1;clear(player,job);
            if(!BeeResources.matches(job.output,CraftResource.item(captured)))job.failure="order.recursivecraft.bee_conversion_failed";
        }catch(RuntimeException unknown){job.failure="order.recursivecraft.reservation_uncertain";WorldInteractionBuffer.get(player.server).setDirty();}
    }
    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait){
        var pos=GlobalPos.of(wait.dimension(),wait.position());var job=WorldInteractionBuffer.get(player.server).jobs.get(pos);
        if(job==null)return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");
        if(!job.failure.isEmpty())return MachineExecutor.CollectResult.failed(job.failure);
        if(job.beeState.getString("mode").equals("breeding")&&job.done==0){
            var chamber=chamber(player,job);if(chamber==null)return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");
            var output=chamber.inventoryHandler.getStackInSlot(5);
            if(output.isEmpty())return MachineExecutor.CollectResult.waiting();
            if(!BeeResources.matches(job.output,CraftResource.item(output)))return MachineExecutor.CollectResult.failed("order.recursivecraft.bee_output_changed");
            job.beeState.put("product",AEItemKey.of(output).toTagGeneric(player.registryAccess()));job.beeState.putLong("credit",1);
            if(!recoverChamber(player,job,chamber))return MachineExecutor.CollectResult.failed(job.failure);
            job.done=1;WorldInteractionBuffer.get(player.server).setDirty();
        }
        return WorldInteractionExecutor.collect(player,grid,wait);
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,GlobalPos pos){
        var job=WorldInteractionBuffer.get(player.server).jobs.get(pos);
        if(job==null)return new MachineExecutor.ReclaimResult(true,"",0);
        if(!job.pendingTransfer.isEmpty())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.reservation_uncertain",0);
        if(job.beeState.getString("mode").equals("breeding")&&!job.beeState.getBoolean("recovered")){
            var chamber=chamber(player,job);
            if(chamber==null)return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_changed",0);
            if(!recoverChamber(player,job,chamber))return new MachineExecutor.ReclaimResult(false,job.failure,0);
        }
        return WorldInteractionExecutor.reclaim(player,grid,pos);
    }
    private static BreedingChamberBlockEntity chamber(ServerPlayer player,WorldInteractionBuffer.Job job){
        var level=player.server.getLevel(job.site.dimension());
        return level!=null&&level.isLoaded(job.site.pos())&&level.getBlockEntity(job.site.pos()) instanceof BreedingChamberBlockEntity chamber
                &&chamber.getPersistentData().getString(OWNER).equals(job.beeState.getString("claim"))?chamber:null;
    }
    private static boolean recoverChamber(ServerPlayer player,WorldInteractionBuffer.Job job,BreedingChamberBlockEntity chamber){
        for(int i=0;i<6;i++){
            var stack=chamber.inventoryHandler.getStackInSlot(i);if(stack.isEmpty())continue;
            var key=AEItemKey.of(stack);intent(player,job,key,stack.getCount(),"recover_chamber_"+i);
            try{
                // The native menu uses the internal handler overload for parent/food slots;
                // the external capability deliberately exposes only slot 5 for extraction.
                var extracted=((cy.jdkdigital.productivelib.common.block.entity.InventoryHandlerHelper.BlockEntityItemStackHandler)
                        chamber.inventoryHandler).extractItem(i,stack.getCount(),false,false);
                if(!extracted.isEmpty())job.outputs.merge(AEItemKey.of(extracted),(long)extracted.getCount(),Math::addExact);
                clear(player,job);
                if(!chamber.inventoryHandler.getStackInSlot(i).isEmpty()){job.failure="order.recursivecraft.machine_materials_blocked";return false;}
            }catch(RuntimeException unknown){job.failure="order.recursivecraft.reservation_uncertain";WorldInteractionBuffer.get(player.server).setDirty();return false;}
        }
        chamber.isRunning=false;chamber.recipeProgress=0;chamber.chosenRecipe=null;
        chamber.getPersistentData().remove(OWNER);chamber.setChanged();job.beeState.putBoolean("recovered",true);return true;
    }
    private static BlockPos site(ServerPlayer player){
        for(var direction:Direction.Plane.HORIZONTAL)for(int distance=2;distance<=4;distance++){
            var pos=player.blockPosition().relative(direction,distance);
            var box=new AABB(pos).inflate(.1,0,.1);
            if(player.serverLevel().isLoaded(pos)&&player.serverLevel().noCollision(box)
                    &&player.serverLevel().getEntities((net.minecraft.world.entity.Entity)null,box).isEmpty())return pos;
        }return null;
    }
    private static void intent(ServerPlayer player,WorldInteractionBuffer.Job job,AEKey key,long amount,String action){
        var tag=new CompoundTag();tag.put("key",key.toTagGeneric(player.registryAccess()));tag.putLong("amount",amount);tag.putString("action",action);
        job.pendingTransfer=tag;WorldInteractionBuffer.get(player.server).setDirty();
    }
    private static void clear(ServerPlayer player,WorldInteractionBuffer.Job job){job.pendingTransfer=new CompoundTag();WorldInteractionBuffer.get(player.server).setDirty();}
    private static void subtract(Map<AEKey,Long> from,AEKey key,long amount){
        if(amount<0||amount>from.getOrDefault(key,0L))throw new IllegalStateException("Invalid bee resource debit");
        from.computeIfPresent(key,(k,n)->n==amount?null:n-amount);
    }
    private ProductiveBeeExecutor(){}
}
