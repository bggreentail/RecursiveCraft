package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Shared AE primitives for projection pages and their terminal entry. */
final class ProjectionUi {
    private ProjectionUi() {}
    static int buttonWidth(String label) { return Math.max(24, Minecraft.getInstance().font.width(label) + 12); }
    static void button(GuiGraphics g, int x, int y, String label, boolean hover) {
        drawButton(g, x, y, buttonWidth(label), 18, label, hover, true);
    }
    static void drawButton(GuiGraphics g,int x,int y,int w,int h,String label,boolean hover,boolean active) {
        try (var layoutScope = MachineLayoutCapture.part(g,"button","按钮 "+label,x,y,w,h)) {
        AeUi.button(g,x,y,w,h,hover && active,active);
        var font=Minecraft.getInstance().font;
        JoinedUpgradeSidecar.drawText(g,label,x+(w-font.width(label))/2,y+(h-8)/2-1,AeUi.buttonText(hover,active));
    
        }
    }
    static Button create(int x,int y,int width,int height,Component label,Button.OnPress action) {
        return new Button(x,y,width,height,label,action,supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
                drawButton(g,getX(),getY(),getWidth(),getHeight(),getMessage().getString(),isHoveredOrFocused(),active);
            }
        };
    }
    static EditBox edit(int x,int y,int w,int h,Component label) {
        return new CompactUpgradeEditBox(w,h,label) {
            { setX(x); setY(y); }
            @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial) {
                g.fill(getX()-4,getY()-4,getX()+getWidth()+4,getY()+getHeight()+4,AeUi.HILITE);
                g.fill(getX()-3,getY()-3,getX()+getWidth()+3,getY()+getHeight()+3,AeUi.SHADOW);
                g.fill(getX()-1,getY()-1,getX()+getWidth()+3,getY()+getHeight()+3,isFocused()?AeUi.FOCUS:AeUi.FACE);
                super.renderWidget(g,mx,my,partial);
            }
        };
    }
    static void frame(GuiGraphics g,int x,int y,int w,int h,String title) {
        AeUi.panel(g,x,y,w,h);
        JoinedUpgradeSidecar.drawText(g,title,x+12,y+12,AeUi.TEXT);
        g.fill(x+8,y+30,x+w-8,y+31,AeUi.HILITE);
    }
}
