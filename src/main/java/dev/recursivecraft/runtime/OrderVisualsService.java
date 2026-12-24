package dev.recursivecraft.runtime;

import dev.recursivecraft.network.OrderVisualsPayload;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Coalesce server-thread work into small owner-only packets, never broadcast an entire order per receipt. */
final class OrderVisualsService {
    private record Key(UUID order,int step,String dimension,long position) { }
    private static final Map<UUID,LinkedHashMap<Key,OrderVisualsPayload.Activity>> pending = new HashMap<>();
    private OrderVisualsService() { }
    static void beginTick() { pending.clear(); }
    static void receipt(CraftOrder order,int step,long returned,CraftOrder.MachineWait wait,boolean active) {
        if (step < 0 || step >= order.steps().size()) return;
        String dim=wait==null?"":wait.dimension().location().toString();
        long pos=wait==null?0:wait.position().asLong();
        var key=new Key(order.id(),step,dim,pos);
        var entries=pending.computeIfAbsent(order.owner(),ignored -> new LinkedHashMap<>());
        var previous=entries.get(key);
        long amount=previous==null?returned:add(previous.returned(),returned);
        entries.put(key,new OrderVisualsPayload.Activity(order.id(),step,amount,order.returnedAmount(step),
                dim,pos,wait==null?"":wait.blockId().toString(),active));
    }
    static void flush(MinecraftServer server,List<CraftOrder> orders,long tick) {
        if (tick%10==0) {
            Map<UUID,Integer> counts=new HashMap<>();
            for (var order:orders) {
                if (order.terminal() || order.status()==CraftOrder.Status.PAUSED) continue;
                var player=server.getPlayerList().getPlayer(order.owner());
                if (player==null) continue;
                for (var wait:order.machineWaits()) {
                    if (!player.level().dimension().equals(wait.dimension())
                            || player.distanceToSqr(wait.position().getX()+.5,wait.position().getY()+.5,
                                    wait.position().getZ()+.5)>128*128) continue;
                    if (counts.merge(order.owner(),1,Integer::sum)>64) continue;
                    receipt(order,wait.stepIndex(),0,wait,true);
                }
            }
        }
        pending.forEach((owner,entries) -> {
            var player=server.getPlayerList().getPlayer(owner);
            if (player==null) return;
            var values=new ArrayList<>(entries.values());
            // Chunk actual receipts rather than losing completion flashes on large batches.
            for(int offset=0;offset<values.size();offset+=256) {
                PacketDistributor.sendToPlayer(player,new OrderVisualsPayload(
                        values.subList(offset,Math.min(values.size(),offset+256))));
            }
        });
        pending.clear();
    }
    private static long add(long a,long b) { return a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b; }
}
