package dev.recursivecraft.client.integration.jei;
/** JEI-local coordinates, shared by native slots, drawing and input handlers. */
final class JeiUpgradeLayout {
    static final int WIDTH=224,HEIGHT=188,PER_PAGE=4;
    record Rect(int x,int y,int width,int height) {
        boolean contains(double mx,double my){return mx>=x&&mx<x+width&&my>=y&&my<y+height;}
    }
    static Rect card(int index){return new Rect(4+index%2*112,18+index/2*88,104,82);}
    static Rect header(int index){var c=card(index);return new Rect(c.x+4,c.y+4,c.width-8,16);}
    static Rect input(int index,int slot){var c=card(index);return new Rect(c.x+6+slot%3*18,c.y+25+slot/3*18,16,16);}
    static Rect output(int index){var c=card(index);return new Rect(c.x+82,c.y+43,16,16);}
    static int pageHeight(int count){return 18+((count+1)/2)*88-6;}
    static <T> java.util.List<java.util.List<T>> materialSlots(java.util.List<java.util.List<T>> inputs, java.util.List<Integer> positions) {
        if (inputs.size() != positions.size() || inputs.size() > 9) throw new IllegalArgumentException("Invalid upgrade material slots");
        var grid = new java.util.ArrayList<java.util.List<T>>(java.util.Collections.nCopies(9, java.util.List.of()));
        var occupied = new java.util.HashSet<Integer>();
        for (int i = 0; i < inputs.size(); i++) {
            int slot = positions.get(i); if (slot < 0 || slot > 8 || !occupied.add(slot)) throw new IllegalArgumentException("Invalid upgrade material position");
            grid.set(slot, java.util.List.copyOf(inputs.get(i)));
        }
        return java.util.List.copyOf(grid);
    }
    static <T> java.util.List<java.util.List<T>> pages(java.util.List<T> entries) {
        if(entries.isEmpty())return java.util.List.of();
        // Distribute entries evenly while keeping every page within the four-card budget.
        int count=Math.max(1,(entries.size()+PER_PAGE-1)/PER_PAGE),base=entries.size()/count,extra=entries.size()%count,start=0;
        java.util.List<java.util.List<T>> pages=new java.util.ArrayList<>();
        for(int i=0;i<count;i++){
            int end=start+base+(i<extra?1:0);
            pages.add(java.util.List.copyOf(entries.subList(start,end)));start=end;
        }
        return java.util.List.copyOf(pages);
    }
}
