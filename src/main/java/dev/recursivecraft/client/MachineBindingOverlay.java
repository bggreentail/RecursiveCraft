package dev.recursivecraft.client;

import dev.recursivecraft.content.ModContent;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Connector target and Ctrl chain preview; same bounded adjacency as the server. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class MachineBindingOverlay {
    private static Object world;
    private static BlockPos target;
    private static boolean control;
    private static long checkedAt;
    private static List<BlockPos> targets=List.of();
    private MachineBindingOverlay(){}

    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(MossBusLinkClient.capturing())return;
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)return;
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null||mc.screen!=null||mc.options.hideGui
                ||!(mc.hitResult instanceof BlockHitResult hit)
                ||(!mc.player.getMainHandItem().is(ModContent.NETWORK_LINKER.get())
                    &&!mc.player.getOffhandItem().is(ModContent.NETWORK_LINKER.get())))return;
        var pos=hit.getBlockPos().immutable();
        boolean ctrl=Screen.hasControlDown();long now=System.currentTimeMillis();
        if(world!=mc.level||!pos.equals(target)||control!=ctrl||now-checkedAt>200){
            world=mc.level;target=pos;control=ctrl;checkedAt=now;
            targets=RecursiveCraftClient.canBindAt(pos)
                    ?ctrl&&mc.level.getBlockEntity(pos)!=null?connected(mc,pos):List.of(pos):List.of();
        }
        if(targets.isEmpty())return;
        var camera=event.getCamera().getPosition();var pose=event.getPoseStack();
        var buffers=mc.renderBuffers().bufferSource();
        var lines=buffers.getBuffer(DetectorRenderTypes.THROUGH_WALL_LINES);
        pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        float pulse=.78F+.16F*(float)Math.sin(now/150.0);
        for(var block:targets){
            var box=new AABB(block).inflate(.018);
            if(ctrl)LevelRenderer.renderLineBox(pose,lines,box,1F,.62F,.12F,pulse);
            else LevelRenderer.renderLineBox(pose,lines,box,1F,.91F,.25F,pulse);
        }
        pose.popPose();buffers.endBatch(DetectorRenderTypes.THROUGH_WALL_LINES);
    }

    private static List<BlockPos> connected(Minecraft mc,BlockPos origin){
        var block=mc.level.getBlockState(origin).getBlock();
        var queue=new ArrayDeque<BlockPos>();var visited=new HashSet<BlockPos>();
        var result=new ArrayList<BlockPos>();queue.add(origin);visited.add(origin);
        while(!queue.isEmpty()&&result.size()<64){
            var pos=queue.removeFirst();
            if(!mc.level.hasChunkAt(pos)||!mc.level.getBlockState(pos).is(block)
                    ||mc.player.blockPosition().distSqr(pos)>64.0)continue;
            result.add(pos);
            for(var dir:Direction.values()){
                var next=pos.relative(dir).immutable();
                if(visited.size()<384&&visited.add(next))queue.addLast(next);
            }
        }
        return result;
    }
}
