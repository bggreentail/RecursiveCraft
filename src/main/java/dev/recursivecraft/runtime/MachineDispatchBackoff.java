package dev.recursivecraft.runtime;

import dev.recursivecraft.data.MachineBinding;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/** Failed dispatches may retry next tick; existing lanes still collect every tick. */
final class MachineDispatchBackoff {
    record Key(GlobalPos pos, ResourceLocation recipe, UUID order, int step) { }
    private record Attempt(int delay, long next) { }
    static final class State {
        private final Map<Key, Attempt> attempts = new HashMap<>();
        boolean ready(Key key, long now) {
            var value = attempts.get(key);
            return value == null || now >= value.next();
        }
        void failed(Key key, long now) {
            if (attempts.size() > 4096)
                attempts.entrySet().removeIf(entry -> entry.getValue().next() < now - 200);
            attempts.put(key, new Attempt(1, now + 1));
        }
        void clear(Key key) { attempts.remove(key); }
    }
    private static final Map<MinecraftServer, State> CACHE = new WeakHashMap<>();
    private static Key key(MachineBinding b, ResourceLocation recipe, CraftOrder order, int step) {
        return new Key(GlobalPos.of(b.dimension(), b.position()), recipe, order.id(), step);
    }
    static boolean ready(MinecraftServer server, MachineBinding b, ResourceLocation recipe,
            CraftOrder order, int step, long now) {
        State state = CACHE.get(server);
        return state == null || state.ready(key(b, recipe, order, step), now);
    }
    static void failed(MinecraftServer server, MachineBinding b, ResourceLocation recipe,
            CraftOrder order, int step, long now) {
        CACHE.computeIfAbsent(server, ignored -> new State())
                .failed(key(b, recipe, order, step), now);
    }
    static void clear(MinecraftServer server, MachineBinding b, ResourceLocation recipe,
            CraftOrder order, int step) {
        var state = CACHE.get(server);
        if (state != null) state.clear(key(b, recipe, order, step));
    }
}
