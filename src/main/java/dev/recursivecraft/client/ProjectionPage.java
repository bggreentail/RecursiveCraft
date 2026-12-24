package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** One geometry for drawing, input and scissor; scales compact pages to small viewports. */
abstract class ProjectionPage extends Screen {
    private double originX,originY,scale=1;
    protected int pageWidth,pageHeight;
    ProjectionPage(Component title) { super(title); }
    protected final void fit(int w,int h) {
        pageWidth=w;pageHeight=h;scale=Math.min(1,Math.min((width-16d)/w,(height-24d)/h));
        originX=(width-w*scale)/2;originY=(height-h*scale)/2;
    }
    @Override public final void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0xA8000000);g.pose().pushPose();
        g.pose().translate(originX,originY,0);g.pose().scale((float)scale,(float)scale,1);
        renderPage(g,(int)((mx-originX)/scale),(int)((my-originY)/scale),partial);
        g.pose().popPose();
    }
    protected void renderPage(GuiGraphics g,int mx,int my,float partial) { super.render(g,mx,my,partial); }
    @Override public final boolean mouseClicked(double x,double y,int button) { return clicked((x-originX)/scale,(y-originY)/scale,button); }
    protected boolean clicked(double x,double y,int button) { return super.mouseClicked(x,y,button); }
    @Override public final boolean mouseDragged(double x,double y,int button,double dx,double dy) { return dragged((x-originX)/scale,(y-originY)/scale,button,dx/scale,dy/scale); }
    protected boolean dragged(double x,double y,int button,double dx,double dy) { return super.mouseDragged(x,y,button,dx,dy); }
    @Override public final boolean mouseReleased(double x,double y,int button) { return released((x-originX)/scale,(y-originY)/scale,button); }
    protected boolean released(double x,double y,int button) { return super.mouseReleased(x,y,button); }
    @Override public final boolean mouseScrolled(double x,double y,double dx,double dy) { return scrolled((x-originX)/scale,(y-originY)/scale,dx,dy); }
    protected boolean scrolled(double x,double y,double dx,double dy) { return super.mouseScrolled(x,y,dx,dy); }
    @Override public void mouseMoved(double x,double y) { super.mouseMoved((x-originX)/scale,(y-originY)/scale); }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {}
    @Override public boolean isPauseScreen() { return false; }
    protected void backButton(Runnable back) {
        addRenderableWidget(new net.minecraft.client.gui.components.Button(pageWidth-19,-5,18,20,Component.literal("返回"),b->back.run(),supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float p) { JoinedUpgradeSidecar.returnButton(g,getX(),getY(),isHoveredOrFocused()); }
        });
    }
    protected void helpButton(Runnable help) {
        addRenderableWidget(new net.minecraft.client.gui.components.Button(JoinedUpgradeSidecar.helpX(pageWidth),-5,JoinedUpgradeSidecar.RETURN_W,JoinedUpgradeSidecar.RETURN_H,Component.literal("帮助"),b->help.run(),supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float p) { JoinedUpgradeSidecar.helpButton(g,getX(),getY(),isHoveredOrFocused()); }
        });
    }
    static boolean inside(double x,double y,int rx,int ry,int rw,int rh) { return x>=rx&&y>=ry&&x<rx+rw&&y<ry+rh; }
    void text(GuiGraphics g,String value,int x,int y,int color) { JoinedUpgradeSidecar.drawText(g,value,x,y,color); }
}
