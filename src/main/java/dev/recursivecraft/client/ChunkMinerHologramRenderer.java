package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.recursivecraft.content.ChunkMinerBlock;
import dev.recursivecraft.content.ChunkMinerBlockEntity;
import dev.recursivecraft.content.MachineWorkAnimation;
import dev.recursivecraft.content.SingularityAnimation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;

/** Real sampled block models spiral into a depth-writing event horizon. No world entities. */
public final class ChunkMinerHologramRenderer implements BlockEntityRenderer<ChunkMinerBlockEntity> {
    public ChunkMinerHologramRenderer(BlockEntityRendererProvider.Context ignored) {}
    @Override public void render(ChunkMinerBlockEntity miner,float partial,PoseStack pose,
            MultiBufferSource buffers,int light,int overlay) {
        if (miner.getLevel()==null) return;
        var animation=miner.workAnimation();
        float open=animation.deployment(partial);
        float phase=(float)(animation.phase(partial)%36000);
        pose.pushPose();
        pose.translate(.5,0,.5);
        pose.mulPose(Axis.YP.rotationDegrees(180-miner.getBlockState().getValue(ChunkMinerBlock.FACING).toYRot()));
        MachineWorkModels.draw(MachineWorkModels.MINER_LIGHTS,pose,buffers,LightTexture.FULL_BRIGHT,.045F+.955F*open);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees((float)((animation.phase(partial)*.22)%360)));
        MachineWorkModels.draw(MachineWorkModels.DRILL,pose,buffers,light,1);
        pose.popPose();
        var samples=miner.singularityAnimation();
        if (open>.01F) for (int i=0;i<SingularityAnimation.CAPACITY;i++) {
            if (!samples.visible(i)) continue;
            var state=Block.stateById(samples.state(i));
            if (state.isAir()) continue;
            float p=samples.progress(i,partial);
            double angle=i*2.399963+p*6.8;
            float radius=SingularityAnimation.radius(p);
            float size=SingularityAnimation.scale(p)*open;
            pose.pushPose();
            pose.translate(Math.cos(angle)*radius,1.65+.48*(1-p)*Math.sin(angle*.7),Math.sin(angle)*radius);
            pose.mulPose(Axis.YP.rotationDegrees(p*440+i*47));
            pose.mulPose(Axis.ZP.rotationDegrees(p*170));
            pose.scale(size,size,size);
            pose.translate(-.5,-.5,-.5);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state,pose,buffers,
                    LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        if (open>.01F) {
            pose.pushPose();
            pose.translate(0,1.65,0);
            MachineWorkModels.sphere(pose,buffers.getBuffer(MachineWorkModels.DARK_CORE),.40F*open);
            var energy=buffers.getBuffer(MachineWorkModels.ENERGY);
            pose.mulPose(Axis.ZP.rotationDegrees(18));
            for (int i=0;i<8;i++)
                MachineWorkModels.ring(pose,energy,(i-4)*.006F,(.43F+i*.028F)*open,
                        i<2?0xFFF1C8:i<5?0xBBA7FF:0x5E7BFF,open*(.90F-i*.085F));
            pose.mulPose(Axis.XP.rotationDegrees(72));
            MachineWorkModels.ring(pose,energy,0,.72F*open,0x82E9FF,open*.65F);
            pose.popPose();
            for (int i=0;i<20;i++) {
                double a=Math.toRadians(phase*1.7+i*18);
                float r=(.62F+.10F*(float)Math.sin(a*3))*open;
                MachineWorkModels.box(pose,energy,(float)Math.cos(a)*r,1.65F+(float)Math.sin(a*2)*.05F,
                        (float)Math.sin(a)*r,.025F,.018F,.04F,0xDAC8FF,open*.75F);
            }
        }
        if (miner.visualMode()==MachineWorkAnimation.WAITING) {
            float time=(miner.getLevel().getGameTime()%24000)+partial;
            MachineWorkModels.ring(pose,buffers.getBuffer(MachineWorkModels.ENERGY),.43F,.60F,0xFFB65A,
                    .45F+.2F*(float)Math.sin(time*.1));
        }
        pose.popPose();
    }
    @Override public AABB getRenderBoundingBox(ChunkMinerBlockEntity miner) {
        return new AABB(miner.getBlockPos()).inflate(1,0,1).expandTowards(0,2,0);
    }
    @Override public int getViewDistance() { return 48; }
}
