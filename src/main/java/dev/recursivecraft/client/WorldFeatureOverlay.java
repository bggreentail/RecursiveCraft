package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class WorldFeatureOverlay {
    private static ListTag machines=new ListTag();
    private static long received;
    public static void receive(CompoundTag tag){
        ListTag next=tag.getList("machines",Tag.TAG_COMPOUND).copy();
        var mc=Minecraft.getInstance();
        boolean ended=false;
        for(int i=0;i<machines.size();i++) {
            var old=machines.getCompound(i);boolean found=false;
            for(int j=0;j<next.size();j++) {
                var value=next.getCompound(j);
                if(old.getLong("pos")==value.getLong("pos") && old.getString("dimension").equals(value.getString("dimension"))) {found=true;break;}
            }
            ended|=!found;
        }
        if(ended)AccelerationSound.release();
        machines=next;received=System.nanoTime();}
    public static void clear(){machines.clear();}
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        var mc=Minecraft.getInstance();if(mc.level==null || mc.player==null)return;
        // Use the vanilla entity pass, also dispatched by alternate terrain renderers.
        // Its global model-view already contains the camera transform; do not apply it twice.
        var pose=event.getPoseStack();
        var camera=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();var layer=DetectorRenderTypes.THROUGH_WALL_LINES;
        var lines=buffers.getBuffer(layer);pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        if(TerminalFeaturesClient.selectingRegion() && mc.hitResult instanceof BlockHitResult hit) {
            BlockPos cursor=hit.getBlockPos(),first=TerminalFeaturesClient.firstCorner;
            float pulse=.7f+.3f*(float)Math.sin(System.nanoTime()/180_000_000.0);
            LevelRenderer.renderLineBox(pose,lines,new AABB(cursor).inflate(.008),.2f,1f,.85f,pulse);
            LevelRenderer.renderLineBox(pose,lines,new AABB(cursor).inflate(.02),.2f,1f,.85f,.4f);
            if(first!=null) {
                LevelRenderer.renderLineBox(pose,lines,new AABB(first).inflate(.015),1f,.7f,.12f,1f);
                AABB area=new AABB(Math.min(first.getX(),cursor.getX()),Math.min(first.getY(),cursor.getY()),Math.min(first.getZ(),cursor.getZ()),
                        Math.max(first.getX(),cursor.getX())+1,Math.max(first.getY(),cursor.getY())+1,Math.max(first.getZ(),cursor.getZ())+1);
                LevelRenderer.renderLineBox(pose,lines,area.inflate(.005),.2f,.85f,1f,.8f);
            }
        }
        long elapsed=(System.nanoTime()-received)/1_000_000L;
        buffers.endBatch(layer);pose.popPose();
        // 加速标签已改用 AccelerationLabelEntity + AccelerationLabelRenderer（实体渲染器，画在方块六面）。
    }
}
