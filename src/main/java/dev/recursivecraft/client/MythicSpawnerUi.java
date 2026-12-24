package dev.recursivecraft.client;

import dev.recursivecraft.content.SpawnerLayout;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Actual drawing primitives used by the screen and the headless UI fixture. */
public final class MythicSpawnerUi {
    private MythicSpawnerUi() { }
    public static void frame(GuiGraphics g,Font font,SpawnerLayout l,int x,int y,
            boolean running,boolean network,boolean hoverRun) {
        var left=l.leftPanel();var p=l.rightPanel();var backpack=l.backpack();
        AeUi.panel(g,x+left.x(),y,left.width(),left.height());AeUi.panel(g,x+p.x(),y,p.width(),p.height());
        AeUi.panel(g,x+backpack.x(),y+backpack.y(),backpack.width(),backpack.height());
        if(!l.inlineRails())AeUi.sideTab(g,x,y,30,34,true);
        if(!l.inlineRails())g.drawString(font,font.plainSubstrByWidth("ME 刷怪笼",left.width()-36),x+left.x()+28,y+12,AeUi.TEXT,false);
        g.drawString(font,"属性",x+p.x()+8,y+12,AeUi.TEXT,false);
        String run="启用";int rx=p.x()+p.width()-72;
        g.drawString(font,run,x+rx,y+12,AeUi.TEXT,false);
        AeUi.toggle(g,x+rx+font.width(run)+8,y+10,running,hoverRun);
        g.fill(x+p.x()+p.width()-11,y+13,x+p.x()+p.width()-7,y+17,network?AeUi.GREEN:AeUi.RED);
        g.fill(x+p.x()+8,y+26,x+p.x()+p.width()-8,y+27,AeUi.HILITE);
        g.fill(x+left.x()+8,y+26,x+left.x()+left.width()-8,y+27,AeUi.HILITE);
        var cycle=l.cycleStatus();int separator=cycle.y()-(l.inlineRails()?1:4);g.fill(x+left.x()+8,y+separator,x+left.x()+left.width()-8,y+separator+1,AeUi.HILITE);
        g.drawString(font,"物品栏",x+backpack.x()+9,y+backpack.y()+8,AeUi.MUTED,false);
    }
    public static SpawnerLayout.Rect toggleHit(Font font,String label,int x,int labelY) {
        return new SpawnerLayout.Rect(x+font.width(label)+7,labelY-3,25,16);
    }
    public static void toggle(GuiGraphics g,Font font,String label,int x,int y,boolean on,boolean hover) {
        g.drawString(font,label,x,y,AeUi.TEXT,false);AeUi.toggle(g,x+font.width(label)+8,y-2,on,hover);
    }
    public static void attribute(GuiGraphics g,Font font,SpawnerLayout l,int x,int y,int row,
            String label,boolean flag,boolean on,float fraction,float actual,boolean pending,boolean hover) {
        var r=l.attributeRow(row);var s=l.slider(row);
        g.pose().pushPose();g.pose().translate(l.attributeLabelShiftX(row),l.attributeLabelShiftY(row),0);
        g.drawString(font,font.plainSubstrByWidth(label,flag?r.width()-27:l.compactAttributes()?r.width()-l.value(row).width()-4:54),x+r.x(),y+r.y()+l.attributeLabelOffset(row),
                pending?0xFF8B65A5:AeUi.TEXT,false);
        g.pose().popPose();
        if(flag) {
            var t=l.attributeToggle(row);AeUi.toggle(g,x+t.x(),y+t.y(),on,hover);return;
        }
        if(!l.numericSliders())return;
        int ty=y+s.y()+6;
        g.fill(x+s.x(),ty,x+s.x()+s.width(),ty+4,AeUi.SHADOW);
        g.fill(x+s.x()+1,ty+1,x+s.x()+s.width()-1,ty+3,AeUi.SUNK);
        int thumb=AeScaleSlider.thumb(s.x(),s.width(),fraction);
        g.fill(x+s.x()+1,ty+1,x+thumb+6,ty+3,AeUi.ACCENT);
        int marker=AeScaleSlider.thumb(s.x(),s.width(),actual)+6;
        if(pending)g.fill(x+marker,ty-3,x+marker+1,ty+7,AeUi.MUTED);
        AeUi.sliderKnobFace(g,x+thumb,ty-3,hover,pending?0xFFAE96C8:AeUi.FACE);
    }
    public static void entity(GuiGraphics g,Font font,SpawnerLayout l,int x,int y,int row,
            String name,String variant,boolean selected,boolean target,boolean hover) {
        var b=l.entities();int ry=y+b.y()+row*22;
        if(selected||hover)g.fill(x+b.x(),ry,x+b.x()+b.width(),ry+21,selected?0xFFA6C5CF:0xFFD8DBE4);
        int left=x+b.x()+4;
        g.fill(left,ry+6,left+8,ry+14,selected?AeUi.ACCENT:AeUi.SUNK);
        if(selected)g.drawString(font,"✓",left,ry+6,AeUi.TEXT,false);
        if(target)g.fill(left-3,ry+2,left-1,ry+19,0xFFD18B24);
        g.drawString(font,font.plainSubstrByWidth(name,b.width()-38),left+32,ry+3,AeUi.TEXT,false);
        g.drawString(font,font.plainSubstrByWidth(variant,b.width()-38),left+32,ry+12,AeUi.MUTED,false);
    }
    public static void progress(GuiGraphics g,int x,int y,int width,float progress) {
        g.fill(x,y,x+width,y+4,AeUi.SHADOW);
        g.fill(x+1,y+1,x+1+Math.round((width-2)*Math.clamp(progress,0,1)),y+3,AeUi.ACCENT);
    }
    public static void factory(GuiGraphics g,Font font,SpawnerLayout l,int eggs,int x,int y,String target,String status,
            float progress,boolean enabled,boolean refill,boolean hoverEnabled,boolean hoverRefill) {
        var b=l.factory(eggs);
        g.drawString(font,font.plainSubstrByWidth(status,b.width()-130),x+b.x()+130,y+b.y()+30,AeUi.MUTED,false);
        progress(g,x+b.x(),y+b.y()+46,b.width()-6,progress);
        factoryToggle(g,font,l,eggs,x,y,"制造",false,enabled,hoverEnabled);
        factoryToggle(g,font,l,eggs,x,y,"补蛋",true,refill,hoverRefill);
    }
    private static void factoryToggle(GuiGraphics g,Font font,SpawnerLayout l,int eggs,int x,int y,String text,boolean refill,boolean on,boolean hover) {
        int tx=x+l.factoryToggleX(eggs,refill),ty=y+l.factoryToggleY(eggs,refill);
        g.drawString(font,text,tx,ty,AeUi.TEXT,false);
        g.pose().pushPose();g.pose().translate(l.factoryKnobOffsetX(eggs),l.factoryKnobOffsetY(eggs,refill),0);
        AeUi.toggle(g,tx+font.width(text)+8,ty-2,on,hover);g.pose().popPose();
    }
    public static void energy(GuiGraphics g,Font font,SpawnerLayout l,int x,int y,int fe,int feCap,int ae,int aeCap,String feText,String aeText) {
        for(int i=0;i<2;i++) {
            var r=l.energy(i);g.drawString(font,i==0?"FE":"AE",x+(l.inlineRails()?r.x()-18:l.leftPanel().x()+8),y+r.y()-1,AeUi.TEXT,false);
            AeMeterStyle.hBar(g,x+r.x(),y+r.y(),r.width(),r.height(),(i==0?fe:ae)/(float)Math.max(1,i==0?feCap:aeCap),i==0?AeMeterStyle.ENERGY_FE:AeMeterStyle.ENERGY_AE);
            String text=i==0?feText:aeText;int end=l.inlineRails()?l.leftPanel().x()+(i+1)*l.leftPanel().width()/2-4:l.leftPanel().x()+l.leftPanel().width()-8;
            g.drawString(font,text,x+end-font.width(text),y+r.y()-1,AeUi.MUTED,false);
        }
    }
    public static void cycle(GuiGraphics g,Font font,SpawnerLayout l,int x,int y,String status,float fraction,int color) {
        var label=l.cycleStatus();var bar=l.cycleProgress();
        g.drawString(font,font.plainSubstrByWidth(status,label.width()),x+label.x(),y+label.y(),color,false);
        g.fill(x+bar.x(),y+bar.y(),x+bar.x()+bar.width(),y+bar.y()+bar.height(),AeUi.SHADOW);
        g.fill(x+bar.x()+1,y+bar.y()+1,x+bar.x()+bar.width()-1,y+bar.y()+bar.height()-1,AeUi.SUNK);
        int fill=Math.round((bar.width()-2)*Math.clamp(fraction,0,1));
        if(fill>0)g.fill(x+bar.x()+1,y+bar.y()+1,x+bar.x()+1+fill,y+bar.y()+bar.height()-1,color);
    }
    public static void output(GuiGraphics g,Font font,SpawnerLayout l,int x,int y,boolean autoReturn,boolean hover,int stacks,int outputScroll,int experience) {
        var header=l.outputHeader();var toggle=l.outputToggle();var well=l.outputWell();
        String summary=header.width()<140?"输出 "+stacks:"输出 "+stacks+" · XP "+experience;
        g.drawString(font,summary,x+header.x(),y+header.y()+3,AeUi.TEXT,false);
        String returnLabel=header.width()<140?"回传":"自动回传";
        g.drawString(font,returnLabel,x+toggle.x()-font.width(returnLabel)-7,y+header.y()+3,AeUi.TEXT,false);
        AeUi.toggle(g,x+toggle.x(),y+toggle.y(),autoReturn,hover);
        AeUi.wellFrame(g,x+well.x(),y+well.y(),well.width(),well.height());
        int visible=Math.min(stacks-outputScroll*l.outputPageSize(),l.outputPageSize());
        if(visible>0) {
            int rows=(visible+l.outputColumns()-1)/l.outputColumns();
            for(int row=0;row<rows;row++) {
                int columns=Math.min(l.outputColumns(),visible-row*l.outputColumns());
                g.renderOutline(x+well.x()+1,y+well.y()+1+row*18,columns*18,18,AeUi.HILITE);
            }
        }
    }
}
