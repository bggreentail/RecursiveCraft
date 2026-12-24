package dev.recursivecraft.client;

/** One coordinate system for drawing, hit testing and JEI exclusions. */
public record UpgradeConsoleLayout(int x,int y,int width,int height,float scale,boolean docked) {
    public static final int WIDTH=232;
    public static UpgradeConsoleLayout calculate(int screenWidth,int screenHeight,int nativeRight,int nativeTop,int bodyHeight) {
        int fullHeight=bodyHeight+76;
        float scale=Math.min(1F,Math.min((screenHeight-16F)/fullHeight,(screenWidth-16F)/WIDTH));
        scale=Math.max(.1F,scale);
        boolean docked=screenWidth>=426 && nativeRight+56+100<=screenWidth-8;
        if (docked) scale=Math.min(scale,(screenWidth-8F-nativeRight-56)/WIDTH);
        int width=(int)Math.floor(WIDTH*scale),height=(int)Math.ceil(fullHeight*scale);
        int x=docked?nativeRight+56:(screenWidth-width)/2;
        int y=docked?Math.max(8,Math.min(nativeTop,screenHeight-height-8)):(screenHeight-height)/2;
        return new UpgradeConsoleLayout(x,y,width,height,scale,docked);
    }
    public double localX(double mouseX) {return (mouseX-x)/scale;}
    public double localY(double mouseY) {return (mouseY-y)/scale;}
    public boolean contains(double mouseX,double mouseY) {
        return mouseX>=x && mouseY>=y && mouseX<x+width && mouseY<y+height;
    }
}
