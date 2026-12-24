package dev.recursivecraft.client;

import dev.recursivecraft.search.SearchDrawerLayout;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Production drawing also used by the offline renderer. Item models are drawn by the host layer. */
public final class SearchDrawerUi {
    private SearchDrawerUi(){}
    public static void frame(GuiGraphics g,Font font,SearchDrawerLayout l,String title){
        if(l.height()<18)return;AeUi.panel(g,l.x(),l.y(),l.width(),l.height());
        text(g,font,title,l.x()+6,l.y()+5,l.width()-12,AeUi.TEXT);
    }
    public static void chip(GuiGraphics g,Font font,SearchDrawerLayout.Rect r,String label,boolean hover){
        chip(g,font,r,label,hover,null);
    }
    public static void chip(GuiGraphics g,Font font,SearchDrawerLayout.Rect r,String label,boolean hover,SearchIndicator indicator){
        AeUi.button(g,r.x(),r.y(),r.width(),r.height(),hover);
        int inset=indicator==null?0:14;if(indicator!=null)indicator.draw(g,r.x()+4,r.y()+4);
        text(g,font,label,r.x()+5+inset,r.y()+4,r.width()-22-inset,AeUi.TEXT);
        g.drawString(font,"×",r.x()+r.width()-12,r.y()+4,AeUi.TEXT,false);
    }
    public static void preview(GuiGraphics g,Font font,SearchDrawerLayout.Rect r,String label){
        g.fill(r.x(),r.y(),r.x()+r.width(),r.y()+r.height(),AeUi.CARD);
        text(g,font,label,r.x()+5,r.y()+4,r.width()-10,AeUi.MUTED);
    }
    public static void row(GuiGraphics g,Font font,SearchDrawerLayout.Rect r,String label,String description,String source,String count,boolean selected){
        row(g,font,r,label,description,source,count,selected,null);
    }
    public static void row(GuiGraphics g,Font font,SearchDrawerLayout.Rect r,String label,String description,String source,String count,boolean selected,SearchIndicator indicator){
        if(r.width()<16)return;
        g.fill(r.x(),r.y(),r.x()+r.width(),r.y()+r.height(),selected?AeUi.ACCENT:AeUi.CARD);
        int icons=iconCount(r.width())*18;
        int inset=indicator==null?0:14;if(indicator!=null)indicator.draw(g,r.x()+4,r.y()+2);
        text(g,font,label,r.x()+4+inset,r.y()+3,Math.max(0,r.width()-font.width(count)-12-inset),AeUi.TEXT);
        g.drawString(font,count,r.x()+r.width()-font.width(count)-4,r.y()+3,AeUi.TEXT,false);
        text(g,font,description,r.x()+4,r.y()+15,r.width()-8-icons,AeUi.MUTED);
        text(g,font,source,r.x()+4,r.y()+27,r.width()-8-icons,AeUi.MUTED);
    }
    public static int iconCount(int width){return width>220?3:width>=130?1:0;}
    private static void text(GuiGraphics g,Font f,String s,int x,int y,int w,int color){
        if(w<=0||s.isBlank())return;
        String value=f.width(s)>w?f.plainSubstrByWidth(s,Math.max(0,w-f.width("…")))+"…":s;
        g.drawString(f,EnhancedSearchSyntax.styled(value),x,y,color,false);
    }
}
