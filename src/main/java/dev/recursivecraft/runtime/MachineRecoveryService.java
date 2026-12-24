package dev.recursivecraft.runtime;

import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/** Persisted drain requests stop only new dispatches. Existing batches finish normally. */
public final class MachineRecoveryService {
    private MachineRecoveryService() { }
    public static String key(MachineBinding binding) { return binding.dimension().location() + "|" + binding.position().asLong(); }
    static boolean blocked(MinecraftServer server, MachineBinding binding) {
        return CraftlineSavedData.get(server).recoveryBlocked(server, binding.networkAnchor())
                || State.get(server).pending.containsKey(key(binding));
    }
    static void remap(MinecraftServer server,MachineBinding alias,MachineBinding primary) {
        var state=State.get(server);var oldKey=key(alias);var newKey=key(primary);
        var owner=state.pending.remove(oldKey);
        if(owner==null)return;
        var network=state.networks.remove(oldKey);
        if(state.pending.putIfAbsent(newKey,owner)==null&&network!=null)state.networks.put(newKey,network);
        state.done.remove(oldKey);state.done.remove(newKey);
        state.messages.remove(oldKey);state.messages.remove(newKey);state.setDirty();
    }
    public static CompoundTag act(ServerPlayer player, AeNetworkLink.ResolvedNetwork network, String action, String key) {
        var state = State.get(player.server);
        var binding = BindingService.activeBindings(player.server,CraftlineSavedData.get(player.server),network.anchor()).stream()
                .filter(b -> key(b).equals(key)).findFirst().orElse(null);
        var result = new CompoundTag(); result.putBoolean("quiet", true);
        if (binding == null || !AeNetworkLink.canAccess(player,network.grid())) {
            result.putString("feedback", "只能回收当前系统中已绑定的机器"); return result;
        }
        var pendingNetwork=state.networks.get(key);
        if(state.pending.containsKey(key)&&(pendingNetwork==null?!player.getUUID().equals(state.pending.get(key))
                :!AeNetworkLink.sameNetwork(player.server,pendingNetwork,network.anchor()))){
            result.putString("feedback","此机器正在由其他系统回收，请等待该系统恢复派发");return result;
        }
        if (action.equals("recover")) { state.pending.put(key, player.getUUID()); state.networks.put(key,network.anchor()); state.done.remove(key); state.messages.remove(key); state.setDirty(); }
        else if (action.equals("resume")) { state.pending.remove(key); state.networks.remove(key); state.done.remove(key); state.messages.remove(key); state.setDirty(); }
        result.putString("feedback", action.equals("recover") ? "已暂停该机新投料；当前批次结束后回收材料" : "已恢复该机派发");
        player.displayClientMessage(Component.literal(result.getString("feedback")), false);
        return result;
    }
    static void tick(MinecraftServer server, long now) {
        if (now % 20 != 0) return;
        var state = State.get(server);
        var data = CraftlineSavedData.get(server);
        for (var entry : new ArrayList<>(state.pending.entrySet())) {
            if (state.done.getOrDefault(entry.getKey(), false)) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getValue());
            if (player == null) continue;
            var anchor=state.networks.get(entry.getKey());
            var handle=anchor==null?NetworkLinkerAccess.first(player):null;
            if(anchor==null&&handle!=null)anchor=AeNetworkLink.read(handle.stack()).orElse(null);
            if(anchor==null)continue;
            var network = AeNetworkLink.resolve(server, anchor).filter(n -> AeNetworkLink.canAccess(player, n.grid())).orElse(null);
            if (network == null) continue;
            if (data.recoveryBlocked(server, network.anchor())) continue;
            var binding = BindingService.activeBindings(server,data,network.anchor()).stream().filter(b -> key(b).equals(entry.getKey())).findFirst().orElse(null);
            if (binding == null) continue;
            var level = server.getLevel(binding.dimension());
            if (level == null || !level.isLoaded(binding.position()) || BindingService.isDestroyed(server, binding)) continue;
            boolean occupied = data.ordersToTick().stream().flatMap(o -> o.machineWaits().stream())
                    .anyMatch(w -> w.dimension().equals(binding.dimension()) && w.position().equals(binding.position()));
            if (occupied) continue;
            var result = MachineExecutor.reclaimAll(player, network.grid(), binding);
            String feedback = result.complete() ? "材料回收完成，机器保持暂停；点击恢复派发可继续使用"
                    : Component.translatable(result.message()).getString();
            String previous = state.messages.put(entry.getKey(), feedback);
            if (!feedback.equals(previous)) player.displayClientMessage(Component.literal(binding.position().toShortString() + "：" + feedback), false);
            if (result.complete()) {
                // Keep the explicit pause until the user resumes. Avoid repeated recovery of outside inserts.
                state.done.put(entry.getKey(), true); state.setDirty();
            }
        }
    }
    public static final class State extends SavedData {
        final Map<String, UUID> pending = new LinkedHashMap<>();
        final Map<String, GlobalPos> networks = new LinkedHashMap<>();
        final Map<String, Boolean> done = new LinkedHashMap<>();
        final Map<String, String> messages = new LinkedHashMap<>();
        static State get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(State::new, State::load), "recursivecraft_machine_recovery");
        }
        static State load(CompoundTag tag, HolderLookup.Provider registries) {
            var state = new State();
            for (String key : tag.getAllKeys()) {
                var value = tag.getCompound(key);
                if (value.hasUUID("owner")) { state.pending.put(key, value.getUUID("owner")); state.done.put(key, value.getBoolean("done")); }
                if(value.contains("network_dimension"))state.networks.put(key,GlobalPos.of(
                        net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                                net.minecraft.resources.ResourceLocation.parse(value.getString("network_dimension"))),
                        net.minecraft.core.BlockPos.of(value.getLong("network_position"))));
            }
            return state;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            pending.forEach((key, owner) -> { var value = new CompoundTag(); value.putUUID("owner", owner); value.putBoolean("done", done.getOrDefault(key, false));
                var anchor=networks.get(key);if(anchor!=null){value.putString("network_dimension",anchor.dimension().location().toString());value.putLong("network_position",anchor.pos().asLong());}
                tag.put(key, value); });
            return tag;
        }
    }
}
