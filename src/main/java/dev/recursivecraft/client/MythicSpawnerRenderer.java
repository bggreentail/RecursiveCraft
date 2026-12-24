package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.recursivecraft.content.DirectionalMachineBlock;
import dev.recursivecraft.content.MythicSpawnerBlockEntity;
import dev.recursivecraft.content.SpawnerAnimation;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/** Static shell is chunk-baked; only two rotors and a bounded energy field are drawn here. */
public final class MythicSpawnerRenderer implements BlockEntityRenderer<MythicSpawnerBlockEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "textures/block/spawner/white.png");
    private static final RenderType METAL = RenderType.entitySolid(WHITE);
    private static final RenderType ENERGY = RenderType.entityTranslucentEmissive(WHITE, false);
    private static final int SEGMENTS = 32;
    private static final float[] COS = new float[SEGMENTS + 1];
    private static final float[] SIN = new float[SEGMENTS + 1];
    private static final int STEEL = 0x7F8A97;
    private static final int RIM = 0xCACED7;
    private static final int CYAN = 0x67DDED;
    private static final int VIOLET = 0xB89AFF;
    private static final int AMBER = 0xFFB65A;
    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            COS[i] = (float) Math.cos(i * Math.PI * 2 / SEGMENTS);
            SIN[i] = (float) Math.sin(i * Math.PI * 2 / SEGMENTS);
        }
    }
    private final EntityRenderDispatcher dispatcher;

    public MythicSpawnerRenderer(BlockEntityRendererProvider.Context context) {
        dispatcher = context.getEntityRenderer();
    }

    @Override
    public void render(
            MythicSpawnerBlockEntity spawner, float partialTick, PoseStack pose,
            MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (spawner.getLevel() == null) return;
        SpawnerAnimation animation = spawner.animation();
        float open = animation.openness(partialTick);
        double phase = animation.angle(partialTick);
        float time = (spawner.getLevel().getGameTime() % 24000) + partialTick;
        boolean waiting = spawner.visualMode() == SpawnerAnimation.WAITING;
        int accent = waiting ? AMBER : spawner.simulationMode() ? VIOLET : CYAN;
        VertexConsumer metal = buffers.getBuffer(METAL);
        pose.pushPose();
        pose.translate(.5F, 0, .5F);
        pose.mulPose(Axis.YP.rotationDegrees(180 - spawner.getBlockState()
                .getValue(DirectionalMachineBlock.FACING).toYRot()));
        rotor(pose, metal, 1.08F + .03F * open, phase, open,
                waiting ? AMBER : VIOLET, packedLight, false);
        rotor(pose, metal, 1.245F + 1.005F * open, -phase * 1.25,
                open, accent, packedLight, false);

        // A dim fixed indicator in stop mode, amber breathing while blocked, bright work lights in operation.
        float intensity = waiting ? .40F + .14F * (float) Math.sin(time * .10F) : open;
        if (intensity <= .01F) box(pose, metal, -.696F, .873F, -1.437F,
                .114F, .117F, .018F, 0x343B48, 1, packedLight);
        // Finish opaque geometry before obtaining a different buffer: BufferSource can end the previous batch.
        VertexConsumer energy = buffers.getBuffer(ENERGY);
        rotor(pose, energy, 1.08F + .03F * open, phase, open,
                waiting ? AMBER : VIOLET, LightTexture.FULL_BRIGHT, true);
        rotor(pose, energy, 1.245F + 1.005F * open, -phase * 1.25,
                open, accent, LightTexture.FULL_BRIGHT, true);
        if (intensity > .01F) {
            box(pose, energy, -.696F, .873F, -1.437F, .114F, .117F, .018F,
                    accent, intensity, LightTexture.FULL_BRIGHT);
            for (int x = -1; x <= 1; x += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    box(pose, energy, x * 1.125F, 2.01F, z * .960F - .273F,
                            .066F, .762F, .027F, accent, intensity, LightTexture.FULL_BRIGHT);
                }
            }
        }
        if (open > .04F) {
            if (!waiting) {
                float scanY = 1.12F + (time % 50) / 50F;
                ring(pose, energy, .68F, .66F, scanY, .014F,
                        accent, .72F * open, LightTexture.FULL_BRIGHT);
                // Six compact orbiting sparks: no world particle entities and no particle accumulation.
                for (int i = 0; i < 6; i++) {
                    float a = (float) Math.toRadians(phase * 2 + i * 60);
                    float y = 1.15F + (i / 6F + time / 100F) % 1 * .90F;
                    box(pose, energy, (float)Math.cos(a)*.68F, y, (float)Math.sin(a)*.68F,
                            .025F, .05F, .025F, accent, open, LightTexture.FULL_BRIGHT);
                }
            }
            float pulse = animation.pulse(partialTick);
            if (pulse > .01F) {
                float radius = .55F + (1 - pulse) * .57F;
                ring(pose, energy, radius, radius - .028F, 1.195F, .012F,
                        accent, pulse * open, LightTexture.FULL_BRIGHT);
            }
            renderEntity(spawner, partialTick, pose, buffers, open, phase);
        }
        pose.popPose();
    }

    private void renderEntity(MythicSpawnerBlockEntity spawner, float partialTick, PoseStack pose,
            MultiBufferSource buffers, float open, double phase) {
        Entity display = spawner.displayEntity();
        if (display == null) return;
        float largest = Math.max(display.getBbWidth(), display.getBbHeight());
        float scale = Math.min(.62F, 1.10F / Math.max(.25F, largest)) * open;
        pose.pushPose();
        pose.translate(0, 1.10F + .025F * Math.sin(Math.toRadians(phase * 2)) * open, 0);
        pose.mulPose(Axis.YP.rotationDegrees((float)(phase * .25 % 360)));
        pose.scale(scale, scale, scale);
        dispatcher.render(display, 0, 0, 0, 0, partialTick, pose, buffers, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    private static void rotor(PoseStack pose, VertexConsumer out,
            float y, double angle, float open, int accent, int light, boolean energyPass) {
        pose.pushPose();
        pose.translate(0, y, 0);
        pose.mulPose(Axis.YP.rotationDegrees((float)(angle % 360)));
        if (!energyPass) {
            ring(pose, out, .94F, .78F, 0, .10F, STEEL, 1, light);
            ring(pose, out, .96F, .79F, .055F, .018F, RIM, 1, light);
        }
        for (int i = 0; i < 8; i++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(i * 45));
            if (energyPass == (open > .01F)) {
                box(pose, out, .87F, .069F, 0, .115F, .012F, .205F,
                        energyPass ? accent : 0x343B48, energyPass ? open : 1, light);
            }
            if (!energyPass && (i & 1) != 0) box(pose, out, .97F, 0, 0, .105F, .145F, .155F, RIM, 1, light);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void ring(PoseStack pose, VertexConsumer out, float outer, float inner,
            float y, float height, int color, float alpha, int light) {
        float lo = y - height / 2, hi = y + height / 2;
        for (int i = 0; i < SEGMENTS; i++) {
            int j = i + 1;
            float ax = COS[i], az = SIN[i], bx = COS[j], bz = SIN[j];
            quad(pose,out,color,alpha,light,0,1,0,
                    outer*ax,hi,outer*az, inner*ax,hi,inner*az, inner*bx,hi,inner*bz, outer*bx,hi,outer*bz);
            quad(pose,out,color,alpha,light,0,-1,0,
                    outer*ax,lo,outer*az, outer*bx,lo,outer*bz, inner*bx,lo,inner*bz, inner*ax,lo,inner*az);
            quad(pose,out,color,alpha,light,ax,0,az,
                    outer*ax,lo,outer*az, outer*ax,hi,outer*az, outer*bx,hi,outer*bz, outer*bx,lo,outer*bz);
            quad(pose,out,color,alpha,light,-ax,0,-az,
                    inner*ax,lo,inner*az, inner*bx,lo,inner*bz, inner*bx,hi,inner*bz, inner*ax,hi,inner*az);
        }
    }

    private static void box(PoseStack p, VertexConsumer v, float x, float y, float z,
            float w, float h, float d, int color, float alpha, int light) {
        float a=x-w/2,b=x+w/2,c=y-h/2,e=y+h/2,f=z-d/2,g=z+d/2;
        quad(p,v,color,alpha,light,0,0,-1, a,c,f,a,e,f,b,e,f,b,c,f);
        quad(p,v,color,alpha,light,0,0,1, a,c,g,b,c,g,b,e,g,a,e,g);
        quad(p,v,color,alpha,light,-1,0,0, a,c,f,a,c,g,a,e,g,a,e,f);
        quad(p,v,color,alpha,light,1,0,0, b,c,f,b,e,f,b,e,g,b,c,g);
        quad(p,v,color,alpha,light,0,1,0, a,e,f,a,e,g,b,e,g,b,e,f);
        quad(p,v,color,alpha,light,0,-1,0, a,c,f,b,c,f,b,c,g,a,c,g);
    }

    private static void quad(PoseStack pose, VertexConsumer out, int color, float alpha, int light,
            float nx, float ny, float nz,
            float ax,float ay,float az, float bx,float by,float bz,
            float cx,float cy,float cz, float dx,float dy,float dz) {
        vertex(pose,out,color,alpha,light,nx,ny,nz,ax,ay,az,0,0);
        vertex(pose,out,color,alpha,light,nx,ny,nz,bx,by,bz,0,1);
        vertex(pose,out,color,alpha,light,nx,ny,nz,cx,cy,cz,1,1);
        vertex(pose,out,color,alpha,light,nx,ny,nz,dx,dy,dz,1,0);
    }

    private static void vertex(PoseStack pose, VertexConsumer out, int color, float alpha, int light,
            float nx,float ny,float nz,float x,float y,float z,float u,float v) {
        out.addVertex(pose.last(),x,y,z).setColor(color>>16&255,color>>8&255,color&255,
                Math.round(Math.clamp(alpha,0,1)*255)).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(),nx,ny,nz);
    }

    @Override
    public AABB getRenderBoundingBox(MythicSpawnerBlockEntity spawner) {
        return new AABB(spawner.getBlockPos()).inflate(1, 0, 1).expandTowards(0, 2, 0);
    }

    @Override
    public int getViewDistance() {
        return 48;
    }
}
