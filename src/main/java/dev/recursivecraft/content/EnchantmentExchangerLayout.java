package dev.recursivecraft.content;

/** Shared native GUI coordinates; resizing never changes the game's GUI scale. */
public record EnchantmentExchangerLayout(int width, int mainHeight) {
    public record Rect(int x, int y, int width, int height) {
        public boolean contains(double px, double py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }
    }
    public static EnchantmentExchangerLayout fit(int windowWidth, int windowHeight) {
        return new EnchantmentExchangerLayout(Math.max(272, Math.min(360, windowWidth - 40)),
                Math.max(156, Math.min(244, windowHeight - 100)));
    }
    public int height() { return mainHeight + 96; }
    public int leftWidth() { return (width - 22) / 2; }
    public int rightX() { return leftWidth() + 14; }
    public int rightWidth() { return width - rightX() - 8; }
    public Rect main() { return new Rect(0, 0, width, mainHeight); }
    public Rect helpRail() { return new Rect(-28, 0, 30, 34); }
    public Rect help() { return new Rect(-25, 4, 24, 24); }
    public Rect backpack() { return new Rect((width - 176) / 2, mainHeight + 6, 176, 90); }
    public Rect player(int index) {
        var b = backpack();
        return new Rect(b.x + 8 + index % 9 * 18, b.y + (index < 27 ? 16 + index / 9 * 18 : 72), 16, 16);
    }
    public Rect equipment() { return new Rect(width - 25, 36, 16, 16); }
    public Rect search() { return new Rect(8, 35, leftWidth(), 18); }
    public Rect sourceTab() { return new Rect(8, 57, (leftWidth()-6)/2, 18); }
    public Rect pointsTab() { var r=sourceTab(); return new Rect(r.x+r.width+6,r.y,leftWidth()-r.width-6,18); }
    public Rect listHeading() { return new Rect(8,80,leftWidth(),12); }
    public Rect pendingHeading() { return new Rect(rightX(),80,rightWidth(),12); }
    public Rect list() { return new Rect(8, 96, leftWidth(), mainHeight - 126); }
    public int rows() { return Math.max(1, (list().height - 4) / 22); }
    public Rect row(int index) { var r=list(); return new Rect(r.x+2,r.y+2+index*22,r.width-10,20); }
    public Rect listScroll() { var r=list(); return new Rect(r.x+r.width-7,r.y+1,5,r.height-2); }
    public Rect store() { return new Rect(8,mainHeight-26,(leftWidth()-6)/2,18); }
    public Rect stripAll() { var s=store(); return new Rect(s.x+s.width+6,s.y,leftWidth()-s.width-6,18); }
    public Rect minus() { return new Rect(rightX(),57,24,18); }
    public Rect plus() { return new Rect(width-32,57,24,18); }
    public Rect level() { return new Rect(rightX()+28,57,rightWidth()-56,18); }
    public Rect pending() { return new Rect(rightX(),96,rightWidth(),mainHeight-126); }
    public int pendingRows() { return rows(); }
    public Rect pendingRow(int index) { var r=pending(); return new Rect(r.x+2,r.y+2+index*22,r.width-10,20); }
    public Rect remove(int index) { var r=pendingRow(index); return new Rect(r.x+r.width-18,r.y+1,18,18); }
    public Rect pendingScroll() { var r=pending(); return new Rect(r.x+r.width-7,r.y+1,5,r.height-2); }
    public Rect apply() { return new Rect(rightX(),mainHeight-26,rightWidth(),18); }
    public Rect experience() { return new Rect(8,24,width-16,6); }
    public int hitRow(double x,double y,boolean pendingList) {
        int count=pendingList?pendingRows():rows();
        for(int i=0;i<count;i++) if((pendingList?pendingRow(i):row(i)).contains(x,y)) return i;
        return -1;
    }
    public Rect thumb(boolean pendingList,int total,int scroll) {
        var r=pendingList?pendingScroll():listScroll();int visible=pendingList?pendingRows():rows();
        int track=r.height-2,thumb=Math.max(8,track*visible/Math.max(1,total));
        return new Rect(r.x+2,r.y+1+(track-thumb)*Math.clamp(scroll,0,Math.max(1,total-visible))/Math.max(1,total-visible),2,thumb);
    }
}
