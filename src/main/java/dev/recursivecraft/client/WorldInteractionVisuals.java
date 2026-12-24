package dev.recursivecraft.client;

import com.mojang.math.Axis;
import dev.recursivecraft.network.WorldInteractionVisualPayload;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class WorldInteractionVisuals {
    private record Visual(WorldInteractionVisualPayload payload,long expires){}
    private static final Map<net.minecraft.core.BlockPos,Visual> visuals=new LinkedHashMap<>();
    public static void receive(WorldInteractionVisualPayload p){var mc=Minecraft.getInstance();if(mc.level==null)return;visuals.put(p.position(),new Visual(p,mc.level.getGameTime()+30));while(visuals.size()>16)visuals.remove(visuals.keySet().iterator().next());}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){visuals.clear();}
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;var mc=Minecraft.getInstance();if(mc.level==null)return;
        long now=mc.level.getGameTime();visuals.values().removeIf(v->v.expires<now);var pose=e.getPoseStack();var camera=e.getCamera().getPosition();var buffers=mc.renderBuffers().bufferSource();
        for(var visual:visuals.values()){
            var p=visual.payload;var center=p.position().getCenter();if(center.distanceToSqr(camera)>4096)continue;
            int count=p.stacks().size();float time=now+e.getPartialTick().getGameTimeDeltaPartialTick(false);
            for(int i=0;i<count;i++){
                double angle=2*Math.PI*i/Math.max(1,count),radius=count==1?0:.34;
                pose.pushPose();pose.translate(center.x-camera.x+Math.cos(angle)*radius,center.y-camera.y+.08*Math.sin(time*.1+i),center.z-camera.z+Math.sin(angle)*radius);
                pose.mulPose(Axis.YP.rotationDegrees(time*3+i*30));pose.scale(.4f,.4f,.4f);
                mc.getItemRenderer().renderStatic(p.stacks().get(i),ItemDisplayContext.FIXED,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY,pose,buffers,mc.level,i);pose.popPose();
            }
        }
    }
}
