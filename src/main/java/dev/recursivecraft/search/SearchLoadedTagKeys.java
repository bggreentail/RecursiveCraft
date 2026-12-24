package dev.recursivecraft.search;

import java.util.*;
import net.minecraft.tags.TagManager;

/** Keys from the game's FINAL TagManager result, excluding stale registry placeholders. */
public final class SearchLoadedTagKeys {
    private static volatile Set<SearchMappings.TagId> keys=Set.of();
    private SearchLoadedTagKeys(){}
    public static void publish(List<TagManager.LoadResult<?>> results){
        var next=new TreeSet<SearchMappings.TagId>();for(var result:results){String registry=result.key().location().toString();
            if(registry.equals("minecraft:item")||registry.equals("minecraft:block"))for(var id:result.tags().keySet())next.add(new SearchMappings.TagId(registry,id.toString()));
        }keys=Set.copyOf(next);
    }
    public static Set<SearchMappings.TagId> keys(){return keys;}
}
