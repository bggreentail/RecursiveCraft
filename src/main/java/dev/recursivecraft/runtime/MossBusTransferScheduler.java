package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.content.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Native AE ticks determine eligibility and rate; this final phase orders eligible bus transfers. */
@EventBusSubscriber(modid="recursivecraft")
public final class MossBusTransferScheduler {
    private static final MossBusPriorityQueue<IGrid,MossIOHost> WORK=new MossBusPriorityQueue<>();
    private MossBusTransferScheduler(){ }
    public static void enqueue(IGrid grid,MossIOHost bus){WORK.enqueue(grid,bus);}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event){WORK.flush(MossIOHost::getPriority,(grid,bus)->bus.io().performScheduledWork(grid));}
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){WORK.clear();}
}
