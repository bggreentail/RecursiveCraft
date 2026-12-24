package dev.recursivecraft.runtime;

import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Server-only live state for linker features that change every tick.
 *
 * <p>Smelting progress used to be written into the held ItemStack every tick. That
 * made vanilla broadcast a new hand stack continuously and produced the visible
 * equip/bobbing animation. Runtime state is keyed by server session, player and terminal UUID;
 * user configuration is still persisted explicitly.</p>
 */
public final class NetworkLinkerUpgradeRuntime {
    private static final String CARRIER_ID = "recursivecraft_terminal_id";
    private static final Map<Key, NetworkLinkerUpgradeData> LIVE = new HashMap<>();
    private record Carrier(Object server, UUID id) { }
    private static final Map<Carrier, Key> OWNERS = new HashMap<>();
    private static final Map<ItemStack, CachedKey> KEYS = new java.util.WeakHashMap<>();
    private record CachedKey(Object server, UUID player, Object custom, Key key) { }

    private NetworkLinkerUpgradeRuntime() { }

    public static NetworkLinkerUpgradeData get(ServerPlayer player, ItemStack linker) {
        Key key = key(player, linker);
        return resolve(key, () -> NetworkLinkerUpgradeData.load(linker));
    }

    static NetworkLinkerUpgradeData resolve(Key key, Supplier<NetworkLinkerUpgradeData> initial) {
        Key previous = OWNERS.put(new Carrier(key.server(), key.carrier()), key);
        if (previous != null && !previous.equals(key)) {
            // Move the live balance, including unflushed progress; never leave a former
            // owner's snapshot able to become authoritative when the terminal returns.
            var transferred = LIVE.remove(previous);
            if (transferred != null) LIVE.put(key, transferred);
        }
        return LIVE.computeIfAbsent(key, ignored -> initial.get());
    }

    /** Persist an intentional player edit while retaining live machine progress. */
    public static void save(ServerPlayer player, NetworkLinkerAccess.Handle handle,
                            NetworkLinkerUpgradeData data) {
        Key key = key(player, handle.stack());
        resolve(key, () -> data);
        LIVE.put(key, data);
        data.save(handle.stack());
        handle.changed();
        KEYS.put(handle.stack(), new CachedKey(player.server, player.getUUID(),
                handle.stack().get(DataComponents.CUSTOM_DATA), key));
    }

    private static Key key(ServerPlayer player, ItemStack linker) {
        Object custom = linker.get(DataComponents.CUSTOM_DATA);
        CachedKey cached = KEYS.get(linker);
        if (cached != null && cached.server() == player.server
                && cached.player().equals(player.getUUID()) && cached.custom() == custom) return cached.key();
        var tag = linker.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        UUID previous = tag.hasUUID(CARRIER_ID) ? tag.getUUID(CARRIER_ID) : null;
        // Split copied UUIDs on independent inventory carriers; AE menu references
        // to the same physical terminal continue using its existing UUID.
        var handles = NetworkLinkerAccess.all(player);
        boolean carried = handles.stream().anyMatch(handle -> handle.stack() == linker);
        var others = carried ? player.server.getPlayerList().getPlayers().stream()
                .flatMap(owner -> NetworkLinkerAccess.all(owner).stream()).filter(handle -> handle.stack() != linker)
                .map(handle -> handle.stack().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag())
                .toList() : java.util.List.<net.minecraft.nbt.CompoundTag>of();
        UUID carrier = carrierIdentity(tag, others);
        if (!carrier.equals(previous)) {
            linker.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        Key key = new Key(player.server, player.getUUID(), carrier);
        KEYS.put(linker, new CachedKey(player.server, player.getUUID(), linker.get(DataComponents.CUSTOM_DATA), key));
        return key;
    }

    static UUID carrierIdentity(net.minecraft.nbt.CompoundTag tag, java.util.List<net.minecraft.nbt.CompoundTag> others) {
        UUID carrier = tag.hasUUID(CARRIER_ID) ? tag.getUUID(CARRIER_ID) : UUID.randomUUID();
        for (var other : others) if (other.hasUUID(CARRIER_ID) && carrier.equals(other.getUUID(CARRIER_ID))) {
            carrier = UUID.randomUUID();
            break;
        }
        tag.putUUID(CARRIER_ID, carrier);
        return carrier;
    }

    // Network binding and installed upgrades can change without changing ownership.
    record Key(Object server, UUID player, UUID carrier) { }

    private static void persist(ServerPlayer player) {
        for (var handle : NetworkLinkerAccess.all(player)) {
            var data = LIVE.get(key(player, handle.stack()));
            if (data != null) {
                data.save(handle.stack());
                handle.changed();
            }
        }
    }

    public static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        persist(player);
        clearPlayer(player.server, player.getUUID());
    }

    static void clearPlayer(Object server, UUID player) {
        LIVE.keySet().removeIf(key -> key.server() == server && key.player().equals(player));
        OWNERS.values().removeIf(key -> key.server() == server && key.player().equals(player));
        KEYS.values().removeIf(key -> key.server() == server && key.player().equals(player));
    }

    public static void onStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        event.getServer().getPlayerList().getPlayers().forEach(NetworkLinkerUpgradeRuntime::persist);
    }

    public static void onStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        clearSession(event.getServer());
    }

    static void clearSession(Object server) {
        LIVE.keySet().removeIf(key -> key.server() == server);
        OWNERS.keySet().removeIf(key -> key.server() == server);
        KEYS.values().removeIf(key -> key.server() == server);
    }
}
