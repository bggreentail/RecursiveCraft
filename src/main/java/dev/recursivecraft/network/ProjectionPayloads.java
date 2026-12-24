package dev.recursivecraft.network;

import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.schematic.Schematic;
import dev.recursivecraft.schematic.SchematicReader;
import dev.recursivecraft.schematic.SchematicService;
import dev.recursivecraft.schematic.SchematicTransforms;
import dev.recursivecraft.schematic.SchematicWriter;
import dev.recursivecraft.data.ProjectionHistorySavedData;
import dev.recursivecraft.runtime.AeCraftRequestService;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.TerminalService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class ProjectionPayloads {
    private ProjectionPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record Capture(long posA, long posB, String name) implements CustomPacketPayload {
        public static final Type<Capture> TYPE = new Type<>(id("projection_capture"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Capture> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Capture::posA,
                ByteBufCodecs.VAR_LONG, Capture::posB,
                ByteBufCodecs.stringUtf8(64), Capture::name,
                Capture::new);

        public static void handle(Capture payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                if (projectionNetwork(player).isEmpty()) { send(player, false, "请先将终端或投影小帮手绑定 ME 控制器"); return; }
                BlockPos a = BlockPos.of(payload.posA());
                BlockPos b = BlockPos.of(payload.posB());
                if (a.distSqr(b) > 256 * 256 * 3) {
                    send(player, false, "选取范围过大");
                    return;
                }
                try {
                    Schematic schematic = SchematicWriter.capture(player.serverLevel(), a, b);
                    Path dir = FMLPaths.GAMEDIR.get().resolve("schematics");
                    Files.createDirectories(dir);
                    String safe = payload.name().replaceAll("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]", "_");
                    if (safe.isBlank()) safe = "blueprint";
                    SchematicWriter.write(schematic, dir.resolve(safe + ".schem"));
                    send(player, true, "已保存蓝图：" + safe);
                } catch (Exception error) {
                    send(player, false, "保存失败：" + error.getMessage());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Build(
            long anchor, String name, int rotation, boolean mirrorX, boolean mirrorZ, boolean spatialMatrix, boolean replaceBlocks, boolean replaceAir)
            implements CustomPacketPayload {
        public Build(long anchor,String name,int rotation,boolean mirrorX,boolean mirrorZ,boolean spatialMatrix) {
            this(anchor,name,rotation,mirrorX,mirrorZ,spatialMatrix,true,true);
        }
        public static final Type<Build> TYPE = new Type<>(id("projection_build"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Build> CODEC = new StreamCodec<>() {
            @Override
            public Build decode(RegistryFriendlyByteBuf buffer) {
                return new Build(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, Build value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.anchor());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.name());
                ByteBufCodecs.VAR_INT.encode(buffer, value.rotation());
                ByteBufCodecs.BOOL.encode(buffer, value.mirrorX());
                ByteBufCodecs.BOOL.encode(buffer, value.mirrorZ());
                ByteBufCodecs.BOOL.encode(buffer, value.spatialMatrix());
                ByteBufCodecs.BOOL.encode(buffer, value.replaceBlocks());
                ByteBufCodecs.BOOL.encode(buffer, value.replaceAir());
            }
        };

        public static void handle(Build payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                Path dir = FMLPaths.GAMEDIR.get().resolve("schematics").toAbsolutePath().normalize();
                Path path = dir.resolve(payload.name()).toAbsolutePath().normalize();
                if (!path.startsWith(dir)
                        || !Files.isRegularFile(path)) {
                    send(player, false, "蓝图不存在");
                    return;
                }
                try {
                    Schematic schematic = SchematicReader.readAny(path, player.server.registryAccess());
                    if (schematic == null) {
                        send(player, false, "蓝图格式无法读取：" + payload.name());
                        return;
                    }
                    var network = projectionNetwork(player).orElse(null);
                    boolean debug = dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player);
                    if (!debug && network == null) { send(player,false,"请先绑定可用的 AE 网络"); return; }
                    if (!debug && network != null && !AeNetworkLink.canAccess(player, network.grid())) {
                        send(player, false, "没有 AE 网络权限");
                        return;
                    }
                    Schematic transformed = SchematicTransforms.transform(
                            schematic, payload.rotation(), payload.mirrorX(), payload.mirrorZ());
                    if (!dev.recursivecraft.schematic.ProjectionPlacementRange.permits(
                            player,BlockPos.of(payload.anchor()),transformed)) {
                        send(player,false,"投影范围须与玩家周围 3×3 已加载区块相交");
                        return;
                    }
                    var summary = payload.spatialMatrix()
                            ? dev.recursivecraft.schematic.ProjectionMatrixBuildService.enqueue(
                                    player, BlockPos.of(payload.anchor()), transformed,
                                    network == null ? null : network.grid(), payload.name(), true, new dev.recursivecraft.schematic.ProjectionPlacementPolicy(payload.replaceBlocks(),payload.replaceAir()))
                            : dev.recursivecraft.schematic.ProjectionBuildService.enqueue(
                                    player.serverLevel(), player, BlockPos.of(payload.anchor()),
                                    transformed, network == null ? null : network.grid(), payload.name(), false, new dev.recursivecraft.schematic.ProjectionPlacementPolicy(payload.replaceBlocks(),payload.replaceAir()));
                    if (summary.placed() == 0 && summary.cleared() == 0) {
                        send(player, true, payload.spatialMatrix() ? "投影没有需要生成的内容，未消耗空间矩阵"
                                : "没有需要放置的方块：已跳过 " + summary.skipped() + " 个方块");
                    } else {
                        String suffix = summary.debug() ? "（调试全量搭建）"
                                : payload.spatialMatrix() ? "，已消耗 1 枚空间矩阵，无需建筑材料"
                                : summary.skipped() > 0 ? "，缺料跳过 " + summary.skipped() + " 个" : "";
                        String cleared = summary.cleared() > 0
                                ? "，清除空气区域 " + summary.cleared() + " 格" : "";
                        send(player, true, "已开始投影搭建：" + summary.placed()
                                + " 个方块" + cleared + suffix);
                    }
                } catch (Exception error) {
                    send(player, false, "搭建失败：" + error.getMessage());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Result(boolean success, String message) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(id("projection_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Result> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Result::success,
                ByteBufCodecs.stringUtf8(256), Result::message,
                Result::new);
        public static volatile Consumer<Result> CLIENT_HANDLER = ignored -> { };

        public static void handle(Result payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Animation(long position, String state, int durationTicks, boolean reverse)
            implements CustomPacketPayload {
        public static final Type<Animation> TYPE = new Type<>(id("projection_animation"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Animation> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Animation::position,
                ByteBufCodecs.stringUtf8(512), Animation::state,
                ByteBufCodecs.VAR_INT, Animation::durationTicks,
                ByteBufCodecs.BOOL, Animation::reverse,
                Animation::new);
        public static volatile Consumer<Animation> CLIENT_HANDLER = ignored -> { };

        public static void handle(Animation payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record GapEntry(String id, String name, long required, long stock) {
        public static final StreamCodec<RegistryFriendlyByteBuf, GapEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), GapEntry::id,
                ByteBufCodecs.stringUtf8(256), GapEntry::name,
                ByteBufCodecs.VAR_LONG, GapEntry::required,
                ByteBufCodecs.VAR_LONG, GapEntry::stock,
                GapEntry::new);

        public long missing() { return Math.max(0, required - stock); }
    }

    public record RequestGap(String name) implements CustomPacketPayload {
        public static final Type<RequestGap> TYPE = new Type<>(id("projection_request_gap"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestGap> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(512), RequestGap::name, RequestGap::new);

        public static void handle(RequestGap payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                Path dir = FMLPaths.GAMEDIR.get().resolve("schematics").toAbsolutePath().normalize();
                Path path = dir.resolve(payload.name()).toAbsolutePath().normalize();
                if (!path.startsWith(dir) || !Files.isRegularFile(path)) return;
                Schematic schematic = SchematicReader.readAny(path, player.server.registryAccess());
                if (schematic == null) {
                    send(player, false, "蓝图格式无法读取：" + payload.name());
                    PacketDistributor.sendToPlayer(player, new Gap(payload.name(), List.of()));
                    return;
                }
                var network = projectionNetwork(player).orElse(null);
                var grid = network == null ? null : network.grid();
                List<GapEntry> entries = new ArrayList<>();
                for (var entry : SchematicService.gap(schematic, grid)) {
                    entries.add(new GapEntry(entry.id(), entry.name(), entry.required(), entry.stock()));
                }
                PacketDistributor.sendToPlayer(player, new Gap(payload.name(), entries));
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Gap(String name, List<GapEntry> entries) implements CustomPacketPayload {
        public static final Type<Gap> TYPE = new Type<>(id("projection_gap"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Gap> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(512), Gap::name,
                ByteBufCodecs.collection(ArrayList::new, GapEntry.CODEC, 4096), Gap::entries,
                Gap::new);
        public static volatile Consumer<Gap> CLIENT_HANDLER = ignored -> { };

        public static void handle(Gap payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        public Gap {
            entries = List.copyOf(entries);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestMissingMaterial(String item, long amount, boolean aeCraft)
            implements CustomPacketPayload {
        public static final Type<RequestMissingMaterial> TYPE =
                new Type<>(id("projection_request_missing_material"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestMissingMaterial> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), RequestMissingMaterial::item,
                        ByteBufCodecs.VAR_LONG, RequestMissingMaterial::amount,
                        ByteBufCodecs.BOOL, RequestMissingMaterial::aeCraft,
                        RequestMissingMaterial::new);

        public static void handle(RequestMissingMaterial payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                CraftResource resource = CraftResource.parse(payload.item());
                if(resource==null || payload.amount()<1 || payload.amount()>(payload.aeCraft()?Integer.MAX_VALUE:1_000_000L))return;
                var network = projectionNetwork(player).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
                    send(player, false, "投影小帮手未连接可用的 AE 网络");
                    return;
                }
                if (payload.aeCraft()) {
                    TerminalService.openAeCraftAmount(player, network, payload.item(), (int)payload.amount());
                } else {
                    TerminalService.previewAtAnchor(
                            player, network.anchor(), payload.item(), payload.amount());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record HistoryEntry(
            String id, String name, String dimension, long anchor, int changedBlocks, long createdAt) {
        public static final StreamCodec<RegistryFriendlyByteBuf, HistoryEntry> CODEC = new StreamCodec<>() {
            @Override
            public HistoryEntry decode(RegistryFriendlyByteBuf buffer) {
                return new HistoryEntry(ByteBufCodecs.stringUtf8(40).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(128).decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, HistoryEntry value) {
                ByteBufCodecs.stringUtf8(40).encode(buffer, value.id());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.name());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.dimension());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.anchor());
                ByteBufCodecs.VAR_INT.encode(buffer, value.changedBlocks());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.createdAt());
            }
        };
    }

    public record RequestHistory() implements CustomPacketPayload {
        public static final Type<RequestHistory> TYPE = new Type<>(id("projection_history_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestHistory> CODEC =
                StreamCodec.unit(new RequestHistory());

        public static void handle(RequestHistory payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) sendHistory(player);
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record History(List<HistoryEntry> entries) implements CustomPacketPayload {
        public static final Type<History> TYPE = new Type<>(id("projection_history"));
        public static final StreamCodec<RegistryFriendlyByteBuf, History> CODEC = StreamCodec.composite(
                ByteBufCodecs.collection(ArrayList::new, HistoryEntry.CODEC, 64), History::entries,
                History::new);
        public static volatile Consumer<History> CLIENT_HANDLER = ignored -> { };

        public History { entries = List.copyOf(entries); }
        public static void handle(History payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Undo(String id) implements CustomPacketPayload {
        public static final Type<Undo> TYPE = new Type<>(ProjectionPayloads.id("projection_undo"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Undo> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(40), Undo::id, Undo::new);

        public static void handle(Undo payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                UUID historyId = null;
                if (!payload.id().isBlank()) {
                    try { historyId = UUID.fromString(payload.id()); }
                    catch (IllegalArgumentException error) {
                        send(player, false, "撤销记录无效");
                        return;
                    }
                }
                var network = projectionNetwork(player).orElse(null);
                if (network != null && !AeNetworkLink.canAccess(player, network.grid())) {
                    send(player, false, "没有 AE 网络权限");
                    return;
                }
                if (!dev.recursivecraft.schematic.ProjectionBuildService.enqueueUndo(
                        player, historyId, network == null ? null : network.grid())) {
                    send(player, false, "没有可撤销的建筑记录");
                    return;
                }
                send(player, true, "已开始反向撤销建筑");
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Redo() implements CustomPacketPayload {
        public static final Type<Redo> TYPE=new Type<>(id("projection_redo"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Redo> CODEC=StreamCodec.unit(new Redo());
        public static void handle(Redo payload,IPayloadContext context) {
            context.enqueueWork(()->{
                if(!(context.player() instanceof ServerPlayer player))return;
                var network=projectionNetwork(player).orElse(null);
                if(network!=null&&!AeNetworkLink.canAccess(player,network.grid())){send(player,false,"没有 AE 网络权限");return;}
                String error=dev.recursivecraft.schematic.ProjectionBuildService.enqueueRedo(player,network==null?null:network.grid());
                send(player,error==null,error==null?"已开始重建最近撤回的建筑":error);
            });
        }
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }

    public record ScanStructure(long position,boolean precise) implements CustomPacketPayload {
        public ScanStructure(long position) { this(position,false); }
        public static final Type<ScanStructure> TYPE = new Type<>(id("projection_structure_scan"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ScanStructure> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, ScanStructure::position, ByteBufCodecs.BOOL,ScanStructure::precise,ScanStructure::new);
        public static void handle(ScanStructure payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    var network=projectionNetwork(player).orElse(null);
                    if (network==null || !AeNetworkLink.canAccess(player,network.grid()) || player.blockPosition().distSqr(BlockPos.of(payload.position()))>64*64) {
                        PacketDistributor.sendToPlayer(player,new ScanProgress(false,0,0,List.of()));
                        send(player,false,"无法扫描：请检查距离与 AE 网络权限");return;
                    }
                    dev.recursivecraft.schematic.ProjectionStructureService.scan(
                            player, BlockPos.of(payload.position()),payload.precise());
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record BuildProgress(String name,long completed,long total,boolean active) implements CustomPacketPayload {
        public static final Type<BuildProgress> TYPE=new Type<>(id("projection_build_progress"));
        public static final StreamCodec<RegistryFriendlyByteBuf,BuildProgress> CODEC=StreamCodec.composite(
                ByteBufCodecs.stringUtf8(512),BuildProgress::name,ByteBufCodecs.VAR_LONG,BuildProgress::completed,
                ByteBufCodecs.VAR_LONG,BuildProgress::total,ByteBufCodecs.BOOL,BuildProgress::active,BuildProgress::new);
        public static volatile Consumer<BuildProgress> CLIENT_HANDLER=ignored->{};
        public static void handle(BuildProgress p,IPayloadContext c){c.enqueueWork(()->CLIENT_HANDLER.accept(p));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record CancelScan() implements CustomPacketPayload {
        public static final Type<CancelScan> TYPE=new Type<>(id("projection_scan_cancel"));
        public static final StreamCodec<RegistryFriendlyByteBuf,CancelScan> CODEC=StreamCodec.unit(new CancelScan());
        public static void handle(CancelScan p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer player)dev.recursivecraft.schematic.ProjectionScanService.cancel(player);});}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record ScanProgress(boolean active,int completed,int total,List<Long> positions) implements CustomPacketPayload {
        public ScanProgress { positions=List.copyOf(positions); }
        public static final Type<ScanProgress> TYPE=new Type<>(id("projection_scan_progress"));
        public static final StreamCodec<RegistryFriendlyByteBuf,ScanProgress> CODEC=StreamCodec.composite(
                ByteBufCodecs.BOOL,ScanProgress::active,ByteBufCodecs.VAR_INT,ScanProgress::completed,
                ByteBufCodecs.VAR_INT,ScanProgress::total,ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(512)),ScanProgress::positions,ScanProgress::new);
        public static volatile Consumer<ScanProgress> CLIENT_HANDLER=ignored->{};
        public static void handle(ScanProgress p,IPayloadContext c){c.enqueueWork(()->CLIENT_HANDLER.accept(p));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }

    public record BuildStructure(
            long anchor, String name, int rotation, boolean mirrorX, boolean mirrorZ, boolean spatialMatrix, boolean replaceBlocks, boolean replaceAir)
            implements CustomPacketPayload {
        public BuildStructure(long anchor,String name,int rotation,boolean mirrorX,boolean mirrorZ,boolean spatialMatrix) {
            this(anchor,name,rotation,mirrorX,mirrorZ,spatialMatrix,true,true);
        }
        public static final Type<BuildStructure> TYPE = new Type<>(id("projection_structure_build"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BuildStructure> CODEC = new StreamCodec<>() {
            @Override public BuildStructure decode(RegistryFriendlyByteBuf buffer) {
                return new BuildStructure(ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, BuildStructure value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.anchor());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.name());
                ByteBufCodecs.VAR_INT.encode(buffer, value.rotation());
                ByteBufCodecs.BOOL.encode(buffer, value.mirrorX());
                ByteBufCodecs.BOOL.encode(buffer, value.mirrorZ());
                ByteBufCodecs.BOOL.encode(buffer, value.spatialMatrix());
                ByteBufCodecs.BOOL.encode(buffer, value.replaceBlocks());
                ByteBufCodecs.BOOL.encode(buffer, value.replaceAir());
            }
        };
        public static void handle(BuildStructure payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    dev.recursivecraft.schematic.ProjectionStructureService.build(player,
                            BlockPos.of(payload.anchor()), payload.name(), payload.rotation(),
                            payload.mirrorX(), payload.mirrorZ(), payload.spatialMatrix(),
                            new dev.recursivecraft.schematic.ProjectionPlacementPolicy(payload.replaceBlocks(),payload.replaceAir()));
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SaveStructureBlueprint(String name) implements CustomPacketPayload {
        public static final Type<SaveStructureBlueprint> TYPE =
                new Type<>(id("projection_structure_save_blueprint"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SaveStructureBlueprint> CODEC =
                StreamCodec.composite(ByteBufCodecs.stringUtf8(512),
                        SaveStructureBlueprint::name, SaveStructureBlueprint::new);
        public static void handle(SaveStructureBlueprint payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    dev.recursivecraft.schematic.ProjectionStructureService.saveAsBlueprint(
                            player, payload.name());
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ManageFile(boolean structure, String action, String name, String newName)
            implements CustomPacketPayload {
        public static final Type<ManageFile> TYPE = new Type<>(id("projection_manage_file"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ManageFile> CODEC = new StreamCodec<>() {
            @Override public ManageFile decode(RegistryFriendlyByteBuf buffer) {
                return new ManageFile(ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.stringUtf8(16).decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.stringUtf8(128).decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, ManageFile value) {
                ByteBufCodecs.BOOL.encode(buffer, value.structure());
                ByteBufCodecs.stringUtf8(16).encode(buffer, value.action());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.name());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.newName());
            }
        };
        public static void handle(ManageFile payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    dev.recursivecraft.schematic.ProjectionFileService.manage(player,
                            payload.structure(), payload.action(), payload.name(), payload.newName());
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void sendHistory(ServerPlayer player) {
        List<HistoryEntry> result = new ArrayList<>();
        for (ProjectionHistorySavedData.Entry entry
                : ProjectionHistorySavedData.get(player.server).entries(player.getUUID())) {
            result.add(new HistoryEntry(entry.id().toString(), entry.name(),
                    entry.dimension().location().toString(), entry.anchor().asLong(),
                    entry.changes().size(), entry.createdAt()));
        }
        PacketDistributor.sendToPlayer(player, new History(result));
    }

    public static void sendResult(ServerPlayer player, boolean success, String message) {
        PacketDistributor.sendToPlayer(player, new Result(success, message));
    }

    private static void send(ServerPlayer player, boolean success, String message) {
        sendResult(player, success, message);
    }

    /** Finds the bound projection helper even after the player switches hotbar slots. */
    public static Optional<AeNetworkLink.ResolvedNetwork> projectionNetwork(ServerPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.is(ModContent.PROJECTION_HELPER.get())) {
            var resolved = dev.recursivecraft.runtime.LinkedToolAccess.resolve(player, main);
            if (resolved.isPresent()) return resolved;
        }
        ItemStack offhand = player.getOffhandItem();
        if (offhand.is(ModContent.PROJECTION_HELPER.get())) {
            var resolved = dev.recursivecraft.runtime.LinkedToolAccess.resolve(player, offhand);
            if (resolved.isPresent()) return resolved;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.is(ModContent.PROJECTION_HELPER.get())) continue;
            var resolved = dev.recursivecraft.runtime.LinkedToolAccess.resolve(player, stack);
            if (resolved.isPresent()) return resolved;
        }
        var linker = dev.recursivecraft.runtime.NetworkLinkerAccess.first(player);
        if (linker != null && dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime.get(player, linker.stack())
                .has(dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade.PROJECTION)) {
            return AeNetworkLink.resolve(player.server, linker.stack());
        }
        return Optional.empty();
    }
}
