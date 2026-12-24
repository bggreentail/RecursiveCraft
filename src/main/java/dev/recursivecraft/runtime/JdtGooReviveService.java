package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * Detects bound goo (gel) blocks that have exhausted and applies the configured strategy.
 *
 * <p>The two outcomes share one trigger but never overlap: with the auto-refill toggle off the
 * binding is dropped and the player is told; with it on the gel is revived from the network and the
 * recipe stays. Reviving and detection happen in the same pass, and only an actual shortage of the
 * revival item downgrades to the unbind path.
 */
public final class JdtGooReviveService {
    /** Goo conversions take minutes, so polling every couple of seconds is more than enough. */
    private static final int SCAN_INTERVAL = 40;

    /** 力竭提醒限速：每块凝胶 30 秒最多一条，避免多块凝胶同时力竭时刷屏。 */
    private static final java.util.Map<BlockPos, Long> LAST_NOTICE = new java.util.HashMap<>();
    private static final long NOTICE_INTERVAL = 600L;

    private JdtGooReviveService() {
    }

    /**
     * 把该玩家名下所有「已绑定的凝胶」的自动补充开关一次设成同一值，返回实际改动的凝胶数量。
     * 规划树上的「自动补充全部凝胶原料」按钮走这里。
     */
    public static int setGlobalAutoRefill(ServerPlayer player, boolean enabled) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        data.setGooAutoRefillGlobal(enabled);
        int affected = 0;
        for (MachineBinding binding : data.allBindings()) {
            var network=AeNetworkLink.resolve(player.server,binding.networkAnchor()).orElse(null);
            if(network==null||!AeNetworkLink.canAccess(player,network.grid()))continue;
            if (binding.recipeFamilies().stream().noneMatch(JustDireGooCompat.families()::contains)) continue;
            ServerLevel level = player.server.getLevel(binding.dimension());
            if (level == null || !level.isLoaded(binding.position())) continue;
            if (!JustDireGooCompat.isGoo(level, binding.position())) continue;
            affected++;
        }
        return affected;
    }

    static void onServerTick(MinecraftServer server) {
        if (!JustDireGooCompat.present() || !JustDireGooCompat.canDie()) return;
        ServerLevel overworld = server.overworld();
        if (overworld == null || overworld.getGameTime() % SCAN_INTERVAL != 0) return;
        scan(server);
    }

    /** The actual scan, separated from the throttle so tests can drive it directly. */
    static void scan(MinecraftServer server) {
        CraftlineSavedData data = CraftlineSavedData.get(server);
        for (MachineBinding binding : data.allBindings()) {
            if (binding.recipeFamilies().stream().noneMatch(JustDireGooCompat.families()::contains)) continue;
            ServerLevel level = server.getLevel(binding.dimension());
            if (level == null || !level.isLoaded(binding.position())) continue;
            BlockPos goo = binding.position();
            if (!JustDireGooCompat.isGoo(level, goo)) continue;
            if (JustDireGooCompat.alive(level.getBlockState(goo))) continue;
            handleExhausted(server, data, level, binding, goo);
        }
    }

    private static void handleExhausted(
            MinecraftServer server, CraftlineSavedData data,
            ServerLevel level, MachineBinding binding, BlockPos goo) {
        ServerPlayer player = server.getPlayerList().getPlayer(binding.owner());
        // Check the toggle before doing anything: unbinding only ever happens on the OFF branch, or
        // on the ON branch when (and only when) the revival item is missing.
        if (data.gooAutoRefillGlobal()) {
            if (tryRevive(server, binding, level, goo)) {
                notify(player, "message.recursivecraft.jdt_goo_revived");
                return;
            }
            // 全局开关开着就**绝不删配方**：多块凝胶同时力竭而复活物不够时，
            // 先到的那块复活成功、后到的必须等下一轮，不能把配方解绑掉。
            notifyThrottled(server, goo, player, "message.recursivecraft.jdt_goo_revive_waiting");
        } else {
            data.removeBinding(binding.id());
            notify(player, "message.recursivecraft.jdt_goo_unbound");
        }
    }

    private static boolean tryRevive(
            MinecraftServer server, MachineBinding binding, ServerLevel level, BlockPos goo) {
        var network = AeNetworkLink.resolve(server, binding.networkAnchor()).orElse(null);
        if (network == null) return false;
        ServerPlayer player = server.getPlayerList().getPlayer(binding.owner());
        if(player==null||!AeNetworkLink.canAccess(player,network.grid()))player=server.getPlayerList().getPlayers().stream()
                .filter(p->AeNetworkLink.canAccess(p,network.grid())).findFirst().orElse(null);
        if(player==null)return false;
        return feed(player, network.grid(), level, goo);
    }

    /**
     * 从网络取一个该阶复活物喂给凝胶。
     *
     * <p>JDT 里「喂食」与「力竭后复活」是**同一条交互**（放下时默认未激活，右键喂食物才 ALIVE）：
     * 所以首次喂食与力竭复活共用这一个入口，投料前发现未激活也直接调它。
     */
    public static boolean feed(ServerPlayer player, IGrid grid, ServerLevel level, BlockPos goo) {
        int tier = JustDireGooCompat.tier(level, goo);
        if (tier <= 0) return false;
        Ingredient ingredient = JustDireGooCompat.revivalIngredient(tier);
        if (ingredient.isEmpty()) return false;
        var candidates = AeStorageAccess.matching(grid, ingredient);
        if (candidates.isEmpty()) return false;
        AEItemKey key = candidates.get(0).key();
        if (AeStorageAccess.extract(grid, key, 1, true, player) < 1) return false;
        long taken = AeStorageAccess.extract(grid, key, 1, false, player);
        if (taken < 1) return false;
        boolean fed = JustDireGooCompat.revive(level, goo);
        if (!fed && taken > 0) {
            // The gel vanished or changed under us; give the revival item back.
            AeStorageAccess.insert(grid, key, taken, false, player);
        }
        return fed;
    }

    /** 同一块凝胶的提醒限速，避免每 40 tick 扫一次就刷一条。 */
    private static void notifyThrottled(
            MinecraftServer server, BlockPos goo, ServerPlayer player, String key) {
        long now = server.overworld() == null ? 0L : server.overworld().getGameTime();
        Long next = LAST_NOTICE.get(goo);
        if (next != null && now < next) return;
        LAST_NOTICE.put(goo, now + NOTICE_INTERVAL);
        notify(player, key);
    }

    private static void notify(ServerPlayer player, String key) {
        if (player == null) return;
        player.sendSystemMessage(Component.translatable(key));
    }
}
