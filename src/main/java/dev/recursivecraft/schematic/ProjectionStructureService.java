package dev.recursivecraft.schematic;

import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.network.ProjectionPayloads;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

/** Scans generated structure bounds and turns saved captures into free-form projections. */
public final class ProjectionStructureService {
    public static final String FOLDER = "recursivecraft_structures";
    private static final long MAX_CELLS = 8_000_000L;
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private ProjectionStructureService() { }

    public static void scan(ServerPlayer player, BlockPos clicked) {
        scan(player,clicked,false);
    }
    public static void scan(ServerPlayer player, BlockPos clicked,boolean precise) {
        try {
            List<StructureStart> nearby = nearbyStructureStarts(player, clicked);
            StructureStart start = nearby.stream()
                    .filter(StructureStart::isValid)
                    .filter(candidate -> ProjectionStructureGeometry.pieces(candidate).stream().anyMatch(b->b.isInside(clicked)))
                    .min(Comparator.comparingLong(ProjectionStructureService::pieceUnionVolume))
                    .orElse(null);
            if (start == null) {
                // A few modded generators only write a structure reference into
                // the start/adjacent chunk. Accept the unadjusted piece union as
                // a conservative fallback, never the terrain-inflated start box.
                start = nearby.stream()
                        .filter(candidate -> !candidate.getPieces().isEmpty())
                        .filter(candidate -> union(candidate.getPieces().stream()
                                .map(ProjectionStructureGeometry::bounds).toList()).isInside(clicked))
                        .min(Comparator.comparingLong(ProjectionStructureService::pieceUnionVolume))
                        .orElse(null);
            }
            if (start == null || !start.isValid()) {
                scanFailure(player, "当前位置不属于已生成的世界结构");
                return;
            }
            List<BoundingBox> pieces = ProjectionStructureGeometry.pieces(start);
            if (pieces.isEmpty()) {
                scanFailure(player, "结构没有可读取的生成 Piece");
                return;
            }
            BoundingBox box = union(pieces);
            long cells = volume(box);
            if (cells <= 0 || cells > MAX_CELLS) {
                scanFailure(player, "结构范围过大，无法安全扫描（" + cells + " 格）");
                return;
            }
            var registry = player.registryAccess().registryOrThrow(Registries.STRUCTURE);
            ResourceLocation id = registry.getKey(start.getStructure());
            String structureId = id == null ? "unknown_structure" : id.toString();
            String safe = structureId.replaceAll("[^a-zA-Z0-9_\\-]", "_");
            String filename = safe + "__" + FILE_TIME.format(LocalDateTime.now()) + "_" + java.util.UUID.randomUUID().toString().substring(0,8) + ".schem";
            Path directory = structureDirectory();
            ProjectionStructureMask mask=precise?ProjectionStructureMask.create(player.serverLevel(),start,box):null;
            ProjectionScanService.start(player, clicked, pieces, box, directory.resolve(filename), structureId,mask);
        } catch (Exception error) {
            scanFailure(player, "结构扫描失败：" + error.getMessage());
        }
    }

    private static void scanFailure(ServerPlayer player,String message) {
        ProjectionScanService.status(player,false,0,0,List.of());result(player,false,message);
    }

    public static void build(ServerPlayer player, BlockPos anchor, String name,
            int rotation, boolean mirrorX, boolean mirrorZ, boolean spatialMatrix) {
        build(player,anchor,name,rotation,mirrorX,mirrorZ,spatialMatrix,ProjectionPlacementPolicy.LEGACY);
    }
    public static void build(ServerPlayer player, BlockPos anchor, String name,
            int rotation, boolean mirrorX, boolean mirrorZ, boolean spatialMatrix, ProjectionPlacementPolicy policy) {
        Path path = safeStructurePath(name);
        if (path == null || !Files.isRegularFile(path)) {
            result(player, false, "结构记录不存在");
            return;
        }
        try {
            Schematic schematic = SchematicReader.readAny(path, player.registryAccess());
            if (schematic == null) {
                result(player, false, "结构记录无法读取");
                return;
            }
            AeNetworkLink.ResolvedNetwork network = ProjectionPayloads.projectionNetwork(player).orElse(null);
            boolean debug = ProjectionBuildService.isDebug(player);
            if (!debug && network == null) {
                result(player, false, "结构生成需要投影小帮手绑定 AE 网络");
                return;
            }
            if (!debug && !AeNetworkLink.canAccess(player, network.grid())) {
                result(player, false, "没有 AE 网络权限");
                return;
            }
            Schematic transformed = SchematicTransforms.transform(
                    schematic, rotation, mirrorX, mirrorZ);
            if(!ProjectionPlacementRange.permits(player,anchor,transformed)) {
                result(player,false,"投影范围须与玩家周围 3×3 已加载区块相交");
                return;
            }
            ProjectionBuildService.BuildSummary summary = ProjectionMatrixBuildService.enqueue(
                    player, anchor, transformed, network == null ? null : network.grid(),
                    "结构·" + displayName(name), spatialMatrix, policy);
            if (summary.placed() == 0 && summary.cleared() == 0) {
                result(player, true, "没有需要生成的内容，未消耗矩阵");
                return;
            }
            String cost = debug ? "调试模式无需材料"
                    : "已消耗 1 枚" + (spatialMatrix ? "空间矩阵" : "结构矩阵");
            result(player, true, cost + "，开始生成 " + summary.placed() + " 个方块");
        } catch (Exception error) {
            result(player, false, "结构生成失败：" + error.getMessage());
        }
    }

