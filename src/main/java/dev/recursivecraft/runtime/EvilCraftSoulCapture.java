package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import com.mojang.authlib.GameProfile;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.cyclops.evilcraft.RegistryEntries;
import org.cyclops.evilcraft.blockentity.BlockEntityBoxOfEternalClosure;
import org.cyclops.evilcraft.entity.monster.EntityVengeanceSpirit;
import org.cyclops.evilcraft.item.ItemVengeanceFocus;

/** Real native focus beams freeze existing spirits; the native box alone captures them. */
final class EvilCraftSoulCapture {
    static void requestSupply(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos root,CompoundTag parent,ItemStack sample,ResourceLocation target){
        if(parent.contains("capture_site")){var pos=BlockPos.of(parent.getLong("capture_site"));var job=NativeOperationJobs.get(player.server).entry(l,pos);if(job!=null&&!job.getBoolean("completed"))return;parent.remove("capture_site");}
        if(!sample.isEmpty()&&!org.cyclops.evilcraft.block.BlockBoxOfEternalClosure.getPlayerId(sample).isEmpty())return;
        BlockPos site=null;for(var offset:List.of(new BlockPos(6,0,0),new BlockPos(-6,0,0),new BlockPos(0,0,6),new BlockPos(0,0,-6))){var pos=root.offset(offset);if(l.isLoaded(pos)&&l.getBlockState(pos).isAir()&&RegistryEntries.BLOCK_BOX_OF_ETERNAL_CLOSURE.get().defaultBlockState().canSurvive(l,pos)&&l.mayInteract(player,pos)&&!NativeOperationJobs.reserved(l,pos)){site=pos;break;}}if(site==null)return;
        var focus=AeStorageAccess.snapshotStacks(grid).stream().anyMatch(s->s.key().getItem() instanceof ItemVengeanceFocus);if(!focus)return;
        var empty=NativeOperationJobs.take(player,grid,l,RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE.get().getDefaultInstance());if(empty.isEmpty())return;
        var actor=actor(player,l,site);actor.setPos(site.getX()+.5,site.getY()+2,site.getZ()+.5);actor.setItemInHand(InteractionHand.MAIN_HAND,empty);var result=empty.useOn(new UseOnContext(actor,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(site),Direction.UP,site,false)));actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        if(!result.consumesAction()||!(l.getBlockEntity(site) instanceof BlockEntityBoxOfEternalClosure)){NativeOperationJobs.product(l,parent,empty);parent.putString("capture_placement","native_placement_blocked");return;}
        var binding=new dev.recursivecraft.data.MachineBinding(UUID.randomUUID(),player.getUUID(),NativeOperationJobs.anchor(parent),l.dimension(),site,RegistryEntries.BLOCK_BOX_OF_ETERNAL_CLOSURE.getId(),Set.of(),Set.of(),List.of(),0);
        if(NativeOperationJobs.start(player,grid,binding,"capture",target,ItemStack.EMPTY,1)){parent.putLong("capture_site",site.asLong());NativeOperationJobs.get(player.server).entry(l,site).putBoolean("supplied_box",true);}
        else{var box=(BlockEntityBoxOfEternalClosure)l.getBlockEntity(site);var drops=Block.getDrops(l.getBlockState(site),l,site,box,player,ItemStack.EMPTY);if(l.removeBlock(site,false))drops.forEach(s->NativeOperationJobs.product(l,parent,s));}
    }
    static void advance(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos pos,CompoundTag row){
        if(row.getBoolean("world_returned")){
            if(!returnTool(player,grid,l,row))return;
            if(row.getBoolean("cancel")||row.getInt("done")>=row.getInt("requested")){NativeOperationJobs.finished(player,grid,l,row);return;}
            if(!l.getBlockState(pos).isAir()||!l.mayInteract(player,pos)){row.putString("state","world_changed");return;}
            var empty=RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE.get().getDefaultInstance();var actual=NativeOperationJobs.take(player,grid,l,empty);if(actual.isEmpty()){row.putString("state","waiting_empty_box");return;}
            var actor=actor(player,l,pos);actor.setPos(pos.getX()+.5,pos.getY()+2,pos.getZ()+.5);actor.setItemInHand(InteractionHand.MAIN_HAND,actual);var result=actual.useOn(new UseOnContext(actor,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false)));actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);if(!result.consumesAction()||!(l.getBlockEntity(pos) instanceof BlockEntityBoxOfEternalClosure)){NativeOperationJobs.product(l,row,actual);row.putString("state","box_placement_blocked");return;}
            row.putBoolean("world_returned",false);row.putString("block",BuiltInRegistries.BLOCK.getKey(l.getBlockState(pos).getBlock()).toString());row.putInt("elapsed",0);
        }
        if(!(l.getBlockEntity(pos) instanceof BlockEntityBoxOfEternalClosure box)){row.putString("state","machine_changed");return;}
        if(row.getBoolean("cancel")||box.hasSpirit()&&box.isClosed()){
            if(!l.mayInteract(player,pos)){row.putString("state","world_changed");return;}
            // Invoke the block's actual native loot. Keep every native component on the dropped box.
            var state=l.getBlockState(pos);var drops=Block.getDrops(state,l,pos,box,player,ItemStack.EMPTY);
            if(drops.isEmpty()){row.putString("state","native_box_drop_unavailable");return;}
            if(!l.removeBlock(pos,false)){row.putString("state","world_changed");return;}
            drops.forEach(s->NativeOperationJobs.product(l,row,s));boolean wanted=drops.stream().anyMatch(s->{var type=org.cyclops.evilcraft.block.BlockBoxOfEternalClosure.getSpiritTypeWithFallbackSpirit(s);return type!=null&&BuiltInRegistries.ENTITY_TYPE.getKey(type).toString().equals(row.getString("recipe"));});if(box.hasSpirit()&&wanted)NativeOperationJobs.frameDone(row);else if(box.hasSpirit())row.putString("state","captured_other_spirit");row.putBoolean("world_returned",true);row.putString("block",BuiltInRegistries.BLOCK.getKey(l.getBlockState(pos).getBlock()).toString());return;
        }
        if(row.getBoolean("cancel"))return;
        var wanted=ResourceLocation.parse(row.getString("recipe"));var spirits=l.getEntitiesOfClass(EntityVengeanceSpirit.class,new AABB(pos).inflate(10),s->s.isAlive()&&!s.isSwarm()&&BuiltInRegistries.ENTITY_TYPE.getKey(s.getInnerEntityType()).equals(wanted));
        var target=spirits.stream().min(Comparator.comparingDouble(s->s.distanceToSqr(Vec3.atCenterOf(pos)))).orElse(null);if(target==null){row.putString("state","waiting_vengeance_spirit");return;}
        var focus=ItemStack.parseOptional(l.registryAccess(),row.getCompound("focus"));if(focus.isEmpty()){
            for(var stock:AeStorageAccess.snapshotStacks(grid))if(stock.key().getItem() instanceof ItemVengeanceFocus){focus=NativeOperationJobs.take(player,grid,l,stock.key().copyWithCount(1));break;}
            if(focus.isEmpty()){row.putString("state","waiting_vengeance_focus");return;}row.put("focus",focus.save(l.registryAccess()));
        }
        var actor=actor(player,l,pos);var direction=target.getBoundingBox().getCenter().subtract(actor.getEyePosition());double flat=Math.sqrt(direction.x*direction.x+direction.z*direction.z);actor.setYRot((float)(Math.toDegrees(Math.atan2(direction.z,direction.x))-90));actor.setXRot((float)-Math.toDegrees(Math.atan2(direction.y,flat)));actor.setItemInHand(InteractionHand.MAIN_HAND,focus);
        int elapsed=row.getInt("elapsed");if(elapsed==0)focus.use(l,actor,InteractionHand.MAIN_HAND);focus.onUseTick(l,actor,Integer.MAX_VALUE-Math.min(100000,elapsed+1));row.putInt("elapsed",elapsed+1);row.put("focus",focus.save(l.registryAccess()));actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);row.putString("state","capturing_native_spirit");
    }
    private static ServerPlayer actor(ServerPlayer player,ServerLevel l,BlockPos pos){var actor=FakePlayerFactory.get(l,new GameProfile(player.getUUID(),"RC_Evil_"+player.getUUID().toString().substring(0,8)));actor.getAbilities().instabuild=false;actor.setShiftKeyDown(false);actor.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);return actor;}
    private static boolean returnTool(ServerPlayer player,IGrid grid,ServerLevel l,CompoundTag row){var focus=ItemStack.parseOptional(l.registryAccess(),row.getCompound("focus"));if(focus.isEmpty())return true;long n=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.exactItem(focus),l.registryAccess()),1,false,player);if(n!=1){row.putString("state","network_full");return false;}row.put("focus",new CompoundTag());return true;}
    private EvilCraftSoulCapture(){}
}
