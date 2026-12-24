package dev.recursivecraft.client;

/** Shared geometry for drawing and input, including narrow GUI scales. */
final class PlanningControlsLayout {
    static final int[] DELTAS = {1, 5, 10, 100, -1, -5, -10, -100};
    record Rect(int x, int y, int width, int height) { }
    private final int width;
    PlanningControlsLayout(int width) { this(width,false); }
    PlanningControlsLayout(int width,boolean seedToggle) { this(width,seedToggle,410); }
    private final boolean shortPanel;
    PlanningControlsLayout(int width,boolean seedToggle,int height) {
        this.width=width;
        shortPanel=height<300;
    }
    int sidebarWidth() { return Math.clamp(width/3,152,204); }
    int sidebarX() { return width-12-actionWidth(); }
    // The two page tabs define the sidebar's visible right edge. All action
    // rows share it; the tabs themselves retain their existing size/position.
    int actionWidth() { return sidebarWidth()-24; }
    int actionColumnWidth() { return (sidebarWidth()-28)/2; }
    Rect target() { return new Rect(sidebarX(),52,actionWidth(),22); }
    Rect count() { return new Rect(sidebarX()+32,shortPanel?75:78,actionWidth()-32,shortPanel?16:20); }
    Rect quantity(int index) {
        int cell=(actionWidth()-12)/4;
        int column=index%4;
        int x=sidebarX()+column*(cell+4);
        int cellWidth=column==3?sidebarX()+actionWidth()-x:cell;
        return new Rect(x,shortPanel?92+index/4*18:100+index/4*24,cellWidth,shortPanel?17:20);
    }
    Rect mode() { return new Rect(sidebarX(),shortPanel?128:148,actionWidth(),shortPanel?17:22); }
    private int auxiliaryWidth(){return (actionWidth()-8)/3;}
    Rect plan() { return new Rect(sidebarX(),shortPanel?167:202,auxiliaryWidth(),shortPanel?17:22); }
    Rect submit() { return new Rect(sidebarX(),shortPanel?147:174,actionWidth(),shortPanel?18:24); }
    Rect bookmark() { return new Rect(sidebarX()+auxiliaryWidth()+4,shortPanel?167:202,auxiliaryWidth(),shortPanel?17:22); }
    Rect materials() { return new Rect(sidebarX()+2*(auxiliaryWidth()+4),shortPanel?167:202,actionWidth()-2*(auxiliaryWidth()+4),shortPanel?17:22); }
    int debugTop() { return shortPanel?186:230; }
    int treeTop() { return 28; }
    int graphWidth() { return sidebarX()-22; }
    static long adjusted(long current, int delta) { return Math.max(1, Math.min(1_000_000, current + delta)); }
}
