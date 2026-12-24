package dev.recursivecraft.schematic;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Both projection entry points use the same server-authoritative one-matrix payment. */
public final class ProjectionMatrixBuildService {
    private ProjectionMatrixBuildService() { }

    public static ProjectionBuildService.BuildSummary enqueue(ServerPlayer player, BlockPos anchor,
            Schematic schematic, IGrid grid, String name, boolean spatial) {
        return enqueue(player,anchor,schematic,grid,name,spatial,ProjectionPlacementPolicy.LEGACY);
    }
    public static ProjectionBuildService.BuildSummary enqueue(ServerPlayer player, BlockPos anchor,
            Schematic schematic, IGrid grid, String name, boolean spatial, ProjectionPlacementPolicy policy) {
        if (ProjectionBuildService.isDebug(player)) {
            return ProjectionBuildService.enqueue(player.serverLevel(), player, anchor, schematic, grid, name, true, policy);
        }
        if (grid == null) throw new IllegalStateException("请先将投影小帮手绑定 AE 网络");
        if (!AeNetworkLink.canAccess(player, grid)) throw new IllegalStateException("没有 AE 网络权限");
        ItemStack matrix = new ItemStack(spatial ? ModContent.SPATIAL_MATRIX.get() : ModContent.STRUCTURE_MATRIX.get());
        AEItemKey key = AEItemKey.of(matrix);
        return ProjectionMatrixPayment.run(
                () -> {
                    if (key == null || AeStorageAccess.extract(grid, key, 1, false, player) != 1) {
                        throw new IllegalStateException("AE 网络缺少" + (spatial ? "空间矩阵" : "结构矩阵"));
                    }
                    return true;
                },
                () -> refund(player, grid, matrix),
                () -> ProjectionBuildService.enqueue(player.serverLevel(), player, anchor, schematic, grid, name, true, policy),
                summary -> summary.placed() > 0 || summary.cleared() > 0);
    }

    private static void refund(ServerPlayer player, IGrid grid, ItemStack matrix) {
        dev.recursivecraft.runtime.MachineRefunds.projectionReturn(player,matrix);
    }
}
