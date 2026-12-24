package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.*;
import dev.recursivecraft.content.*;
import java.util.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** One initial/reconciliation enumeration per actual grid, never from a container getter or GUI opening. */
@EventBusSubscriber(modid="recursivecraft")
public final class MossInterfaceStocks {
    private MossInterfaceStocks(){}
    private static final Map<IGrid,Stock> GRIDS=new IdentityHashMap<>();
    private static final class Stock {
        final Set<MossInterfaceBlockEntity> members=Collections.newSetFromMap(new IdentityHashMap<>());
        Map<AEKey,Long> amounts=new HashMap<>();
        final Map<AEItemKey,Observed> observed=new HashMap<>();
        MossInterfaceSnapshotBatch<AEKey> batch;
        long started;
        boolean ready;
        long lastScan=Long.MIN_VALUE;
    }
    private record Observed(long tick,long amount){}
    public static void join(IGrid grid,MossInterfaceBlockEntity be){
        var stock=GRIDS.computeIfAbsent(grid,g->new Stock());
        if(stock.members.add(be)&&stock.ready)be.seedStock(stock.amounts);
    }
    public static void leave(IGrid grid,MossInterfaceBlockEntity be){
        var stock=GRIDS.get(grid);if(stock!=null){stock.members.remove(be);if(stock.members.isEmpty())GRIDS.remove(grid);}
    }
    public static void refresh(IGrid grid,MossInterfaceBlockEntity be){var stock=GRIDS.get(grid);if(stock!=null&&stock.ready)be.seedStock(stock.amounts);}
    public static void change(IGrid grid,AEItemKey key,long amount,long now){
        var stock=GRIDS.get(grid);if(stock==null)return;
        stock.observed.put(key,new Observed(now,Math.max(0,amount)));if(!stock.ready)return;
        if(stock.amounts.getOrDefault(key,0L)==Math.max(0,amount))return;
        if(amount>0)stock.amounts.put(key,amount);else stock.amounts.remove(key);
        for(var member:List.copyOf(stock.members))member.stockChanged(key,amount);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        long now=event.getServer().getTickCount();
        for(var entry:List.copyOf(GRIDS.entrySet())){
            var grid=entry.getKey();var stock=entry.getValue();
            if(stock.batch==null&&stock.ready&&now-stock.lastScan<20)continue;
            if(stock.batch==null){
                try(var guard=MossInterfaceAccessGuard.enter(grid)){
                    if(!guard.entered()){for(var member:List.copyOf(stock.members))member.nestedAccess();continue;}
                    // AE's native cache refresh/copy is synchronous. Subsequent snapshot traversal is budgeted.
                    var owned=new KeyCounter();owned.addAll(grid.getStorageService().getCachedInventory());
                    stock.started=now;stock.batch=new MossInterfaceSnapshotBatch<>(owned.iterator(),key->key instanceof AEItemKey);
                }
            }
            if(!stock.batch.step(1024))continue;
            var next=stock.batch.result();stock.batch=null;
            // Events are newer than a cache that can lag one tick; retain them across a multi-tick batch.
            stock.observed.forEach((key,value)->{if(value.tick>=stock.started-1){if(value.amount>0)next.put(key,value.amount);else next.remove(key);}});
            stock.observed.entrySet().removeIf(value->value.getValue().tick<now-1);
            // The cache is advisory; only authoritative per-key extraction can authorize transfers.
            var changed=new HashSet<>(stock.amounts.keySet());changed.addAll(next.keySet());
            var old=stock.amounts;stock.amounts=next;
            boolean initial=!stock.ready;stock.ready=true;stock.lastScan=now;
            for(var member:List.copyOf(stock.members)){
                if(initial)member.seedStock(stock.amounts);
                else for(var key:changed)if(key instanceof AEItemKey item&&!Objects.equals(old.get(key),next.get(key)))member.stockChanged(item,next.getOrDefault(key,0L));
            }
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){GRIDS.clear();}
}
