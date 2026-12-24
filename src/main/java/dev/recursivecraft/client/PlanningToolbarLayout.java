package dev.recursivecraft.client;

/** Preview-independent toolbar geometry. NBT and seed stay adjacent even in narrow windows. */
final class PlanningToolbarLayout {
    record Rect(int x,int y,int width,int height) {}
    final Rect search,count,previous,next,nbt,seed;
    final int height;
    PlanningToolbarLayout(int width,int seedWidth) {
        int pad=4,gap=3,inner=width-8;
        if(width>=360) {
            int searchWidth=inner-(24+18+18+58+seedWidth+5*gap);
            search=new Rect(pad,4,searchWidth,16);
            int x=pad+searchWidth+gap;
            count=new Rect(x,4,24,16);x+=24+gap;
            previous=new Rect(x,3,18,18);x+=18+gap;
            next=new Rect(x,3,18,18);x+=18+gap;
            nbt=new Rect(x,3,58,18);x+=58+gap;
            seed=new Rect(x,2,seedWidth,20);height=24;
        } else {
            search=new Rect(pad,4,Math.max(12,inner-69),16);
            int x=pad+search.width()+gap;
            count=new Rect(x,4,24,16);x+=27;
            previous=new Rect(x,3,18,18);next=new Rect(x+21,3,18,18);
            int toolY=24,toolX=pad;
            int nbtWidth=Math.min(58,inner-seedWidth-gap);
            nbt=new Rect(toolX,toolY,nbtWidth,18);
            seed=new Rect(toolX+nbtWidth+gap,toolY-1,seedWidth,20);
            height=toolY+22;
        }
    }
}
