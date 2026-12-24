package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.network.TerminalFeaturePayloads;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 终端「合成执行」页的加速倍率条。
 *
 * <p>与「加速升级」页共用同一份设置：时长取 {@link NetworkLinkerUpgradeData#accelerationTicks()}，
 * 付费方式取 {@code accelerationFluid()}。
 *
 * <p>倍率保存在每个订单上，并覆盖该订单的全部工作机器。切换订单时各自保留倍率，
 * 机器换人 / 新机器开始工作 / 机器收工在下一轮对齐里更新。
 *
 * <p>校验一律走服务端：客户端只说「哪个订单、哪一步、多少倍率」，机器由服务端按绑定自己解析，
 * 避免客户端伪造坐标去加速别人的机器。{@code orderId} 还兼作「确认你连的是这个网络」的凭据，
 * 以及订单收尾时撤回它自己那批机器加速的依据。
 */
public final class OrderAccelerationService {
    private OrderAccelerationService() {}

    /** 一台待加速的机器，以及它当前服务的是哪个订单（订单收尾时要按订单撤回）。 */
    private record Target(UUID orderId, CraftOrder.MachineWait lane) {}

    /**
     * 设置当前订单的加速倍率，并立即套到该订单当前所有正在工作的机器上。
     *
     * @param orderId 必须是操作者自己的任务：它决定「你连的是哪个 AE 网络」这道校验，
     *                也是订单收尾时撤回它自己那批机器加速的依据。
     * @param step    协议保留字段；同一订单的所有机器通道共同加速。
     * @param factor  倍率；{@code <=0} 表示只关闭当前订单的加速。
     */
    public static void accelerate(ServerPlayer player, UUID orderId, int step, int factor) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        CraftOrder order = data.order(orderId);
        if (order == null) {
            reply(player, "找不到该任务", true);
            return;
        }
        if (!order.owner().equals(player.getUUID())) {
            // 加速花的是操作者自己的资源（时间银行 / 终端所在网络的时间流体），
            // 而收益落在「操作者名下所有正在工作的机器」上，所以只允许给本人的任务加速，
            // 否则会出现「扣了 A 的钱、加速了 B 的机器」这种对不上账的语义。
            reply(player, "只能给自己的任务加速", true);
            return;
        }
        GlobalPos heldAnchor = TerminalService.linkedAnchor(player).orElse(null);
        AeNetworkLink.ResolvedNetwork network =
                AeNetworkLink.resolve(player.server, order.networkAnchor()).orElse(null);
        if (heldAnchor == null || !AeNetworkLink.same(heldAnchor, order.networkAnchor())
                || network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            reply(player, "终端未连接该任务所在的 AE 网络", true);
            return;
        }
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        if (handle == null) {
            reply(player, "请携带已安装加速升级的终端", true);
            return;
        }
        NetworkLinkerUpgradeData upgrades = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
        if (!upgrades.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION)) {
            reply(player, "终端尚未安装加速升级", true);
            return;
        }
        // Each order owns its speed. Other orders and accelerated regions keep their settings.
        if (factor <= 0) {
            order.setAcceleration(0);
            ExperienceAccelerationService.stopContinuous(order.id());
            data.changed();
            follow(player.server);
            reply(player, "已关闭当前任务的加速", false);
            return;
        }
        factor = ExperienceAccelerationService.clampFactor(factor);
        order.setAcceleration(factor);
        data.changed();
        // 真正落地的倍率（2 的幂、夹在 JDT 上限内）：只用来给客户端挑音高，见 AccelerationSound。
        int applied = ExperienceAccelerationService.clampFactor(factor);
        int machines = applyOrder(player, handle, upgrades, order);
        if (machines <= 0) {
            reply(player, "加速倍率 ×" + factor + "，等待机器开始工作后自动加速（当前没有在跑的机器）", false, applied);
            return;
        }
        reply(player, "当前任务加速倍率 ×" + factor + "，正在加速 " + machines + " 台工作机器", false, applied);
    }

    /**
     * 把该订单倍率套到它的全部工作机器上，返回目标机器台数。
     *
     * <p>去重按机器坐标做：同一台机器理论上只会被一个订单占用，但并行预算与通道预留都失效时
     * 仍可能重复出现，重复挂会叠成两份计费。
     */
    private static int applyOrder(ServerPlayer player, NetworkLinkerAccess.Handle handle,
            NetworkLinkerUpgradeData upgrades, CraftOrder order) {
        int factor = order.acceleration();
        if (factor < 2) return 0;
        int machines = 0;
        for (CraftOrder.MachineWait lane : order.machineWaits()) {
            ServerLevel level = player.server.getLevel(lane.dimension());
            if (level == null || !level.isLoaded(lane.position())) continue;
            ExperienceAccelerationService.applyContinuousOrder(player, handle, upgrades,
                    level, lane.position(), factor, order.id());
            machines++;
        }
        return machines;
    }

    /**
     * 该玩家所有正在工作的机器：所有非终态订单的全部机器通道。
     *
     * <p>以前只取 {@code order.activeMachineWait()}（当前步骤的第一台），所以同一订单并行跑多台、
     * 或者同时跑多个订单时，其余机器都吃不到加速。
     */
    private static List<Target> workingMachines(CraftlineSavedData data, UUID owner) {
        Map<GlobalPos, Target> unique = new LinkedHashMap<>();
        for (CraftOrder order : data.ordersToTick()) {
            if (order.terminal() || !order.owner().equals(owner)) continue;
            for (CraftOrder.MachineWait wait : order.machineWaits()) {
                unique.putIfAbsent(GlobalPos.of(wait.dimension(), wait.position()),
                        new Target(order.id(), wait));
            }
        }
        return new ArrayList<>(unique.values());
    }

    /**
     * 持续加速的「跟随」：每 5 tick 走一遍，让加速始终覆盖该玩家当前**所有**在工作的机器，
     * 直到订单跑完（或玩家把倍率调回 0）。玩家离线 / 终端拔掉加速升级时同样会撤掉。
     */
    public static void follow(MinecraftServer server) {
        CraftlineSavedData data = CraftlineSavedData.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID owner = player.getUUID();
            NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
            if (handle == null) {
                ExperienceAccelerationService.stopContinuousForPlayer(owner);
                continue;
            }
            NetworkLinkerUpgradeData upgrades = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
            if (!upgrades.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION)) {
                ExperienceAccelerationService.stopContinuousForPlayer(owner);
                continue;
            }
            // 订单那条（合成执行页的倍率条，0 档 = 关）与**加速选区**那条是并列的两份来源，
            // 共用同一份 retainContinuous 白名单 —— 必须一次算全再收口，否则谁后跑谁把对方撤掉。
            List<Target> targets = workingMachines(data, owner);
            List<AccelerationRegionService.Target> regionTargets =
                    AccelerationRegionService.targets(player, upgrades);
            // 同一台机器可能同时落在「订单的机器通道」和「加速选区」里：按坐标**合并成一条**，
            // 倍率取大的那个（不会重复计费，也不会被后跑的那条把倍率冲小）。
            record Applied(ServerLevel level, BlockPos pos, int factor, UUID orderId) { }
            Map<GlobalPos, Applied> merged = new LinkedHashMap<>();
            for (Target target : targets) {
                CraftOrder order = data.order(target.orderId());
                int factor = order == null ? 0 : order.acceleration();
                if (factor < 2) continue;
                ServerLevel level = server.getLevel(target.lane().dimension());
                if (level == null || !level.isLoaded(target.lane().position())) continue;
                merged.put(GlobalPos.of(target.lane().dimension(), target.lane().position()),
                        new Applied(level, target.lane().position(), factor, target.orderId()));
            }
            for (AccelerationRegionService.Target target : regionTargets) {
                GlobalPos key = GlobalPos.of(target.level().dimension(), target.pos());
                Applied order = merged.get(key);
                if (order == null || target.factor() > order.factor()) {
                    merged.put(key, new Applied(target.level(), target.pos(), target.factor(), null));
                }
            }
            // 两份都没有 → 该玩家名下不该留任何持续加速（这就是原来的「全部收掉」）
            if (merged.isEmpty()) {
                ExperienceAccelerationService.stopContinuousForPlayer(owner);
                continue;
            }
            // 先按整批目标收口，再逐个补挂：机器收工 / 换机器都会在这里跟上。
            ExperienceAccelerationService.retainContinuous(owner, merged.keySet());
            for (Applied applied : merged.values()) {
                ExperienceAccelerationService.applyContinuousOrder(player, handle, upgrades,
                        applied.level(), applied.pos(), applied.factor(), applied.orderId());
            }
        }
    }

    /**
     * 订单收尾（完成 / 取消）时撤掉该订单占用机器的加速。
     */
    public static void onOrderClosed(MinecraftServer server, CraftOrder order) {
        if (order == null) return;
        order.setAcceleration(0);
        ExperienceAccelerationService.stopContinuous(order.id());
        CraftlineSavedData.get(server).changed();
    }

    /** 沿用加速反馈的同一条通道：动作栏提示 + 音效，并顺带把最新加速状态推给客户端。 */
    private static void reply(ServerPlayer player, String message, boolean failed) {
        reply(player, message, failed, 0);
    }

    /**
     * @param applied 真正落地的倍率（{@code 0} = 没加成）。客户端拿它挑音高，
     *                口径见 {@code AccelerationSound}：铁木琴、{@code 2^((档位-5)/12)}。
     */
    private static void reply(ServerPlayer player, String message, boolean failed, int applied) {
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        CompoundTag data = handle == null
                ? new CompoundTag()
                : ExperienceAccelerationService.state(
                        player, NetworkLinkerUpgradeRuntime.get(player, handle.stack()));
        data.putString("feedback", message);
        data.putBoolean("failed", failed);
        data.putBoolean("quiet", true);
        if (applied >= 2) data.putInt("accel_factor", applied);
        PacketDistributor.sendToPlayer(player, new TerminalFeaturePayloads.Reply("acceleration", data));
    }
}
