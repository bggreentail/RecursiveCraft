package dev.recursivecraft.search;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.core.component.DataComponents;
import static dev.recursivecraft.search.SearchMappings.*;

/** Read only on the game/client thread. Includes present-but-empty tags without creating tags. */
public final class SearchRegistrySnapshot {
    private SearchRegistrySnapshot(){}
    public static Universe capture(){return capture(null);}
    public static Universe capture(Set<TagId> loadedKeys){
        var tags=new TreeMap<TagId,Set<String>>();
        BuiltInRegistries.ITEM.getTagNames().forEach(key->BuiltInRegistries.ITEM.getTag(key).ifPresent(set->{
            if(loadedKeys!=null&&!loadedKeys.contains(new TagId("minecraft:item",key.location().toString())))return;
            var values=new TreeSet<String>();set.forEach(holder->values.add(BuiltInRegistries.ITEM.getKey(holder.value()).toString()));
            tags.put(new TagId("minecraft:item",key.location().toString()),Set.copyOf(values));
        }));
        BuiltInRegistries.BLOCK.getTagNames().forEach(key->BuiltInRegistries.BLOCK.getTag(key).ifPresent(set->{
            if(loadedKeys!=null&&!loadedKeys.contains(new TagId("minecraft:block",key.location().toString())))return;
            var values=new TreeSet<String>();set.forEach(holder->values.add(BuiltInRegistries.BLOCK.getKey(holder.value()).toString()));
            tags.put(new TagId("minecraft:block",key.location().toString()),Set.copyOf(values));
        }));
        var items=new TreeSet<String>();var blocks=new TreeMap<String,Set<String>>();var properties=new TreeMap<String,EnhancedSearchIndex.Fact>();
        for(var item:BuiltInRegistries.ITEM){String id=BuiltInRegistries.ITEM.getKey(item).toString();items.add(id);
            if(item instanceof BlockItem block)blocks.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString(),k->new TreeSet<>()).add(id);}
        // The native map includes wall variants of signs/torches as well as their standing blocks.
        Item.BY_BLOCK.forEach((block,item)->{if(item!=Items.AIR)blocks.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(block).toString(),k->new TreeSet<>()).add(BuiltInRegistries.ITEM.getKey(item).toString());});
        var memberships=new HashMap<String,Set<String>>();var projection=new Universe(tags,items,blocks);
        for(var tag:tags.keySet())for(String id:projection.projected(tag))memberships.computeIfAbsent(id,k->new TreeSet<>()).add(tag.key());
        for(var item:BuiltInRegistries.ITEM){String id=BuiltInRegistries.ITEM.getKey(item).toString();var stack=item.getDefaultInstance();
            properties.put(id,new EnhancedSearchIndex.Fact(id,stack.getHoverName().getString(),item instanceof BlockItem,memberships.getOrDefault(id,Set.of()),stack.getMaxStackSize(),stack.getMaxDamage(),stack.has(DataComponents.FOOD),stack.has(DataComponents.TOOL)||item instanceof TieredItem,""));}
        return new Universe(tags,items,blocks,properties);
    }
}
