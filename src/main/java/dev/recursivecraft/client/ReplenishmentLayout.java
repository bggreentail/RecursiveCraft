package dev.recursivecraft.client;

/** Requester-style rows. Drawing, numeric editing, clicks and JEI drops use identical bounds. */
public final class ReplenishmentLayout {
    public static final int WIDTH=276, HEIGHT=300, LIST_X=8, LIST_Y=48, ROW_H=24, ROWS=4;
    public static final int SUPPLY_Y=174, SUPPLY_ROWS=3, SUPPLY_OFFSET=64, DROP_ROWS=ROWS+SUPPLY_ROWS;
    static final int RAIL_WIDTH = 64;
    static boolean needsOverlay(int viewportWidth, int nativeWidth, int nativeHeight, int toolbar) {
        int available = viewportWidth - nativeWidth - toolbar - 6;
        return available < WIDTH * .70 || nativeHeight < HEIGHT * .70;
    }
    static double overlayScale(int viewportWidth, int viewportHeight) {
        return Math.min(1, Math.min(Math.max(1, viewportWidth - 8) / (double) WIDTH,
                Math.max(1, viewportHeight - 16) / (double) HEIGHT));
    }
    static AccelerationPanelLayout overlay(int viewportWidth, int viewportHeight, boolean folded) {
        double scale = overlayScale(viewportWidth, viewportHeight);
        int w = (int)Math.floor((folded ? RAIL_WIDTH : WIDTH) * scale);
        int h = (int)Math.floor(HEIGHT * scale);
        return new AccelerationPanelLayout(viewportWidth - 4 - w, (viewportHeight - h) / 2, w, h, scale);
    }
    static Box foldButton(boolean folded) { return new Box(folded ? 6 : 186, 8, 34, 20); }
    public record Box(int x,int y,int w,int h) {
        public boolean contains(double px,double py){return px>=x && py>=y && px<x+w && py<y+h;}
    }
    public static Box row(int i){return new Box(8,LIST_Y+i*ROW_H,244,23);}
    public static Box toggle(int i){return new Box(8,row(i).y()+4,23,12);}
    public static Box item(int i){return new Box(36,row(i).y(),20,20);}
    public static Box current(int i){return new Box(60,row(i).y(),72,20);}
    public static Box field(int i){return new Box(136,row(i).y(),72,20);}
    public static Box plan(int i){return new Box(212,row(i).y(),40,20);}
    public static Box progress(int i){var left=current(i);var right=field(i);return new Box(left.x(),left.y()+left.h()+1,right.x()+right.w()-left.x(),2);}
    public static int textY(Box r){return r.y()+(r.h()-8)/2-1;}
    /** Same bounds as the return tab, with a six-pixel gap on its left. */
    public static Box help(){return new Box(WIDTH-19-6-18,-6,18,20);}
    public static Box status(){return new Box(8,276,WIDTH-16,18);}
    public static Box scrollbar(){return new Box(258,LIST_Y,10,ROWS*ROW_H-1);}
    public static Box supplyRow(int i){return new Box(8,SUPPLY_Y+i*ROW_H,244,23);}
    public static Box supplyItem(int i){return new Box(36,supplyRow(i).y(),20,20);}
    public static Box supplyField(int i){return new Box(136,supplyRow(i).y(),72,20);}
    public static Box supplyDestination(int i){return new Box(212,supplyRow(i).y(),40,20);}
    public static Box supplyScrollbar(){return new Box(258,SUPPLY_Y,10,SUPPLY_ROWS*ROW_H-1);}
    public static Box pickerSlot(int inventoryIndex){int row=inventoryIndex<9?3:(inventoryIndex-9)/9;return new Box(60+(inventoryIndex%9)*20,182+row*20+(row==3?6:0),20,20);}
    public static int pickerAt(double x,double y){for(int i=0;i<36;i++)if(pickerSlot(i).contains(x,y))return i;return -1;}
    public static Box pickerBack(){return new Box(212,152,40,18);}
    public static Box supplyThumb(int count,int scroll){return thumb(supplyScrollbar(),SUPPLY_ROWS,count,scroll);}
    public static int supplyScrollAt(int count,double y,double grab){return scrollAt(supplyScrollbar(),SUPPLY_ROWS,count,y,grab);}
    public static int maxScroll(int count){return Math.max(0,count-ROWS);}
    public static Box thumb(int count,int scroll){
        return thumb(scrollbar(),ROWS,count,scroll);
    }
    private static Box thumb(Box track,int rows,int count,int scroll){
        int h=Math.max(18,(track.h()-2)*rows/Math.max(rows,count));
        int travel=track.h()-2-h,max=Math.max(0,count-rows);
        return new Box(track.x(),track.y()+1+(max==0?0:(int)Math.round((double)travel*Math.clamp(scroll,0,max)/max)),track.w(),h);
    }
    public static int scrollAt(int count,double mouseY,double grabOffset){
        return scrollAt(scrollbar(),ROWS,count,mouseY,grabOffset);
    }
    private static int scrollAt(Box track,int rows,int count,double y,double grab){int travel=track.h()-2-thumb(track,rows,count,0).h(),max=Math.max(0,count-rows);return travel<=0?0:Math.clamp((int)Math.round((y-grab-track.y()-1)*max/travel),0,max);}
    public static int rowAt(double x,double y){for(int i=0;i<ROWS;i++)if(row(i).contains(x,y))return i;return -1;}
    public static int supplyRowAt(double x,double y){for(int i=0;i<SUPPLY_ROWS;i++)if(supplyRow(i).contains(x,y))return i;return -1;}
    public static int deleteMarkerAt(int button,boolean picker,double x,double y){if(button!=1)return -1;for(int i=0;i<ROWS;i++)if(item(i).contains(x,y))return i;if(!picker)for(int i=0;i<SUPPLY_ROWS;i++)if(supplyItem(i).contains(x,y))return ROWS+i;return -1;}
    public static int target(String value){try{int n=Integer.parseInt(value);return n>=1&&n<=4096?n:-1;}catch(NumberFormatException invalid){return -1;}}
    public static int low(String value,int target){try{int n=Integer.parseInt(value);return target>=1&&target<=4096&&n>=0&&n<=target?n:-1;}catch(NumberFormatException invalid){return -1;}}
}
