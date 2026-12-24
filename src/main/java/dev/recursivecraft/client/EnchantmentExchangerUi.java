package dev.recursivecraft.client;

import dev.recursivecraft.content.EnchantmentExchangerLayout;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Actual machine paint methods used by the container and offline renderer. */
final class EnchantmentExchangerUi {
    static void frame(GuiGraphics g, EnchantmentExchangerLayout l,int x,int y) {
        AeUi.panel(g,x,y,l.width(),l.mainHeight());var rail=l.helpRail();
        AeUi.sideTab(g,x+rail.x(),y+rail.y(),rail.width(),rail.height(),true);
        var bag=l.backpack();AeUi.panel(g,x+bag.x(),y+bag.y(),bag.width(),bag.height());
        var first=l.player(0);
        MachineSlots.player(g,x+first.x(),y+first.y(),y+l.player(27).y());
        var slot=l.equipment();MachineSlots.single(g,x+slot.x(),y+slot.y());
        var list=l.list();AeUi.wellFrame(g,x+list.x(),y+list.y(),list.width(),list.height());
        var pending=l.pending();AeUi.wellFrame(g,x+pending.x(),y+pending.y(),pending.width(),pending.height());
    }
    static void row(GuiGraphics g,Font font,EnchantmentExchangerLayout.Rect r,int x,int y,
                    String title,String detail,boolean selected,int detailColor,boolean item) {
        int rx=x+r.x(),ry=y+r.y();
        if(selected)g.fill(rx,ry,rx+r.width(),ry+r.height(),0xFFA6C5CF);
        int inset=item?22:5;
        g.drawString(font,font.plainSubstrByWidth(title,r.width()-inset-3),rx+inset,ry+2,AeUi.TEXT,false);
        g.drawString(font,font.plainSubstrByWidth(detail,r.width()-inset-3),rx+inset,ry+11,detailColor,false);
    }
    static void editor(GuiGraphics g,Font font,EnchantmentExchangerLayout l,int x,int y,String title,String level,int color) {
        int available=l.rightWidth()-26,levelWidth=font.width(level);
        g.drawString(font,font.plainSubstrByWidth(title,available-(level.isEmpty()?0:levelWidth+6)),x+l.rightX(),y+l.search().y()+4,color,false);
        if(!level.isEmpty())g.drawString(font,level,x+l.rightX()+available-levelWidth,y+l.search().y()+4,AeUi.MUTED,false);
    }
    static void enchantment(GuiGraphics g,Font font,EnchantmentExchangerLayout.Rect r,int x,int y,
            String id,String name,String points,String detail,boolean selected,int color,boolean remove,boolean hoverRemove) {
        int rx=x+r.x(),ry=y+r.y();
        if(selected)g.fill(rx,ry,rx+r.width(),ry+r.height(),0xFFA6C5CF);
        var text=EnchantmentRowLayout.fit(r.width(),font.width(name),font.width(points),remove);
        EnchantmentIcons.draw(g,id,rx+3,ry+2);
        g.drawString(font,font.plainSubstrByWidth(name,text.nameWidth()),rx+text.textX(),ry+2,remove?color:AeUi.TEXT,false);
        g.drawString(font,font.plainSubstrByWidth(points,text.pointsWidth()),rx+text.pointsX(),ry+2,AeUi.MUTED,false);
        g.drawString(font,font.plainSubstrByWidth(detail,r.width()-text.textX()-3-(remove?24:0)),rx+text.textX(),ry+11,color,false);
        if(remove)ProjectionUi.drawButton(g,rx+r.width()-18,ry+1,18,18,"-",hoverRemove,true);
    }
    static void headings(GuiGraphics g,Font font,EnchantmentExchangerLayout l,int x,int y,String left,String right,String amount,int color) {
        var a=l.listHeading();var b=l.pendingHeading();int amountWidth=font.width(amount);
        g.drawString(font,font.plainSubstrByWidth(left,a.width()),x+a.x(),y+a.y()+3,AeUi.MUTED,false);
        g.drawString(font,font.plainSubstrByWidth(right,Math.max(0,b.width()-amountWidth-6)),x+b.x(),y+b.y()+3,AeUi.MUTED,false);
        g.drawString(font,amount,x+b.x()+b.width()-amountWidth,y+b.y()+3,color,false);
    }
    static void experience(GuiGraphics g,EnchantmentExchangerLayout l,int x,int y,long ae,long player) {
        var r=l.experience();int totalWidth=r.width()-2;
        double sum=(double)Math.max(0,ae)+Math.max(0,player);
        int split=sum<=0?0:(int)(totalWidth*Math.max(0,ae)/sum);
        g.fill(x+r.x(),y+r.y(),x+r.x()+r.width(),y+r.y()+r.height(),AeUi.SHADOW);
        g.fill(x+r.x()+1,y+r.y()+1,x+r.x()+r.width()-1,y+r.y()+r.height()-1,sum<=0?AeUi.FACE:0xFFFFB51C);
        if(split>0)g.fill(x+r.x()+1,y+r.y()+1,x+r.x()+1+split,y+r.y()+r.height()-1,AeUi.ACCENT);
    }
}
