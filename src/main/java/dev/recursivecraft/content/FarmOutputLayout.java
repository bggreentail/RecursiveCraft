package dev.recursivecraft.content;

/** Shared geometry for horizontal meters and the native paged output slots. */
public final class FarmOutputLayout {
    public static final int EXPORT_RIGHT = 347, EXPORT_Y = 168, EXPORT_H = 18;
    private FarmOutputLayout() {}
    public static final int POWER_X=160, POWER_Y=95, POWER_W=194, POWER_H=62;
    public static final int OUTPUT_Y=165, OUTPUT_H=65;
    public static final int COLS=10, ROWS=2, PITCH=18, CELLS=COLS*ROWS;
    public static final int WELL_X=166, WELL_Y=190, WELL_W=COLS*PITCH+2, WELL_H=ROWS*PITCH+2;
    public static int slotX(int cell){return WELL_X+2+cell%COLS*PITCH;}
    public static int slotY(int cell){return WELL_Y+2+cell/COLS*PITCH;}
    public static int totalRows(int size){return (Math.max(0,size)+COLS-1)/COLS;}
    public static int maxScroll(int size){return Math.max(0,totalRows(size)-ROWS);}
    public static boolean contains(double x,double y){return x>=WELL_X&&x<WELL_X+WELL_W&&y>=WELL_Y&&y<WELL_Y+WELL_H;}
}
