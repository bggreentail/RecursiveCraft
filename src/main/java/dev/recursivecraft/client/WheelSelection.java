package dev.recursivecraft.client;
/** Pure wheel geometry shared with tests; clockwise, starting at twelve o'clock. */
public final class WheelSelection {
    private WheelSelection(){}
    public static int index(double x,double y,double deadZone,int count){
        if(count<=0||Math.hypot(x,y)<deadZone)return -1;
        double angle=(Math.atan2(y,x)+Math.PI/2+Math.PI*2)%(Math.PI*2);
        return ((int)Math.floor(angle/(Math.PI*2/count)+.5))%count;
    }
}
