package dev.recursivecraft.client;

import java.util.HashMap;
import java.util.Map;

/** Version 0.23.10 animation: fixed destination cells with a short reveal, never sliding. */
final class OrderCellMotion {
    record Point(float x,float y,float reveal) { }
    private record Slot(float x,float y,long arrival) { }
    private final Map<Integer,Slot> positions=new HashMap<>();
    Point move(int id,float x,float y,long now) {
        Slot old=positions.get(id);
        if(old==null || old.x()!=x || old.y()!=y) {
            old=new Slot(x,y,now);
            positions.put(id,old);
        }
        float reveal=Math.max(0,Math.min(1,(now-old.arrival())/160F));
        return new Point(x,y,reveal);
    }
    void clear() { positions.clear(); }
}
