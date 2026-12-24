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
public final class MiningProgressOverlay {
    private static dev.recursivecraft.network.MiningProgressPayload progress;
    static void receive(dev.recursivecraft.network.MiningProgressPayload value){progress=value;}
    static boolean active(){return progress!=null&&progress.active()&&progress.total()>0;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){progress=null;}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void hud(RenderGuiEvent.Post e){if(Minecraft.getInstance().screen==null)render(e.getGuiGraphics());}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void screen(ScreenEvent.Render.Post e){render(e.getGuiGraphics());}
    private static void render(GuiGraphics g){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.options.hideGui||!active())return;
        int noticeAt=progress.name().indexOf(" · 存在液体滞留 ");
        String name=noticeAt<0?progress.name():progress.name().substring(0,noticeAt);
        String notice=noticeAt<0?"":progress.name().substring(noticeAt+3);
        int height=notice.isEmpty()?34:48;
        int width=Math.min(360,g.guiWidth()-16),x=(g.guiWidth()-width)/2,y=g.guiHeight()-44-height-(ProjectionBuildOverlay.active()?38:0);
        double cap=name.endsWith(" · 已完成")?1:.99;
        double ratio=Math.max(0,Math.min(cap,(double)progress.completed()/progress.total()));
        int percent=(int)(100*ratio);
        g.flush();g.pose().pushPose();g.pose().translate(0,0,9000);
        AeUi.hintPanel(g,x,y,width,height,AeUi.ACCENT);
        String label=mc.font.plainSubstrByWidth(name,Math.max(20,width-65));
        JoinedUpgradeSidecar.drawText(g,label,x+16,y+6,AeUi.TEXT);
        String amount=percent+"%";JoinedUpgradeSidecar.drawText(g,amount,x+width-8-mc.font.width(amount),y+6,AeUi.TEXT);
        if(!notice.isEmpty())JoinedUpgradeSidecar.drawText(g,mc.font.plainSubstrByWidth(notice,width-24),x+16,y+20,AeUi.MUTED);
        int barY=y+height-12;
        g.fill(x+8,barY,x+width-8,barY+6,AeUi.EDGE);
        g.fill(x+9,barY+1,x+width-9,barY+5,AeUi.SUNK);
        g.fill(x+9,barY+1,x+9+(int)((width-18)*ratio),barY+5,AeUi.ACCENT);
        g.flush();g.pose().popPose();
    }
}
