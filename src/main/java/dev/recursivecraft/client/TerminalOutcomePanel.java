package dev.recursivecraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import java.util.*;

/** Actual terminal outcome paint, shared with offline verification. Full text remains in hover details. */
final class TerminalOutcomePanel {
    static List<String> lines(Font font,String text,int width,int maximum) {
        var result=new ArrayList<String>();
        if(width<1 || maximum<1)return result;
        String remaining=text.replace('\n',' ');
        while(!remaining.isEmpty() && result.size()<maximum) {
            String line=font.plainSubstrByWidth(remaining,width);
            if(line.isEmpty())break;
            if(result.size()==maximum-1 && line.length()<remaining.length())
                line=font.plainSubstrByWidth(remaining,Math.max(0,width-font.width("…")))+"…";
            result.add(line);remaining=remaining.substring(Math.min(remaining.length(),line.length()));
        }
        return List.copyOf(result);
    }
    static void draw(GuiGraphics g,Font font,int x,int y,int width,int height,
            String title,String reason,String context,String advice,int color) {
        TerminalUiPaint.surface(g,x,y,width,height);
        g.enableScissor(x+6,y+3,x+width-4,y+height-3);
        int textWidth=width-18;
        g.drawString(font,font.plainSubstrByWidth(title,textWidth),x+9,y+8,color,false);
        int lineY=y+23;
        int remainingLines=Math.max(0,(height-30)/10);
        for(String text:new String[]{reason,context,advice}) {
            if(text.isEmpty())continue;
            int maximum=Math.min(text.equals(reason)?3:2,remainingLines);
            for(String line:lines(font,text,textWidth,maximum)) {
                g.drawString(font,line,x+9,lineY,AeUi.TEXT,false);lineY+=10;remainingLines--;
            }
            lineY+=3;remainingLines=Math.max(0,(y+height-6-lineY)/10);
        }
        g.disableScissor();
    }
}
