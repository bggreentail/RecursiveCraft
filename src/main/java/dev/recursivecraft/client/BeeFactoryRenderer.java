package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import cy.jdkdigital.productivebees.common.item.BeeCage;
import dev.recursivecraft.content.BeeBreedingFactoryBlockEntity;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.joml.Vector3f;

/** One real pedestal; every helix, mote and bee is client-only decoration inside 3x3x3. */
public final class BeeFactoryRenderer implements BlockEntityRenderer<BeeBreedingFactoryBlockEntity> {
    private static final RenderType LIGHT=RenderType.entityTranslucentEmissive(ResourceLocation.fromNamespaceAndPath("recursivecraft","textures/block/spawner/white.png"),false);
    private record Bees(int revision,List<Bee> entities) {}
    private static final LinkedHashMap<BeeBreedingFactoryBlockEntity,Bees> CACHE=new LinkedHashMap<>(32,.75f,true);
    private final EntityRenderDispatcher dispatcher;
    public BeeFactoryRenderer(BlockEntityRendererProvider.Context context){dispatcher=context.getEntityRenderer();CACHE.clear();}
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event){CACHE.clear();}
    @Override public int getViewDistance(){return 64;}
    @Override public AABB getRenderBoundingBox(BeeBreedingFactoryBlockEntity machine){return new AABB(machine.getBlockPos()).inflate(1,0,1).expandTowards(0,2,0);}

    @Override public void render(BeeBreedingFactoryBlockEntity machine,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        if(machine.getLevel()==null)return;
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double distance=camera.distanceToSqr(machine.getBlockPos().getCenter());
        if(distance>64*64)return;
        float time=(machine.getLevel().getGameTime()%24000)+partial;
        float phase=(float)(machine.getBlockPos().asLong()&255)*.024f;
        int segments=distance<24*24?64:distance<40*40?40:24;
        float spin=time*.016f+phase;
        pose.pushPose();pose.translate(.5,0,.5);
        VertexConsumer out=buffers.getBuffer(LIGHT);
        // Opposing strands and travelling colours are deliberately independent of production counters.
        for(int strand=0;strand<2;strand++)for(int i=0;i<segments;i++){
            float a=i/(float)segments,b=(i+1f)/segments;
            Vector3f p=helix(a,spin+strand*(float)Math.PI),q=helix(b,spin+strand*(float)Math.PI);
            int ca=color(a,time,strand*.33f),cb=color(b,time,strand*.33f);
            beam(pose,out,p,q,.027f,ca,cb,1);
            if(distance<32*32)beam(pose,out,p,q,.058f,ca,cb,.10f);
        }
        int rungs=distance<40*40?19:11;
        for(int i=0;i<rungs;i++){
            float h=i/(float)(rungs-1);var a=helix(h,spin);var b=helix(h,spin+(float)Math.PI);
            for(int j=0;j<8;j++){
                float u=j/8f,v=(j+1)/8f;
                beam(pose,out,new Vector3f(a).lerp(b,u),new Vector3f(a).lerp(b,v),.011f,color(h+u*.32f,time,0),color(h+v*.32f,time,0),.72f);
            }
            float travel=(time*.021f+i*.193f)%1;
            var bead=new Vector3f(a).lerp(b,travel);
            spark(pose,out,bead,.037f,0xFFF2B2,.95f);
        }
        ring(pose,out,.44f,.765f,spin,0xFFC863,.016f);
        ring(pose,out,.61f,2.80f,-spin*.55f,0xAA7FFF,.012f);
        // Bounded decorative particles: no particle/entity spawning and no server ticking.
        int motes=distance<24*24?32:distance<40*40?16:6;
        for(int i=0;i<motes;i++){
            float p=(time*(machine.visualWorking()?.009f:.0045f)+i*.618034f)%1;
            float angle=spin*.6f+i*2.39996f+p*2.4f;
            float radius=.70f+.49f*(float)Math.sin(i*12.5f)* (float)Math.sin(i*12.5f);
            var point=new Vector3f((float)Math.cos(angle)*radius,.84f+p*1.91f,(float)Math.sin(angle)*radius);
            float alpha=(float)Math.sin(p*Math.PI)*.8f;
            spark(pose,out,point,.009f+.011f*(float)Math.sin(p*Math.PI),color(p,time,i*.13f),alpha);
        }
        renderBees(machine,time,partial,spin,distance,pose,buffers);
        pose.popPose();
    }
    private void renderBees(BeeBreedingFactoryBlockEntity machine,float time,float partial,float spin,double distance,PoseStack pose,MultiBufferSource buffers){
        if(distance>44*44)return;
        Bees cached=CACHE.get(machine);
        if(cached==null||cached.revision()!=machine.visualRevision()){
            List<Bee> list=new ArrayList<>();
            for(var cage:machine.visualBees())try{
                Bee bee=BeeCage.getEntityFromStack(cage,machine.getLevel(),false);
                if(bee!=null){bee.setNoGravity(true);bee.setOnGround(false);bee.setCustomName(null);list.add(bee);}
            }catch(RuntimeException ignored){}
            cached=new Bees(machine.visualRevision(),List.copyOf(list));CACHE.put(machine,cached);
            while(CACHE.size()>64)CACHE.remove(CACHE.keySet().iterator().next());
        }
        int count=Math.min(distance<28*28?4:2,cached.entities().size());
        for(int i=0;i<count;i++){
            Bee bee=cached.entities().get(i);float angle=-time*.019f+i*(float)(Math.PI*2/Math.max(1,count))+spin*.18f;
            float y=1.25f+i*.32f+.13f*(float)Math.sin(time*.045f+i*2);
            float x=1.12f*(float)Math.cos(angle),z=1.12f*(float)Math.sin(angle);
            bee.tickCount=(int)time;bee.setDeltaMovement(.01,0,.01);bee.setPos(machine.getBlockPos().getX()+.5+x,machine.getBlockPos().getY()+y,machine.getBlockPos().getZ()+.5+z);
            bee.yBodyRot=bee.yBodyRotO=0;bee.yHeadRot=bee.yHeadRotO=0;bee.setYRot(0);bee.setXRot(0);bee.xRotO=0;bee.yRotO=0;
            float scale=Math.min(.45f,.37f/Math.max(.5f,Math.max(bee.getBbWidth(),bee.getBbHeight())));
            pose.pushPose();pose.translate(x,y,z);pose.mulPose(Axis.YP.rotationDegrees((float)(180-angle*180/Math.PI)));pose.scale(scale,scale,scale);
            dispatcher.getRenderer(bee).render(bee,0,partial,pose,buffers,LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
    }
    private static Vector3f helix(float h,float phase){float a=phase+h*(float)Math.PI*3.2f;return new Vector3f(.53f*(float)Math.cos(a),.93f+h*1.80f,.53f*(float)Math.sin(a));}
    private static int color(float h,float time,float shift){return Mth.hsvToRgb((.48f+h*.36f-time*.0025f+shift)%1f+((.48f+h*.36f-time*.0025f+shift)%1f<0?1:0),.62f,1);}
    private static void ring(PoseStack p,VertexConsumer v,float r,float y,float phase,int color,float width){
        for(int i=0;i<40;i++){float a=(float)(i*Math.PI*2/40)+phase,b=(float)((i+1)*Math.PI*2/40)+phase;beam(p,v,new Vector3f(r*(float)Math.cos(a),y,r*(float)Math.sin(a)),new Vector3f(r*(float)Math.cos(b),y,r*(float)Math.sin(b)),width,color,color,.80f);}
    }
    private static void spark(PoseStack p,VertexConsumer v,Vector3f point,float size,int color,float alpha){
        beam(p,v,new Vector3f(point).add(0,-size,0),new Vector3f(point).add(0,size,0),size*.48f,color,0xFFFFFF,alpha);
        beam(p,v,new Vector3f(point).add(-size,0,0),new Vector3f(point).add(size,0,0),size*.22f,color,0xFFFFFF,alpha);
    }
    private static final int[] SU={1,-1,-1,1},SV={1,1,-1,-1};
    private static void beam(PoseStack pose,VertexConsumer out,Vector3f a,Vector3f b,float radius,int ca,int cb,float alpha){
        float dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
        float inverse=1f/(float)Math.sqrt(dx*dx+dy*dy+dz*dz);dx*=inverse;dy*=inverse;dz*=inverse;
        float ux=Math.abs(dy)>.95f?0:-dz,uy=Math.abs(dy)>.95f?dz:0,uz=Math.abs(dy)>.95f?-dy:dx;
        float norm=radius/(float)Math.sqrt(ux*ux+uy*uy+uz*uz);ux*=norm;uy*=norm;uz*=norm;
        float vx=dy*uz-dz*uy,vy=dz*ux-dx*uz,vz=dx*uy-dy*ux;
        for(int i=0;i<4;i++){
            int j=(i+1)%4;
            corner(pose,out,a,ux,uy,uz,vx,vy,vz,i,ca,alpha);corner(pose,out,a,ux,uy,uz,vx,vy,vz,j,ca,alpha);
            corner(pose,out,b,ux,uy,uz,vx,vy,vz,j,cb,alpha);corner(pose,out,b,ux,uy,uz,vx,vy,vz,i,cb,alpha);
        }
        for(int i=3;i>=0;i--)corner(pose,out,a,ux,uy,uz,vx,vy,vz,i,ca,alpha);
        for(int i=0;i<4;i++)corner(pose,out,b,ux,uy,uz,vx,vy,vz,i,cb,alpha);
    }
    private static void corner(PoseStack pose,VertexConsumer out,Vector3f p,float ux,float uy,float uz,float vx,float vy,float vz,int i,int color,float alpha){
        out.addVertex(pose.last(),p.x+SU[i]*ux+SV[i]*vx,p.y+SU[i]*uy+SV[i]*vy,p.z+SU[i]*uz+SV[i]*vz)
                .setColor(color>>16&255,color>>8&255,color&255,(int)(255*alpha)).setUv(.5f,.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose.last(),0,1,0);
    }
}
