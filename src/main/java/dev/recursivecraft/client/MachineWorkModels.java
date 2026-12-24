package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Models are baked once per resource reload, never parsed or uploaded from the render loop. */
final class MachineWorkModels {
    static final ModelResourceLocation DRILL = model("chunk_miner_rotor");
    static final ModelResourceLocation MINER_LIGHTS = model("chunk_miner_lights");
    static final ModelResourceLocation FARM_HEAD = model("auto_farm_head");
    static final ModelResourceLocation FARM_HEAD_LIGHTS = model("auto_farm_head_lights");
    static final ModelResourceLocation FARM_LIGHTS = model("auto_farm_lights");
    private static final RenderType PART = RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS);
    static final RenderType ENERGY = RenderType.entityTranslucentEmissive(ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "textures/block/spawner/white.png"), false);
    private static final float[] COS = new float[33], SIN = new float[33];
    static final RenderType DARK_CORE = RenderType.entitySolid(ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "textures/block/spawner/white.png"));

    static void sphere(PoseStack pose, VertexConsumer out,float radius) {
        for (int lat=0;lat<12;lat++) for (int lon=0;lon<32;lon++) {
            for (int k=0;k<4;k++) {
                double a=Math.PI*(lat+(k==1||k==2?1:0))/12-Math.PI/2;
                int j=lon+(k>=2?1:0);
                vertex(pose,out,radius*(float)Math.cos(a)*COS[j],radius*(float)Math.sin(a),
                        radius*(float)Math.cos(a)*SIN[j],0,1,0,0x010106,1,k);
            }
        }
    }
    private static final float[][] FACES = {
        {-1,-1,-1, -1,1,-1, 1,1,-1, 1,-1,-1, 0,0,-1},
        {-1,-1,1, 1,-1,1, 1,1,1, -1,1,1, 0,0,1},
        {-1,-1,-1, -1,-1,1, -1,1,1, -1,1,-1, -1,0,0},
        {1,-1,-1, 1,1,-1, 1,1,1, 1,-1,1, 1,0,0},
        {-1,1,-1, -1,1,1, 1,1,1, 1,1,-1, 0,1,0},
        {-1,-1,-1, 1,-1,-1, 1,-1,1, -1,-1,1, 0,-1,0}
    };
    static {
        for (int i=0;i<=32;i++) {
            COS[i]=(float)Math.cos(i*Math.PI/16);
            SIN[i]=(float)Math.sin(i*Math.PI/16);
        }
    }

    private static ModelResourceLocation model(String id) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(
                "recursivecraft", "block/animated/" + id));
    }

    static void register(ModelEvent.RegisterAdditional event) {
        for (var id : new ModelResourceLocation[]{DRILL,MINER_LIGHTS,FARM_HEAD,FARM_HEAD_LIGHTS,FARM_LIGHTS})
            event.register(id);
    }

    /** Called after translating the pose to the machine's centre and applying its facing. */
    static void draw(ModelResourceLocation id, PoseStack pose, MultiBufferSource buffers, int light, float brightness) {
        var minecraft=Minecraft.getInstance();
        var baked=minecraft.getModelManager().getModel(id);
        VertexConsumer consumer=buffers.getBuffer(PART);
        if (brightness < .999F) consumer=new Dimmed(consumer,brightness);
        pose.pushPose();
        pose.translate(-.5,0,-.5);
        minecraft.getBlockRenderer().getModelRenderer().renderModel(pose.last(),consumer,null,baked,
                1,1,1,light,OverlayTexture.NO_OVERLAY,ModelData.EMPTY,null);
        pose.popPose();
    }

    static void box(PoseStack pose, VertexConsumer out, float x,float y,float z,
            float w,float h,float d,int color,float alpha) {
        for (float[] face:FACES) {
            for (int i=0;i<4;i++) vertex(pose,out,x+face[i*3]*w/2,y+face[i*3+1]*h/2,
                    z+face[i*3+2]*d/2,face[12],face[13],face[14],color,alpha,i);
        }
    }

    static void ring(PoseStack pose, VertexConsumer out,float y,float radius,int color,float alpha) {
        float inner=radius-.025F;
        for (int i=0;i<32;i++) {
            int j=i+1;
            vertex(pose,out,radius*COS[i],y,radius*SIN[i],0,1,0,color,alpha,0);
            vertex(pose,out,inner*COS[i],y,inner*SIN[i],0,1,0,color,alpha,1);
            vertex(pose,out,inner*COS[j],y,inner*SIN[j],0,1,0,color,alpha,2);
            vertex(pose,out,radius*COS[j],y,radius*SIN[j],0,1,0,color,alpha,3);
            vertex(pose,out,radius*COS[j],y,radius*SIN[j],0,-1,0,color,alpha,0);
            vertex(pose,out,inner*COS[j],y,inner*SIN[j],0,-1,0,color,alpha,1);
            vertex(pose,out,inner*COS[i],y,inner*SIN[i],0,-1,0,color,alpha,2);
            vertex(pose,out,radius*COS[i],y,radius*SIN[i],0,-1,0,color,alpha,3);
        }
    }

    private static void vertex(PoseStack pose,VertexConsumer out,float x,float y,float z,
            float nx,float ny,float nz,int color,float alpha,int index) {
        out.addVertex(pose.last(),x,y,z).setColor(color>>16&255,color>>8&255,color&255,
                Math.round(Math.clamp(alpha,0,1)*255)).setUv(index>=2?1:0,index==1||index==2?1:0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(),nx,ny,nz);
    }

    private record Dimmed(VertexConsumer delegate,float brightness) implements VertexConsumer {
        @Override public VertexConsumer addVertex(float x,float y,float z) { delegate.addVertex(x,y,z); return this; }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) {
            delegate.setColor(Math.round(r*brightness),Math.round(g*brightness),Math.round(b*brightness),a); return this;
        }
        @Override public VertexConsumer setUv(float u,float v) { delegate.setUv(u,v); return this; }
        @Override public VertexConsumer setUv1(int u,int v) { delegate.setUv1(u,v); return this; }
        @Override public VertexConsumer setUv2(int u,int v) { delegate.setUv2(u,v); return this; }
        @Override public VertexConsumer setNormal(float x,float y,float z) { delegate.setNormal(x,y,z); return this; }
    }
}
