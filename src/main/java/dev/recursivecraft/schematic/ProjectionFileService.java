package dev.recursivecraft.schematic;

import dev.recursivecraft.network.ProjectionPayloads;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Locale;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-authoritative rename/delete operations for blueprint and structure files. */
public final class ProjectionFileService {
    private ProjectionFileService() {
    }

    public static void manage(
            ServerPlayer player, boolean structure, String action, String name, String requestedName) {
        try {
            Path schematics = FMLPaths.GAMEDIR.get().resolve("schematics").toAbsolutePath().normalize();
            Path structureRoot = schematics.resolve(ProjectionStructureService.FOLDER).normalize();
            Path root = structure ? structureRoot : schematics;
            Path source = root.resolve(name).toAbsolutePath().normalize();
            if (!validSource(source, root, structureRoot, structure)) {
                result(player, false, structure ? "结构记录不存在" : "蓝图不存在");
                return;
            }
            if ("delete".equals(action)) {
                Files.delete(source);
                result(player, true, (structure ? "已删除结构：" : "已删除蓝图：")
                        + source.getFileName());
                return;
            }
            if (!"rename".equals(action)) return;

            String oldFile = source.getFileName().toString();
            int extensionAt = oldFile.lastIndexOf('.');
            String extension = extensionAt < 0 ? "" : oldFile.substring(extensionAt);
            String candidate = Path.of(requestedName == null ? "" : requestedName)
                    .getFileName().toString().trim();
            if (!extension.isEmpty() && candidate.toLowerCase(Locale.ROOT)
                    .endsWith(extension.toLowerCase(Locale.ROOT))) {
                candidate = candidate.substring(0, candidate.length() - extension.length());
            }
            String safe = candidate.replaceAll("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5 ]", "_").trim();
            if (safe.isBlank()) {
                result(player, false, "名称不能为空");
                return;
            }
            Path target = source.resolveSibling(safe + extension).toAbsolutePath().normalize();
            if (!target.startsWith(root) || Files.exists(target)) {
                result(player, false, "同名文件已存在或名称无效");
                return;
            }
            try {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(source, target);
            }
            result(player, true, (structure ? "结构已重命名为：" : "蓝图已重命名为：")
                    + target.getFileName());
        } catch (Exception error) {
            result(player, false, "文件操作失败：" + error.getMessage());
        }
    }

    private static boolean validSource(
            Path source, Path root, Path structureRoot, boolean structure) {
        if (!source.startsWith(root) || !Files.isRegularFile(source)) return false;
        String lower = source.getFileName().toString().toLowerCase(Locale.ROOT);
        if (structure) {
            return source.getParent().equals(root) && lower.endsWith(".schem");
        }
        return !source.startsWith(structureRoot)
                && (lower.endsWith(".schem") || lower.endsWith(".schematic")
                        || lower.endsWith(".litematic") || lower.endsWith(".nbt"));
    }

    private static void result(ServerPlayer player, boolean success, String message) {
        PacketDistributor.sendToPlayer(player, new ProjectionPayloads.Result(success, message));
    }
}
