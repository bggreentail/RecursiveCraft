package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import dev.recursivecraft.content.LootFabricatorBlockEntity;
import dev.recursivecraft.schematic.Schematic;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

/** A single pedestal projecting nested emissive frames. No decorative world blocks or entities. */
public final class InferenceRenderer implements BlockEntityRenderer<LootFabricatorBlockEntity> {
    private static final RenderType GLOW=RenderType.entityTranslucentEmissive(ResourceLocation.fromNamespaceAndPath("recursivecraft","textures/block/spawner/white.png"),false);
    private static final LinkedHashMap<LootFabricatorBlockEntity,Visual> CACHE=new LinkedHashMap<>(32,.75f,true);
    private static final class Visual {float openness,lastTime;int revision=-1;SchematicMesh mesh;}
    public InferenceRenderer(BlockEntityRendererProvider.Context context){clear();}
    public static void clear(){CACHE.values().forEach(v->{if(v.mesh!=null)v.mesh.close();});CACHE.clear();}
    public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){clear();}
    @Override public int getViewDistance(){return 64;}
    @Override public AABB getRenderBoundingBox(LootFabricatorBlockEntity be){return new AABB(be.getBlockPos()).inflate(1,0,1).expandTowards(0,2,0);}
    @Override public void render(LootFabricatorBlockEntity be,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(be.getLevel()==null)return;
        double distance=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(be.getBlockPos().getCenter());
        if(distance>4096)return;
        var visual=CACHE.computeIfAbsent(be,k->new Visual());
        while(CACHE.size()>32){var old=CACHE.remove(CACHE.keySet().iterator().next());if(old.mesh!=null)old.mesh.close();}
        float time=(be.getLevel().getGameTime()%24000)+partial;
        float delta=Math.clamp(time-visual.lastTime,0,2);visual.lastTime=time;
        visual.openness=Mth.clamp(visual.openness+(be.visualRunning()?1:-1)*delta/24,0,1);
        pose.pushPose();pose.translate(.5,1.78,.5);
        var out=buffers.getBuffer(GLOW);
        int layers=distance<32*32?7:4;
        for(int i=0;i<layers;i++) {
            float amount=Mth.clamp(visual.openness*1.8f-i*.13f,0,1);if(amount<=.001)continue;
            amount=amount*amount*(3-2*amount);
            float radius=(float)(.76*Math.pow(.77,i))*amount;
            pose.pushPose();pose.mulPose(Axis.YP.rotation(time*.014f+i*.27f));pose.mulPose(Axis.ZP.rotation((float)Math.sin(time*.009+i*.22)*.32f));
            int color=Mth.hsvToRgb(.055f+.085f*(.5f+.5f*(float)Math.sin(time*.025-i*.7)),.82f,1);
            for(int axis=0;axis<3;axis++)for(int u=-1;u<=1;u+=2)for(int v=-1;v<=1;v+=2) {
                Vector3f a=axis==0?new Vector3f(-radius,u*radius,v*radius):axis==1?new Vector3f(u*radius,-radius,v*radius):new Vector3f(u*radius,v*radius,-radius);
                Vector3f b=new Vector3f(a);b.setComponent(axis,radius);
                beam(pose,out,a,b,.014f*(1-i*.075f),color,0xFFF4AF,.95f*amount);
                if(distance<24*24)beam(pose,out,a,b,.034f,color,color,.10f*amount);
                float travel=(time*.024f+i*.19f+axis*.31f)%1;var point=new Vector3f(a).lerp(b,travel);
                beam(pose,out,new Vector3f(point).add(0,-.019f,0),new Vector3f(point).add(0,.019f,0),.018f,0xFFFFFF,0xFFECA1,amount);
            }
            pose.popPose();
        }
        if(be.getBlockState().getValue(dev.recursivecraft.content.SmallMachineBlock.LIT))for(int i=0;i<(distance<24*24?36:12);i++) {
            float p=(time*.008f+i*.618034f)%1,a=time*.017f+i*2.39996f;
            float radius=.5f+.55f*p;var center=new Vector3f((float)Math.cos(a)*radius,-.8f+p*1.8f,(float)Math.sin(a)*radius);
            beam(pose,out,new Vector3f(center).add(0,-.025f,0),new Vector3f(center).add(0,.025f,0),.012f,0xFF8B18,0xFFF6B0,(float)Math.sin(p*Math.PI));
        }
        if(visual.openness>.05f&&distance<40*40) {
            pose.mulPose(Axis.YP.rotation(time*-.011f));float scale=visual.openness;
            if(be.structureMode()) {
                if(visual.revision!=be.visualRevision()) {
                    visual.revision=be.visualRevision();if(visual.mesh!=null)visual.mesh.close();visual.mesh=mesh(be.visualPreview());
                }
                if(visual.mesh!=null){visual.mesh.advance();var s=visual.mesh.schematic;scale*=.92f/Math.max(s.width(),Math.max(s.height(),s.length()));pose.scale(scale,scale,scale);pose.translate(-s.width()/2f,-s.height()/2f,-s.length()/2f);visual.mesh.draw(pose,true,b->true);}
            } else if(!be.visualIcon().isEmpty()) {
                pose.scale(.62f*scale,.62f*scale,.62f*scale);
                Minecraft.getInstance().getItemRenderer().renderStatic(be.visualIcon(),ItemDisplayContext.FIXED,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY,pose,buffers,be.getLevel(),0);
            }
        }
        pose.popPose();
    }
    private static SchematicMesh mesh(CompoundTag tag) {
        int w=tag.getInt("w"),h=tag.getInt("h"),d=tag.getInt("d");if(w<1||h<1||d<1||(long)w*h*d>32768)return null;
        var mc=Minecraft.getInstance();var palette=new ArrayList<net.minecraft.world.level.block.state.BlockState>();
        for(var entry:tag.getList("palette",Tag.TAG_COMPOUND))palette.add(NbtUtils.readBlockState(mc.level.registryAccess().lookupOrThrow(Registries.BLOCK),(CompoundTag)entry));
        if(palette.isEmpty()||tag.getIntArray("blocks").length!=w*h*d)return null;
        int[] source=tag.getIntArray("blocks");double ratio=Math.max(1,Math.max(w,Math.max(h,d))/12.0);
        int sw=(int)Math.ceil(w/ratio),sh=(int)Math.ceil(h/ratio),sd=(int)Math.ceil(d/ratio);int[] small=new int[sw*sh*sd];
        for(int y=0;y<h;y++)for(int z=0;z<d;z++)for(int x=0;x<w;x++) {
            int value=source[(y*d+z)*w+x];if(value>0&&value<palette.size())small[((int)(y/ratio)*sd+(int)(z/ratio))*sw+(int)(x/ratio)]=value;
        }
        return new SchematicMesh(new Schematic(sw,sh,sd,palette,small,Map.of(),List.of()),i->false);
    }
    private static final int[] U={1,-1,-1,1},V={1,1,-1,-1};
    private static void beam(PoseStack pose,VertexConsumer out,Vector3f a,Vector3f b,float width,int ca,int cb,float alpha) {
        var direction=new Vector3f(b).sub(a).normalize();var u=new Vector3f(direction).cross(Math.abs(direction.y)>.95f?new Vector3f(1,0,0):new Vector3f(0,1,0)).normalize().mul(width);
        var v=new Vector3f(direction).cross(u);
        for(int i=0;i<4;i++){int j=(i+1)%4;corner(pose,out,a,u,v,i,ca,alpha);corner(pose,out,a,u,v,j,ca,alpha);corner(pose,out,b,u,v,j,cb,alpha);corner(pose,out,b,u,v,i,cb,alpha);}
    }
    private static void corner(PoseStack pose,VertexConsumer out,Vector3f p,Vector3f u,Vector3f v,int i,int color,float alpha) {
        out.addVertex(pose.last(),p.x+U[i]*u.x+V[i]*v.x,p.y+U[i]*u.y+V[i]*v.y,p.z+U[i]*u.z+V[i]*v.z)
                .setColor(color>>16&255,color>>8&255,color&255,(int)(255*alpha)).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose.last(),0,1,0);
    }
}
