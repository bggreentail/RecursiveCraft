package dev.recursivecraft.client;

import dev.recursivecraft.network.ProjectionPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

/** Server-authoritative progress persists after the placement ghost has closed. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class ProjectionBuildOverlay {
    private static ProjectionPayloads.BuildProgress progress;
    static void receive(ProjectionPayloads.BuildProgress value){progress=value;}
    static boolean active(){return progress!=null&&progress.active()&&progress.total()>0;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){progress=null;}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void hud(RenderGuiEvent.Post e){if(Minecraft.getInstance().screen==null)render(e.getGuiGraphics());}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void screen(ScreenEvent.Render.Post e){render(e.getGuiGraphics());}
    private static void render(GuiGraphics g){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.options.hideGui||!active())return;
        int width=Math.min(360,g.guiWidth()-16),x=(g.guiWidth()-width)/2,y=g.guiHeight()-44-34;
        int percent=(int)Math.min(99,100d*progress.completed()/progress.total());
        g.flush();g.pose().pushPose();g.pose().translate(0,0,9000);
        AeUi.hintPanel(g,x,y,width,34,AeUi.ACCENT);
        String label=mc.font.plainSubstrByWidth(progress.name(),Math.max(20,width-65));
        JoinedUpgradeSidecar.drawText(g,label,x+16,y+6,AeUi.TEXT);
        String amount=percent+"%";JoinedUpgradeSidecar.drawText(g,amount,x+width-8-mc.font.width(amount),y+6,AeUi.TEXT);
        g.fill(x+8,y+22,x+width-8,y+28,AeUi.EDGE);
        g.fill(x+9,y+23,x+width-9,y+27,AeUi.SUNK);
        g.fill(x+9,y+23,x+9+(int)((width-18)*Math.min(.99,(double)progress.completed()/progress.total())),y+27,AeUi.ACCENT);
        g.flush();g.pose().popPose();
    }
}
