package dev.recursivecraft.client;

/** One row per material, with a content-sized dialog and a bounded scrolling viewport. */
record MaterialListLayout(int screenWidth,int screenHeight,int count,int desiredWidth) {
    static final int ROW_HEIGHT=26;
    int width(){return Math.max(1,Math.min(desiredWidth,screenWidth-20));}
    int height(){return Math.max(1,Math.min(screenHeight-20,88+Math.max(1,count)*ROW_HEIGHT));}
    int left(){return (screenWidth-width())/2;}
    int top(){return (screenHeight-height())/2;}
    int visibleRows(){return Math.max(1,(height()-88)/ROW_HEIGHT);}
    int maxScroll(){return Math.max(0,count-visibleRows());}
}
