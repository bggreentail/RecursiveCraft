package dev.recursivecraft.content;

/** Both virtual hit tests and real player slots use these GUI coordinates. */
public final class MossInterfaceLayout {
    private MossInterfaceLayout(){}
    public static final int WIDTH=208,HEIGHT=298,GRID_X=15,RULE_Y=82,PREVIEW_Y=42,INVENTORY_Y=214,HOTBAR_Y=272;
    public static final int RULE_ROWS=2,PREVIEW_ROWS=5,ACTION_Y=170,ACTION_WIDTH=80;
    public static MossIOBusLayout.Rect helpTab(){return new MossIOBusLayout.Rect(-28,0,30,34);}
    public static MossIOBusLayout.Rect helpButton(){return new MossIOBusLayout.Rect(-25,4,24,24);}
    public static MossIOBusLayout.Rect grid(boolean preview){return new MossIOBusLayout.Rect(GRID_X-1,(preview?PREVIEW_Y:RULE_Y)-1,162,(preview?PREVIEW_ROWS:RULE_ROWS)*18);}
    public static int cell(double x,double y,boolean preview,int firstRow){
        if(!grid(preview).contains(x,y)||x<GRID_X||y<(preview?PREVIEW_Y:RULE_Y))return -1;
        return ((int)(y-(preview?PREVIEW_Y:RULE_Y))/18+firstRow)*9+(int)(x-GRID_X)/18;
    }
    public static int playerX(int index){return GRID_X+index%9*18;}
    public static int playerY(int index){return index<9?HOTBAR_Y:INVENTORY_Y+(index/9-1)*18;}
}
