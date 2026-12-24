package dev.recursivecraft.search;

/** Shared paint/hit-test geometry in GUI pixels, including tiny windows. */
public record SearchDrawerLayout(int x,int y,int width,int height,int rows,int chipRows) {
    public static final int ROW=40,HEADER=18,CHIP=18;
    public record Rect(int x,int y,int width,int height) {
        public boolean contains(double px,double py){return px>=x&&py>=y&&px<x+width&&py<y+height;}
    }
    public static SearchDrawerLayout fit(int sw,int sh,int bx,int by,int bw,int bh,int count,int chips) {
        // Track the actual JEI/AE EditBox on every frame, including resize and host layout changes.
        int width=Math.min(Math.max(1,bw),Math.max(1,sw)),x=Math.clamp(bx,0,Math.max(0,sw-width));
        int below=Math.max(0,sh-by-bh-4),above=Math.max(0,by-4);
        int wanted=HEADER+Math.min(chips,3)*CHIP+Math.min(7,Math.max(1,count))*ROW+4;
        boolean down=below>=wanted||below>=above;int budget=Math.min(sh-4,down?below:above);
        int chipRows=Math.min(Math.min(3,chips),Math.max(0,(budget-HEADER-ROW-4)/CHIP));
        int rows=Math.min(Math.min(7,Math.max(1,count)),Math.max(0,(budget-HEADER-chipRows*CHIP-4)/ROW));
        int height=Math.min(Math.max(0,budget),HEADER+chipRows*CHIP+rows*ROW+4);
        int y=down?by+bh+2:by-height-2;y=Math.clamp(y,2,Math.max(2,sh-height-2));
        return new SearchDrawerLayout(x,y,width,height,rows,chipRows);
    }
    public Rect panel(){return new Rect(x,y,width,height);}
    public Rect chip(int i){return new Rect(x+Math.min(4,width/2),y+HEADER+i*CHIP,Math.max(0,width-8),CHIP-2);}
    public Rect row(int i){return new Rect(x+Math.min(4,width/2),y+HEADER+chipRows*CHIP+i*ROW,Math.max(0,width-8),ROW-2);}
}
