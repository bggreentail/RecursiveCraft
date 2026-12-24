package dev.recursivecraft.client;

/** Drawing and mouse picking must use the same unscaled slot coordinates. */
public final class UpgradePageGeometry {
    public static final int SMELT_X=35, INPUT_Y=88, OUTPUT_Y=160, HEAT_Y=224;
    public static final int SLOT_SIZE=18, COLUMNS=9, ROWS=2;
    public static final int TOGGLE_X=20, TOGGLE_Y=50, TOGGLE_STEP=65, TOGGLE_WIDTH=64;
    public static final int SMELT_BODY_HEIGHT=194;
    private UpgradePageGeometry() {}
    public static int slotIndex(double x,double y,int top,int rows,int columns) {
        if(x<SMELT_X || y<top || x>=SMELT_X+columns*SLOT_SIZE || y>=top+rows*SLOT_SIZE) return -1;
        return (int)((y-top)/SLOT_SIZE)*columns+(int)((x-SMELT_X)/SLOT_SIZE);
    }
}
