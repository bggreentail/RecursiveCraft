package dev.recursivecraft.client;

import java.util.*;

/** Shared geometry for painting and hit testing during a structural preview replacement. */
final class TreeLayoutMotion {
    record Point(int x,int y) { }
    private Map<String,Point> from=Map.of(),to=Map.of();
    private long started;
    void retarget(Map<String,Point> next,long now) {
        Map<String,Point> previous=new HashMap<>();
        for(var entry:next.entrySet()) {
            Point old=point(entry.getKey(),entry.getValue(),now);
            if(!old.equals(entry.getValue()))previous.put(entry.getKey(),old);
        }
        from=previous;to=Map.copyOf(next);started=now;
    }
    Point point(String key,Point fallback,long now) {
        Point target=to.getOrDefault(key,fallback),old=from.get(key);
        if(old==null||!moving(now))return target;
        float t=Math.clamp((now-started)/350F,0,1);t=t*t*(3-2*t);
        return new Point(Math.round(old.x+(target.x-old.x)*t),Math.round(old.y+(target.y-old.y)*t));
    }
    // Both endpoints interpolate monotonically: the union contains all intermediate poses.
    static TreeViewportIndex.Rect card(int id, Point a, Point b, int width, int height) {
        return new TreeViewportIndex.Rect(id,10+Math.min(a.x,b.x),Math.min(a.y,b.y),
                10+Math.max(a.x,b.x)+width,Math.max(a.y,b.y)+height);
    }
    static TreeViewportIndex.Rect edge(int id, Point oldParent, Point oldChild, Point parent, Point child,
                                       int width, int height, boolean trunk) {
        int top=Math.min(oldChild.y,child.y), bottom=Math.max(oldChild.y,child.y);
        if(trunk) {
            top=Math.min(top,Math.min(oldParent.y,parent.y));
            bottom=Math.max(bottom,Math.max(oldParent.y,parent.y));
        }
        return new TreeViewportIndex.Rect(id,10+Math.min(oldParent.x,parent.x)+width,top+height/2,
                10+Math.max(oldChild.x,child.x),bottom+height/2);
    }

    Point start(String key, Point end) { return from.getOrDefault(key, end); }
    boolean moving(long now){return !from.isEmpty()&&now-started<350;}
    void clear(){from=to=Map.of();}
}
