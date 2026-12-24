package dev.recursivecraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Completed orders have a compact two-line summary, without a second progress presentation. */
final class TerminalCompletionSummary {
    static void draw(GuiGraphics g,Font font,int x,int y,int width,String name,String summary) {
        TerminalUiPaint.recess(g,x,y,width,46);
        g.drawString(font,font.plainSubstrByWidth(name,Math.max(1,width-34)),x+29,y+8,AeUi.TEXT,false);
        g.drawString(font,font.plainSubstrByWidth(summary,Math.max(1,width-34)),x+29,y+24,0xFF247144,false);
    }
}
