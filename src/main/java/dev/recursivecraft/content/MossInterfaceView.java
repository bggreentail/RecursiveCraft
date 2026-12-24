package dev.recursivecraft.content;

import java.util.*;

/** Fixed identities; a zero quantity never frees or reassigns an occupied slot. */
public final class MossInterfaceView<K> {
    public static final int SIZE=54;
    public enum State{READY,TOO_MANY,TABLE_FULL}
    private final List<K> keys=new ArrayList<>(Collections.nCopies(SIZE,null));
    private final Map<K,Integer> slots=new HashMap<>();
    private final Map<K,Long> present=new HashMap<>();
    private State state=State.READY;
    public MossInterfaceView(List<K> saved){
        for(int i=0;i<Math.min(saved.size(),SIZE);i++){K key=saved.get(i);if(key!=null&&!slots.containsKey(key)){keys.set(i,key);slots.put(key,i);}}
    }
    public K key(int slot){return slot>=0&&slot<SIZE?keys.get(slot):null;}
    public long amount(int slot){return present.getOrDefault(key(slot),0L);}
    public int kinds(){return present.size();}
    public State state(){return state;}
    public List<K> bindings(){return Collections.unmodifiableList(new ArrayList<>(keys));}
    /** A replacement table, never an in-place reassignment of a live handler's identities. */
    public MossInterfaceView<K> rebuilt(Comparator<K> order){var next=new MossInterfaceView<K>(List.of());next.seed(present,order);return next;}
    public void seed(Map<K,Long> snapshot,Comparator<K> order){
        present.clear();snapshot.forEach((key,amount)->{if(amount>0)present.put(key,amount);});
        bind(order);
    }
    public boolean update(K key,long amount,Comparator<K> order){
        boolean existed=present.containsKey(key);if(amount>0)present.put(key,amount);else present.remove(key);
        if(existed!=(amount>0)||state!=State.READY)bind(order);
        return !existed&&amount>0;
    }
    private void bind(Comparator<K> order){
        if(present.size()>SIZE){state=State.TOO_MANY;return;}
        var missing=present.keySet().stream().filter(key->!slots.containsKey(key)).sorted(order).toList();
        if(missing.size()>SIZE-slots.size()){state=State.TABLE_FULL;return;}
        for(K key:missing)for(int i=0;i<SIZE;i++)if(keys.get(i)==null){keys.set(i,key);slots.put(key,i);break;}
        state=State.READY;
    }
}
