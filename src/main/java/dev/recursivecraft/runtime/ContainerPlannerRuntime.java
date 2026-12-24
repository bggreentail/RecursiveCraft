package dev.recursivecraft.runtime;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import dev.recursivecraft.content.ContainerPlannerBlockEntity;

/** Wait for a bounded first inventory pass without publishing a false missing-material result. */
@EventBusSubscriber(modid="recursivecraft")
public final class ContainerPlannerRuntime {
    private static final Map<UUID,PlanningSessionService.Session> WAITING=new LinkedHashMap<>();
    private static final LinkedHashSet<ContainerPlannerBlockEntity> SCANS=new LinkedHashSet<>();
    public static void enqueue(ContainerPlannerBlockEntity planner){SCANS.add(planner);}
    static void retry(ServerPlayer player,PlanningSessionService.Session session){WAITING.put(player.getUUID(),session);}
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        // At most 4096 slots per server tick, round-robin across all loaded planners.
        for(int i=0;i<16&&!SCANS.isEmpty();i++){var it=SCANS.iterator();var planner=it.next();it.remove();planner.scanInventory();}
        for(var entry:List.copyOf(WAITING.entrySet())){
            var player=event.getServer().getPlayerList().getPlayer(entry.getKey());
            if(player==null||PlanningSessionService.currentSession(player)!=entry.getValue()){WAITING.remove(entry.getKey());continue;}
            var planner=ContainerPlannerBlockEntity.find(player.server,entry.getValue().anchor());
            if(planner!=null&&planner.healthy()&&!planner.inventoryReady())continue;
            WAITING.remove(entry.getKey());ClientPlanningService.request(player,entry.getValue());
        }
    }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){WAITING.clear();SCANS.clear();}
}
