package dev.recursivecraft.runtime;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.ProjectionPayloads;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Future;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Submits standalone AE2 crafting jobs whose final output returns to network storage. */
public final class AeCraftRequestService {
    private static final int MAX_PENDING_PER_PLAYER = 32;
    private static final List<Pending> PENDING = new ArrayList<>();

    private AeCraftRequestService() {
    }

    public static void request(
            ServerPlayer player, AeNetworkLink.ResolvedNetwork network,
            CraftResource resource, long amount) {
        if (resource == null || amount < 1 || amount > 1_000_000L) {
            ProjectionPayloads.sendResult(player, false, "AE 合成请求数量无效");
            return;
        }
        long pendingForPlayer = PENDING.stream().filter(value -> value.player().equals(player.getUUID())).count();
        if (pendingForPlayer >= MAX_PENDING_PER_PLAYER) {
            ProjectionPayloads.sendResult(player, false, "AE 合成计算队列已满");
            return;
        }
        AEKey key = AeStorageAccess.key(resource, player.registryAccess());
        if (key == null || !network.grid().getCraftingService().isCraftable(key)) {
            ProjectionPayloads.sendResult(player, false, "AE 网络没有该物品的可用处理样板");
            return;
        }
        IActionSource source = IActionSource.ofPlayer(player);
        ICraftingSimulationRequester requester = new ICraftingSimulationRequester() {
            @Override public IActionSource getActionSource() { return source; }
            @Override public appeng.api.networking.IGridNode getGridNode() {
                return network.actionableNode();
            }
        };
        Future<ICraftingPlan> future = network.grid().getCraftingService().beginCraftingCalculation(
                network.level(), requester, key, amount, CalculationStrategy.REPORT_MISSING_ITEMS);
        PENDING.add(new Pending(player.server, player.getUUID(), network.anchor(), resource, amount, future));
        ProjectionPayloads.sendResult(player, true,
                "已请求 AE 计算 " + resource.id() + " ×" + amount);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        Iterator<Pending> iterator = PENDING.iterator();
        while (iterator.hasNext()) {
            Pending pending = iterator.next();
            if (pending.server() != event.getServer()) {
                pending.future().cancel(true);
                iterator.remove();
                continue;
            }
            if (!pending.future().isDone()) continue;
            iterator.remove();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(pending.player());
            if (player == null) continue;
            try {
                ICraftingPlan plan = pending.future().get();
                var network = AeNetworkLink.resolve(event.getServer(), pending.anchor()).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
                    ProjectionPayloads.sendResult(player, false, "AE 网络已离线或权限已变更");
                    continue;
                }
                var submitted = network.grid().getCraftingService().submitJob(
                        plan, null, null, false, IActionSource.ofPlayer(player));
                if (submitted.successful()) {
                    ProjectionPayloads.sendResult(player, true,
                            "AE 合成已提交，产物将自动返回网络");
                } else {
                    ProjectionPayloads.sendResult(player, false,
                            "AE 合成提交失败：" + submitted.errorCode().name());
                }
            } catch (Exception error) {
                ProjectionPayloads.sendResult(player, false,
                        "AE 合成计算失败：" + error.getClass().getSimpleName());
            }
        }
    }

    private record Pending(
            MinecraftServer server, UUID player, GlobalPos anchor, CraftResource resource, long amount,
            Future<ICraftingPlan> future) {
    }
}
