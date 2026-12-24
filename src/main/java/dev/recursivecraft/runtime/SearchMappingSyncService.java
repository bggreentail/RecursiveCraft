package dev.recursivecraft.runtime;

import com.google.gson.Gson;
import dev.recursivecraft.search.*;
import dev.recursivecraft.network.SearchPayloads;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="recursivecraft")
public final class SearchMappingSyncService {
    private static long version;
    private SearchMappingSyncService(){}
    @SubscribeEvent public static void sync(OnDatapackSyncEvent event){
        if(event.getPlayer()==null) dev.recursivecraft.content.MossBusFilterCatalog.invalidate();
        var server=event.getPlayerList().getServer();
        var root=SearchMappingFiles.encode(SearchMappingFiles.load(server.getResourceManager()),SearchMappingFiles.mods());
        var keys=new com.google.gson.JsonArray();SearchLoadedTagKeys.keys().stream().sorted().forEach(key->{var o=new com.google.gson.JsonObject();o.addProperty("registry",key.registry());o.addProperty("tag",key.id());keys.add(o);});root.add("loadedTags",keys);
        String json=new Gson().toJson(root);
        var chunks=SearchMappingTransfer.split(json);int count=chunks.size();
        if(count>SearchMappingTransfer.MAX_CHUNKS){org.slf4j.LoggerFactory.getLogger("RecursiveCraftSearch").error("Search mappings exceed 4M character sync limit");return;}
        long next=++version;
        var players=event.getPlayer()==null?event.getPlayerList().getPlayers():java.util.List.of(event.getPlayer());
        for(int i=0;i<count;i++){
            var payload=new SearchPayloads.Mappings(next,i,count,chunks.get(i));
            for(var player:players)PacketDistributor.sendToPlayer(player,payload);
        }
    }
}
