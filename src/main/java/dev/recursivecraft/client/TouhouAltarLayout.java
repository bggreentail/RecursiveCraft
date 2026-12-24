package dev.recursivecraft.client;

/** Shared drawing/hit geometry; three visible native operations, no inventory gestures. */
public record TouhouAltarLayout(int x,int y) {
    public static final int WIDTH=260,HEIGHT=156;
    public static TouhouAltarLayout centered(int width,int height){return new TouhouAltarLayout((width-WIDTH)/2,(height-HEIGHT)/2);}
    public int rowY(int row){return y+36+row*28;}
    public int iconX(){return x+10;}
    public int actionY(){return y+120;}
}
