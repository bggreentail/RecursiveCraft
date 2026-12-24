package dev.recursivecraft.integration.ae2;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Bounded main-thread resolver cache for automatic work; explicit interactions stay live. */
@EventBusSubscriber(modid = "recursivecraft")
public final class MachineNetworkCache {
    /** Item-bound upgrades validate planner identity before consulting the position cache. */
    public static Optional<AeNetworkLink.ResolvedNetwork> resolve(MinecraftServer server, net.minecraft.world.item.ItemStack linker) {
        if (dev.recursivecraft.content.ContainerPlannerBlockEntity.linked(linker)) return AeNetworkLink.resolve(server, linker);
        return AeNetworkLink.read(linker).flatMap(anchor -> resolve(server, anchor));
    }
    private record Entry(int tick, Optional<AeNetworkLink.ResolvedNetwork> network) { }
    private static final Map<GlobalPos, Entry> CACHE = new HashMap<>();
    private static MinecraftServer current;
    private MachineNetworkCache() { }

    public static Optional<AeNetworkLink.ResolvedNetwork> resolve(MinecraftServer server, GlobalPos anchor) {
        if (anchor == null || !server.isSameThread()) return Optional.empty();
        if (current != server) { CACHE.clear(); current = server; }
        int now = server.getTickCount();
        Entry entry = CACHE.get(anchor);
        if (entry != null && now - entry.tick() < 20) {
            if (entry.network().isEmpty()) return Optional.empty();
            var network = entry.network().get();
            if (network.actionableNode().isActive() && network.actionableNode().getGrid() == network.grid()
                    && network.level().hasChunkAt(anchor.pos())) return entry.network();
        }
        if (CACHE.size() >= 1024) CACHE.clear();
        var result = AeNetworkLink.resolve(server, anchor);
        CACHE.put(anchor, new Entry(now, result));
        return result;
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { CACHE.clear(); current = null; }
}
