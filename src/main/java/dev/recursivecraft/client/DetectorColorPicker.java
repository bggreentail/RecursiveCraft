package dev.recursivecraft.client;

import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** HSV picker: edits are local until confirmed, and never mutate the target on cancel. */
final class DetectorColorPicker {
    static final int X=8,Y=70,SV_W=136,SV_H=96,HUE_X=152,HUE_W=16;
    static final int COLOR_Y=177,COLOR_H=20,HEX_X=45,HEX_W=123,BUTTON_Y=211,BUTTON_W=56,BUTTON_H=22,CANCEL_X=70;
    private final int original;
    private final String title;
    private final IntConsumer confirm;
    private final Runnable cancel;
    private final CompactUpgradeEditBox hex = new CompactUpgradeEditBox(HEX_W-8,10,Component.literal("RRGGBB"));
    private float hue,saturation,value;
    private int dragging;
    private boolean updatingHex;

    DetectorColorPicker(String title,int color,IntConsumer confirm,Runnable cancel) {
        this.title=title;this.original=color&0xffffff;this.confirm=confirm;this.cancel=cancel;
        setColor(original);
        hex.setPosition(HEX_X+4,COLOR_Y+6);
        hex.setMaxLength(6);
        hex.setFilter(s->s.matches("[0-9a-fA-F]{0,6}"));
        hex.setResponder(s->{if(!updatingHex&&s.length()==6)setColor(Integer.parseInt(s,16));});
        refreshHex();
    }
    private void setColor(int rgb) {
        float[] hsv=java.awt.Color.RGBtoHSB(rgb>>16&255,rgb>>8&255,rgb&255,null);
        hue=hsv[0];saturation=hsv[1];value=hsv[2];
    }
    int color(){return java.awt.Color.HSBtoRGB(hue,saturation,value)&0xffffff;}
    private void refreshHex(){updatingHex=true;hex.setValue(String.format(java.util.Locale.ROOT,"%06X",color()));updatingHex=false;}
    void draw(GuiGraphics g,int mx,int my,float partial) {
        var font=Minecraft.getInstance().font;
        TerminalSidecarPanel.text(g,font.plainSubstrByWidth(title,160),8,46);
        for(int x=0;x<SV_W;x++)g.fillGradient(X+x,Y,X+x+1,Y+SV_H,
                java.awt.Color.HSBtoRGB(hue,x/(float)(SV_W-1),1),0xff000000);
        for(int band=0;band<6;band++)g.fillGradient(HUE_X,Y+band*16,HUE_X+HUE_W,Y+(band+1)*16,
                java.awt.Color.HSBtoRGB(band/6f,1,1),java.awt.Color.HSBtoRGB((band+1)/6f,1,1));
        int sx=X+Math.round(saturation*(SV_W-1)),sy=Y+Math.round((1-value)*(SV_H-1));
        g.renderOutline(sx-2,sy-2,5,5,0xff000000);g.renderOutline(sx-1,sy-1,3,3,0xffffffff);
        int hy=Y+Math.round(hue*(SV_H-1));
        AeUi.sliderKnob(g,HUE_X+(HUE_W-AeUi.SLIDER_KNOB_WIDTH)/2,hy-AeUi.SLIDER_KNOB_HEIGHT/2,
                dragging==2||hueHit(mx,my),true);
        g.fill(8,COLOR_Y,36,COLOR_Y+COLOR_H,AeUi.EDGE);
        g.fill(9,COLOR_Y+1,22,COLOR_Y+COLOR_H-1,0xff000000|original);
        g.fill(22,COLOR_Y+1,35,COLOR_Y+COLOR_H-1,0xff000000|color());
        TerminalSidecarPanel.text(g,"#",39,COLOR_Y+6);
        AeUpgradeStyle.inset(g,HEX_X,COLOR_Y,HEX_W,COLOR_H,hex.isFocused());hex.render(g,mx,my,partial);
        button(g,8,"确定",mx,my);button(g,CANCEL_X,"取消",mx,my);
    }
    private void button(GuiGraphics g,int x,String label,int mx,int my){
        var font=Minecraft.getInstance().font;
        AeUi.button(g,x,BUTTON_Y,BUTTON_W,BUTTON_H,TerminalSidecarPanel.hit(mx,my,x,BUTTON_Y,BUTTON_W,BUTTON_H));
        g.drawString(font,label,x+(BUTTON_W-font.width(label))/2,BUTTON_Y+(BUTTON_H-font.lineHeight)/2,0xffffffff,false);
    }
    void click(double x,double y,int button) {
        if(button!=0)return;
        hex.setFocused(TerminalSidecarPanel.hit(x,y,HEX_X,COLOR_Y,HEX_W,COLOR_H));
        if(hex.isFocused()){hex.mouseClicked(x,y,button);return;}
        if(TerminalSidecarPanel.hit(x,y,X,Y,SV_W,SV_H))dragging=1;
        else if(hueHit(x,y))dragging=2;
        else if(TerminalSidecarPanel.hit(x,y,8,BUTTON_Y,BUTTON_W,BUTTON_H)){
            if(hex.getValue().length()==6){UpgradeClickSound.play();confirm.accept(color());}return;
        } else if(TerminalSidecarPanel.hit(x,y,CANCEL_X,BUTTON_Y,BUTTON_W,BUTTON_H)){
            UpgradeClickSound.play();cancel.run();return;
        }
        drag(x,y);
    }
    boolean drag(double x,double y){
        if(dragging==0)return false;
        if(dragging==1){saturation=(float)Math.clamp((x-X)/(SV_W-1),0,1);value=1-(float)Math.clamp((y-Y)/(SV_H-1),0,1);}
        else hue=(float)Math.clamp((y-Y)/(SV_H-1),0,1);
        refreshHex();return true;
    }
    boolean release(){boolean result=dragging!=0;dragging=0;return result;}
    /** Keep the complete endpoint thumb clickable, including its overhang. */
    private static boolean hueHit(double x,double y){
        return TerminalSidecarPanel.hit(x,y,HUE_X,Y-AeUi.SLIDER_KNOB_HEIGHT/2,HUE_W,SV_H+AeUi.SLIDER_KNOB_HEIGHT-1);
    }
    boolean key(int key,int scan,int mods){
        if(key==256){cancel.run();return true;}
        if(key==257){if(hex.getValue().length()==6)confirm.accept(color());return true;}
        if(hex.isFocused())hex.keyPressed(key,scan,mods);
        return true;
    }
    boolean character(char ch,int mods){if(hex.isFocused())hex.charTyped(ch,mods);return true;}
    void blur(){hex.setFocused(false);}
}
