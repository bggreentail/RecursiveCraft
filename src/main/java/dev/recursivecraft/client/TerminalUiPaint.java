package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/** Quiet grouping surfaces for the terminal; outer panels and interactive controls keep AE relief. */
final class TerminalUiPaint {
    static final int PRIMARY=0xFF347882;
    static void recess(GuiGraphics g,int x,int y,int width,int height) {
        if(height<=0)return;
        g.fill(x,y,x+width,y+height,0xFFB5B9C9);
        g.fill(x,y,x+width,y+1,0xFF85899D);
        g.fill(x,y,x+1,y+height,0xFF85899D);
        g.fill(x+1,y+height-1,x+width,y+height,0xFFE6E7ED);
        g.fill(x+width-1,y+1,x+width,y+height,0xFFE6E7ED);
    }
    static void surface(GuiGraphics g,int x,int y,int width,int height) {
        g.fill(x,y,x+width,y+height,AeUi.PANEL);
    }
    static void row(GuiGraphics g,int x,int y,int width,int height,boolean selected,boolean hovered) {
        g.fill(x,y,x+width,y+height,selected?0xFFBED3DD:hovered?AeUi.CARD_LIGHT:AeUi.CARD);
    }
    static void insetRow(GuiGraphics g,int x,int y,int width,int height,boolean selected,boolean hovered) {
        g.fill(x,y,x+width,y+height,selected?0xFFABC5CE:hovered?0xFFB5BACE:0xFFA7ABBD);
        g.fill(x,y,x+width,y+1,0xFF74798E);
        g.fill(x,y,x+1,y+height,0xFF74798E);
        g.fill(x+1,y+height-1,x+width,y+height,0xFFE3E7EF);
        g.fill(x+width-1,y+1,x+width,y+height,0xFFD8DEE9);
    }
    static void tab(GuiGraphics g,int x,int y,int width,int height,boolean selected,boolean hovered) {
        AeUi.button(g,x,y,width,height,hovered||selected,true);
    }
}
