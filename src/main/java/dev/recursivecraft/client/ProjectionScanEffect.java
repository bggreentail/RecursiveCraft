package dev.recursivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.recursivecraft.network.ProjectionPayloads;
import java.util.ArrayDeque;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Short white x-ray pulses follow the authoritative breadth-first scan wave. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class ProjectionScanEffect {
    private record Pulse(BlockPos pos,long started) {}
    private static final ArrayDeque<Pulse> PULSES=new ArrayDeque<>();
    private static final int MAX_PULSES=4608;
    private static final long DURATION=420;
    private ProjectionScanEffect() {}
    static void clear(){PULSES.clear();}
    static void receive(ProjectionPayloads.ScanProgress p){
        if(!ProjectionClientState.scanning)return;
        ProjectionClientState.scanBusy=p.active();ProjectionClientState.scanCompleted=p.completed();ProjectionClientState.scanTotal=p.total();
        long now=Util.getMillis();int n=0;
        for(long packed:p.positions()){
            if(PULSES.size()>=MAX_PULSES)PULSES.removeFirst();
            PULSES.addLast(new Pulse(BlockPos.of(packed),now+(n++*40L)/Math.max(1,p.positions().size())));
        }
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS||PULSES.isEmpty())return;
        long now=Util.getMillis();while(!PULSES.isEmpty()&&now-PULSES.getFirst().started()>DURATION)PULSES.removeFirst();
        if(PULSES.isEmpty())return;
        var pose=event.getPoseStack();var cam=event.getCamera().getPosition();pose.pushPose();pose.translate(-cam.x,-cam.y,-cam.z);
        RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.disableCull();RenderSystem.disableDepthTest();RenderSystem.depthMask(false);RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var builder=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        for(var pulse:PULSES){
            float t=(now-pulse.started())/(float)DURATION;if(t<0||t>=1)continue;
            // Fade to white, briefly release, flash once, then restore the untouched world block.
            float alpha=t<.55f?t/.55f*.8f:t<.68f?.2f:t<.8f?1f:(1-t)/.2f;
            RegionRenderer.faces(builder,pose.last().pose(),new AABB(pulse.pos()).inflate(.003),0xFFFFFFFF,alpha);
        }
        var mesh=builder.build();if(mesh!=null)BufferUploader.drawWithShader(mesh);
        RenderSystem.depthMask(true);RenderSystem.enableDepthTest();RenderSystem.enableCull();RenderSystem.disableBlend();pose.popPose();
    }
}
