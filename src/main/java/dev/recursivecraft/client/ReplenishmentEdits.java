package dev.recursivecraft.client;

import java.util.LinkedHashMap;
import java.util.Map;

/** Debounced row edits: one mutation in flight, and an older acknowledgement cannot erase newer input. */
final class ReplenishmentEdits<T> {
    record Edit<T>(T value,long changedAt,long version) {}
    private final Map<Integer,Edit<T>> rows=new LinkedHashMap<>();
    private final java.util.Set<Integer> immediate=new java.util.HashSet<>();
    private long serial,failed=-1;
    private int pending=-1,planning=-1;
    private Edit<T> sent;
    void put(int slot,T value,long now){rows.put(slot,new Edit<>(value,now,++serial));immediate.remove(slot);}
    void expedite(int slot){if(rows.containsKey(slot))immediate.add(slot);}
    void expediteAll(){immediate.addAll(rows.keySet());}
    Edit<T> get(int slot){return rows.get(slot);}
    void remove(int slot){rows.remove(slot);immediate.remove(slot);if(planning==slot)planning=-1;}
    void plan(int slot){planning=slot;}
    int planning(){return planning;}
    int pending(){return pending;}
    Edit<T> sent(){return sent;}
    int next(long now){
        if(pending>=0)return -1;
        if(planning>=0){
            for(var entry:rows.entrySet())if(entry.getKey()!=planning && entry.getValue().version()!=failed)return entry.getKey();
            return planning;
        }
        for(var entry:rows.entrySet())if(entry.getValue().version()!=failed && (immediate.contains(entry.getKey()) || now-entry.getValue().changedAt()>=350))return entry.getKey();
        return -1;
    }
    void sending(int slot){pending=slot;sent=rows.get(slot);}
    void accepted(){
        if(sent!=null && rows.get(pending)==sent){rows.remove(pending);immediate.remove(pending);}
        pending=-1;sent=null;
    }
    void rejected(){
        if(sent!=null)failed=sent.version();
        if(planning==pending)planning=-1;
        pending=-1;sent=null;
    }
    void retry(){pending=-1;sent=null;}
    void invalid(int slot){var edit=rows.get(slot);if(edit!=null)failed=edit.version();if(planning==slot)planning=-1;}
    void planned(int slot){rows.remove(slot);immediate.remove(slot);planning=-1;}
}
