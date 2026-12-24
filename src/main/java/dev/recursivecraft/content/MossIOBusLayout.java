package dev.recursivecraft.content;

/** GUI coordinates are shared by real slots, hit tests, JEI drops and offline checks. */
public final class MossIOBusLayout {
    private MossIOBusLayout() {}
    public static final int WIDTH=192, HEIGHT=298, FILTER_X=15, FILTER_Y=73, COLS=9, ROWS=1, PITCH=18;
    public static final int INVENTORY_X=15, INVENTORY_Y=214, HOTBAR_Y=272, UPGRADE_X=WIDTH-1, UPGRADE_Y=6;
    public static final int INPUT_TAB_X=108, OUTPUT_TAB_X=148, TAB_Y=7, TAB_W=36, TAB_H=18;
    public static final int HELP_X=-28, HELP_Y=0, HELP_W=30, HELP_H=34, HELP_BUTTON_X=-25, HELP_BUTTON_Y=4;
    public static final int PRIORITY_X=WIDTH, PRIORITY_Y=104;
    public record Rect(int x,int y,int width,int height) {
        public boolean contains(double x,double y) { return x>=this.x&&x<this.x+width&&y>=this.y&&y<this.y+height; }
    }
    public static int sectionY(boolean input){return input?30:100;}
    public static int filterY(boolean input){return sectionY(input)+43;}
    public static Rect section(boolean input){return new Rect(14,sectionY(input),162,62);}
    public static Rect filter(boolean input) { return new Rect(FILTER_X-1,filterY(input)-1,COLS*PITCH,ROWS*PITCH); }
    public static Rect filter() { return filter(true); }
    public static Rect inputTab(){return new Rect(INPUT_TAB_X,TAB_Y,TAB_W,TAB_H);}
    public static Rect outputTab(){return new Rect(OUTPUT_TAB_X,TAB_Y,TAB_W,TAB_H);}
    public static Rect upgradeTab(){return new Rect(WIDTH-2,0,30,PRIORITY_Y+24);}
    public static Rect helpTab(){return new Rect(HELP_X,HELP_Y,HELP_W,HELP_H);}
    public static Rect inventoryGroup(){return new Rect(INVENTORY_X-1,INVENTORY_Y-1,COLS*PITCH,3*PITCH);}
    public static Rect hotbarGroup(){return new Rect(INVENTORY_X-1,HOTBAR_Y-1,COLS*PITCH,PITCH);}
    public static int markerAt(double x,double y,int firstRow) {
        return markerAt(x,y,firstRow,true);
    }
    public static int markerAt(double x,double y,int firstRow,boolean input) {
        int top=filterY(input);
        if(!filter(input).contains(x,y)||x<FILTER_X||y<top)return -1;
        return ((int)(y-top)/PITCH+firstRow)*COLS+(int)(x-FILTER_X)/PITCH;
    }
    public static int playerX(int inventoryIndex) { return INVENTORY_X+(inventoryIndex%9)*PITCH; }
    public static int playerY(int inventoryIndex) { return inventoryIndex<9?HOTBAR_Y:INVENTORY_Y+(inventoryIndex/9-1)*PITCH; }
}
