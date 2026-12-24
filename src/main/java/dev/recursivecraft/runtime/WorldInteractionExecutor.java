package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.*;
import appeng.recipes.transform.TransformLogic;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.minecraft.WorldInteractionRecipes;
import dev.recursivecraft.minecraft.WorldInteractionRecipes.Condition;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Real mod transformations on isolated, owned batches. The world proxies live only during one call. */
@EventBusSubscriber(modid="recursivecraft")
public final class WorldInteractionExecutor {
    public static final ResourceLocation VIRTUAL=ResourceLocation.parse("recursivecraft:world_interaction");
    private static final ThreadLocal<List<ItemStack>> CAPTURE=new ThreadLocal<>();
    private static final String PROXY="recursivecraft.world_interaction_proxy";
    private static final String PROXY_JOB="recursivecraft.world_interaction_job";
    private static final String PROTECTED_TNT="recursivecraft.world_interaction_tnt";
    private static final ThreadLocal<Boolean> SPAWNING=ThreadLocal.withInitial(()->false);
    static MachineBinding virtual(GlobalPos anchor,Set<String> families){
        return new MachineBinding(UUID.nameUUIDFromBytes(("world:"+anchor).getBytes(java.nio.charset.StandardCharsets.UTF_8)),new UUID(0,0),anchor,anchor.dimension(),anchor.pos(),VIRTUAL,Set.of(),families,List.of(),0);
    }
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred,long requested){
        if(binding.recipeFamilies().contains(LightningGeneration.FAMILY))return LightningGeneration.feed(player,grid,binding);
        var def=WorldInteractionRecipes.definition(holder);
        if(def==null||spec==null||requested<1)return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var buffer=WorldInteractionBuffer.get(player.server);var machine=GlobalPos.of(binding.dimension(),binding.position());
        if(buffer.jobs.containsKey(machine))return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        var site=def.condition()==Condition.FLUID?WorldFluidInteraction.findSite(player,holder):site(player);
        if(site==null)return MachineExecutor.FeedResult.retryable(def.condition()==Condition.FLUID
                ?"order.recursivecraft.world_fluid_required":"order.recursivecraft.world_space_required");
        int operations=(int)Math.min(requested,def.batchSize());
        var available=new LinkedHashMap<AEItemKey,Long>(AeStorageAccess.snapshotItemKeys(grid));var take=new LinkedHashMap<AEKey,Long>();
        long itemCount=0;
        for(int i=0;i<def.inputs().size();i++){
            var input=def.inputs().get(i);long remaining=(long)input.amount()*operations;itemCount+=remaining;
            if(itemCount>262144)return MachineExecutor.FeedResult.fatal("order.recursivecraft.world_batch_too_large");
            var wanted=i<preferred.size()?preferred.get(i):null;
            for(var entry:available.entrySet())if(entry.getValue()>0&&input.ingredient().test(entry.getKey().getReadOnlyStack())&&(wanted==null||wanted.equals(CraftResource.item(entry.getKey().getReadOnlyStack())))){
                long count=Math.min(remaining,entry.getValue());take.merge(entry.getKey(),count,Long::sum);entry.setValue(entry.getValue()-count);remaining-=count;if(remaining==0)break;
            }
            if(remaining>0)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        long catalystCount=def.catalystAmount();
        var wanted=preferred.size()>def.inputs().size()?preferred.get(def.inputs().size()):null;
        var catalyst=LightningConditions.select(def.catalysts(),wanted,catalystCount,choice->{
            var key=AeStorageAccess.key(choice,player.registryAccess());
            return key==null?0:Math.max(0,AeStorageAccess.extract(grid,key,catalystCount+take.getOrDefault(key,0L),true,player)-take.getOrDefault(key,0L));
        });
        var catalystKey=catalyst==null?null:AeStorageAccess.key(catalyst,player.registryAccess());
        if(catalystCount>0&&catalystKey==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_world_condition");
        if(catalystKey!=null)take.merge(catalystKey,catalystCount,Long::sum);
        if(def.condition()==Condition.FLUID){
            var job=new WorldInteractionBuffer.Job();job.owner=player.getUUID();job.site=GlobalPos.of(player.level().dimension(),site);
            job.network=binding.networkAnchor();job.recipe=holder.id().toString();job.operations=operations;
            job.output=spec.output();job.fluid=true;job.created=player.server.overworld().getGameTime();
            job.fluidSignature=WorldFluidInteraction.signature(holder,player.serverLevel());
            buffer.jobs.put(machine,job);buffer.setDirty();
            for(var entry:take.entrySet()){
                beginTransfer(player,job,entry.getKey(),entry.getValue(),false);
                try{
                    long n=AeStorageAccess.extract(grid,entry.getKey(),entry.getValue(),false,player);
                    if(n<0||n>entry.getValue())throw new IllegalStateException("Invalid fluid reservation amount");
                    if(n>0)job.inputs.merge(entry.getKey(),n,Long::sum);
                    job.pendingTransfer=new net.minecraft.nbt.CompoundTag();buffer.setDirty();
                    if(n!=entry.getValue()){job.failure="order.recursivecraft.inputs_changed";break;}
                }catch(RuntimeException failure){
                    job.failure="order.recursivecraft.reservation_uncertain";buffer.setDirty();break;
                }
            }
            // Even an interrupted withdrawal owns its confirmed assets and its machine wait.
            // Collection reports the retained failure; cancellation cannot retry an unknown call.
            return MachineExecutor.FeedResult.succeeded(operations*spec.outputCount(),0,operations);
        }
        var withdrawn=new LinkedHashMap<AEKey,Long>();
        for(var entry:take.entrySet()){
            long n=AeStorageAccess.extract(grid,entry.getKey(),entry.getValue(),false,player);if(n>0)withdrawn.put(entry.getKey(),n);
            if(n!=entry.getValue()){withdrawn.forEach((key,count)->MachineRefunds.giveBack(player,grid,binding.networkAnchor(),key,count));return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");}
        }
        var job=new WorldInteractionBuffer.Job();job.owner=player.getUUID();job.site=GlobalPos.of(player.level().dimension(),site);job.recipe=holder.id().toString();job.operations=operations;job.output=spec.output();job.catalyst=catalyst;job.catalystAmount=catalystCount;job.created=player.server.overworld().getGameTime();job.inputs.putAll(withdrawn);
        if(catalystKey!=null)subtract(job.inputs,catalystKey,catalystCount);
        job.network=binding.networkAnchor();
        buffer.jobs.put(machine,job);buffer.setDirty();
        // Inputs are now real server ItemEntity instances created by the
        // executor.  Do not also send the old client-only spinning ghost: that
        // overlay was the frozen "items in front of the player" effect.
        return MachineExecutor.FeedResult.succeeded(operations*spec.outputCount(),0,operations);
    }
    private static BlockPos site(ServerPlayer player){
        var level=player.serverLevel();var facing=player.getLookAngle();
        for(int distance=2;distance<=5;distance++){
            var pos=BlockPos.containing(player.getEyePosition().add(facing.scale(distance)));
            if(level.isLoaded(pos)&&level.getBlockState(pos).isAir()&&level.getFluidState(pos).isEmpty()&&level.mayInteract(player,pos)
                    &&level.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(3,2,3)).isEmpty())return pos;
        }return null;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();var buffer=WorldInteractionBuffer.get(server);long deadline=System.nanoTime()+2_000_000L;
        for(var job:List.copyOf(buffer.jobs.values())){
            if(!job.beeState.isEmpty())continue;
            if(System.nanoTime()>deadline)break;
            if(server.overworld().getGameTime()<job.created+10)continue;
            if(job.done>=job.operations||!job.failure.isEmpty())continue;
            var player=server.getPlayerList().getPlayer(job.owner);var level=server.getLevel(job.site.dimension());
            if(player==null||level==null||!level.isLoaded(job.site.pos())||player.level()!=level)continue;
            var network=AeNetworkLink.resolve(server,job.network).orElse(null);
            if(network==null||!AeNetworkLink.canAccess(player,network.grid()))continue;
            if(job.ritual){LightningRitualExecutor.tick(player,level,job);buffer.setDirty();continue;}
            if(job.atomicLaser){if(net.neoforged.fml.ModList.get().isLoaded("actuallyadditions"))ActuallyAdditionsExecutor.tickLaser(player,level,job);buffer.setDirty();continue;}
            var holder=server.getRecipeManager().byKey(ResourceLocation.parse(job.recipe)).orElse(null);var def=WorldInteractionRecipes.definition(holder);
            if(def==null){job.failure="order.recursivecraft.recipe_unavailable";buffer.setDirty();continue;}
            if(def.condition()==Condition.FLUID){
                if(!job.fluidSignature.equals(WorldFluidInteraction.signature(holder,level))){
                    job.failure="order.recursivecraft.recipe_unavailable";buffer.setDirty();continue;
                }
                if(!WorldFluidInteraction.validSite(player,job.site.pos(),holder)){
                    if(job.immersionTicks!=0){job.immersionTicks=0;buffer.setDirty();}
                    continue;
                }
                if(!WorldFluidInteraction.emptySite(player,job.site.pos()))continue;
                if(job.immersionTicks<61){job.immersionTicks++;buffer.setDirty();if(job.immersionTicks<61)continue;}
                try{
                    // The native item timer requires more than 60 immersed ticks. All paid
                    // inputs share that dwell, then native one-round calls obey our tick budget.
                    for(int work=0;work<16&&job.done<job.operations&&System.nanoTime()<deadline;work++){
                        transformFluid(level,job,holder,def);buffer.setDirty();
                        if(!job.failure.isEmpty())break;
                    }
                }catch(RuntimeException failure){
                    job.failure="order.recursivecraft.world_transform_failed";buffer.setDirty();
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Fluid interaction {} stopped with resources retained",job.recipe,failure);
                }
                continue;
            }
            if(!level.mayInteract(player,job.site.pos())
                    || !level.getBlockState(job.site.pos()).isAir()) continue;
            if(job.effectEntityId >= 0){
                var effect=level.getEntity(job.effectEntityId);
                if(effect instanceof PrimedTnt && effect.isAlive()
                        && effect.getPersistentData().getBoolean(PROTECTED_TNT)) continue;
                job.effectEntityId=-1;buffer.setDirty();
            }
            if(job.visualTicks>0){
                if(visualEntitiesAlive(level,job)){job.visualTicks--;buffer.setDirty();continue;}
                job.visualTicks=0;job.visualEntityIds.clear();buffer.setDirty();
            }
            if(hasForeignItems(level,job)) continue;
            try{
                if(!job.triggered){
                    trigger(level,player,job,def.condition());buffer.setDirty();
                    if(!job.triggered){job.failure="order.recursivecraft.world_condition_refused";continue;}
                    // Let the owned TNT finish before presenting any input items.
                    if(def.condition()==Condition.EXPLOSION)continue;
                }
                int count=def.condition()==Condition.LIGHTNING?job.operations-job.done:1;
                for(int work=0;work<16&&job.done<job.operations&&System.nanoTime()<deadline;work++){
                    transform(level,job,holder,def,count);buffer.setDirty();
                    if(!job.failure.isEmpty()||def.condition()==Condition.LIGHTNING)break;
                }
            }catch(RuntimeException failure){job.failure="order.recursivecraft.world_transform_failed";buffer.setDirty();dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("World interaction {} stopped with resources retained",job.recipe,failure);}
        }
    }
    private static void trigger(ServerLevel level,ServerPlayer player,WorldInteractionBuffer.Job job,Condition condition){
        var center=job.site.pos().getCenter();
        if(condition==Condition.EXPLOSION){
            // The original protected-drop flow waits for a real TNT blast,
            // then presents owned item entities before the native transform.
            var tnt=new PrimedTnt(level,center.x,center.y,center.z,player);
            tnt.setFuse(40);
            tnt.getPersistentData().putBoolean(PROTECTED_TNT,true);
            if(!level.addFreshEntity(tnt))throw new IllegalStateException("World TNT rejected");
            job.effectEntityId=tnt.getId();job.triggered=true;
        }else job.triggered=true;
    }
    /** Only our exact TNT instance is exempt: normal player/world TNT retains vanilla behavior. */
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void protectBlast(ExplosionEvent.Detonate event){
        var source=event.getExplosion().getDirectSourceEntity();
        if(source instanceof PrimedTnt tnt&&tnt.getPersistentData().getBoolean(PROTECTED_TNT)){
            event.getAffectedBlocks().clear();event.getAffectedEntities().clear();
        }
    }
    private static void transform(ServerLevel level,WorldInteractionBuffer.Job job,RecipeHolder<?> holder,WorldInteractionRecipes.Definition def,int operations){
        var claims=new LinkedHashMap<AEItemKey,Long>();var available=new LinkedHashMap<>(job.inputs);
        for(var input:def.inputs()){
            long remaining=(long)input.amount()*operations;
            for(var entry:available.entrySet())if(entry.getKey() instanceof AEItemKey key&&entry.getValue()>0&&input.ingredient().test(key.getReadOnlyStack())){
                long n=Math.min(remaining,entry.getValue());claims.merge(key,n,Long::sum);entry.setValue(entry.getValue()-n);remaining-=n;if(remaining==0)break;
            }
            if(remaining>0){job.failure="order.recursivecraft.world_transform_failed";return;}
        }

        var center=job.site.pos().getCenter();
        var proxies = new ArrayList<ItemEntity>();
        var spawnedClaims = new LinkedHashMap<AEItemKey,Long>();

        // Owned, unpickable real item entities are presented for a few ticks.
        if (job.visualEntityIds.isEmpty()) {
            try {
                SPAWNING.set(true);
                Random random = new Random(level.getGameTime() ^ job.site.pos().asLong());
                for(var entry:claims.entrySet())for(long n=entry.getValue();n>0;){
                    int count=(int)Math.min(n,entry.getKey().toStack().getMaxStackSize());n-=count;
                    var entity=new ItemEntity(level,center.x,center.y+.35,center.z,entry.getKey().toStack(count));
                    entity.getPersistentData().putBoolean(PROXY,true);
                    entity.getPersistentData().putBoolean("PreventRemoteMovement",true);
                    entity.getPersistentData().putString(PROXY_JOB,visualToken(job));
                    entity.setNeverPickUp();entity.setInvulnerable(true);
                    entity.setNoGravity(false);
                    entity.setDeltaMovement((random.nextDouble()-.5)*.08,.16+random.nextDouble()*.08,(random.nextDouble()-.5)*.08);
                    if(!level.addFreshEntity(entity))throw new IllegalStateException("World input entity rejected");
                    job.visualEntityIds.add(entity.getId());
                    spawnedClaims.merge(entry.getKey(),(long)count,Long::sum);
                }
            } finally { SPAWNING.remove(); }
            job.visualTicks=8;
            return;
        }
        for(int id:job.visualEntityIds){
            var entity=level.getEntity(id);
            if(entity instanceof ItemEntity item&&item.isAlive()&&isOwnedVisual(job,item))proxies.add(item);
        }
        if(proxies.isEmpty()){
            // An unloaded/restarted visual entity is not an input loss: clear
            // the presentation phase and rebuild it from the durable claim.
            job.visualEntityIds.clear();job.visualTicks=0;return;
        }
        spawnedClaims.putAll(claims);

        var results=new ArrayList<ItemStack>();
        try{
            CAPTURE.set(results);
            if(def.condition()==Condition.LIGHTNING){
                var bolt=EntityType.LIGHTNING_BOLT.create(level);if(bolt==null)throw new IllegalStateException("No lightning entity");bolt.moveTo(center);bolt.setVisualOnly(true);bolt.getPersistentData().putBoolean("ae2lt.lightning_item_transform_checked",true);bolt.getPersistentData().putBoolean("ae2lt.natural_transform_checked",true);bolt.getPersistentData().putBoolean("ae2lt.main_lightning_handled",true);if(!level.addFreshEntity(bolt))throw new IllegalStateException("Lightning entity rejected");
                try{Class.forName("com.moakiee.ae2lt.lightning.LightningTransformService").getMethod("handleLightning",ServerLevel.class,LightningBolt.class).invoke(null,level,bolt);}catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }else{
                boolean transformed=false;
                for(var entity:proxies)if(entity.isAlive()&&TransformLogic.tryTransform(entity,
                        c->c.isExplosion())){
                    transformed=true;break;
                }
                if(!transformed)job.failure="order.recursivecraft.world_transform_failed";
            }
        }finally{
            CAPTURE.remove();
            // Reconcile actual consumption even if a mod throws after consuming an input.
            var consumed=new LinkedHashMap<AEItemKey,Long>(spawnedClaims);
            for(var entity:proxies){if(entity.isAlive()&&!entity.getItem().isEmpty())consumed.merge(AEItemKey.of(entity.getItem()),-(long)entity.getItem().getCount(),Long::sum);entity.discard();}
            consumed.forEach((key,n)->{if(n>0)subtract(job.inputs,key,n);});
            for(var stack:results)if(!stack.isEmpty())job.outputs.merge(AEItemKey.of(stack),(long)stack.getCount(),Long::sum);
            job.visualEntityIds.clear();job.visualTicks=0;
        }
        // AE2 assigns a fresh quantum frequency to each entangled singularity.
        // Match the recipe's result item for count validation; the full
        // component-bearing stacks are still kept separately in the outbox.
        var resultTemplate=holder.value().getResultItem(level.registryAccess());
        long produced=results.stream().filter(s->s.is(resultTemplate.getItem()))
                .mapToLong(ItemStack::getCount).sum();
        long expected=(long)resultTemplate.getCount()*operations;
        if(produced!=expected){
            job.failure="order.recursivecraft.world_transform_failed";
            dev.recursivecraft.RecursiveCraftMod.LOGGER.warn(
                    "World transform {} produced {} items, expected {} ({} rounds)",
                    job.recipe,produced,expected,operations);
            return;
        }
        job.done+=operations;
        if(job.done==job.operations){var player=level.getServer().getPlayerList().getPlayer(job.owner);if(player!=null)visual(player,job,true);}
    }
    /** Stage and reconcile one native round in one server call: no world tick can steal/transform inputs. */
    @SuppressWarnings("unchecked")
    static void transformFluid(ServerLevel level,WorldInteractionBuffer.Job job,RecipeHolder<?> holder,WorldInteractionRecipes.Definition def){
        var claims=new LinkedHashMap<AEItemKey,Long>();
        var available=new LinkedHashMap<>(job.inputs);
        for(var input:def.inputs()){
            long remaining=input.amount();
            for(var entry:available.entrySet())if(entry.getKey() instanceof AEItemKey key&&entry.getValue()>0&&input.ingredient().test(key.getReadOnlyStack())){
                long n=Math.min(remaining,entry.getValue());claims.merge(key,n,Long::sum);
                entry.setValue(entry.getValue()-n);remaining-=n;if(remaining==0)break;
            }
            if(remaining>0){job.failure="order.recursivecraft.world_transform_failed";return;}
        }
        var center=job.site.pos().getCenter();
        var proxies=new ArrayList<ItemEntity>();var results=new ArrayList<ItemStack>();
        boolean enteredNative=false;
        try{
            SPAWNING.set(true);
            for(var entry:claims.entrySet())for(long left=entry.getValue();left>0;){
                int n=(int)Math.min(left,entry.getKey().getReadOnlyStack().getMaxStackSize());left-=n;
                var item=new ItemEntity(level,center.x,center.y-.125,center.z,entry.getKey().toStack(n));
                item.getPersistentData().putBoolean(PROXY,true);item.getPersistentData().putBoolean("PreventRemoteMovement",true);item.getPersistentData().putString(PROXY_JOB,visualToken(job));
                item.setNeverPickUp();item.setInvulnerable(true);item.setNoGravity(true);item.setDeltaMovement(Vec3.ZERO);
                proxies.add(item);
                if(!level.addFreshEntity(item))throw new IllegalStateException("Fluid input entity rejected");
            }
            SPAWNING.remove();CAPTURE.set(results);enteredNative=true;job.triggered=true;
            boolean transformed=WorldFluidInteraction.transform((RecipeHolder<appeng.recipes.transform.TransformRecipe>)holder,()->{
                for(var item:proxies)if(item.isAlive()&&TransformLogic.tryTransform(item,c->c.isFluid(level.getFluidState(job.site.pos()))))return true;
                return false;
            });
            if(!transformed)job.failure="order.recursivecraft.world_transform_failed";
        }finally{
            CAPTURE.remove();SPAWNING.remove();
            if(enteredNative){
                // Debit exactly the staged claims; return the actual survivors, including changed
                // components, separately. Also retain native outputs after a partial native failure.
                claims.forEach((key,n)->subtract(job.inputs,key,n));
                for(var item:proxies)if(item.isAlive()&&!item.getItem().isEmpty())
                    job.outputs.merge(AEItemKey.of(item.getItem()),(long)item.getItem().getCount(),Long::sum);
                for(var stack:results)if(!stack.isEmpty())job.outputs.merge(AEItemKey.of(stack),(long)stack.getCount(),Long::sum);
            }
            for(var item:proxies)item.discard();
        }
        var template=holder.value().getResultItem(level.registryAccess());
        long produced=results.stream().filter(s->ItemStack.isSameItemSameComponents(s,template)).mapToLong(ItemStack::getCount).sum();
        if(produced!=template.getCount()||!job.failure.isEmpty()){
            job.failure="order.recursivecraft.world_transform_failed";return;
        }
        job.done++;
        if(job.done==job.operations){var player=level.getServer().getPlayerList().getPlayer(job.owner);if(player!=null)visual(player,job,true);}
    }

    private static void visual(ServerPlayer player,WorldInteractionBuffer.Job job,boolean output){
        var stacks=(output?job.outputs:job.inputs).entrySet().stream().filter(e->e.getKey() instanceof AEItemKey).limit(12).map(e->((AEItemKey)e.getKey()).toStack((int)Math.min(64,e.getValue()))).toList();
        if(!stacks.isEmpty())net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new dev.recursivecraft.network.WorldInteractionVisualPayload(job.site.pos(),stacks,output));
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void capture(EntityJoinLevelEvent event){
        if(!(event.getEntity() instanceof ItemEntity item)||event.getLevel().isClientSide())return;
        if(item.getPersistentData().getBoolean(PROXY)){if(!SPAWNING.get())event.setCanceled(true);return;}
        var output=CAPTURE.get();if(output!=null){output.add(item.getItem().copy());event.setCanceled(true);}
    }
    /** Native player pickup, including pickup forced by a magnet, cannot take paid world inputs. */
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void protectPickup(ItemEntityPickupEvent.Pre event){
        if(isProtectedItem(event.getItemEntity()))event.setCanPickup(TriState.FALSE);
    }
    public static boolean isProtectedItem(ItemEntity entity){
        return entity!=null&&entity.getPersistentData().getBoolean(PROXY);
    }
    static void subtract(Map<AEKey,Long> values,AEKey key,long amount){long left=values.getOrDefault(key,0L)-amount;if(left<=0)values.remove(key);else values.put(key,left);}

    /** Short-lived server entities plus a persistent outbox: native transformations own all results. */
    static void nativeItems(ServerLevel level,WorldInteractionBuffer.Job job,Vec3 position,Runnable conversion){
        var proxies=new ArrayList<ItemEntity>();var produced=new ArrayList<ItemStack>();
        try{
            SPAWNING.set(true);
            Random random = new Random(level.getGameTime() ^ job.site.pos().asLong());
            for(var entry:job.inputs.entrySet())if(entry.getKey() instanceof AEItemKey key){
                long left=entry.getValue();while(left>0){int count=(int)Math.min(64,left);left-=count;
                    var item=new ItemEntity(level,position.x,position.y,position.z,key.toStack(count));
                    item.getPersistentData().putBoolean(PROXY,true);item.getPersistentData().putBoolean("PreventRemoteMovement",true);
                    item.getPersistentData().putString(PROXY_JOB,visualToken(job));
                    item.setNeverPickUp();item.setInvulnerable(true);item.setNoGravity(false);
                    item.setDeltaMovement((random.nextDouble()-.5)*.08,.16+random.nextDouble()*.08,(random.nextDouble()-.5)*.08);
                    if(!level.addFreshEntity(item))throw new IllegalStateException("Native input entity rejected");proxies.add(item);
                }
            }
            SPAWNING.set(false);CAPTURE.set(produced);
            try{conversion.run();}catch(RuntimeException error){job.failure="order.recursivecraft.world_transform_failed";
                dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Native conversion {} interrupted",job.recipe,error);}
            // Surviving inputs and native-created leftovers are returned once, even on interruption.
            for(var item:proxies)if(item.isAlive()&&!item.getItem().isEmpty())produced.add(item.getItem().copy());
            job.inputs.clear();
            for(var stack:produced)if(!stack.isEmpty())job.outputs.merge(AEItemKey.of(stack),(long)stack.getCount(),Long::sum);
            job.triggered=true;job.done=job.operations;
            if(job.outputs.entrySet().stream().noneMatch(e->job.output.equals(AeStorageAccess.resource(e.getKey()))&&e.getValue()>0))job.failure="order.recursivecraft.world_transform_failed";
        }catch(RuntimeException error){job.failure="order.recursivecraft.world_transform_failed";
            dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Native input staging {} failed",job.recipe,error);
        }finally{CAPTURE.remove();SPAWNING.remove();for(var item:proxies)item.discard();}
    }
    private static boolean isOwnedVisual(WorldInteractionBuffer.Job job, ItemEntity item) {
        return item.getPersistentData().getBoolean(PROXY)
                && visualToken(job).equals(item.getPersistentData().getString(PROXY_JOB));
    }
    private static boolean hasForeignItems(ServerLevel level, WorldInteractionBuffer.Job job) {
        return !level.getEntitiesOfClass(ItemEntity.class,new AABB(job.site.pos()).inflate(3,2,3),
                item -> !isOwnedVisual(job,item)).isEmpty();
    }
    private static boolean visualEntitiesAlive(ServerLevel level, WorldInteractionBuffer.Job job) {
        if (job.visualEntityIds.isEmpty()) return false;
        boolean allAlive = true;
        for (int id : job.visualEntityIds) {
            var entity = level.getEntity(id);
            if (!(entity instanceof ItemEntity item) || !item.isAlive() || !isOwnedVisual(job,item)) {
                allAlive = false;
                break;
            }
            if(item.distanceToSqr(job.site.pos().getCenter())>9) {
                var center=job.site.pos().getCenter();
                item.setPos(center.x,center.y+.35,center.z);
                item.setDeltaMovement(Vec3.ZERO);
            }
        }
        if (allAlive) return true;
        // Vanilla item ticking may merge two equal stacks.  Re-index the
        // surviving real entity instead of treating that merge as item loss.
        var replacement = level.getEntitiesOfClass(ItemEntity.class,
                new AABB(job.site.pos()).inflate(3,2,3), item -> isOwnedVisual(job,item));
        if (replacement.isEmpty()) return false;
        job.visualEntityIds.clear();
        replacement.forEach(item -> job.visualEntityIds.add(item.getId()));
        return true;
    }
    private static String visualToken(WorldInteractionBuffer.Job job) {
        return job.owner + ":" + job.site.dimension().location() + ":" + job.site.pos().asLong()
                + ":" + job.recipe;
    }
    static boolean owns(ServerPlayer player,GlobalPos pos){var job=WorldInteractionBuffer.get(player.server).jobs.get(pos);return job!=null&&job.owner.equals(player.getUUID());}
    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait){
        var buffer=WorldInteractionBuffer.get(player.server);var pos=GlobalPos.of(wait.dimension(),wait.position());var job=buffer.jobs.get(pos);
        if(job==null||!job.owner.equals(player.getUUID()))return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");
        if(!job.failure.isEmpty())return MachineExecutor.CollectResult.failed(job.failure);
        if(job.done<job.operations){
            var holder=player.server.getRecipeManager().byKey(ResourceLocation.parse(job.recipe)).orElse(null);
            var def=WorldInteractionRecipes.definition(holder);
            if(def!=null&&def.condition()==Condition.FLUID&&(player.level().dimension()!=job.site.dimension()
                    ||!WorldFluidInteraction.validSite(player,job.site.pos(),holder)||!WorldFluidInteraction.emptySite(player,job.site.pos())))
                return MachineExecutor.CollectResult.failed("order.recursivecraft.world_fluid_required");
            return MachineExecutor.CollectResult.waiting();
        }
        job.inputs.forEach((key,n)->job.outputs.merge(key,n,Long::sum));job.inputs.clear();long collected=0;int entries=0;
        for(var entry:new ArrayList<>(job.outputs.entrySet())){
            if(++entries>32)break;
            long n=returnOutput(player,grid,job,entry.getKey(),entry.getValue());
            if(!job.pendingTransfer.isEmpty())return MachineExecutor.CollectResult.failed(job.failure);
            subtract(job.outputs,entry.getKey(),n);
            // A native recipe may add per-result components (for example the
            // unique entangled-singularity frequency).  Keep those exact keys
            // in AE, while crediting the requested recipe output by item type.
            if(!job.beeState.isEmpty()) {
                var product=AEKey.fromTagGeneric(player.registryAccess(),job.beeState.getCompound("product"));
                if(entry.getKey().equals(product)) {
                    long credited=Math.min(n,job.beeState.getLong("credit"));collected+=credited;
                    job.beeState.putLong("credit",job.beeState.getLong("credit")-credited);
                }
            } else if(ItemComponentMode.matches(wait.output(),AeStorageAccess.resource(entry.getKey()),false)
                    ||entry.getKey() instanceof AEItemKey item
                    &&wait.output().kind()==CraftResource.Kind.ITEM
                    &&wait.output().variant().isEmpty()&&item.getItem()!=Items.ENCHANTED_BOOK
                    &&item.getItem()==wait.output().itemStack(player.registryAccess()).getItem())collected+=n;
        }
        boolean complete=job.outputs.isEmpty();
        // A lightning ritual builds its output in the world.  Acknowledge that
        // completed operation without inserting a duplicate mother rock into AE.
        if(complete&&job.worldCredit>0){collected+=job.worldCredit;job.worldCredit=0;}
        if(complete)buffer.jobs.remove(pos);buffer.setDirty();
        if(collected==0&&!complete)return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        return MachineExecutor.CollectResult.collected(collected,complete);
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,GlobalPos pos){
        var buffer=WorldInteractionBuffer.get(player.server);var job=buffer.jobs.get(pos);if(job==null)return new MachineExecutor.ReclaimResult(true,"",0);
        if(!job.owner.equals(player.getUUID()))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.clear_machine_output",0);
        if(!job.pendingTransfer.isEmpty())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.reservation_uncertain",0);
        if(job.beeState.getString("mode").equals("breeding")&&!job.beeState.getBoolean("recovered"))
            return net.neoforged.fml.ModList.get().isLoaded("productivebees")?ProductiveBeeExecutor.reclaim(player,grid,pos)
                    :new MachineExecutor.ReclaimResult(false,"order.recursivecraft.recipe_unavailable",0);
        discardEffects(player.server.getLevel(job.site.dimension()),job);
        if(job.ritual&&!LightningRitualExecutor.reclaimPlaced(player,job))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_offline",0);
        job.inputs.forEach((key,n)->job.outputs.merge(key,n,Long::sum));job.inputs.clear();
        // A recipe removed by a mod update must still refund its unpaid condition.
        if(!job.triggered&&job.catalyst!=null){var key=AeStorageAccess.key(job.catalyst);if(key!=null)job.outputs.merge(key,job.catalystAmount,Long::sum);job.triggered=true;}
        long returned=0;for(var entry:new ArrayList<>(job.outputs.entrySet())){long n=returnOutput(player,grid,job,entry.getKey(),entry.getValue());if(!job.pendingTransfer.isEmpty())return new MachineExecutor.ReclaimResult(false,job.failure,returned);subtract(job.outputs,entry.getKey(),n);returned+=n;buffer.setDirty();}
        job.done=job.operations;if(job.outputs.isEmpty())buffer.jobs.remove(pos);buffer.setDirty();return new MachineExecutor.ReclaimResult(job.outputs.isEmpty(),job.outputs.isEmpty()?"":"order.recursivecraft.network_full",returned);
    }
    private static void beginTransfer(ServerPlayer player,WorldInteractionBuffer.Job job,AEKey key,long amount,boolean insert){
        var intent=new net.minecraft.nbt.CompoundTag();intent.put("key",key.toTagGeneric(player.registryAccess()));
        intent.putLong("amount",amount);intent.putBoolean("insert",insert);job.pendingTransfer=intent;
        WorldInteractionBuffer.get(player.server).setDirty();
    }
    private static long returnOutput(ServerPlayer player,IGrid grid,WorldInteractionBuffer.Job job,AEKey key,long amount){
        if(!job.fluid)return AeStorageAccess.insert(grid,key,amount,false,player);
        beginTransfer(player,job,key,amount,true);
        try{
            long n=AeStorageAccess.insert(grid,key,amount,false,player);
            if(n<0||n>amount)throw new IllegalStateException("Invalid fluid output insertion amount");
            job.pendingTransfer=new net.minecraft.nbt.CompoundTag();WorldInteractionBuffer.get(player.server).setDirty();return n;
        }catch(RuntimeException failure){job.failure="order.recursivecraft.reservation_uncertain";WorldInteractionBuffer.get(player.server).setDirty();return 0;}
    }
    private static void discardEffects(ServerLevel level, WorldInteractionBuffer.Job job) {
        if (level == null) return;
        if (job.effectEntityId >= 0) {
            var entity = level.getEntity(job.effectEntityId);
            if (entity instanceof PrimedTnt) entity.discard();
            job.effectEntityId = -1;
        }
        for (int id : job.visualEntityIds) {
            var entity = level.getEntity(id);
            if (entity instanceof ItemEntity item
                    && isOwnedVisual(job, item)) item.discard();
        }
        job.visualEntityIds.clear();
        job.visualTicks = 0;
    }
}
