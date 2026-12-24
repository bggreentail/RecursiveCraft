package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Stateless production drawing, also run by the offline renderer. */
public final class ReplenishmentUi {
    public record Row(boolean occupied,boolean enabled,String low,String target,double progress) {}
    private ReplenishmentUi() {}
    static void text(GuiGraphics g,String value,int x,int y,int width){JoinedUpgradeSidecar.drawText(g,Minecraft.getInstance().font.plainSubstrByWidth(value,width),x,y,AeUi.TEXT);}
    public static void draw(GuiGraphics g,int mx,int my,int selected,boolean editingLow,boolean editing,Row[] rows,boolean editable,String state,int capacity,int scroll) {
        var currentHeader=ReplenishmentLayout.current(0);var targetHeader=ReplenishmentLayout.field(0);
        text(g,"请求器",8,38,44);text(g,"最低水位线",currentHeader.x(),38,currentHeader.w());text(g,"目标量",targetHeader.x(),38,targetHeader.w());
        for(int i=0;i<ReplenishmentLayout.ROWS;i++) {
            Row data=rows[i];var item=ReplenishmentLayout.item(i);
            AeUi.textFieldFrame(g,item.x(),item.y(),item.w(),item.h(),i==selected);
            var c=ReplenishmentLayout.current(i);var t=ReplenishmentLayout.field(i);
            AeUi.textFieldFrame(g,c.x(),c.y(),c.w(),c.h(),i==selected&&editingLow);
            AeUi.textFieldFrame(g,t.x(),t.y(),t.w(),t.h(),i==selected&&editing);
            if(data.occupied()) {
                var toggle=ReplenishmentLayout.toggle(i);AeUi.toggle(g,toggle.x(),toggle.y(),data.enabled(),editable&&toggle.contains(mx,my));
                if(i!=selected)text(g,data.low(),c.x()+4,ReplenishmentLayout.textY(c),c.w()-8);
                if(i!=selected)text(g,data.target(),t.x()+4,ReplenishmentLayout.textY(t),t.w()-8);
                button(g,ReplenishmentLayout.plan(i),"规划",mx,my,editable);
                var p=ReplenishmentLayout.progress(i);g.fill(p.x(),p.y(),p.x()+p.w(),p.y()+p.h(),AeUi.SHADOW);
                int filled=(int)(p.w()*Math.clamp(data.progress(),0.0,1.0));
                if(filled>0)g.fill(p.x(),p.y(),p.x()+filled,p.y()+p.h(),data.enabled()?0xFF62A674:AeUi.FACE);
            }
        }
        var track=ReplenishmentLayout.scrollbar();AeUi.textFieldFrame(g,track.x(),track.y(),track.w(),track.h(),false);
        var thumb=ReplenishmentLayout.thumb(capacity,scroll);AeUi.button(g,thumb.x(),thumb.y(),thumb.w(),thumb.h(),thumb.contains(mx,my));
        var status=ReplenishmentLayout.status();text(g,state,status.x(),ReplenishmentLayout.textY(status),status.w());
        var help=ReplenishmentLayout.help();JoinedUpgradeSidecar.helpButton(g,help.x(),help.y(),help.contains(mx,my));
    }
    private static void button(GuiGraphics g,ReplenishmentLayout.Box r,String label,int mx,int my,boolean active) {
        ProjectionUi.drawButton(g,r.x(),r.y(),r.w(),r.h(),label,r.contains(mx,my),active);
    }
}
