package dev.recursivecraft.runtime;

import dev.recursivecraft.content.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.network.MossBusLinkPayloads.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Transient editing session; only accepted connections are persisted on the interface. */
@EventBusSubscriber(modid="recursivecraft")
public final class MossBusLinkService {
    private record Session(ServerLevel level,BlockPos pos,int side,UUID identity,ItemStack linker,int serial){}
    private static final Map<UUID,Session> SESSIONS=new HashMap<>();
    private MossBusLinkService(){}
    public static boolean active(net.minecraft.world.entity.player.Player player){return SESSIONS.containsKey(player.getUUID());}
    private static MossIOHost resolve(ServerPlayer player,Session session){
        if(session==null||session.level!=player.level()||MossBusLinkAccess.held(player)!=session.linker)return null;
        var host=MossBusLinkAccess.resolve(session.level,session.pos,session.side);
        return host!=null&&host.io().linkId().equals(session.identity)&&host.canUseIo(player)?host:null;
    }
    private static boolean access(ServerPlayer player,MossIOHost host){
        if(!host.canUseIo(player)||!player.serverLevel().mayInteract(player,host.getBlockEntity().getBlockPos()))return false;
        var grid=host.getMainNode().getGrid();
        // Block ownership permits configuring a placed interface before power / channel assignment.
        return host instanceof MossIOInterfaceBlockEntity||grid!=null&&AeNetworkLink.canAccess(player,grid);
    }
    public static boolean usable(ServerLevel level,BlockPos pos,Direction face){
        return level.hasChunkAt(pos)&&(level.getCapability(Capabilities.ItemHandler.BLOCK,pos,face)!=null||level.getCapability(Capabilities.FluidHandler.BLOCK,pos,face)!=null);
    }
    public static boolean validHit(ServerPlayer player,BlockHitResult hit){
        var point=hit.getLocation();if(!Double.isFinite(point.x)||!Double.isFinite(point.y)||!Double.isFinite(point.z)
                ||hit.getType()!=HitResult.Type.BLOCK||!player.serverLevel().hasChunkAt(hit.getBlockPos())
                ||player.getEyePosition().distanceToSqr(point)>64||!new AABB(hit.getBlockPos()).inflate(.01).contains(point))return false;
        var eye=player.getEyePosition();var end=point.add(point.subtract(eye).normalize().scale(.02));
        var traced=player.level().clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        return traced.getType()==HitResult.Type.BLOCK&&traced.getBlockPos().equals(hit.getBlockPos())&&traced.getDirection()==hit.getDirection();
    }
    public static void act(ServerPlayer player,Action action){
        if(action.exit()){exit(player,action.serial(),"");return;}
        var session=SESSIONS.get(player.getUUID());var linker=MossBusLinkAccess.held(player);
        if(linker.isEmpty()){exit(player,action.serial(),"请手持无线连接器");return;}
        if(!validHit(player,action.hit())){send(player,session,action.serial(),"目标已变化或超出距离",true);return;}
        var source=MossBusLinkAccess.selected(player.level(),action.hit());
        if(source!=null){
            if(!access(player,source)){send(player,session,action.serial(),"没有接口操作权限",true);return;}
            session=new Session(player.serverLevel(),action.hit().getBlockPos().immutable(),MossBusLinkAccess.side(source),source.io().linkId(),linker,action.serial());
            SESSIONS.put(player.getUUID(),session);send(player,session,action.serial(),"已选择接口",false);return;
        }
        var host=resolve(player,session);
        if(host==null||!access(player,host)){exit(player,action.serial(),"接口已失效，请重新选择");return;}
        session=new Session(session.level,session.pos,session.side,session.identity,session.linker,action.serial());SESSIONS.put(player.getUUID(),session);
        var hit=action.hit();var origin=hit.getBlockPos();var block=player.level().getBlockState(origin).getBlock();
        var targets=action.chain()?MossBusEndpoint.chain(origin,pos->player.serverLevel().hasChunkAt(pos)
                &&player.blockPosition().distSqr(pos)<=64&&player.level().getBlockState(pos).is(block)):List.of(origin);
        int changed=0,invalid=0;
        for(var pos:targets){
            if(pos.equals(session.pos)||!player.serverLevel().mayInteract(player,pos)||!player.mayUseItemAt(pos,hit.getDirection(),linker)
                    ||!action.remove()&&!usable(player.serverLevel(),pos,hit.getDirection())){invalid++;continue;}
            if(host.io().link(MossBusEndpoint.at(player.level(),pos,hit.getDirection()),action.remove()))changed++;
        }
        String result=changed>0?(action.remove()?"已解绑 ":"已连接 ")+changed+" 个面":invalid>0?"该面不可访问物品或流体":host.io().remote().size()>=64&&!action.remove()?"已达 64 面上限":action.remove()?"该面未连接":"该面已经连接";
        send(player,session,action.serial(),result,changed==0&&invalid>0);
    }
    private static void send(ServerPlayer player,Session session,int serial,String message,boolean failed){
        var host=resolve(player,session);var local=host==null?List.<MossBusEndpoint>of():host.adjacent().stream().filter(e->usable(player.serverLevel(),e.pos(),e.face())).toList();
        PacketDistributor.sendToPlayer(player,new State(serial,host!=null,host==null?BlockPos.ZERO:session.pos,host==null?-1:session.side,
                host==null?List.of():host.io().remote(),local,message,failed));
    }
    private static void exit(ServerPlayer player,int serial,String message){SESSIONS.remove(player.getUUID());send(player,null,serial,message,false);}
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        for(var entry:List.copyOf(SESSIONS.entrySet())){
            var player=event.getServer().getPlayerList().getPlayer(entry.getKey());if(player==null){SESSIONS.remove(entry.getKey());continue;}
            var session=entry.getValue();if(resolve(player,session)==null){exit(player,session.serial,"");continue;}
            if(event.getServer().getTickCount()%20==0)send(player,session,session.serial,"",false);
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){SESSIONS.remove(event.getEntity().getUUID());}
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){SESSIONS.clear();}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void blockUse(PlayerInteractEvent.RightClickBlock event){if(!event.getLevel().isClientSide&&active(event.getEntity())){event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void itemUse(PlayerInteractEvent.RightClickItem event){if(!event.getLevel().isClientSide&&active(event.getEntity())){event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void attack(PlayerInteractEvent.LeftClickBlock event){if(!event.getLevel().isClientSide&&active(event.getEntity()))event.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void attackEntity(AttackEntityEvent event){if(!event.getEntity().level().isClientSide&&active(event.getEntity()))event.setCanceled(true);}
}
