package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.*;
import dev.recursivecraft.client.MycelialFlow.Pulse;
import dev.recursivecraft.mycelium.SurfaceRoutes.Face;
import dev.recursivecraft.mycelium.MycelialData;
import dev.recursivecraft.network.MycelialPayload;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

/** Client-only surface geometry. No replacement blocks, inventories or collision. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class MycelialRenderer {
    record Piece(Vec3 a,Vec3 b,Vec3 normal,double width,double height,int color,long born,int mask){
        Piece(Vec3 a,Vec3 b,Vec3 normal,double width,double height,int color,long born){this(a,b,normal,width,height,color,born,31);}
    }
    private static final MycelialGpuMesh gpu=new MycelialGpuMesh(), cornerGpu=new MycelialGpuMesh();
    private static MycelialFlow flow=new MycelialFlow();
    public static java.util.function.Consumer<MycelialPayload> studyReceiver;
    public static java.util.function.LongConsumer studyTiming;
    private static List<Piece> pieces=List.of();
    private static final List<Pulse> pulses=new ArrayList<>();
    private static int hostCount;
    private static Object world;
    private static int signature;
    private static long lastSnapshot;
    private static MycelialWeave surfaceMesh;
    private static final ExecutorService MESH_WORKER=Executors.newSingleThreadExecutor(task->{var thread=new Thread(task,"recursivecraft-mycelium-mesh");thread.setDaemon(true);return thread;});
    private record MeshResult(List<Piece> geometry,int hostCount,MycelialFlow flow,MycelialGpuMesh.Batch body,MycelialGpuMesh.Batch hosts){}
    private static Future<MeshResult> pendingMesh;
    private static int studyCaptured;
    private static String studyCapture;
    private static final RenderType CARPET=RenderType.entityCutoutNoCull(net.minecraft.resources.ResourceLocation.parse("recursivecraft:textures/block/mycelium/white.png"));
    private static final RenderType SOLID=RenderType.create("mycelial_carpet_relief",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,262144,false,false,
        RenderType.CompositeState.builder().setShaderState(new RenderStateShard.ShaderStateShard(CarpetReliefShader::get))
        .setTextureState(new RenderStateShard.TextureStateShard(net.minecraft.resources.ResourceLocation.parse("recursivecraft:textures/block/mycelium/white.png"),false,false))
        .setLightmapState(RenderStateShard.LIGHTMAP).setOverlayState(RenderStateShard.OVERLAY)
        .setCullState(RenderStateShard.NO_CULL).setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
        .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST).setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE).createCompositeState(false));
    private static final RenderType GLOW=layer("mycelium_pulse",true);
    private static RenderType layer(String name,boolean glow){return RenderType.create(name,DefaultVertexFormat.POSITION_COLOR,VertexFormat.Mode.QUADS,262144,false,false,
            RenderType.CompositeState.builder().setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionColorShader))
            .setTransparencyState(glow?RenderStateShard.TRANSLUCENT_TRANSPARENCY:RenderStateShard.NO_TRANSPARENCY)
            .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST).setCullState(RenderStateShard.NO_CULL)
            .setWriteMaskState(glow?RenderStateShard.COLOR_WRITE:RenderStateShard.COLOR_DEPTH_WRITE).createCompositeState(false));}
    private static void reset(){
        if(pendingMesh!=null){pendingMesh.cancel(true);pendingMesh=null;}
        pieces=List.of();pulses.clear();hostCount=0;signature=0;lastSnapshot=0;
        surfaceMesh=null;flow=new MycelialFlow();gpu.close();cornerGpu.close();
    }
    public static void receive(MycelialPayload packet){
        var mc=Minecraft.getInstance();if(mc.level==null||packet.data()==null)return;
        if(Boolean.getBoolean("recursivecraft.veinNetwork")&&studyReceiver!=null)studyReceiver.accept(packet);
        if(Boolean.getBoolean("recursivecraft.veinNetwork")&&Boolean.getBoolean("recursivecraft.myceliumLegacyOnly"))return;
        if(world!=mc.level){world=mc.level;reset();}
        var t=packet.data();if(!t.getString("dimension").equals(mc.level.dimension().location().toString()))return;
        if(t.getString("kind").equals("pulse")){
            var tags=t.getList("path",Tag.TAG_COMPOUND);
            if(tags.isEmpty()||tags.size()>1024||pulses.size()>=MycelialFlow.MAX_PULSES)return;
            pulses.add(new Pulse(MycelialData.faces(tags),t.getBoolean("returning"),t.getBoolean("connected"),mc.level.getGameTime()));
            return;
        }
        lastSnapshot=mc.level.getGameTime();int hash=Objects.hash(t.get("edges"),t.get("nodes"));if(hash==signature&&surfaceMesh!=null&&surfaceMesh.unchanged(mc.level))return;signature=hash;
        if(pendingMesh!=null){pendingMesh.cancel(true);pendingMesh=null;}
        var hostPositions=new HashSet<net.minecraft.core.BlockPos>();
        for(var v:t.getList("nodes",Tag.TAG_COMPOUND))hostPositions.add(Face.load((CompoundTag)v).block());
        var surface=new MycelialWeave(new HashSet<>(),hostPositions);
        surfaceMesh=surface;
        for(var v:t.getList("nodes",Tag.TAG_COMPOUND)){
            var node=(CompoundTag)v;var f=Face.load(node);
            surface.snapshot(mc.level,f);surface.node(f,node.getLong("born"));
        }
        for(var v:t.getList("edges",Tag.TAG_COMPOUND)){
            var e=(CompoundTag)v;var a=Face.load(e.getCompound("a"));var b=Face.load(e.getCompound("b"));
            surface.snapshot(mc.level,a);surface.snapshot(mc.level,b);
            surface.link(a,b,e.getLong("born"),e.getBoolean("connected"),e.getInt("uses"));
        }
        pendingMesh=MESH_WORKER.submit(()->{
            var geometry=surface.build();
            return new MeshResult(geometry,hostPositions.size(),surface.flow,
                    MycelialGpuMesh.prepare(geometry,false),MycelialGpuMesh.prepare(geometry,true));
        });
    }
    private static void applyReadyMesh(){
        if(pendingMesh==null||!pendingMesh.isDone())return;
        try{
            var ready=pendingMesh.get();pieces=ready.geometry;hostCount=ready.hostCount;
            gpu.replace(ready.body);cornerGpu.replace(ready.hosts);flow=ready.flow;
        }catch(CancellationException ignored){}catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(ExecutionException e){signature=0;org.slf4j.LoggerFactory.getLogger(MycelialRenderer.class).error("Mycelial mesh generation failed",e.getCause());}
        finally{pendingMesh=null;}
    }
    public static void studyClearPulses(){if(Boolean.getBoolean("recursivecraft.veinNetwork"))pulses.clear();}
    public static long[] studyGeometry(){
        long hash=1,faces=0,visible=0,tops=0;var level=Minecraft.getInstance().level;long now=level==null?0:level.getGameTime();
        for(var p:pieces){hash=31*hash+Objects.hash(p.a,p.b,p.normal,p.width,p.height,p.color,p.born);faces+=Integer.bitCount(p.mask);
            if(p.born<=now){visible++;if(p.mask==1)tops++;}}
        return new long[]{pieces.size(),faces,hash,hostCount,visible,tops};
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){world=null;reset();}
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES&&event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)return;
        if(Boolean.getBoolean("recursivecraft.veinNetwork")&&Boolean.getBoolean("recursivecraft.myceliumLegacy"))return;
        long started=studyTiming==null?0:System.nanoTime();
        var mc=Minecraft.getInstance();if(mc.level==null)return;if(world!=mc.level){world=mc.level;reset();return;}
        if(mc.level.getGameTime()-lastSnapshot>100){if(surfaceMesh!=null||!pulses.isEmpty())reset();return;}
        if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)applyReadyMesh();
        double now=mc.level.getGameTime()+event.getPartialTick().getGameTimeDeltaPartialTick(false);
        if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)pulses.removeIf(p->p.expired(now));
        var pose=event.getPoseStack();var camera=event.getCamera().getPosition();pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        var buffers=mc.renderBuffers().bufferSource();
        if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS){
            if(!pulses.isEmpty())renderPulses(pose,buffers,camera,now,event.getFrustum());pose.popPose();return;
        }
        gpu.draw(pose,CARPET,event.getFrustum(),camera,now);
        cornerGpu.draw(pose,SOLID,event.getFrustum(),camera,now);
        pose.popPose();
        if(studyTiming!=null)studyTiming.accept(System.nanoTime()-started);
    }
    private static void renderPulses(PoseStack pose,MultiBufferSource.BufferSource buffers,Vec3 camera,double now,net.minecraft.client.renderer.culling.Frustum frustum){
        flow.collect(pulses,camera,now,frustum);
        if(flow.size==0)return;
        var out=buffers.getBuffer(GLOW);
        boolean study=Boolean.getBoolean("recursivecraft.veinNetwork");
        for(int i=0;i<flow.size;i++){
            var p=flow.piece(i);float strength=flow.intensity(i);
            box(pose,out,p,MycelialFlow.color(strength),MycelialFlow.alpha(strength),true);
            if(study&&p.a.distanceToSqr(camera)<18*18){
                float feed=strength,back=-strength;
                if(feed>.4&&(studyCaptured&1)==0){studyCaptured|=1;studyCapture="mycelium-production-feed.png";}
                if(back>.4&&(studyCaptured&2)==0){studyCaptured|=2;studyCapture="mycelium-production-return.png";}
            }
        }
        buffers.endBatch(GLOW);
    }
    public static void releaseMeshes(){reset();}
    @SubscribeEvent public static void captureStudy(RenderFrameEvent.Post event){
        if(studyCapture==null)return;var mc=Minecraft.getInstance();String name=studyCapture;studyCapture=null;
        net.minecraft.client.Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),c->System.out.println("MYCELIUM_RENDERED_PULSE "+name));
    }
    static void box(PoseStack pose,VertexConsumer out,Piece p,int color,float alpha,boolean glow){
        box(pose,out,p,color,alpha,glow,LightTexture.FULL_BRIGHT);
    }
    static void box(PoseStack pose,VertexConsumer out,Piece p,int color,float alpha,boolean glow,int light){
        CarpetReliefGeometry.emit(pose,out,p,color,alpha,glow,light);
    }
    private MycelialRenderer(){}
}
