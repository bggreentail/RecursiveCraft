package dev.recursivecraft.client;

import dev.recursivecraft.ui.RegionSettingsLayout;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Current AE drawing shared by magnetic, acceleration and mining settings. */
final class RegionSettingsUi {
    private RegionSettingsUi() {}
    static void header(GuiGraphics g,Font font,int x,int y,int width,String title,String type,String name,String meta) {
        int left=x+RegionSettingsLayout.SIDE,right=x+RegionSettingsLayout.right(width);
        JoinedUpgradeSidecar.drawText(g,title,left,y+RegionSettingsLayout.TITLE_Y,AeUi.TEXT);
        JoinedUpgradeSidecar.drawText(g,type,right-font.width(type),y+RegionSettingsLayout.TITLE_Y,AeUi.MUTED);
        g.fill(left,y+RegionSettingsLayout.DIVIDER_Y,right,y+RegionSettingsLayout.DIVIDER_Y+1,AeUi.HILITE);
        int available=right-left;
        JoinedUpgradeSidecar.drawText(g,font.plainSubstrByWidth(name,available),left,y+RegionSettingsLayout.NAME_Y,AeUi.TEXT);
        JoinedUpgradeSidecar.drawText(g,font.plainSubstrByWidth(meta,available),left,y+RegionSettingsLayout.META_Y,AeUi.MUTED);
    }
    static void value(GuiGraphics g,int x,int y,int width,boolean tool,double progress,int tickIntervals,boolean hover,boolean focused) {
        var field=RegionSettingsLayout.field(width,tool);
        AeUi.textFieldFrame(g,x+field.x(),y+field.y(),field.width(),field.height(),focused);
        int trackX=x+RegionSettingsLayout.SIDE,trackY=y+RegionSettingsLayout.TRACK_Y;
        int trackWidth=RegionSettingsLayout.trackWidth(width,tool);
        AeUi.wellFrame(g,trackX,trackY,trackWidth,5);
        int thumb=AeScaleSlider.thumb(trackX,trackWidth,progress);
        g.fill(trackX+1,trackY+1,thumb+AeUi.SLIDER_KNOB_WIDTH/2,trackY+4,AeUi.ACCENT);
        if(tickIntervals>0)AeScaleSlider.ticks(g,trackX,trackY,trackWidth,tickIntervals);
        AeUi.sliderKnob(g,thumb,AeScaleSlider.knobY(trackY,5),hover,true);
    }
    static boolean informationTooltip(GuiGraphics g,Font font,int width,String name,String meta,
                                      double localX,double localY,int mouseX,int mouseY) {
        int available=width-2*RegionSettingsLayout.SIDE;
        for(int row=0;row<2;row++) {
            String text=row==0?name:meta;
            int y=row==0?RegionSettingsLayout.NAME_Y:RegionSettingsLayout.META_Y;
            if(font.width(text)>available && new RegionSettingsLayout.Rect(RegionSettingsLayout.SIDE,y,available,10).contains(localX,localY)) {
                g.renderTooltip(font,Component.literal(text),mouseX,mouseY);
                return true;
            }
        }
        return false;
    }
}
