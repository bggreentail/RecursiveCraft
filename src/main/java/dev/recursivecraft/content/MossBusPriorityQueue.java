package dev.recursivecraft.content;

import java.util.*;
import java.util.function.*;

/** Coalesces due work once per device, groups by actual grid identity, and keeps equal priorities FIFO. */
public final class MossBusPriorityQueue<G,T> {
    private record Request<G,T>(G grid,T target,long order) { }
    private final Map<T,Request<G,T>> requests=new IdentityHashMap<>();
    private long order;
    public void enqueue(G grid,T target) {
        var previous=requests.get(target);
        requests.put(target,new Request<>(grid,target,previous==null?order++:previous.order));
    }
    public void flush(ToIntFunction<T> priority,BiConsumer<G,T> transfer) {
        var groups=new IdentityHashMap<G,List<Request<G,T>>>();
        for(var request:requests.values())groups.computeIfAbsent(request.grid,key->new ArrayList<>()).add(request);
        requests.clear();
        for(var group:groups.values()){
            group.sort((left,right)->{int comparison=Integer.compare(priority.applyAsInt(right.target),priority.applyAsInt(left.target));
                return comparison==0?Long.compare(left.order,right.order):comparison;});
            for(var request:group)transfer.accept(request.grid,request.target);
        }
    }
    public void clear(){requests.clear();}
}
