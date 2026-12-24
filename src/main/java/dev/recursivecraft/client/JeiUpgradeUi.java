package dev.recursivecraft.client;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
/** Current AE primitives used inside the existing JEI category, never opens a screen. */
public final class JeiUpgradeUi {
    private JeiUpgradeUi() { }
    public static void card(GuiGraphics g,int x,int y,int w,int h,String title,boolean installed,boolean selected,boolean hover) {
        var font=Minecraft.getInstance().font;
        if(installed)g.fill(x,y,x+w,y+h,0xFF8CA883);
        String status="已升级";
        int tx=installed?x+w-3-font.width(status):x+w-30;
        int max=tx-(x+6)-8;
        String label=font.width(title)>max?font.plainSubstrByWidth(title,max-font.width("…"))+"…":title;
        g.drawString(font,label,x+6,y+8,AeUi.TEXT,false);
        if(installed)g.drawString(font,status,tx,y+8,0xFF27432C,false);
        else AeUi.toggle(g,tx,y+6,selected,hover);
        g.fill(x+61,y+50,x+69,y+52,AeUi.MUTED);
        for(int row=0;row<10;row++) { int span=row<5?row+1:10-row; g.fill(x+69,y+46+row,x+69+span,y+47+row,AeUi.MUTED); }
    }
    public static void click(){UpgradeClickSound.play();}
}
