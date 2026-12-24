package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Read-only persisted report next to the completed-step list. */
final class OrderInlineReport {
    record Layout(int listWidth,int listBottom,int reportX,int reportY,int reportWidth,int reportHeight) {}
    static Layout layout(int x,int y,int width,int bottom) {
        if(width>=260) {
            int list=(width-6)*55/100;
            return new Layout(list,bottom,x+list+6,y,width-list-6,Math.max(0,bottom-y));
        }
        int listBottom=y+Math.max(48,(bottom-y)*45/100);
        return new Layout(width,listBottom,x,listBottom+6,width,Math.max(0,bottom-listBottom-6));
    }
    private static void text(GuiGraphics g,Font f,String value,int x,int y,int width,int color) {
        if(width>0)g.drawString(f,f.plainSubstrByWidth(value,width),x,y,color,false);
    }
    static void draw(GuiGraphics g,Font font,Layout box,CraftlinePayloads.OrderDetail detail) {
        int x=box.reportX(),y=box.reportY(),w=box.reportWidth(),h=box.reportHeight();
        if(w<16||h<16)return;
        TerminalUiPaint.recess(g,x,y,w,h);
        g.enableScissor(x+2,y+2,x+w-2,y+h-2);
        int tx=x+7,tw=w-14;
        text(g,font,"合成报告",tx,y+7,tw,AeUi.TEXT);
        text(g,font,"总耗时 "+OrderTimingReport.time(detail.elapsedTicks()),tx,y+23,tw,AeUi.TEXT);
        text(g,font,"主要瓶颈",tx,y+39,tw,AeUi.MUTED);
        text(g,font,OrderTimingReport.bottleneck(detail),tx,y+51,tw,AeUi.TEXT);
        long[] ticks={detail.inputWaitTicks(),detail.machineWaitTicks(),detail.networkWaitTicks(),detail.runningTicks()};
        String[] labels={"等待材料","等待机器 / 回传","等待网络","执行调度"};
        double total=0;for(long tick:ticks)total+=tick;
        for(int i=0;i<4;i++) {
            int rowY=y+69+i*25;
            String time=OrderTimingReport.time(ticks[i]);
            text(g,font,labels[i],tx,rowY,Math.max(1,tw-font.width(time)-5),AeUi.TEXT);
            text(g,font,time,x+w-7-font.width(time),rowY,font.width(time),AeUi.MUTED);
            g.fill(tx,rowY+12,tx+Math.max(1,tw),rowY+15,0xFF8B91A8);
            if(total>0&&ticks[i]>0)g.fill(tx,rowY+12,tx+Math.max(1,(int)(tw*ticks[i]/total)),rowY+15,0xFF287D89);
        }
        int py=y+177;
        text(g,font,"电力负载",tx,py,tw,AeUi.TEXT);
        if(detail.powerSamples()>0) {
            text(g,font,String.format(java.util.Locale.ROOT,"平均 %.1f FE/t",detail.averagePower()),tx,py+15,tw,AeUi.TEXT);
            text(g,font,String.format(java.util.Locale.ROOT,"峰值 %.1f FE/t",detail.peakPower()),tx,py+28,tw,AeUi.TEXT);
            text(g,font,"原生用电采样 "+detail.powerSamples()+" 次",tx,py+42,tw,AeUi.MUTED);
        } else {
            text(g,font,"未测得",tx,py+15,tw,AeUi.MUTED);
        }
        g.disableScissor();
    }
}
