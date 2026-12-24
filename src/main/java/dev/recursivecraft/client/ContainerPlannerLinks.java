package dev.recursivecraft.client;

import dev.recursivecraft.content.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.recursivecraft.network.ContainerPlannerLinkPayload;

/** No separate animation: routes planner endpoints into the ME interface renderer. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class ContainerPlannerLinks {
    private static boolean used;
    private static Object cachedWorld;
    private static ContainerPlannerBlockEntity cachedPlanner;
    private static BlockHitResult cachedHit;
    private static boolean cachedControl;
    private static long refreshAt;
    private static List<MossBusEndpoint> linked=List.of(),preview=List.of();
    private static final Map<BlockPos,AABB> outlines=new HashMap<>();
    private static ContainerPlannerBlockEntity selected(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        var linker=MossBusLinkAccess.held(mc.player);if(!ContainerPlannerBlockEntity.linked(linker))return null;
        var anchor=AeNetworkLink.read(linker).orElse(null);
        return anchor!=null&&anchor.dimension().equals(mc.level.dimension())&&mc.level.hasChunkAt(anchor.pos())
                &&mc.level.getBlockEntity(anchor.pos()) instanceof ContainerPlannerBlockEntity planner&&planner.matches(linker)?planner:null;
    }
    @SubscribeEvent(priority=EventPriority.HIGH) public static void interact(InputEvent.InteractionKeyMappingTriggered event){
        var mc=Minecraft.getInstance();if(!event.isUseItem()||mc.screen!=null||MossBusLinkClient.capturing())return;
        var planner=selected();if(planner==null||!Screen.hasControlDown()||!(mc.hitResult instanceof BlockHitResult hit)||hit.getType()!=HitResult.Type.BLOCK)return;
        if(mc.level.getBlockEntity(hit.getBlockPos()) instanceof ContainerPlannerBlockEntity
                ||mc.level.getBlockEntity(hit.getBlockPos()) instanceof ConnectorBindable||MossBusLinkAccess.selected(mc.level,hit)!=null)return;
        event.setCanceled(true);event.setSwingHand(false);
        if(event.getHand()!=InteractionHand.MAIN_HAND||used)return;
        used=true;PacketDistributor.sendToServer(new ContainerPlannerLinkPayload(hit,planner.identity(),Screen.hasShiftDown()));
        refreshAt=0;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){if(!Minecraft.getInstance().options.keyUse.isDown())used=false;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){cachedWorld=null;cachedPlanner=null;cachedHit=null;linked=preview=List.of();outlines.clear();used=false;refreshAt=0;}
    private static List<MossBusEndpoint> whole(List<MossBusEndpoint> endpoints){
        var result=new ArrayList<MossBusEndpoint>();var seen=new HashSet<BlockPos>();var level=Minecraft.getInstance().level;
        for(var e:endpoints){
            if(level.hasChunkAt(e.pos())&&!e.available(level))continue;
            var group=e.available(level)?PlannerContainerGroup.resolve(level,e.pos()):PlannerContainerGroup.single(e.pos(),false);
            if(!seen.add(group.anchor()))continue;
            result.add(e);outlines.put(e.pos(),group.bounds().inflate(.005));
        }
        return List.copyOf(result);
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS||MossBusLinkClient.capturing())return;
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.screen!=null||mc.options.hideGui)return;
        var planner=selected();if(planner==null)return;
        BlockHitResult hit=mc.hitResult instanceof BlockHitResult h&&h.getType()==HitResult.Type.BLOCK?h:null;
        boolean control=Screen.hasControlDown();long now=mc.level.getGameTime();
        boolean hitChanged=hit==null?cachedHit!=null:cachedHit==null||!hit.getBlockPos().equals(cachedHit.getBlockPos())||hit.getDirection()!=cachedHit.getDirection();
        if(cachedWorld!=mc.level||cachedPlanner!=planner||hitChanged||cachedControl!=control||now>=refreshAt){
            cachedWorld=mc.level;cachedPlanner=planner;cachedHit=hit;cachedControl=control;refreshAt=now+4;outlines.clear();
            linked=whole(planner.connectionVisuals());preview=List.of();
            if(hit!=null&&!hit.getBlockPos().equals(planner.getBlockPos())&&mc.level.hasChunkAt(hit.getBlockPos())){
                var targets=control?PlannerContainerGroup.chain(mc.level,hit.getBlockPos(),mc.player.blockPosition()):List.of(hit.getBlockPos());
                var face=hit.getDirection();preview=whole(targets.stream().map(pos->MossBusEndpoint.at(mc.level,pos,face)).toList());
            }
        }
        MossBusLinkClient.renderConnections(event,planner.getBlockPos(),-1,linked,preview,e->outlines.getOrDefault(e.pos(),new AABB(e.pos()).inflate(.005)));
    }
}
