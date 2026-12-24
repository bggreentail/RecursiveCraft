package dev.recursivecraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Native text editing inside a recessed AE frame; caret and mouse use the same inset. */
final class TerminalTextBox extends EditBox {
    TerminalTextBox(Font font,int x,int y,int width,int height,Component label) {
        super(font,x+4,y+Math.max(2,(height-9)/2),Math.max(1,width-8),9,label);
        setBordered(false);place(x,y,width,height);
    }
    private int outerHeight;
    private Component lightHint;
    @Override public void setHint(Component hint) {lightHint=hint;super.setHint(null);}
    void place(int x,int y,int width,int height) {
        outerHeight=height;setPosition(x+4,y+Math.max(2,(height-9)/2));setWidth(Math.max(1,width-8));
    }
    private int outerY(){return getY()-Math.max(2,(outerHeight-9)/2);}
    @Override public boolean isMouseOver(double x,double y) {
        return visible&&x>=getX()-4&&x<getX()+getWidth()+4&&y>=outerY()&&y<outerY()+outerHeight;
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(isMouseOver(x,y))return super.mouseClicked(Math.clamp(x,getX(),getX()+getWidth()-1),Math.clamp(y,getY(),getY()+8),button);
        return super.mouseClicked(x,y,button);
    }
    @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial) {
        AeUi.textFieldFrame(g,getX()-4,outerY(),getWidth()+8,outerHeight,isFocused());
        setTextColor(AeUi.HILITE);setTextColorUneditable(AeUi.HILITE);
        g.enableScissor(getX(),outerY()+2,getX()+getWidth(),outerY()+outerHeight-2);
        super.renderWidget(g,mx,my,partial);
        if(getValue().isEmpty()&&!isFocused()&&lightHint!=null) {
            var font=net.minecraft.client.Minecraft.getInstance().font;
            g.drawString(font,font.plainSubstrByWidth(lightHint.getString(),getWidth()),getX(),getY(),AeUi.HILITE,false);
        }
        g.disableScissor();
    }
}
