package dev.recursivecraft.runtime;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import dev.recursivecraft.data.*;
import dev.recursivecraft.integration.ae2.AeLightningBridge;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;

/** User-defined mother-block entry; yield follows AE2LT's unaugmented HV collector config. */
final class LightningGeneration {
    static final String FAMILY="recursivecraft:lightning_generation";
    static boolean mother(ServerLevel level,BlockPos pos){return level.getBlockState(pos).getBlock().getClass().getName().equals("com.moakiee.ae2lt.block.BuddingOverloadCrystalBlock");}
    static boolean ready(ServerLevel level,BlockPos pos){var center=level.getBlockState(pos).is(Blocks.LIGHTNING_ROD)?pos.below():pos;return mother(level,center)&&level.getBlockState(center.above()).is(Blocks.LIGHTNING_ROD)&&minimum()>0;}
    static int minimum(){return Math.min(AeLightningBridge.config("lightningCollectorHvBaseMin"),AeLightningBridge.config("lightningCollectorHvBaseMax"));}
    static int maximum(){return Math.max(AeLightningBridge.config("lightningCollectorHvBaseMin"),AeLightningBridge.config("lightningCollectorHvBaseMax"));}
    static boolean bind(ServerPlayer player,BlockPos pos,GlobalPos anchor,MachineBinding old,CraftlineSavedData data){
        if(!mother(player.serverLevel(),pos))return false;

        if(!ready(player.serverLevel(),pos)){player.displayClientMessage(Component.literal("请在过载水晶母岩正上方放置避雷针"),false);return true;}
        UUID id=old==null?UUID.randomUUID():old.id();
        var recipe=new ExternalRecipeSnapshot(ResourceLocation.parse("recursivecraft:world_lightning/"+id),FAMILY,new CraftResource(CraftResource.Kind.LIGHTNING,AeLightningBridge.HIGH),minimum(),List.of());
        data.putBinding(new MachineBinding(id,old==null?player.getUUID():old.owner(),old==null?anchor:old.networkAnchor(),player.level().dimension(),pos,BuiltInRegistries.BLOCK.getKey(player.level().getBlockState(pos).getBlock()),Set.of(ResourceLocation.parse(FAMILY)),Set.of(FAMILY),List.of(recipe),player.level().getGameTime()));
        PlanningSessionService.invalidateAll();player.displayClientMessage(Component.literal("已绑定闪电自动化：每次 "+minimum()+"–"+maximum()+" 高压闪电；需要可用的 AE 闪电存储空间"),false);return true;
    }
    static String capacity(IGrid grid,ServerPlayer player){
        var key=AeLightningBridge.key(new CraftResource(CraftResource.Kind.LIGHTNING,AeLightningBridge.HIGH));
        if(key==null||maximum()<=0)return "order.recursivecraft.lightning_storage_required";
        long needed=maximum();
        for(var job:WorldInteractionBuffer.get(player.server).jobs.values())if(job.recipe.equals(FAMILY)&&job.network!=null){
            var network=AeNetworkLink.resolve(player.server,job.network).orElse(null);
            if(network!=null&&network.grid()==grid)needed+=job.outputs.getOrDefault(key,0L);
        }
        return grid.getStorageService().getInventory().insert(key,needed,Actionable.SIMULATE,IActionSource.ofPlayer(player))==needed?"":"order.recursivecraft.lightning_storage_required";
    }
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding){
        var level=player.server.getLevel(binding.dimension());if(level==null||!level.isLoaded(binding.position())||!ready(level,binding.position()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        String error=capacity(grid,player);if(!error.isEmpty())return MachineExecutor.FeedResult.fatal(error);
        var buffer=WorldInteractionBuffer.get(player.server);var machine=GlobalPos.of(binding.dimension(),binding.position());if(buffer.jobs.containsKey(machine))return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        long now=player.server.overworld().getGameTime();
        if(buffer.lightningCooldowns.getOrDefault(machine,0L)>now)return MachineExecutor.FeedResult.retryable("order.recursivecraft.lightning_cooldown");
        int min=minimum(),max=maximum();long amount=min+(max==min?0:level.random.nextInt(max-min+1));
        var job=new WorldInteractionBuffer.Job();job.owner=player.getUUID();job.site=machine;job.output=new CraftResource(CraftResource.Kind.LIGHTNING,AeLightningBridge.HIGH);job.operations=job.done=1;job.triggered=true;job.recipe=FAMILY;job.created=level.getGameTime();job.outputs.put(AeLightningBridge.key(job.output),amount);
        job.network=binding.networkAnchor();buffer.jobs.put(machine,job);
        buffer.lightningCooldowns.put(machine,now+Math.max(1,AeLightningBridge.config("lightningCollectorCooldownTicks")));buffer.setDirty();
        var bolt=EntityType.LIGHTNING_BOLT.create(level);if(bolt!=null){bolt.moveTo(binding.position().above().getCenter());bolt.setVisualOnly(true);bolt.getPersistentData().putBoolean("ae2lt.lightning_item_transform_checked",true);bolt.getPersistentData().putBoolean("ae2lt.natural_transform_checked",true);bolt.getPersistentData().putBoolean("ae2lt.main_lightning_handled",true);level.addFreshEntity(bolt);}
        return MachineExecutor.FeedResult.succeeded(amount,0,1);
    }
}
