package dev.recursivecraft.ui;

/** Shared logical geometry for every editable region, also used by its real Menu slots. */
public final class RegionSettingsLayout {
    public static final int WIDTH=194, MINING_WIDTH=220, SIDE=9;
    public static final int TITLE_Y=8, DIVIDER_Y=20, NAME_Y=26, META_Y=38;
    public static final int TOGGLE_Y=52, VALUE_LABEL_Y=72, TRACK_Y=86;
    public static final int FIELD_Y=79, FIELD_W=40, FIELD_H=19, BUTTON_H=18;
    public static final int BASIC_FOOTER_Y=76, VALUE_FOOTER_Y=106;
    public static final int BASIC_HEIGHT=102, VALUE_HEIGHT=132, MINING_HEIGHT=290;
    public static final int FILTER_X=SIDE, FILTER_Y=130, FILTER_W=202, FILTER_H=38;
    public static final int FILTER_MODE_Y=106, INVENTORY_LABEL_Y=174;
    public static final int INVENTORY_X=29, INVENTORY_Y=186, HOTBAR_Y=244;
    public static final int TOOL_X=194, TOOL_Y=81, MINING_FOOTER_Y=264;
    private RegionSettingsLayout() {}

    public record Rect(int x,int y,int width,int height) {
        public boolean contains(double mx,double my) {
            return mx>=x && mx<x+width && my>=y && my<y+height;
        }
    }
    public static int right(int width) { return width-SIDE; }
    public static int inputX(int width,boolean tool) { return right(width)-FIELD_W-(tool?24:0); }
    public static int trackWidth(int width,boolean tool) { return inputX(width,tool)-8-SIDE; }
    public static Rect field(int width,boolean tool) { return new Rect(inputX(width,tool),FIELD_Y,FIELD_W,FIELD_H); }
    public static Rect toggle(int width) { return new Rect(right(width)-23,TOGGLE_Y,23,12); }
    public static Rect sliderHit(int width,boolean tool) {
        return new Rect(SIDE,FIELD_Y,trackWidth(width,tool),FIELD_H);
    }
}
