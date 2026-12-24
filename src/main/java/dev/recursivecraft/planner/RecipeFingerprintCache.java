package dev.recursivecraft.planner;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Function;

/** Bounded structural cache. Never contains inventory, feasibility or order quantities. */
public final class RecipeFingerprintCache<K> {
    private record Entry<K>(List<K> recipes,String fingerprint) {}
    private final ArrayDeque<Entry<K>> entries=new ArrayDeque<>();
    private final Function<K,String> encode;
    private final Function<K,String> identity;
    private record Encoded<K>(K value,String text) {}
    private final java.util.LinkedHashMap<String,Encoded<K>> rows=new java.util.LinkedHashMap<>(16,.75F,true);

    public RecipeFingerprintCache(Function<K,String> encode) {this(encode,null);}
    public RecipeFingerprintCache(Function<K,String> encode,Function<K,String> identity) {this.encode=encode;this.identity=identity;}

    private String encoded(K value) {
        if(identity==null)return encode.apply(value);
        String id=identity.apply(value);var old=rows.get(id);
        if(old!=null && old.value().equals(value))return old.text();
        String text=encode.apply(value);rows.put(id,new Encoded<>(value,text));
        while(rows.size()>65_536)rows.remove(rows.keySet().iterator().next());return text;
    }

    public synchronized String fingerprint(List<K> recipes) {
        for(var entry:entries)if(entry.recipes().equals(recipes))return entry.fingerprint();
        String fingerprint=PlanSnapshotKey.recipeFingerprint(recipes.stream().map(this::encoded).toList());
        entries.addFirst(new Entry<>(List.copyOf(recipes),fingerprint));
        while(entries.size()>4)entries.removeLast();
        return fingerprint;
    }
}
