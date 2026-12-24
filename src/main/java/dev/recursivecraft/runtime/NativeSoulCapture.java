package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import com.mojang.authlib.GameProfile;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Escrow for real soul-sand extraction: real input, native use duration and native drops. */
@EventBusSubscriber(modid="recursivecraft")
public final class NativeSoulCapture {
    private record Scope(ServerLevel level,BlockPos root){}
    private static int cursor;
    private static final ThreadLocal<Scope> ACTIVE=new ThreadLocal<>();
    static boolean pending(MinecraftServer server,ServerLevel l,BlockPos root){var row=NativeMachineOutputs.get(server).entry(l,root);return row!=null&&row.getBoolean("fa_capture");}
    static boolean begin(ServerPlayer player,IGrid grid,MachineBinding binding){return Native.begin(player,grid,binding);}
    static void advance(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos root){Native.advance(player,grid,l,root);}
    static boolean reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos root){return !pending(player.server,l,root)||Native.reclaim(player,grid,l,root);}
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void drop(EntityJoinLevelEvent event){var scope=ACTIVE.get();if(scope!=null&&event.getLevel()==scope.level&&event.getEntity() instanceof ItemEntity&&NativeMachineOutputs.capture(scope.level,scope.root,event.getEntity()))event.setCanceled(true);}
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        if(!ModList.get().isLoaded("forbidden_arcanus"))return;
        var server=event.getServer();var store=NativeMachineOutputs.get(server);var active=store.entries.entrySet().stream().filter(e->e.getValue().getBoolean("fa_capture")).toList();if(active.isEmpty())return;int start=Math.floorMod(cursor,active.size()),count=Math.min(16,active.size());cursor=(start+count)%active.size();
        for(int i=0;i<count;i++){var e=active.get((start+i)%active.size());var row=e.getValue();var player=server.getPlayerList().getPlayer(row.getUUID("owner"));var l=server.getLevel(e.getKey().dimension());if(player==null||l==null||!l.isLoaded(e.getKey().pos()))continue;
            var dimension=ResourceLocation.tryParse(row.getString("network_dimension"));if(dimension==null)continue;var anchor=GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dimension),BlockPos.of(row.getLong("network_position")));
            var network=AeNetworkLink.resolve(server,anchor).orElse(null);if(network!=null&&AeNetworkLink.canAccess(player,network.grid()))advance(player,network.grid(),l,e.getKey().pos());
        }
    }
    private static final class Native {
        static boolean begin(ServerPlayer player,IGrid grid,MachineBinding binding){
            var l=player.server.getLevel(binding.dimension());var root=binding.position();if(l==null||!l.isLoaded(root)||!AeNetworkLink.canAccess(player,grid)||!(l.getBlockEntity(root) instanceof com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity))return false;
            var store=NativeMachineOutputs.get(player.server);if(store.entry(l,root)!=null)return false;
            BlockPos site=null;for(var offset:List.of(new BlockPos(6,0,0),new BlockPos(-6,0,0),new BlockPos(0,0,6),new BlockPos(0,0,-6))){var p=root.offset(offset);if(l.isLoaded(p)&&l.getBlockState(p).isAir()&&l.getFluidState(p).isEmpty()&&l.mayInteract(player,p)&&l.getEntitiesOfClass(ItemEntity.class,new AABB(p).inflate(1)).isEmpty()){site=p;break;}}if(site==null)return false;
            ItemStack tool=ItemStack.EMPTY;int toolSlot=-1;boolean aeTool=false;
            for(int i=0;i<player.getInventory().items.size();i++)if(player.getInventory().getItem(i).getItem() instanceof com.stal111.forbidden_arcanus.common.item.SoulExtractorItem){tool=player.getInventory().getItem(i).copyWithCount(1);toolSlot=i;break;}
            if(tool.isEmpty())for(var e:AeStorageAccess.snapshotStacks(grid))if(e.key().getItem() instanceof com.stal111.forbidden_arcanus.common.item.SoulExtractorItem){tool=e.key().copyWithCount(1);aeTool=true;break;}
            if(tool.isEmpty())return false;var sandKey=AeStorageAccess.key(CraftResource.item(Items.SOUL_SAND),l.registryAccess());if(AeStorageAccess.extract(grid,sandKey,1,true,player)!=1)return false;
            var toolKey=AeStorageAccess.key(CraftResource.exactItem(tool),l.registryAccess());if(aeTool&&AeStorageAccess.extract(grid,toolKey,1,true,player)!=1)return false;
            if(AeStorageAccess.extract(grid,sandKey,1,false,player)!=1)return false;
            if(aeTool&&AeStorageAccess.extract(grid,toolKey,1,false,player)!=1){AeStorageAccess.insert(grid,sandKey,1,false,player);return false;}
            if(!aeTool)tool=player.getInventory().removeItem(toolSlot,1);
            var soul=com.stal111.forbidden_arcanus.core.init.ModItems.SOUL.get();store.begin(player,l,root,site,List.of(),CraftResource.item(soul),false);var row=store.entry(l,root);row.putBoolean("fa_capture",true);row.put("tool",tool.save(l.registryAccess()));row.putInt("tool_slot",toolSlot);row.putBoolean("ae_tool",aeTool);row.putString("network_dimension",binding.networkAnchor().dimension().location().toString());row.putLong("network_position",binding.networkAnchor().pos().asLong());row.putLong("last_tick",Long.MIN_VALUE);
            if(!l.setBlockAndUpdate(site,Blocks.SOUL_SAND.defaultBlockState())){returnTool(player,grid,l,row);AeStorageAccess.insert(grid,sandKey,1,false,player);store.remove(l,root);return false;}
            store.setDirty();return true;
        }
        static void advance(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos root){
            var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,root);if(row==null||!row.getBoolean("fa_capture")||!row.getUUID("owner").equals(player.getUUID()))return;
            if(!(l.getBlockEntity(root) instanceof com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity)){finish(player,grid,l,root,row,true);return;}
            var site=BlockPos.of(row.getLong("center"));if(!l.isLoaded(site)||row.getLong("last_tick")==l.getGameTime())return;row.putLong("last_tick",l.getGameTime());store.setDirty();
            if(row.getBoolean("capture_done")){finish(player,grid,l,root,row,false);return;}
            if(!l.getBlockState(site).is(Blocks.SOUL_SAND)||!l.mayInteract(player,site)){row.putBoolean("world_changed",true);return;}
            var tool=ItemStack.parseOptional(l.registryAccess(),row.getCompound("tool"));if(tool.isEmpty())return;
            var actor=FakePlayerFactory.get(l,new GameProfile(player.getUUID(),"RC_Soul_"+player.getUUID().toString().substring(0,8)));actor.getAbilities().instabuild=false;actor.setShiftKeyDown(false);actor.setPos(site.getX()+0.5,site.getY()+1,site.getZ()+0.5);actor.setXRot(90);actor.setYRot(0);actor.setItemInHand(InteractionHand.MAIN_HAND,tool);
            int elapsed=row.getInt("elapsed"),duration=tool.getUseDuration(actor);
            if(elapsed==0&&!tool.useOn(new UseOnContext(actor,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(site).add(0,0.5,0),Direction.UP,site,false))).consumesAction()){actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);return;}
            tool.onUseTick(l,actor,Math.max(0,duration-elapsed));row.putInt("elapsed",elapsed+1);
            if(elapsed+1>=duration){var previous=ACTIVE.get();ACTIVE.set(new Scope(l,root));try{tool=tool.finishUsingItem(l,actor);}finally{if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}actor.stopUsingItem();row.putBoolean("capture_done",row.getBoolean("finished")&&!l.getBlockState(site).is(Blocks.SOUL_SAND));}
            row.put("tool",tool.isEmpty()?new CompoundTag():tool.save(l.registryAccess()));actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);store.setDirty();
            if(row.getBoolean("capture_done"))finish(player,grid,l,root,row,false);
        }
        static boolean reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos root){var row=NativeMachineOutputs.get(player.server).entry(l,root);return row!=null&&row.getUUID("owner").equals(player.getUUID())&&finish(player,grid,l,root,row,true);}
        static boolean finish(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos root,CompoundTag row,boolean cancel){
            var store=NativeMachineOutputs.get(player.server);var site=BlockPos.of(row.getLong("center"));if(!l.isLoaded(site))return false;
            if(!row.getBoolean("world_returned")){
                var expected=row.getBoolean("capture_done")?com.stal111.forbidden_arcanus.core.init.ModBlocks.SOULLESS_SAND.get():Blocks.SOUL_SAND;
                if(!l.getBlockState(site).is(expected)||!l.mayInteract(player,site))return false;
                var previous=ACTIVE.get();ACTIVE.set(new Scope(l,root));boolean removed;try{removed=l.destroyBlock(site,true,player);}finally{if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}if(!removed)return false;row.putBoolean("world_returned",true);store.setDirty();
            }
            returnTool(player,grid,l,row);if(cancel)row.putBoolean("finished",true);if(!row.getBoolean("finished"))return false;
            var soul=CraftResource.item(com.stal111.forbidden_arcanus.core.init.ModItems.SOUL.get());store.collect(player,grid,l,root,soul,0,Long.MAX_VALUE);return store.entry(l,root)==null;
        }
        static void returnTool(ServerPlayer player,IGrid grid,ServerLevel l,CompoundTag row){
            if(row.getBoolean("tool_returned"))return;var tool=ItemStack.parseOptional(l.registryAccess(),row.getCompound("tool"));if(!tool.isEmpty()){
                if(row.getBoolean("ae_tool")){long n=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.exactItem(tool),l.registryAccess()),1,false,player);if(n!=1)player.getInventory().placeItemBackInInventory(tool);}
                else{int slot=row.getInt("tool_slot");if(slot>=0&&slot<player.getInventory().items.size()&&player.getInventory().getItem(slot).isEmpty())player.getInventory().setItem(slot,tool);else player.getInventory().placeItemBackInInventory(tool);}
            }row.put("tool",new CompoundTag());row.putBoolean("tool_returned",true);NativeMachineOutputs.get(player.server).setDirty();
        }
    }
    private NativeSoulCapture(){}
}
