package dev.recursivecraft.client;

import dev.recursivecraft.network.BindingFeedbackPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

/** Centers binding feedback and startup progress above the current player status bars. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class BindingFeedbackOverlay {
    private static BindingFeedbackPayload current;
    private static Object world;
    private static long until;
    private BindingFeedbackOverlay(){}
    static void receive(BindingFeedbackPayload payload){
        var mc=Minecraft.getInstance();
        if(mc.player==null)return;
        current=payload;world=mc.level;until=Util.getMillis()+(payload.failed()?4000:3000);
        mc.getSoundManager().play(SimpleSoundInstance.forUI(
                payload.failed()?SoundEvents.VILLAGER_NO:SoundEvents.EXPERIENCE_ORB_PICKUP,
                payload.failed()?1F:1.25F,.35F));
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level!=world){current=null;until=0;world=null;}
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event){
        var mc=Minecraft.getInstance();
        boolean indexVisible=RecipeIndexProgressOverlay.visible(mc);
        if(mc.player==null||mc.options.hideGui)return;
        boolean bindingVisible=current!=null&&mc.level==world&&Util.getMillis()<until&&mc.screen==null;
        if(!bindingVisible&&!indexVisible)return;
        var g=event.getGuiGraphics();
        g.flush();g.pose().pushPose();g.pose().translate(0,0,2000);
        int bottom=BindingHudUi.hudBottom(g.guiHeight(),mc.gui.leftHeight,mc.gui.rightHeight);
        int indexHeight=indexVisible?BindingHudUi.indexHeight(bottom,bindingVisible):0;
        if(bindingVisible){
            var box=BindingHudUi.binding(g,mc.font,g.guiWidth(),bottom,BindingHudUi.bindingRows(bottom,indexHeight),
                    current.title().getString(),current.location().getString(),current.detail().getString(),current.failed());
            bottom=box.y()-BindingHudUi.GAP;
        }
        if(indexVisible)RecipeIndexProgressOverlay.draw(g,mc,bottom,indexHeight);
        g.flush();g.pose().popPose();
    }
}