    public static void saveAsBlueprint(ServerPlayer player, String name) {
        Path source = safeStructurePath(name);
        if (source == null || !Files.isRegularFile(source)) {
            result(player, false, "结构记录不存在");
            return;
        }
        try {
            Path blueprints = FMLPaths.GAMEDIR.get().resolve("schematics").toAbsolutePath().normalize();
            Files.createDirectories(blueprints);
            String base = displayName(name).replaceAll("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]", "_");
            Path target = blueprints.resolve("structure_" + base + ".schem");
            int suffix = 2;
            while (Files.exists(target)) target = blueprints.resolve("structure_" + base + "_" + suffix++ + ".schem");
            Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
            result(player, true, "已另存为蓝图：" + target.getFileName());
        } catch (Exception error) {
            result(player, false, "保存蓝图失败：" + error.getMessage());
        }
    }

    public static Path structureDirectory() {
        return FMLPaths.GAMEDIR.get().resolve("schematics").resolve(FOLDER)
                .toAbsolutePath().normalize();
    }

    private static Path safeStructurePath(String name) {
        Path directory = structureDirectory();
        Path path = directory.resolve(name).toAbsolutePath().normalize();
        return path.startsWith(directory) ? path : null;
    }

    public static String displayName(String name) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int marker = base.indexOf("__20");
        if (marker > 0) base = base.substring(0, marker);
        else if (base.endsWith(".schem")) base = base.substring(0, base.length() - 6);
        return base.replaceFirst("_", ":").replace('_', ' ');
    }

    private static long volume(BoundingBox box) {
        return (long) box.getXSpan() * box.getYSpan() * box.getZSpan();
    }

    private static long pieceUnionVolume(StructureStart start) {
        List<BoundingBox> pieces = start.getPieces().stream()
                .map(ProjectionStructureGeometry::bounds).toList();
        return pieces.isEmpty() ? Long.MAX_VALUE : volume(union(pieces));
    }

    private static List<StructureStart> nearbyStructureStarts(
            ServerPlayer player, BlockPos clicked) {
        var manager = player.serverLevel().structureManager();
        ChunkPos center = new ChunkPos(clicked);
        LinkedHashSet<StructureStart> result = new LinkedHashSet<>();
        // Searching adjacent reference chunks covers standards-compliant vanilla
        // and modded StructureStart implementations plus generators that only
        // persist references beside the clicked piece.
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                var chunk=player.serverLevel().getChunkSource().getChunkNow(center.x+dx,center.z+dz);
                if(chunk==null)continue;
                result.addAll(chunk.getAllStarts().values());
                result.addAll(manager.startsForStructure(
                        new ChunkPos(center.x + dx, center.z + dz), ignored -> true));
            }
        }
        return List.copyOf(result);
    }

    private static BoundingBox union(List<BoundingBox> pieces) {
        BoundingBox first = pieces.getFirst();
        BoundingBox result = new BoundingBox(first.minX(), first.minY(), first.minZ(),
                first.maxX(), first.maxY(), first.maxZ());
        for (int index = 1; index < pieces.size(); index++) result.encapsulate(pieces.get(index));
        return result;
    }

    private static void result(ServerPlayer player, boolean success, String message) {
        PacketDistributor.sendToPlayer(player, new ProjectionPayloads.Result(success, message));
    }
}
