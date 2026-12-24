package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Renders copy selection, the transformed hologram and scale-up placement animations. */
public final class ProjectionGhostRenderer {
    private static final RenderType GHOST = RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS);

    private ProjectionGhostRenderer() {
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        renderGhost(event, mc);
        renderAnimations(event, mc, ProjectionClientState.activeAnimations());
    }

    private static SchematicMesh mesh;
    public static void release(){if(mesh!=null)mesh.close();mesh=null;}
    private static void renderGhost(RenderLevelStageEvent event,Minecraft mc) {
        var schematic=ProjectionClientState.ghostSchematic;
        if(schematic==null){release();return;}
        if(mesh==null||mesh.schematic!=schematic){
            release();mesh=new SchematicMesh(schematic,index->{int x=index%schematic.width(),z=index/schematic.width()%schematic.length(),y=index/(schematic.width()*schematic.length());return ProjectionClientState.isMissingBlock(x,y,z);});
        }
        mesh.advance();
        BlockHitResult hit = ProjectionTargeting.hit(mc);
        if(hit==null)return;
        BlockPos anchor=ProjectionClientState.resolveAnchor(hit);var camera=event.getCamera().getPosition();var pose=event.getPoseStack();
        pose.pushPose();pose.translate(anchor.getX()-camera.x,anchor.getY()-camera.y,anchor.getZ()-camera.z);
        mesh.draw(pose,!ProjectionClientState.ghostClearPreview,bounds->event.getFrustum().isVisible(bounds.move(anchor)));
        var buffers=mc.renderBuffers().bufferSource();var lines=buffers.getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(pose,lines,new AABB(0,0,0,schematic.width(),schematic.height(),schematic.length()),.35f,.9f,1f,.5f);
        buffers.endBatch(RenderType.lines());pose.popPose();
    }

    private static void renderAnimations(
            RenderLevelStageEvent event, Minecraft mc, List<ProjectionClientState.AnimatedBlock> animations) {
        if (animations.isEmpty()) return;
        var cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        long now = Util.getMillis();
        for (ProjectionClientState.AnimatedBlock animation : animations) {
            float progress = animation.progress(now);
            float eased = 1.0F - (float) Math.pow(1.0F - progress, 3);
            float scale = animation.reverse() ? Math.max(0.02F, 1.0F - eased)
                    : 0.08F + 0.92F * eased;
            BlockPos pos = animation.pos();
            pose.pushPose();
            pose.translate(pos.getX() - cam.x + 0.5, pos.getY() - cam.y + 0.5,
                    pos.getZ() - cam.z + 0.5);
            pose.scale(scale, scale, scale);
            pose.translate(-0.5, -0.5, -0.5);
            mc.getBlockRenderer().renderSingleBlock(
                    animation.state(), pose, buffers, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        buffers.endBatch();
    }

    private static AABB inclusiveBounds(BlockPos a, BlockPos b) {
        return new AABB(
                Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1.0, Math.max(a.getY(), b.getY()) + 1.0,
                Math.max(a.getZ(), b.getZ()) + 1.0);
    }

}
