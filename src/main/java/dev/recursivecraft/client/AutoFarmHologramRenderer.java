package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.recursivecraft.content.AutoFarmBlockEntity;
import dev.recursivecraft.content.DirectionalMachineBlock;
import dev.recursivecraft.content.FarmBedLayout;
import dev.recursivecraft.content.MachineWorkAnimation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;

/** Each substrate displays its own server-resolved plant, never a random representative crop. */
public final class AutoFarmHologramRenderer implements BlockEntityRenderer<AutoFarmBlockEntity> {
    public AutoFarmHologramRenderer(BlockEntityRendererProvider.Context ignored) {}
    @Override public void render(AutoFarmBlockEntity farm,float partial,PoseStack pose,
            MultiBufferSource buffers,int light,int overlay) {
        if (farm.getLevel()==null) return;
        var animation=farm.workAnimation();
        float open=animation.deployment(partial),carriage=animation.carriageX(partial);
        boolean active=farm.visualMode()==MachineWorkAnimation.ACTIVE;
        pose.pushPose();
        pose.translate(.5,0,.5);
        pose.mulPose(Axis.YP.rotationDegrees(180-farm.getBlockState().getValue(DirectionalMachineBlock.FACING).toYRot()));
        MachineWorkModels.draw(MachineWorkModels.FARM_LIGHTS,pose,buffers,LightTexture.FULL_BRIGHT,.06F+.94F*open);
        pose.pushPose();
        pose.translate(carriage,0,0);
        MachineWorkModels.draw(MachineWorkModels.FARM_HEAD,pose,buffers,light,1);
        MachineWorkModels.draw(MachineWorkModels.FARM_HEAD_LIGHTS,pose,buffers,LightTexture.FULL_BRIGHT,.06F+.94F*open);
        pose.popPose();
        for (int slot=0;slot<AutoFarmBlockEntity.SEED_SLOTS;slot++) {
            var state=farm.bedState(slot);
            var seed=farm.bedSeed(slot);
            if (seed.isEmpty()) continue;
            pose.pushPose();
            pose.translate(FarmBedLayout.x(slot),1.10,FarmBedLayout.z(slot));
            if (!state.isAir() && state.getRenderShape()==RenderShape.MODEL) {
                pose.scale(.31F,.31F*(.45F+.55F*farm.bedGrowth(slot,partial)),.31F);
                pose.translate(-.5,0,-.5);
                Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state,pose,buffers,light,OverlayTexture.NO_OVERLAY);
            } else {
                float size=.18F+.10F*farm.bedGrowth(slot,partial);
                pose.translate(0,.06,0);
                pose.scale(size,size,size);
                Minecraft.getInstance().getItemRenderer().renderStatic(seed,ItemDisplayContext.GROUND,
                        light,OverlayTexture.NO_OVERLAY,pose,buffers,farm.getLevel(),slot);
            }
            pose.popPose();
        }
        var energy=buffers.getBuffer(MachineWorkModels.ENERGY);
        float time=(farm.getLevel().getGameTime()%24000)+partial;
        if (farm.visualMode()==MachineWorkAnimation.WAITING)
            MachineWorkModels.box(pose,energy,0,.714F,-1.454F,.25F,.04F,.008F,0xFFB65A,.55F+.20F*(float)Math.sin(time*.10));
        if (active && open>.01F) for (int i=0;i<8;i++) {
            float fall=(time/20F+i/8F)%1;
            float targetZ=-.72F+(i%4)*.41F;
            MachineWorkModels.box(pose,energy,carriage+(i%2==0?-.055F:.055F)*fall,
                    2.34F-1.24F*fall,.51F+(targetZ-.51F)*fall,.018F,.065F,.018F,0x8DE2F2,open*(1-fall)*.75F);
        }
        float pulse=animation.pulse(partial)*open;
        if (pulse>.01F) MachineWorkModels.ring(pose,energy,1.12F,.23F+.73F*(1-animation.pulse(partial)),0x97FFC3,pulse);
        pose.popPose();
    }
    @Override public AABB getRenderBoundingBox(AutoFarmBlockEntity farm) {
        return new AABB(farm.getBlockPos()).inflate(1,0,1).expandTowards(0,2,0);
    }
    @Override public int getViewDistance() { return 48; }
}
