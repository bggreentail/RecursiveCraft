package dev.recursivecraft.client;

import java.util.Map;

/** Immutable quantities owned by one connection, independent of the currently open screen. */
public final class CachedInventorySnapshot<K> {
    private Object owner;
    private Map<K,Long> values=Map.of();
    public void publish(Object connection,Map<K,Long> quantities){
        if(connection==null){clear();return;}
        owner=connection;values=Map.copyOf(quantities);
    }
    public boolean available(){return owner!=null;}
    public Map<K,Long> values(){return values;}
    public boolean invalidate(Object connection,boolean worldPresent){
        if(owner!=null&&(owner!=connection||!worldPresent)){clear();return true;}
        return false;
    }
    public void clear(){owner=null;values=Map.of();}
}
