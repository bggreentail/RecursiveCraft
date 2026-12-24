package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.LightningRitualRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

final class LightningRitualExecutor {
    static boolean bind(ServerPlayer player,BlockPos rod,GlobalPos anchor,MachineBinding old,CraftlineSavedData data){
        if(!player.level().getBlockState(rod).is(Blocks.LIGHTNING_ROD))return false;
        if(!net.neoforged.fml.ModList.get().isLoaded("ae2lt"))return false;

        var recipes=player.server.getRecipeManager().getOrderedRecipes().stream().filter(h->LightningRitualRecipes.definition(h)!=null).toList();
        if(recipes.isEmpty()){BindingService.feedback(player,Component.translatable("message.recursivecraft.lightning_ritual_missing"),true);return true;}
        var families=new HashSet<String>();families.add(LightningRitualRecipes.FAMILY);
        var external=new ArrayList<ExternalRecipeSnapshot>();UUID id=old==null?UUID.randomUUID():old.id();
        if(LightningGeneration.ready(player.serverLevel(),rod)){
            families.add(LightningGeneration.FAMILY);
            external.add(new ExternalRecipeSnapshot(ResourceLocation.parse("recursivecraft:world_lightning/"+id),LightningGeneration.FAMILY,new CraftResource(CraftResource.Kind.LIGHTNING,dev.recursivecraft.integration.ae2.AeLightningBridge.HIGH),LightningGeneration.minimum(),List.of()));
        }
        data.putBinding(new MachineBinding(id,old==null?player.getUUID():old.owner(),old==null?anchor:old.networkAnchor(),player.level().dimension(),rod,BuiltInRegistries.BLOCK.getKey(Blocks.LIGHTNING_ROD),Set.of(ResourceLocation.parse(LightningRitualRecipes.FAMILY)),families,external,player.level().getGameTime()));
        PlanningSessionService.invalidateAll();
        BindingService.notice(player,Component.translatable("message.recursivecraft.lightning_ritual_bound",recipes.size(),
                Component.translatable(external.isEmpty()?"message.recursivecraft.lightning_ritual_build":"message.recursivecraft.lightning_ritual_power")));return true;
    }
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred){
        var def=LightningRitualRecipes.definition(holder);var level=player.server.getLevel(binding.dimension());var rod=binding.position();
        if(def==null||spec==null||LightningRitualRecipes.specs(holder).stream().noneMatch(spec::equals))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        if(level==null||!level.isLoaded(rod)||!level.getBlockState(rod).is(Blocks.LIGHTNING_ROD))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        var center=rod.below();var required=new LinkedHashMap<BlockPos,Block>();required.put(center,def.input());
        for(var part:def.parts())required.put(center.offset(part.offset()),part.block());
        var previous=new LinkedHashMap<BlockPos,BlockState>();
        var recover=new LinkedHashMap<BlockPos,List<net.minecraft.world.item.ItemStack>>();
        var recovered=new LinkedHashMap<appeng.api.stacks.AEKey,Long>();
        for(var entry:required.entrySet()){
            var pos=entry.getKey();if(!level.isLoaded(pos)||level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos)||!level.mayInteract(player,pos))return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_space_required");
            var state=level.getBlockState(pos);
            var action=RitualClearance.action(state.is(entry.getValue()),state.isAir(),level.getBlockEntity(pos)!=null,
                    !pos.equals(rod)&&!player.blockActionRestricted(level,pos,player.gameMode.getGameModeForPlayer())
                            &&(state.is(entry.getValue())||CraftlineSavedData.get(player.server).bindingsAt(level.dimension(),pos).isEmpty()),
                    state.getDestroySpeed(level,pos),!state.getFluidState().isEmpty());
            if(action==RitualClearance.Action.BLOCKED)return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_space_required");
            if(action==RitualClearance.Action.RECOVER){
                if(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                        new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level,pos,state,player)).isCanceled()
                        ||!level.getBlockState(pos).equals(state))return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_space_required");
                var drops=dev.recursivecraft.schematic.ProjectionDeviceRecovery.silkDrops(level,pos,player);
                if(drops.isEmpty())return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_space_required");
                recover.put(pos,drops);
                for(var drop:drops)if(!drop.isEmpty())recovered.merge(AEItemKey.of(drop), (long)drop.getCount(),Long::sum);
            }
            previous.put(pos,state);
        }
        for(var entry:recovered.entrySet())if(AeStorageAccess.insert(grid,entry.getKey(),entry.getValue(),true,player)<entry.getValue())
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.network_full");
        try{var apply=Class.forName("com.moakiee.ae2lt.event.NaturalLightningTransformationHandler").getDeclaredMethod("tryApplyRecipe",ServerLevel.class,holder.value().getClass(),BlockPos.class,BlockPos.class);apply.setAccessible(true);}
        catch(ReflectiveOperationException e){return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");}
        var missing=new LinkedHashMap<CraftResource,Long>();
        required.forEach((pos,block)->{if(!previous.get(pos).is(block))missing.merge(CraftResource.item(block.asItem()),1L,Long::sum);});
        var inputs=missing.entrySet().stream().map(e->new RecipeSpec.IngredientSpec<>(List.of(e.getKey()),e.getValue())).toList();
        var payment=new RecipeSpec<>(spec.id(),spec.output(),spec.outputCount(),inputs);
        var job=VirtualRecipeTransactions.reserve(player,grid,binding,payment,List.of());if(job==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        job.ritual=true;job.created=player.server.overworld().getGameTime();
        var modified=new LinkedHashMap<BlockPos,BlockState>();
        try{
            for(var pos:recover.keySet()){
                if(!level.getBlockState(pos).equals(previous.get(pos)))throw new IllegalStateException("Ritual clearance changed");
                modified.put(pos,previous.get(pos));
                if(!level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS))
                    throw new IllegalStateException("Ritual clearance changed");
            }
            for(var entry:required.entrySet())if(!previous.get(entry.getKey()).is(entry.getValue())){
                if(!level.getBlockState(entry.getKey()).isAir())throw new IllegalStateException("Ritual placement changed");
                modified.putIfAbsent(entry.getKey(),previous.get(entry.getKey()));
                var snapshot=net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(),level,entry.getKey());
                if(!level.setBlock(entry.getKey(),entry.getValue().defaultBlockState(),Block.UPDATE_CLIENTS))throw new IllegalStateException("Ritual placement refused");
                job.ritualPlaced.put(entry.getKey(),entry.getValue().defaultBlockState());
                var key=AEItemKey.of(entry.getValue().asItem());job.inputs.computeIfPresent(key,(k,n)->n<=1?null:n-1);
                if(net.neoforged.neoforge.event.EventHooks.onBlockPlace(player,snapshot,Direction.UP))throw new IllegalStateException("Protected ritual placement");
            }
            // Publish recovered native drops only after the entire placement has succeeded.
            // Rollback restores the previous blocks, so it must never also return these drops.
            recovered.forEach((key,n)->job.outputs.merge(key,n,Long::sum));
            // Persist ownership before yielding a tick. The client receives the real assembled
            // multiblock before the native strike consumes it; no dropped-item proxy is used.
            WorldInteractionBuffer.get(player.server).setDirty();
        }catch(RuntimeException error){
            var rollback=RitualClearance.rollback(modified,job.ritualPlaced,new RitualClearance.Site<BlockPos,BlockState>(){
                public BlockState state(BlockPos pos){return level.getBlockState(pos);}
                public boolean restore(BlockPos pos,BlockState state,boolean owned){
                    return (owned||level.getBlockState(pos).isAir())&&level.setBlock(pos,state,Block.UPDATE_CLIENTS);
                }
            });
            rollback.refundable().values().forEach(state->job.inputs.merge(AEItemKey.of(state.getBlock().asItem()),1L,Long::sum));
            for(var pos:rollback.removed())for(var drop:recover.getOrDefault(pos,List.of()))if(!drop.isEmpty())
                job.outputs.merge(AEItemKey.of(drop),(long)drop.getCount(),Long::sum);
            WorldInteractionBuffer.get(player.server).setDirty();
            WorldInteractionExecutor.reclaim(player,grid,GlobalPos.of(binding.dimension(),rod));
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.ritual_space_required");
        }
        // The structure is now committed. A storage error can only leave its real drops in
        // the persistent outbox; it must not restore the old blocks after any insertion.
        try{
            for(var entry:new ArrayList<>(job.outputs.entrySet())){
                long inserted=AeStorageAccess.insert(grid,entry.getKey(),entry.getValue(),false,player);
                if(inserted>0)job.outputs.computeIfPresent(entry.getKey(),(k,n)->n<=inserted?null:n-inserted);
                WorldInteractionBuffer.get(player.server).setDirty();
            }
        }catch(RuntimeException error){dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Ritual recovered blocks await AE return",error);}
        return MachineExecutor.FeedResult.succeeded(1,0,1);
    }
    static void tick(ServerPlayer player,ServerLevel level,WorldInteractionBuffer.Job job){
        if(player.server.overworld().getGameTime()<job.created+20)return;
        var holder=player.server.getRecipeManager().byKey(ResourceLocation.parse(job.recipe)).orElse(null);
        var def=LightningRitualRecipes.definition(holder);var rod=job.site.pos();var center=rod.below();
        if(def==null){job.failure="order.recursivecraft.recipe_unavailable";return;}
        var required=new LinkedHashMap<BlockPos,Block>();required.put(center,def.input());
        for(var part:def.parts())required.put(center.offset(part.offset()),part.block());
        if(required.keySet().stream().anyMatch(pos->!level.isLoaded(pos)))return;
        if(!level.getBlockState(rod).is(Blocks.LIGHTNING_ROD)||required.entrySet().stream().anyMatch(e->!level.getBlockState(e.getKey()).is(e.getValue())||!level.mayInteract(player,e.getKey()))){job.failure="order.recursivecraft.ritual_interrupted";return;}
        var previous=new LinkedHashMap<BlockPos,BlockState>();required.keySet().forEach(pos->previous.put(pos,level.getBlockState(pos)));
        try{
            var apply=Class.forName("com.moakiee.ae2lt.event.NaturalLightningTransformationHandler").getDeclaredMethod("tryApplyRecipe",ServerLevel.class,holder.value().getClass(),BlockPos.class,BlockPos.class);apply.setAccessible(true);
            if(!(boolean)apply.invoke(null,level,holder.value(),center,rod)||!level.getBlockState(center).is(def.output()))throw new IllegalStateException("Ritual rejected");
            // The native ritual has produced the output mother rock in place.
            // Keep the paid surrounding structure and the actual output block.
            for(var entry:previous.entrySet())if(!entry.getKey().equals(center)){
                if(!level.getBlockState(entry.getKey()).equals(entry.getValue())&&!level.setBlock(entry.getKey(),entry.getValue(),Block.UPDATE_CLIENTS))throw new IllegalStateException("Ritual structure restore rejected");
            }
            job.ritualPlaced.clear();
            job.inputs.forEach((key,n)->job.outputs.merge(key,n,Long::sum));
            job.inputs.clear();job.worldCredit=1;job.triggered=true;job.done=1;
            WorldInteractionBuffer.get(player.server).setDirty();

        }catch(ReflectiveOperationException|RuntimeException error){
            previous.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_CLIENTS));job.failure="order.recursivecraft.ritual_interrupted";
            dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Bound lightning ritual {} interrupted",job.recipe,error);
            return;
        }
        // Visual failures after commitment must never restore consumed materials.
        try {
            var bolt=EntityType.LIGHTNING_BOLT.create(level);if(bolt!=null){bolt.moveTo(rod.getCenter());bolt.setVisualOnly(true);var tag=bolt.getPersistentData();tag.putBoolean("ae2lt.natural_weather_lightning",def.natural());tag.putBoolean("ae2lt.natural_transform_checked",true);tag.putBoolean("ae2lt.main_lightning_handled",true);tag.putBoolean("ae2lt.lightning_item_transform_checked",true);level.addFreshEntity(bolt);}
        }catch(RuntimeException visualError){dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("Ritual lightning visual unavailable",visualError);}

    }
    static boolean reclaimPlaced(ServerPlayer player,WorldInteractionBuffer.Job job){
        if(job.ritualPlaced.isEmpty())return true;var level=player.server.getLevel(job.site.dimension());
        if(level==null||job.ritualPlaced.keySet().stream().anyMatch(pos->!level.isLoaded(pos)))return false;
        for(var entry:new ArrayList<>(job.ritualPlaced.entrySet())){
            // Never refund a block another player has already removed or replaced.
            if(level.getBlockState(entry.getKey()).equals(entry.getValue())){
                if(!level.setBlock(entry.getKey(),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS))return false;
                job.outputs.merge(AEItemKey.of(entry.getValue().getBlock().asItem()),1L,Long::sum);
            }
            job.ritualPlaced.remove(entry.getKey());
        }
        return true;
    }

    // S32. Cache only the candidate positions of this immutable slice, never
    // the world, ritual definition or the previous cost. Binding/level/center
    // and ring checks still run on every request. Server thread only.
    private record Positions(List<RecipeSpec<CraftResource>> rows, int[] indices) {}
    private static final ArrayDeque<Positions> positions = new ArrayDeque<>();
    private static Object orderedSource;
    static void clearIndex() { positions.clear(); orderedSource=null; }
    private static int[] candidatePositions(net.minecraft.world.item.crafting.RecipeManager manager,
            List<RecipeSpec<CraftResource>> recipes) {
        var source=manager.getOrderedRecipes();
        if(source!=orderedSource) { positions.clear(); orderedSource=source; }
        for(var entry:positions)if(entry.rows()==recipes)return entry.indices();
        var indices=java.util.stream.IntStream.range(0, recipes.size()).filter(i ->
                LightningRitualRecipes.definition(manager.byKey(ResourceLocation.parse(recipes.get(i).id())).orElse(null))!=null).toArray();
        positions.addFirst(new Positions(recipes,indices));
        while(positions.size()>6)positions.removeLast();
        return indices;
    }

    static List<RecipeSpec<CraftResource>> planning(ServerPlayer player,GlobalPos anchor,List<RecipeSpec<CraftResource>> recipes){
        var bindings=BindingService.machinesFor(player.server,CraftlineSavedData.get(player.server),anchor,LightningRitualRecipes.FAMILY);
        if(bindings.isEmpty())return recipes;
        var candidates=candidatePositions(player.server.getRecipeManager(),recipes);
        if(candidates.length==0)return recipes;
        ArrayList<RecipeSpec<CraftResource>> changed=null;
        for(int index:candidates){
            var spec=recipes.get(index);
            var holder=player.server.getRecipeManager().byKey(ResourceLocation.parse(spec.id())).orElse(null);
            var def=LightningRitualRecipes.definition(holder);if(def==null)continue;
            List<RecipeSpec.IngredientSpec<CraftResource>> best=null;long bestCount=Long.MAX_VALUE;
            for(var binding:bindings){
                var level=player.server.getLevel(binding.dimension());if(level==null||!level.isLoaded(binding.position()))continue;
                var ring=new LinkedHashMap<CraftResource,Long>();
                for(var part:def.parts()){
                    var at=binding.position().below().offset(part.offset());
                    if(!level.isLoaded(at)||!level.getBlockState(at).is(part.block()))ring.merge(CraftResource.item(part.block().asItem()),1L,Long::sum);
                }
                long count=ring.values().stream().mapToLong(Long::longValue).sum();
                if(count<bestCount){bestCount=count;best=new ArrayList<>();
                    // The altar center is persistent after a successful
                    // ritual.  Charge it only while the bound site does not
                    // already contain the recipe's mother rock.
                    var centerState = level.getBlockState(binding.position().below());
                    if (!centerState.is(def.input())) best.add(spec.ingredients().getFirst());
                    for(var e:ring.entrySet())best.add(new RecipeSpec.IngredientSpec<>(List.of(e.getKey()),e.getValue(),Long.MAX_VALUE));}
            }
            if(best!=null && !best.equals(spec.ingredients())){
                if(changed==null)changed=new ArrayList<>(recipes);
                changed.set(index,new RecipeSpec<>(spec.id(),spec.output(),spec.outputCount(),best,spec.byproducts()));
            }
        }
        return changed==null?recipes:List.copyOf(changed);
    }

}
