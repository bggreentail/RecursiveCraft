package dev.recursivecraft.client;

import dev.recursivecraft.content.*;
import dev.recursivecraft.network.MossBusLinkPayloads.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Exclusive right-click mode; world guides exist only for the currently edited interface. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class MossBusLinkClient {
    private static State state;
    private static Object world;
    private static boolean pending,used,exiting;
    private static int serial,pendingTicks;
    private static String feedback="";
    private static long feedbackUntil;
    private static boolean failed;
    private static BlockPos previewOrigin;
    private static long previewAt;
    private static List<BlockPos> preview=List.of();
    private MossBusLinkClient(){}
    public static boolean capturing(){return pending||state!=null&&state.active();}
    static boolean blocksOtherInput(){return capturing()||exiting;}
    static boolean claimsUse(){
        var mc=Minecraft.getInstance();
        return capturing()||mc.level!=null&&mc.player!=null&&!MossBusLinkAccess.held(mc.player).isEmpty()
                &&mc.hitResult instanceof BlockHitResult hit&&hit.getType()==HitResult.Type.BLOCK&&MossBusLinkAccess.selected(mc.level,hit)!=null;
    }
    static void receive(State message){
        if(message.serial()!=serial)return;pending=false;pendingTicks=0;state=message.active()?message:null;
        if(!message.message().isBlank()){feedback=message.message();failed=message.failed();feedbackUntil=System.currentTimeMillis()+3000;}
    }
    private static BlockHitResult emptyHit(){return new BlockHitResult(Vec3.ZERO,Direction.UP,BlockPos.ZERO,false);}
    private static void exit(){
        exiting=true;state=null;pending=false;preview=List.of();previewOrigin=null;feedback="";feedbackUntil=0;failed=false;used=true;
        PacketDistributor.sendToServer(new Action(++serial,true,emptyHit(),false,false));
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST,receiveCanceled=true)
    public static void interact(InputEvent.InteractionKeyMappingTriggered event){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.screen!=null)return;
        if(!capturing()&&(!event.isUseItem()||!claimsUse()))return;
        event.setCanceled(true);event.setSwingHand(false);
        if(!event.isUseItem()||event.getHand()!=InteractionHand.MAIN_HAND||used||pending)return;
        used=true;
        if(mc.hitResult instanceof BlockHitResult hit&&hit.getType()==HitResult.Type.BLOCK){
            pending=true;pendingTicks=0;world=mc.level;
            PacketDistributor.sendToServer(new Action(++serial,false,hit,Screen.hasControlDown(),Screen.hasShiftDown()));
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void mouse(InputEvent.MouseButton.Pre event){
        if(capturing()&&Minecraft.getInstance().screen==null&&(event.getButton()==GLFW.GLFW_MOUSE_BUTTON_LEFT||event.getButton()==GLFW.GLFW_MOUSE_BUTTON_MIDDLE))event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void opening(ScreenEvent.Opening event){
        if(capturing()&&event.getNewScreen() instanceof PauseScreen){event.setCanceled(true);exit();}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void key(InputEvent.Key event){
        if(capturing()&&Minecraft.getInstance().screen==null&&event.getAction()==GLFW.GLFW_PRESS&&event.getKey()==GLFW.GLFW_KEY_ESCAPE)exit();
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        exiting=false;var mc=Minecraft.getInstance();if(!mc.options.keyUse.isDown())used=false;
        if(!capturing())return;
        if(mc.level!=world||mc.player==null||MossBusLinkAccess.held(mc.player).isEmpty()){if(mc.getConnection()!=null)exit();else reset();return;}
        if(pending&&++pendingTicks>100)exit();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){reset();}
    private static void reset(){state=null;pending=false;used=false;exiting=false;world=null;preview=List.of();previewOrigin=null;feedback="";feedbackUntil=0;failed=false;serial=0;}
    static RegionClientState.Hint hint(){
        if(!capturing())return failed&&System.currentTimeMillis()<feedbackUntil?new RegionClientState.Hint(feedback,"右键接口重新选择",0xD84F58):null;
        int count=state==null?0:state.targets().size();var mc=Minecraft.getInstance();String face="";
        if(mc.hitResult instanceof BlockHitResult hit&&hit.getType()==HitResult.Type.BLOCK)face=" · "+faceName(hit.getDirection());
        String title=System.currentTimeMillis()<feedbackUntil&&!feedback.isBlank()?feedback:"接口连接 · "+count+"/64 面"+face;
        return new RegionClientState.Hint(title,"右键连 · Shift断 · Ctrl同类 · ESC退出",failed&&System.currentTimeMillis()<feedbackUntil?0xD84F58:0x35B8A0);
    }
    private static String faceName(Direction face){return switch(face){case DOWN->"下面";case UP->"上面";case NORTH->"北面";case SOUTH->"南面";case EAST->"东面";case WEST->"西面";};}
    private static List<MossBusEndpoint> preview(){
        var mc=Minecraft.getInstance();if(!(mc.hitResult instanceof BlockHitResult hit)||hit.getType()!=HitResult.Type.BLOCK||!mc.level.hasChunkAt(hit.getBlockPos()))return List.of();
        var pos=hit.getBlockPos();if(state!=null&&pos.equals(state.source()))return List.of();
        if(!Screen.hasControlDown())return List.of(MossBusEndpoint.at(mc.level,pos,hit.getDirection()));
        long now=System.currentTimeMillis();if(!pos.equals(previewOrigin)||now-previewAt>200){
            previewOrigin=pos.immutable();previewAt=now;var block=mc.level.getBlockState(pos).getBlock();
            preview=MossBusEndpoint.chain(pos,p->mc.level.hasChunkAt(p)&&mc.player.blockPosition().distSqr(p)<=64&&mc.level.getBlockState(p).is(block));
        }
        return preview.stream().map(p->MossBusEndpoint.at(mc.level,p,hit.getDirection())).toList();
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS||state==null)return;
        renderConnections(event,state.source(),state.side(),MossBusEndpoint.distinct(state.adjacent(),state.targets(),0),preview());
    }
    /** Shared native interface connection effect, also used by container planners. */
    public static void renderConnections(RenderLevelStageEvent event,BlockPos sourcePos,int side,List<MossBusEndpoint> linked,List<MossBusEndpoint> previews){
        renderConnections(event,sourcePos,side,linked,previews,MossBusEndpoint::faceBox);
    }
    public static void renderConnections(RenderLevelStageEvent event,BlockPos sourcePos,int side,List<MossBusEndpoint> linked,List<MossBusEndpoint> previews,java.util.function.Function<MossBusEndpoint,AABB> outline){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)return;
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||mc.screen!=null||mc.options.hideGui)return;
        var camera=event.getCamera().getPosition();var pose=event.getPoseStack();var buffers=mc.renderBuffers().bufferSource();
        var lines=buffers.getBuffer(DetectorRenderTypes.THROUGH_WALL_LINES);
        var source=Vec3.atCenterOf(sourcePos);if(side>=0&&side<6)source=source.add(Vec3.atLowerCornerOf(Direction.values()[side].getNormal()).scale(.45));
        long ticks=System.currentTimeMillis()/50;int index=0;
        for(var target:linked){
            boolean available=target.available(mc.level);float r=available?.18F:.65F,g=available?.9F:.65F,b=available?.75F:.65F;
            var box=outline.apply(target);var center=box.getCenter();
            line(pose,lines,source.subtract(camera),center.subtract(camera),r,g,b,.55F);
            var pulse=MossBusEndpoint.pulse(source,center,ticks,index++);var tail=pulse.lerp(source,.09);
            line(pose,lines,tail.subtract(camera),pulse.subtract(camera),.88F,1F,1F,.95F);
            LevelRenderer.renderLineBox(pose,lines,box.move(-camera.x,-camera.y,-camera.z),r,g,b,.9F);
        }
        for(var target:previews){
            float green=Screen.hasControlDown()?.58F:.9F;
            var box=outline.apply(target);
            line(pose,lines,source.subtract(camera),box.getCenter().subtract(camera),1F,green,.15F,.8F);
            LevelRenderer.renderLineBox(pose,lines,box.move(-camera.x,-camera.y,-camera.z),1F,green,.15F,1F);
        }
        LevelRenderer.renderLineBox(pose,lines,new AABB(sourcePos).inflate(.01).move(-camera.x,-camera.y,-camera.z),.4F,1F,.9F,.8F);
        buffers.endBatch(DetectorRenderTypes.THROUGH_WALL_LINES);
    }
    private static void line(com.mojang.blaze3d.vertex.PoseStack pose,com.mojang.blaze3d.vertex.VertexConsumer lines,Vec3 start,Vec3 end,float r,float g,float b,float a){
        var normal=end.subtract(start).normalize();var matrix=pose.last();
        lines.addVertex(matrix.pose(),(float)start.x,(float)start.y,(float)start.z).setColor(r,g,b,a).setNormal(matrix,(float)normal.x,(float)normal.y,(float)normal.z);
        lines.addVertex(matrix.pose(),(float)end.x,(float)end.y,(float)end.z).setColor(r,g,b,a).setNormal(matrix,(float)normal.x,(float)normal.y,(float)normal.z);
    }
}
